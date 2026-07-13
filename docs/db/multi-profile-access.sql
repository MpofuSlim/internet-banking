-- Multi-Profile Access (CR-04) — deploy SQL
-- ---------------------------------------------------------------------------
-- FEATURE: one login reaching several companies. A user's HOME company stays on
-- users.participant_id (untouched); ADDITIONAL companies live in the new
-- user_profile_access table, each carrying its own client permission set, so a
-- user can be a full signatory at the parent and view-only at a subsidiary.
--
-- WHY THIS SCRIPT EXISTS: this project uses Hibernate ddl-auto=update (no Flyway).
-- ddl-auto CREATES new tables and ADDS columns, but it NEVER regenerates an enum
-- CHECK constraint, and the app NEVER re-seeds an existing role's permissions
-- (AppConfig.setUpRoles uses postIfNotFound — deliberate, so a runtime edit by ops
-- survives a restart). So two things need SQL:
--
--   * permissions.name CHECK      -> must learn PROFILE_ACCESS_VIEW / _MANAGE,
--                                    else seeding the rows fails at startup with
--                                    "violates check constraint permissions_name_check"
--   * role_permissions rows       -> existing back office roles must be GRANTED the
--                                    two new permissions; a fresh database gets them
--                                    from SeededRole, an existing one gets nothing
--
-- NOT needed here:
--   * user_profile_access + user_profile_access_permissions — new tables, so
--     ddl-auto creates them correctly on first boot (the ALTER-on-existing-rows trap
--     only bites NOT NULL columns added to a table that already has rows).
--   * audit_logs.action values (PROFILE_SWITCHED, PROFILE_ACCESS_GRANTED, ...) — the
--     production audit table deliberately carries no enum CHECK constraint.
--   * a system_settings row for the flag — an absent setting reads as OFF, which is
--     exactly the dark-ship default. Turn it on from Admin > System Settings when
--     business says go (STEP 4 below shows how, if you prefer to pre-create it OFF).
--
-- DEPLOY ORDER (fresh environment — UAT, production):
--   STEP 1 (constraint)  : run ONCE, BEFORE the new build starts.
--   -> deploy + restart  : ddl-auto creates the access tables; startup seeds the two
--                          new permission rows into `permissions`.
--   STEP 2 (grants)      : run AFTER the restart — it needs the permission rows to exist.
--   STEP 3 (indexes)     : run AFTER the restart — needs the table to exist.
--   STEP 4 (verification): read-only. 4.2 MUST return five rows.
--
-- DEPLOY ORDER (a dev/QA database that already ran the PRE-RENAME build):
--   STEP 1               : as above.
--   APPENDIX             : ← at the BOTTOM of this file, but it runs HERE, second.
--                          Renames the old flag key and the old permission rows in place.
--                          Do NOT run the file top-to-bottom on such a database: STEP 2
--                          would look for PROFILE_ACCESS_* rows that do not exist yet.
--   -> rebuild + restart
--   STEP 2, STEP 3, STEP 4 : as above.
--
-- Every step is idempotent; safe to re-run.
-- ---------------------------------------------------------------------------

-- ===========================================================================
-- STEP 1 — permissions.name CHECK constraint (run BEFORE the new build starts)
-- ===========================================================================
-- Rebuilds the constraint as: EVERYTHING THE TABLE ALREADY HOLDS  +  the values this
-- branch's SystemPermission enum defines.
--
-- ⚠️ It does NOT hardcode "the correct list". An earlier version did, and it FAILED on a
-- database that had ever run a different feature branch: the branch's permissions were seeded
-- at that time and never removed, so rebuilding from this branch's enum alone rejected rows
-- that were already there (INDIVIDUALS_*, INVOICE_DISCOUNTING_*, …) — some of them still held
-- by live roles, where deleting them would have silently stripped real access.
--
-- A permission enum is per-branch; the `permissions` table is per-DATABASE and accumulates
-- every branch that database has ever booted. Any script that asserts what the table "should"
-- contain is wrong the moment a second branch touches the environment. So: preserve what is
-- there, add what is new, assert nothing.
--
-- Consequence: stale values from other branches survive in the CHECK. That is deliberate and
-- harmless — nothing resolves them, and it is strictly safer than deleting rows a role holds.
-- Cleaning them up is a separate, deliberate decision, not a side-effect of this release.

