-- Multi-Profile Access — DEV / QA re-run, IN THE ORDER IT MUST BE RUN
-- ===========================================================================
-- For a database that ALREADY RAN THE PRE-RENAME BUILD (i.e. this dev box).
-- Everything here is also in docs/db/multi-profile-access.sql, but that file is
-- ordered for a FRESH environment and its dev appendix sits at the bottom — running
-- it top-to-bottom here would fail. This file is the same SQL in the correct order.
--
-- Run the parts in order. There is ONE mandatory stop for a rebuild + restart.
-- Every part is idempotent — safe to re-run if you lose your place.
--
--   PART 1  app DOWN      rebuild the permissions CHECK constraint
--   PART 2  app DOWN      rename the pre-rename flag key + permission rows
--   ---- STOP: REBUILD + RESTART THE APP ----
--   PART 3  app UP        grant the permissions to the back office roles
--   PART 4  app UP        indexes
--   PART 5  app UP        verify   <-- 5.2 MUST RETURN FIVE ROWS
--
-- On a fresh environment (UAT/prod) use docs/db/multi-profile-access.sql instead:
-- PART 2 is a no-op there, and its ordering is written for that case.
-- ===========================================================================


-- ===========================================================================
-- PART 1 — permissions.name CHECK constraint            [APP DOWN]
-- ===========================================================================
-- Rebuilds the constraint as: EVERYTHING THE TABLE ALREADY HOLDS + this branch's enum.
--
-- It does NOT hardcode "the correct list". An earlier version did, and it FAILED here:
-- this database has booted other feature branches, so it holds INDIVIDUALS_* and
-- INVOICE_DISCOUNTING_* rows that this branch's enum knows nothing about — and some are
-- still held by live roles, where deleting them would silently strip real access.
-- A permission enum is per-BRANCH; the permissions table is per-DATABASE and accumulates
-- every branch it has ever run. So: preserve what is there, add what is new, assert nothing.

BEGIN;

DO $$
DECLARE
    c        record;
    allowed  text;
BEGIN
    -- Drop EVERY check constraint on the column: guessing the Hibernate-generated name
    -- silently no-ops whenever it differs, leaving the old constraint in force.
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'permissions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%name%'
    LOOP
        EXECUTE format('ALTER TABLE permissions DROP CONSTRAINT %I', c.conname);
    END LOOP;

    SELECT string_agg(quote_literal(n), ', ' ORDER BY n) INTO allowed
    FROM (
        -- everything the table already holds, INCLUDING soft-deleted rows: the CHECK
        -- applies to the ROW, not to the live view.
        SELECT DISTINCT name::text AS n FROM permissions
        UNION
        -- this branch's enum — so the new values are permitted before they are seeded,
        -- and so a fresh/empty table still yields a working constraint.
        SELECT unnest(ARRAY[
            'ROLE_ADMIN',
            'CORPORATES_VIEW', 'CORPORATE_ACCOUNTS_VIEW', 'CORPORATE_ACCOUNTS_MANAGE',
            'CORPORATE_TRANSACTIONS_VIEW', 'CORPORATE_AUTHORIZATIONS_VIEW',
            'CORPORATE_USERS_VIEW', 'CORPORATE_USERS_MANAGE',
            'PROFILE_ACCESS_VIEW', 'PROFILE_ACCESS_MANAGE',          -- NEW in this release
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
            -- legacy bundles (retired; rows migrate at startup)
            'ROLE_BACK_OFFICE', 'ROLE_BACK_OFFICE_ADMIN',
            'ROLE_BACK_OFFICE_SYSTEM_SUPPORT', 'ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
            'ROLE_BACK_OFFICE_TELLER', 'ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
            'ROLE_BACK_OFFICE_OPERATIONS_OFFICER', 'ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR'
        ])
    ) x;

    EXECUTE format(
        'ALTER TABLE permissions ADD CONSTRAINT permissions_name_check CHECK (name IN (%s))',
        allowed);

    RAISE NOTICE 'permissions_name_check rebuilt with % values',
        array_length(string_to_array(allowed, ', '), 1);
END $$;

COMMIT;


-- ===========================================================================
-- PART 2 — rename the pre-rename names                  [APP DOWN]
-- ===========================================================================
-- The feature was renamed from "multi-company access" to "multi-profile access" before it
-- ever shipped, so no deployed environment is affected — only a dev/QA box that ran the
-- earlier build. Rename the ROWS rather than deleting and re-seeding them, so any grants
-- already attached to them survive instead of silently vanishing.

BEGIN;

-- 2.1 the feature flag moved key (keeps its enabled/disabled state)
UPDATE system_settings
   SET setting_key = 'MULTI_PROFILE_ACCESS_ENABLED',
       description = 'Lets a user reach more than one profile from a single login (profile switcher + My Profiles)'
 WHERE setting_key = 'MULTI_COMPANY_ACCESS_ENABLED'
   AND NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'MULTI_PROFILE_ACCESS_ENABLED');

-- 2.2 the two permissions were renamed
UPDATE permissions SET name = 'PROFILE_ACCESS_VIEW'
 WHERE name = 'USER_COMPANY_LINK_VIEW'
   AND NOT EXISTS (SELECT 1 FROM permissions WHERE name = 'PROFILE_ACCESS_VIEW');

UPDATE permissions SET name = 'PROFILE_ACCESS_MANAGE'
 WHERE name = 'USER_COMPANY_LINK_MANAGE'
   AND NOT EXISTS (SELECT 1 FROM permissions WHERE name = 'PROFILE_ACCESS_MANAGE');

COMMIT;

