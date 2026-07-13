-- =====================================================================================
-- Audit trail — online-banking database (audit_logs, system_settings)
-- =====================================================================================
-- Creates the audit_logs table as a MONTHLY RANGE-PARTITIONED table and seeds the
-- AUDIT_ENABLED runtime kill switch.
--
-- ORDERING IS LOAD-BEARING: run this BEFORE deploying the build that carries the AuditLog
-- entity. If the app boots first, Hibernate (ddl-auto=update) creates a plain, NON-partitioned
-- audit_logs with enum CHECK constraints on action/category/result — wrong shape, and every new
-- AuditAction value added later would then violate the CHECK. If that has already happened on a
-- non-production database, drop the table (see STEP 0) and re-run this script.
--
-- Deliberately NO CHECK constraint on action/category/result: adding an audit action must never
-- need a DDL change.
--
-- ⛔ WHOEVER RUNS THIS SCRIPT OWNS audit_logs. This script grants the application NOTHING at the SQL
-- level (STEP 5.2's "grant" is an application permission row, a different thing). If you run it as a
-- DBA/superuser and the app connects as a different user, EVERY audit write fails with
-- "permission denied for table audit_logs" (the records go to the fallback file, so nothing is lost —
-- but nothing is recorded either). Note a plain GRANT is NOT enough: creating next month's partition
-- requires OWNERSHIP of the parent. Run docs/db/audit-logs-ownership.sql afterwards — or run this
-- script AS the application's DB user, in which case ownership is implicit.
--
-- Partitions cover 12 months from the deploy month (July 2026 → June 2027). After go-live,
-- AuditPartitionManagementJob keeps the runway open — it creates each next month's partition, on
-- startup and monthly. It DELETES NOTHING: it only NAMES partitions past the retention window in a
-- log warning, and a human drops them. Retention is an open business decision; until it is made,
-- audit_logs grows forever.
--
-- If ops policy denies the app's DB user DDL rights on audit_logs, that job cannot run — schedule the
-- CREATE TABLE ... PARTITION OF statements as deploy SQL instead, or the trail stops recording the
-- day the runway runs out.
--
-- Idempotent. Run against the ONLINE-BANKING database.
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- STEP 0 (ONLY if Hibernate already created a plain audit_logs table)
-- Verify first — this DROPS audit history. Never run on production without checking the count.
-- ---------------------------------------------------------------------------
-- SELECT count(*) FROM audit_logs;                     -- expect 0 on a dev DB
-- SELECT relkind FROM pg_class WHERE relname = 'audit_logs';   -- 'r' = plain (wrong), 'p' = partitioned (right)
-- DROP TABLE IF EXISTS audit_logs;

-- ---------------------------------------------------------------------------
-- STEP 1 — the partitioned table
-- The PK is (id, created): PostgreSQL requires the partition key in the primary key. The entity
-- maps a single @Id — ddl-auto=update never alters a primary key, so the two coexist.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_logs (
    id              VARCHAR(36)  NOT NULL,
    user_id         VARCHAR(255),
    username        VARCHAR(255),
    user_full_name  VARCHAR(255),
    participant_id  VARCHAR(255),
    participant_name VARCHAR(255),
    action          VARCHAR(50)  NOT NULL,
    category        VARCHAR(30)  NOT NULL,
    resource_type   VARCHAR(50),
    resource_id     VARCHAR(255),
    ip_address      VARCHAR(45),
    user_agent      VARCHAR(500),
    session_id      VARCHAR(100),
    result          VARCHAR(20)  NOT NULL,
    failure_reason  VARCHAR(500),
    details         TEXT,
    created         TIMESTAMP    NOT NULL DEFAULT NOW(),
    PRIMARY KEY (id, created)
) PARTITION BY RANGE (created);

-- ---------------------------------------------------------------------------
-- STEP 2 — 12 monthly partitions from the deploy month
-- A row whose created falls outside every partition is REJECTED, so never let the range run out.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_logs_2026_07 PARTITION OF audit_logs FOR VALUES FROM ('2026-07-01') TO ('2026-08-01');
CREATE TABLE IF NOT EXISTS audit_logs_2026_08 PARTITION OF audit_logs FOR VALUES FROM ('2026-08-01') TO ('2026-09-01');
CREATE TABLE IF NOT EXISTS audit_logs_2026_09 PARTITION OF audit_logs FOR VALUES FROM ('2026-09-01') TO ('2026-10-01');
CREATE TABLE IF NOT EXISTS audit_logs_2026_10 PARTITION OF audit_logs FOR VALUES FROM ('2026-10-01') TO ('2026-11-01');
CREATE TABLE IF NOT EXISTS audit_logs_2026_11 PARTITION OF audit_logs FOR VALUES FROM ('2026-11-01') TO ('2026-12-01');
CREATE TABLE IF NOT EXISTS audit_logs_2026_12 PARTITION OF audit_logs FOR VALUES FROM ('2026-12-01') TO ('2027-01-01');
CREATE TABLE IF NOT EXISTS audit_logs_2027_01 PARTITION OF audit_logs FOR VALUES FROM ('2027-01-01') TO ('2027-02-01');
CREATE TABLE IF NOT EXISTS audit_logs_2027_02 PARTITION OF audit_logs FOR VALUES FROM ('2027-02-01') TO ('2027-03-01');
CREATE TABLE IF NOT EXISTS audit_logs_2027_03 PARTITION OF audit_logs FOR VALUES FROM ('2027-03-01') TO ('2027-04-01');
CREATE TABLE IF NOT EXISTS audit_logs_2027_04 PARTITION OF audit_logs FOR VALUES FROM ('2027-04-01') TO ('2027-05-01');
CREATE TABLE IF NOT EXISTS audit_logs_2027_05 PARTITION OF audit_logs FOR VALUES FROM ('2027-05-01') TO ('2027-06-01');
CREATE TABLE IF NOT EXISTS audit_logs_2027_06 PARTITION OF audit_logs FOR VALUES FROM ('2027-06-01') TO ('2027-07-01');

-- ---------------------------------------------------------------------------
-- STEP 3 — indexes (declared on the parent, inherited by every partition)
-- Only the columns the search UI filters on: each index is duplicated per partition and paid for
-- on every insert. Names match the @Index names on the entity so ddl-auto does not add its own.
-- ---------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS audit_logs_created_index        ON audit_logs (created DESC);
CREATE INDEX IF NOT EXISTS audit_logs_user_id_index        ON audit_logs (user_id);
CREATE INDEX IF NOT EXISTS audit_logs_username_index       ON audit_logs (username);
CREATE INDEX IF NOT EXISTS audit_logs_participant_id_index ON audit_logs (participant_id);
CREATE INDEX IF NOT EXISTS audit_logs_action_index         ON audit_logs (action);
CREATE INDEX IF NOT EXISTS audit_logs_category_index       ON audit_logs (category);
CREATE INDEX IF NOT EXISTS audit_logs_result_index         ON audit_logs (result);
CREATE INDEX IF NOT EXISTS audit_logs_resource_id_index    ON audit_logs (resource_id);

-- ---------------------------------------------------------------------------
-- STEP 4 — the AUDIT_ENABLED kill switch, seeded ON
-- Absent setting reads as OFF (SystemSettingService.isFeatureEnabled), so without this row nothing
-- is recorded. An admin can flip it from System Settings at any time — no restart.
-- ---------------------------------------------------------------------------
INSERT INTO system_settings (id, setting_key, setting_value, description, json_value, enabled, created, updated)
SELECT gen_random_uuid()::text, 'AUDIT_ENABLED', NULL,
       'Records the audit trail (logins, approvals, transactions, admin changes). Off = nothing is recorded.',
       false, true, now(), now()
WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'AUDIT_ENABLED');