BEGIN;

DO $$
DECLARE
    c        record;
    allowed  text;
BEGIN
    -- Drop EVERY check constraint on the column. Guessing the Hibernate-generated name would
    -- silently no-op whenever it differs, leaving the old constraint in force.
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'permissions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%name%'
    LOOP
        EXECUTE format('ALTER TABLE permissions DROP CONSTRAINT %I', c.conname);
    END LOOP;

    SELECT string_agg(quote_literal(n), ', ' ORDER BY n) INTO allowed
    FROM (
        -- 1. every value the table already holds, INCLUDING soft-deleted rows: the CHECK applies
        --    to the row, not to the live view, so a soft-deleted row still has to satisfy it.
        SELECT DISTINCT name::text AS n FROM permissions
        UNION
        -- 2. this branch's enum — so a FRESH database (empty table) still gets a working
        --    constraint, and so the two NEW values are permitted before they are ever seeded.
        SELECT unnest(ARRAY[
            'ROLE_ADMIN',
            'CORPORATES_VIEW', 'CORPORATE_ACCOUNTS_VIEW', 'CORPORATE_ACCOUNTS_MANAGE',
            'CORPORATE_TRANSACTIONS_VIEW', 'CORPORATE_AUTHORIZATIONS_VIEW',
            'CORPORATE_USERS_VIEW', 'CORPORATE_USERS_MANAGE',
            'PROFILE_ACCESS_VIEW', 'PROFILE_ACCESS_MANAGE',   -- NEW in this release
            'CORPORATE_BENEFICIARIES_VIEW', 'CORPORATE_STANDING_ORDERS_VIEW',
            'CORPORATE_ZIMRA_VIEW', 'CORPORATE_DETAILS_VIEW', 'CORPORATE_DETAILS_MANAGE',
            'TRANSFER_VIEW', 'TRANSFER_INITIATE', 'TRANSFER_APPROVE',
            'RTGS_VIEW', 'RTGS_APPROVE',
            'TELEGRAPHIC_TRANSFER_VIEW', 'TELEGRAPHIC_TRANSFER_PROCESS', 'TELEGRAPHIC_TRANSFER_APPROVE',
            'BATCH_VIEW', 'BATCH_INITIATE', 'BATCH_APPROVE',
            'ZIMRA_VIEW', 'ZIMRA_PROCESS',
            'APPROVAL_TIERS_VIEW', 'APPROVAL_TIERS_MANAGE',
            'SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE',
            'USERS_VIEW', 'USERS_MANAGE', 'ROLES_VIEW', 'ROLES_MANAGE',
            'DEPARTMENTS_VIEW', 'DEPARTMENTS_MANAGE',
            'AUDIT_VIEW', 'AUDIT_EXPORT',
            'ROLE_CLIENT', 'ROLE_CLIENT_ACCOUNT_BALANCE', 'ROLE_CLIENT_ACCOUNT_STATEMENT',
            'ROLE_CLIENT_INITIATE_TRANSACTION', 'ROLE_CLIENT_APPROVE_TRANSACTION',
            'ROLE_CLIENT_VIEW_TRANSACTIONS',
            -- legacy bundles (retired; rows migrate at startup — drop in the cleanup release)
            'ROLE_BACK_OFFICE', 'ROLE_BACK_OFFICE_ADMIN',
            'ROLE_BACK_OFFICE_SYSTEM_SUPPORT', 'ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
            'ROLE_BACK_OFFICE_TELLER', 'ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
            'ROLE_BACK_OFFICE_OPERATIONS_OFFICER', 'ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR'
        ])
    ) x;

    EXECUTE format(
        'ALTER TABLE permissions ADD CONSTRAINT permissions_name_check CHECK (name IN (%s))',
        allowed);

    RAISE NOTICE 'permissions_name_check rebuilt with % values', array_length(string_to_array(allowed, ', '), 1);
END $$;

COMMIT;

-- Confirm the two new values are now permitted (and see everything else that is):
--   SELECT pg_get_constraintdef(oid) FROM pg_constraint
--   WHERE conrelid = 'permissions'::regclass AND conname = 'permissions_name_check';

