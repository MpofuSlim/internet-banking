-- =====================================================================================
-- audit_logs — ownership / privileges fix   (online-banking database)
-- =====================================================================================
-- SYMPTOM
--   ERROR: permission denied for table audit_logs   (SQLSTATE 42501)
--   ... AuditEventListener : Could not persist audit record [...] — writing to the fallback file
--
-- CAUSE
--   docs/db/audit-trail.sql was run by a DBA/superuser role, so audit_logs (and its partitions) are
--   OWNED BY THAT ROLE. The application connects as "online-banking-admin", which was never granted
--   anything on the table — audit-trail.sql issues no SQL GRANT and no ALTER ... OWNER. (In dev this
--   never appears: Hibernate ddl-auto creates the table AS the app user, so the app owns it.)
--
-- NOTHING IS LOST. The business flow (the login) succeeded; every refused record went to the fallback
-- file (/var/log/apps/audit-fallback.jsonl). AuditFallbackRetryJob replays it every 5 minutes, with
-- the ORIGINAL timestamps, so the backlog drains into audit_logs by itself once this has run.
-- Do NOT delete the fallback file.
--
-- ⚠️ A PLAIN `GRANT INSERT, SELECT` IS NOT ENOUGH.
--   AuditPartitionManagementJob runs `CREATE TABLE ... PARTITION OF audit_logs`, which requires
--   OWNERSHIP of the parent (it is an implicit ATTACH), not merely INSERT. Grant without ownership
--   and recording resumes while the partition runway SILENTLY stops growing — and once the calendar
--   passes the last seeded partition (2027-06), PostgreSQL rejects every audit insert and the trail
--   stops recording. So this script transfers OWNERSHIP.
--
-- HOW TO RUN
--   Plain SQL — no psql meta-commands, no parameters. Open in DataGrip and run the whole file, or
--   run it section by section. Connect as the table's CURRENT owner (the DBA role that ran
--   audit-trail.sql) or as a superuser — NOT as online-banking-admin, which cannot grant itself
--   ownership.
--
--   The app user is "online-banking-admin". The double quotes are REQUIRED — the hyphens make it a
--   non-standard identifier; unquoted, PostgreSQL reads it as the subtraction online - banking - admin.
--
-- Idempotent. Safe to re-run. No application restart needed.
-- =====================================================================================


-- ---------------------------------------------------------------------------------
-- 0. DIAGNOSE — confirm the cause before changing anything.
-- ---------------------------------------------------------------------------------

-- Who owns the parent and each partition today?  ('p' = partitioned parent, 'r' = partition)
SELECT c.relname                    AS table_name,
       pg_get_userbyid(c.relowner)  AS current_owner,
       c.relkind
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = current_schema()
  AND (c.relname = 'audit_logs' OR c.relname LIKE 'audit\_logs\_%')
ORDER BY c.relkind DESC, c.relname;

-- What can the app user actually do?  Expect all THREE to be false before the fix.
SELECT has_table_privilege('online-banking-admin', 'audit_logs', 'INSERT')      AS can_insert,
       has_table_privilege('online-banking-admin', 'audit_logs', 'SELECT')      AS can_select,
       has_schema_privilege('online-banking-admin', current_schema(), 'CREATE') AS can_create_partitions;


-- ---------------------------------------------------------------------------------
-- 1. FIX — hand the parent AND every partition to the app user.
-- ---------------------------------------------------------------------------------
-- ALTER TABLE ... OWNER TO on a partitioned parent does NOT cascade to its partitions, so each one
-- is reassigned explicitly. Indexes follow their table's ownership automatically.

ALTER TABLE audit_logs OWNER TO "online-banking-admin";

DO $$
DECLARE part record;
BEGIN
    FOR part IN
        SELECT inhrelid::regclass AS name
        FROM pg_inherits
        WHERE inhparent = 'audit_logs'::regclass
    LOOP
        EXECUTE format('ALTER TABLE %s OWNER TO %I', part.name, 'online-banking-admin');
        RAISE NOTICE 'audit_logs partition % reassigned to online-banking-admin', part.name;
    END LOOP;
END $$;

-- The partition job also has to CREATE next month's partition table in the schema.
GRANT CREATE, USAGE ON SCHEMA public TO "online-banking-admin";


-- ---------------------------------------------------------------------------------
-- 2. VERIFY — all three must now come back TRUE.
-- ---------------------------------------------------------------------------------
SELECT has_table_privilege('online-banking-admin', 'audit_logs', 'INSERT')      AS can_insert,
       has_table_privilege('online-banking-admin', 'audit_logs', 'SELECT')      AS can_select,
       has_schema_privilege('online-banking-admin', current_schema(), 'CREATE') AS can_create_partitions;

-- Parent and every partition now owned by online-banking-admin:
SELECT c.relname                   AS table_name,
       pg_get_userbyid(c.relowner) AS owner
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = current_schema()
  AND (c.relname = 'audit_logs' OR c.relname LIKE 'audit\_logs\_%')
ORDER BY 1;


-- ---------------------------------------------------------------------------------
-- 3. CONFIRM RECOVERY  (application side — no restart needed)
-- ---------------------------------------------------------------------------------
-- Sign in once, then wait up to 5 minutes for AuditFallbackRetryJob to replay the backlog.

SELECT created, username, action, result, ip_address
FROM audit_logs
ORDER BY created DESC
LIMIT 20;

-- The replayed records carry their ORIGINAL timestamps, so the ones written during the outage sit in
-- their proper place in the trail — expect to see the failed LOGIN_SUCCESS reappear at 19:13.
--
-- Then, on the app server:
--   * /var/log/apps/audit-fallback.jsonl  should be gone or empty.
--   * /var/log/apps/audit-fallback.jsonl.rejected  should NOT exist. If it does, those are records
--     the database will never accept — that is real, unexplained audit loss. Read it.
--   * /admin/audit/dashboard health strip should read "recording", not a held-back backlog.
