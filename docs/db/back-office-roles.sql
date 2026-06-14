-- Back Office Granular Permissions & Roles — deploy SQL
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
-- @Enumerated(EnumType.STRING) columns get a CHECK (col IN (...)) at table-creation
-- time. ddl-auto=update ADDS/WIDENS columns but NEVER regenerates a CHECK constraint,
-- so the new granular permission values would be rejected at runtime
-- ("violates check constraint permissions_name_check").
--
-- This feature adds:
--   * 30 granular back office values   -> permissions.name
--   * roles / role_permissions / user_roles tables (CREATED by ddl-auto on startup —
--     new tables need no SQL here)
--
-- USER MIGRATION IS NOT IN THIS SCRIPT — it runs in application code at startup
-- (AppConfig.migrateLegacyBackOfficeUsers), idempotent on every boot. Running it in
-- the app removes the lockout window a manual post-deploy script would create:
-- the rewritten SecurityConfig stops honouring ROLE_BACK_OFFICE_* the moment the new
-- build starts, so users must convert in the same startup, not after.
--
-- DEPLOY ORDER:
--   STEP 1 (constraint): run ONCE, BEFORE the new build starts.
--   -> deploy + restart (ddl-auto creates the role tables; startup seeds permissions,
--      the seven system roles, then migrates users off the retired bundles)
--   STEP 2 (verification): run AFTER the restart; read-only.
-- STEP 1 is idempotent; safe to re-run.
-- ---------------------------------------------------------------------------

-- ===========================================================================
-- STEP 1 — permissions.name CHECK constraint (run BEFORE the new build starts)
-- ===========================================================================
-- Self-correcting: looks up and drops EVERY check constraint referencing the column
-- (guessing the Hibernate-generated name silently no-ops when it differs), then adds
-- the canonical constraint with old + new values. Retired ROLE_BACK_OFFICE_* values
-- stay listed until the cleanup release — existing rows still hold them at this point.

BEGIN;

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
ALTER TABLE permissions ADD CONSTRAINT permissions_name_check
    CHECK (name IN (
        -- system
        'ROLE_ADMIN',
        -- back office: corporates
        'CORPORATES_VIEW', 'CORPORATE_ACCOUNTS_VIEW', 'CORPORATE_ACCOUNTS_MANAGE',
        'CORPORATE_TRANSACTIONS_VIEW', 'CORPORATE_AUTHORIZATIONS_VIEW',
        'CORPORATE_USERS_VIEW', 'CORPORATE_USERS_MANAGE',
        'CORPORATE_BENEFICIARIES_VIEW', 'CORPORATE_STANDING_ORDERS_VIEW',
        'CORPORATE_ZIMRA_VIEW', 'CORPORATE_DETAILS_VIEW', 'CORPORATE_DETAILS_MANAGE',
        -- back office: transfers / RTGS / batch / ZIMRA
        'TRANSFER_VIEW', 'TRANSFER_INITIATE', 'TRANSFER_APPROVE',
        'RTGS_VIEW', 'RTGS_APPROVE',
        'BATCH_VIEW', 'BATCH_INITIATE', 'BATCH_APPROVE',
        'ZIMRA_VIEW', 'ZIMRA_PROCESS',
        -- back office: approval tiers / administration
        'APPROVAL_TIERS_VIEW', 'APPROVAL_TIERS_MANAGE',
        'SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE',
        'USERS_VIEW', 'USERS_MANAGE', 'ROLES_VIEW', 'ROLES_MANAGE',
        -- client (unchanged)
        'ROLE_CLIENT', 'ROLE_CLIENT_ACCOUNT_BALANCE', 'ROLE_CLIENT_ACCOUNT_STATEMENT',
        'ROLE_CLIENT_INITIATE_TRANSACTION', 'ROLE_CLIENT_APPROVE_TRANSACTION',
        'ROLE_CLIENT_VIEW_TRANSACTIONS',
        -- legacy bundles (retired; rows migrate at startup — drop in the cleanup release)
        'ROLE_BACK_OFFICE', 'ROLE_BACK_OFFICE_ADMIN',
        'ROLE_BACK_OFFICE_SYSTEM_SUPPORT', 'ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
        'ROLE_BACK_OFFICE_TELLER', 'ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
        'ROLE_BACK_OFFICE_OPERATIONS_OFFICER', 'ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR'
    ));

COMMIT;

-- ===========================================================================
-- STEP 2 — verification (run AFTER the new build has started; read-only)
-- ===========================================================================

-- 2.1 The seven system roles exist with their permission counts
SELECT r.name, r.system_role, count(rp.permissions_id) AS permission_count
FROM roles r
LEFT JOIN role_permissions rp ON rp.role_id = r.id
WHERE r.deleted IS NULL
GROUP BY r.name, r.system_role
ORDER BY r.name;

-- 2.2 No back office user is left on a retired bundle (expect ZERO rows other than
--     deliberate ROLE_BACK_OFFICE_ADMIN holders pending manual reassignment — those
--     are WARN-logged by the app on every boot until cleaned up)
SELECT u.id, u.email, p.name AS legacy_permission
FROM users u
JOIN user_permissions up ON up.user_id = u.id
JOIN permissions p ON p.id = up.permissions_id
WHERE u.deleted IS NULL
  AND p.name LIKE 'ROLE_BACK_OFFICE%'
ORDER BY u.email;

-- 2.3 Every migrated back office user holds at least one role
--     (expect zero rows; a row here means a user lost all access — assign a role
--     via Admin > Users immediately)
SELECT u.id, u.email
FROM users u
JOIN participants pa ON pa.id = u.participant_id AND pa.participant_type = 'BACK_OFFICE'
LEFT JOIN user_roles ur ON ur.user_id = u.id
LEFT JOIN user_permissions up ON up.user_id = u.id
WHERE u.deleted IS NULL
GROUP BY u.id, u.email
HAVING count(ur.roles_id) = 0
   AND count(up.permissions_id) = 0;

-- 2.4 Per-user authority snapshot (for spot-checking against the pre-deploy state)
SELECT u.email,
       string_agg(DISTINCT r.name, ', ')  AS roles,
       string_agg(DISTINCT p.name, ', ')  AS direct_permissions
FROM users u
LEFT JOIN user_roles ur       ON ur.user_id = u.id
LEFT JOIN roles r             ON r.id = ur.roles_id AND r.deleted IS NULL
LEFT JOIN user_permissions up ON up.user_id = u.id
LEFT JOIN permissions p       ON p.id = up.permissions_id
JOIN participants pa          ON pa.id = u.participant_id AND pa.participant_type = 'BACK_OFFICE'
WHERE u.deleted IS NULL
GROUP BY u.email
ORDER BY u.email;