-- 2.3 Audit rows keep their OLD action names (COMPANY_SWITCHED, USER_COMPANY_LINKED, …).
--     LEAVE THEM. The trail is append-only and must say what the system actually recorded
--     at the time — rewriting history to match a rename is the one thing it exists to
--     prevent. They simply will not match the new AuditAction values. That is correct.


-- ===========================================================================
--                    ►►►  STOP.  REBUILD + RESTART THE APP  ◄◄◄
--
--  ddl-auto creates the new user_profile_access tables; startup seeds any missing
--  permission rows. PART 3 needs both to exist. Do not continue until it is up.
-- ===========================================================================


-- ===========================================================================
-- PART 3 — grant the permissions to the back office roles   [APP UP]
-- ===========================================================================
-- WHY THIS IS NOT OPTIONAL: AppConfig.setUpRoles() uses postIfNotFound and DELIBERATELY
-- never updates an existing role (so a runtime edit by ops survives a restart). The
-- SeededRole code change therefore only helps a FRESH database. On this one, no role gets
-- the new permissions unless this runs — and the Profile Access card then 403s for every
-- back office user except ROLE_ADMIN.
--
-- The VALUES list is joined FIRST: a JOIN ... ON may only reference aliases already
-- introduced to its LEFT. The earlier version referenced `g` from the permissions JOIN
-- before `g` existed — a hard Postgres error that inserted nothing.

BEGIN;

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
-- PART 4 — indexes                                          [APP UP]
-- ===========================================================================
-- Partial unique index: one live access row per (user, profile). It MUST be partial —
-- rows are soft-deleted, and a plain unique constraint would refuse to re-grant access
-- that was removed earlier, which is a legitimate and expected operation.

CREATE UNIQUE INDEX IF NOT EXISTS user_profile_access_live_unique
    ON user_profile_access (user_id, participant_id)
    WHERE deleted IS NULL;

-- Approver discovery joins access by participant on every notification; the switcher and
-- My Profiles read it by user.
CREATE INDEX IF NOT EXISTS user_profile_access_user_id_index
    ON user_profile_access (user_id);
CREATE INDEX IF NOT EXISTS user_profile_access_participant_id_index
    ON user_profile_access (participant_id);


-- ===========================================================================
-- PART 5 — verify                                           [APP UP, read-only]
-- ===========================================================================

-- 5.1 Both permission rows exist under their NEW names, and the old ones are gone.
--     EXPECT: exactly two rows, both PROFILE_ACCESS_*.
SELECT name, description
FROM permissions
WHERE name IN ('PROFILE_ACCESS_VIEW', 'PROFILE_ACCESS_MANAGE',
               'USER_COMPANY_LINK_VIEW', 'USER_COMPANY_LINK_MANAGE')
ORDER BY name;

-- 5.2 ►► THE ONE THAT MATTERS. EXPECT FIVE ROWS. ◄◄
--     Zero rows means PART 3 did not take, and NOBODY except ROLE_ADMIN can use the
--     feature — do not read an empty result as "fine". (The old version of this query
--     filtered on the pre-rename names, so it returned zero whether the grant had worked
--     or not, and could never have caught the failure. That is how it went unnoticed.)
SELECT r.name AS role_name, p.name AS permission
FROM roles r
JOIN role_permissions rp ON rp.role_id = r.id
JOIN permissions p       ON p.id = rp.permissions_id
WHERE p.name LIKE 'PROFILE_ACCESS%' AND r.deleted IS NULL
ORDER BY r.name, p.name;

-- 5.3 The new tables exist (ddl-auto created them on the restart). EXPECT two rows.
SELECT table_name
FROM information_schema.tables
WHERE table_name IN ('user_profile_access', 'user_profile_access_permissions')
ORDER BY table_name;

-- 5.4 The `active` column carries a SQL DEFAULT. EXPECT 'true'.
SELECT column_name, column_default, is_nullable
FROM information_schema.columns
WHERE table_name = 'user_profile_access' AND column_name = 'active';

-- 5.5 The feature flag, under its new key. EXPECT one row.
--     (enabled = false is fine — that is the dark-ship default. Turn it on from
--      Admin > System Settings when you want to test.)
SELECT setting_key, enabled
FROM system_settings
WHERE setting_key IN ('MULTI_PROFILE_ACCESS_ENABLED', 'MULTI_COMPANY_ACCESS_ENABLED');

-- 5.6 Who currently holds access to a profile that is not their own.
--     The pre-rename test grants (if any) live in the OLD user_participant_links table and
--     will NOT appear here — that is expected; the new table starts empty.
SELECT u.email,
       ph.name AS default_profile,
       pl.name AS granted_profile,
       a.active,
       string_agg(p.name, ', ' ORDER BY p.name) AS access_permissions
FROM user_profile_access a
JOIN users u         ON u.id = a.user_id
JOIN participants ph ON ph.id = u.participant_id
JOIN participants pl ON pl.id = a.participant_id
LEFT JOIN user_profile_access_permissions ap ON ap.user_profile_access_id = a.id
LEFT JOIN permissions p                      ON p.id = ap.permissions_id
WHERE a.deleted IS NULL
GROUP BY u.email, ph.name, pl.name, a.active
ORDER BY u.email, pl.name;


-- ===========================================================================
-- OPTIONAL CLEANUP — only once the feature is confirmed working
-- ===========================================================================
-- The table was renamed too, so ddl-auto created the new one and left the old behind,
-- orphaned. On a dev box the handful of test rows are not worth migrating. Left commented
-- deliberately: never let a rename script drop a table without a human looking at it.
--
--   DROP TABLE IF EXISTS user_participant_link_permissions;
--   DROP TABLE IF EXISTS user_participant_links;