-- ===========================================================================
-- STEP 2 — grant the new permissions to existing roles (run AFTER the restart)
-- ===========================================================================
-- Mirrors SeededRole exactly, which only ever applies to a FRESH database:
--   PROFILE_ACCESS_VIEW   -> every "all views" role: System Support,
--                               System Support Supervisor, Auditor
--   PROFILE_ACCESS_MANAGE -> the roles that already administer corporate users:
--                               System Support, System Support Supervisor
-- ROLE_ADMIN is a blanket super administrator and needs no row here.
--
-- Skip a role deliberately? Just delete it from the VALUES list — a back office user
-- without PROFILE_ACCESS_VIEW simply never sees the Profile Access card.

BEGIN;

-- The VALUES list is joined FIRST: a JOIN ... ON may only reference aliases already introduced to its
-- left. Referencing `g` from the permissions JOIN before `g` exists is a hard Postgres error
-- ("invalid reference to FROM-clause entry for table g") and inserts nothing.
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM (VALUES
        ('System Support',            'PROFILE_ACCESS_VIEW'),
        ('System Support',            'PROFILE_ACCESS_MANAGE'),
        ('System Support Supervisor', 'PROFILE_ACCESS_VIEW'),
        ('System Support Supervisor', 'PROFILE_ACCESS_MANAGE'),
        ('Auditor',                   'PROFILE_ACCESS_VIEW')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;

-- ===========================================================================
-- STEP 3 — one live link per (user, company) (run AFTER the restart)
-- ===========================================================================
-- The service enforces this too; the index is the backstop against a race or a
-- direct-SQL mistake. It MUST be partial: rows are soft-deleted (deleted IS NOT NULL),
-- and a plain unique constraint would refuse to re-link a company that was unlinked
-- earlier — a legitimate and expected operation.

CREATE UNIQUE INDEX IF NOT EXISTS user_profile_access_live_unique
    ON user_profile_access (user_id, participant_id)
    WHERE deleted IS NULL;

-- Approver discovery joins links by participant on every notification; the switcher
-- and My Profiles read them by user.
CREATE INDEX IF NOT EXISTS user_profile_access_user_id_index
    ON user_profile_access (user_id);
CREATE INDEX IF NOT EXISTS user_profile_access_participant_id_index
    ON user_profile_access (participant_id);

-- ===========================================================================
-- STEP 4 — verification (read-only)
-- ===========================================================================

-- 4.1 Both new permission rows exist (expect 2; startup seeds them)
SELECT name, description FROM permissions
WHERE name IN ('PROFILE_ACCESS_VIEW', 'PROFILE_ACCESS_MANAGE')
ORDER BY name;

-- 4.2 Which roles can now manage profile access. EXPECT FIVE ROWS. Zero rows means STEP 2 did not run
--     (or errored) and NOBODY except ROLE_ADMIN can use the feature — do not read an empty result as
--     "fine". The earlier version of this query filtered on the pre-rename permission names, so it
--     returned zero rows whether STEP 2 had worked or not, and could never have caught the failure.
SELECT r.name AS role_name, p.name AS permission
FROM roles r
JOIN role_permissions rp ON rp.role_id = r.id
JOIN permissions p       ON p.id = rp.permissions_id
WHERE p.name LIKE 'PROFILE_ACCESS%' AND r.deleted IS NULL
ORDER BY r.name, p.name;

-- 4.3 The link tables were created by ddl-auto (expect both)
SELECT table_name FROM information_schema.tables
WHERE table_name IN ('user_profile_access', 'user_profile_access_permissions')
ORDER BY table_name;

-- 4.4 The `active` column carries a SQL DEFAULT (expect 'true' — @ColumnDefault)
SELECT column_name, column_default, is_nullable
FROM information_schema.columns
WHERE table_name = 'user_profile_access' AND column_name = 'active';

-- 4.5 The feature flag. Absent => OFF, which is the intended dark-ship state.
--     To pre-create it OFF (so it is visible in Admin > System Settings before go-live):
--
--     INSERT INTO system_settings (id, setting_key, setting_value, description, json_value, enabled, created, updated)
--     SELECT gen_random_uuid()::text, 'MULTI_PROFILE_ACCESS_ENABLED', NULL,
--            'Lets a user reach more than one profile from a single login (profile switcher + My Profiles)',
--            false, false, now(), now()
--     WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'MULTI_PROFILE_ACCESS_ENABLED');
SELECT setting_key, enabled FROM system_settings
WHERE setting_key = 'MULTI_PROFILE_ACCESS_ENABLED';