-- ---------------------------------------------------------------------------
-- STEP 5 — the AUDIT_VIEW / AUDIT_EXPORT permissions
--
-- Two separate problems, both of which bite BEFORE the app can grant anything itself:
--
--  (a) permissions.name carries an enum CHECK constraint. ddl-auto=update never regenerates a
--      CHECK, so seeding the two new values at startup would fail with
--      "violates check constraint permissions_name_check" — and take the whole seed with it.
--      Rebuild the constraint FIRST. Self-correcting: drops every check on the column rather
--      than guessing Hibernate's generated name.
--
--  (b) Seeded roles are INSERT-ONCE (see SeededRole javadoc) — ops may edit a role's permission
--      set at runtime and that edit must survive restarts, so seeding never overwrites an
--      existing role. On a database where Auditor / System Support already exist, they will NOT
--      pick up AUDIT_VIEW on their own. 5.2 grants it.
-- ---------------------------------------------------------------------------

-- 5.1 — DROP the permissions.name CHECK constraint, and do NOT re-add it.
--
-- Not a shortcut — the constraint is actively harmful and buys nothing:
--
--  * It duplicates a guarantee Java already gives. permissions.name is mapped
--    @Enumerated(EnumType.STRING) from SystemPermission, so the application can only ever write a
--    legal value. The CHECK re-states that, in a place ddl-auto cannot keep up to date.
--
--  * Any value list is a snapshot of ONE branch's enum, and it breaks against reality. Re-adding it
--    with the full develop list FAILED on the dev database ("is violated by some row") because rows
--    already exist for permissions that live on other branches (credit officer, invoice discounting).
--    Curating the list means knowing every permission on every branch, forever.
--
--  * The cost is a hand-run ALTER for every new permission, on every environment, or startup seeding
--    dies and takes the rest of the permission seed with it. That chore has already produced three
--    deploy scripts (back-office-roles, back-office-departments, this one) and no benefit.
--
-- Self-correcting: drops every check on the column rather than guessing Hibernate's generated name.
-- Idempotent — a no-op once the constraint is gone.
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'permissions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%name%'
    LOOP
        EXECUTE format('ALTER TABLE permissions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;

-- 5.2 — grant AUDIT_VIEW to the read-everything roles that already exist.
-- RUN THIS *AFTER* the new build has started once (startup seeding is what INSERTS the AUDIT_VIEW
-- permission row; there is nothing to grant before then). Idempotent.
--
-- Auditor is read-only by definition, and System Support (+ Supervisor) hold every _VIEW, so all
-- three would have gained AUDIT_VIEW automatically had they been seeded fresh. AUDIT_EXPORT is
-- NOT granted to anyone by default — taking a copy of the audit trail out of the system is a
-- deliberate act; assign it per person from Admin → Roles.
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.name IN ('Auditor', 'System Support', 'System Support Supervisor')
  AND p.name = 'AUDIT_VIEW'
  AND r.deleted IS NULL
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions rp
      WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

-- ---------------------------------------------------------------------------
-- VERIFY
-- ---------------------------------------------------------------------------
-- partitioned, not plain:
SELECT relkind FROM pg_class WHERE relname = 'audit_logs';                 -- expect 'p'

-- 12 partitions present:
SELECT inhrelid::regclass AS partition FROM pg_inherits
WHERE inhparent = 'audit_logs'::regclass ORDER BY 1;

-- kill switch on:
SELECT setting_key, enabled FROM system_settings WHERE setting_key = 'AUDIT_ENABLED';

-- the audit permissions exist and Auditor / System Support can reach the screen
-- (run after the new build has started — 5.2 depends on startup seeding having inserted the rows):
SELECT r.name AS role, p.name AS permission
FROM roles r
JOIN role_permissions rp ON rp.role_id = r.id
JOIN permissions p ON p.id = rp.permissions_id
WHERE p.name IN ('AUDIT_VIEW', 'AUDIT_EXPORT')
ORDER BY r.name, p.name;