-- 4.6 Who currently has access to more than one company (expect zero rows before the
--     back office grants the first link; this is the go-live smoke query)
SELECT u.email,
       ph.name  AS home_company,
       pl.name  AS linked_company,
       l.active,
       string_agg(p.name, ', ' ORDER BY p.name) AS link_permissions
FROM user_profile_access l
JOIN users u        ON u.id = l.user_id
JOIN participants ph ON ph.id = u.participant_id
JOIN participants pl ON pl.id = l.participant_id
LEFT JOIN user_profile_access_permissions lp ON lp.user_profile_access_id = l.id
LEFT JOIN permissions p                        ON p.id = lp.permissions_id
WHERE l.deleted IS NULL
GROUP BY u.email, ph.name, pl.name, l.active
ORDER BY u.email, pl.name;

-- ===========================================================================
-- APPENDIX (DEV ONLY) — databases that ran the PRE-RENAME build
-- ===========================================================================
-- The feature was renamed from "multi-company access" to "multi-profile access" before it ever
-- shipped, so NO deployed environment is affected. Only a dev/QA database that ran the earlier
-- build carries the old names. Symptoms: the Profile Access card 403s (the new permissions were
-- never seeded), and the profile switcher never appears (the flag is under the old key).
--
-- Run this ONCE on such a database, then re-run STEP 1 → restart → STEP 2 → STEP 3.
-- Skip it entirely on a fresh environment.

BEGIN;

-- 1. The feature flag moved key. Rename in place so its enabled/disabled state is preserved.
UPDATE system_settings
   SET setting_key = 'MULTI_PROFILE_ACCESS_ENABLED',
       description = 'Lets a user reach more than one profile from a single login (profile switcher + My Profiles)'
 WHERE setting_key = 'MULTI_COMPANY_ACCESS_ENABLED'
   AND NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'MULTI_PROFILE_ACCESS_ENABLED');

-- 2. The two permissions were renamed. Rename the ROWS rather than deleting and re-seeding, so the
--    role_permissions grants made by STEP 2 survive instead of silently vanishing.
UPDATE permissions SET name = 'PROFILE_ACCESS_VIEW'
 WHERE name = 'USER_COMPANY_LINK_VIEW'
   AND NOT EXISTS (SELECT 1 FROM permissions WHERE name = 'PROFILE_ACCESS_VIEW');

UPDATE permissions SET name = 'PROFILE_ACCESS_MANAGE'
 WHERE name = 'USER_COMPANY_LINK_MANAGE'
   AND NOT EXISTS (SELECT 1 FROM permissions WHERE name = 'PROFILE_ACCESS_MANAGE');

-- 3. Audit rows keep their old action names (COMPANY_SWITCHED, USER_COMPANY_LINKED, …). LEAVE THEM.
--    The audit trail is append-only and must say what the system actually recorded at the time —
--    rewriting history to match a rename is precisely what an audit trail exists to prevent.
--    They will simply not match the new AuditAction values, which is correct and harmless.

COMMIT;

-- 4. The table was renamed too (user_participant_links -> user_profile_access). ddl-auto CREATES the
--    new table on the next boot and leaves the old one behind, orphaned. On a dev box the handful of
--    test rows are not worth migrating — drop the old tables once the new build is up and you have
--    confirmed the feature works:
--
--      DROP TABLE IF EXISTS user_participant_link_permissions;
--      DROP TABLE IF EXISTS user_participant_links;
--
--    (Left commented deliberately: never let a rename script drop a table without a human looking.)

-- Verify the appendix did its job:
SELECT setting_key, enabled FROM system_settings WHERE setting_key LIKE '%PROFILE_ACCESS%' OR setting_key LIKE '%COMPANY_ACCESS%';
SELECT name FROM permissions WHERE name LIKE 'PROFILE_ACCESS%' OR name LIKE 'USER_COMPANY_LINK%' ORDER BY name;
