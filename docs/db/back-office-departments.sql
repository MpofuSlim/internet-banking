-- Back Office Department Segregation — deploy SQL
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
--   * participant_groups, and the group_id columns on users / transactions /
--     batches / queued_actions are CREATED/ADDED by ddl-auto on startup
--     (nullable columns ADD cleanly against existing rows — no @ColumnDefault trap).
--   * BUT permissions.name carries an @Enumerated CHECK constraint that ddl-auto
--     NEVER regenerates, so the two new permission values (DEPARTMENTS_VIEW,
--     DEPARTMENTS_MANAGE) would be rejected at startup seeding
--     ("violates check constraint permissions_name_check").
--
-- DEPLOY ORDER:
--   STEP 1 (constraint): run ONCE, BEFORE the new build starts. Idempotent.
--   -> deploy + restart (ddl-auto creates participant_groups + group_id columns;
--      startup seeds DEPARTMENTS_VIEW/MANAGE and adds DEPARTMENTS_MANAGE to the
--      System Support Supervisor role)
--   STEP 2 (departments + assignment): done by ops in the app — Admin > Departments
--      to create Retail / Operations / Finance etc., then Admin > Users to assign each
--      back office maker/checker to a department. NO SQL — departments are runtime data.
--   STEP 3 (historical backfill): OPTIONAL, run AFTER step 2 so migrated users still
--      see their past work in department-filtered lists. Re-runnable.
--   STEP 4 (verification): read-only.
-- ---------------------------------------------------------------------------

-- ===========================================================================
-- STEP 1 — permissions.name CHECK constraint (run BEFORE the new build starts)
-- ===========================================================================
-- Self-correcting: drops EVERY check constraint referencing the column, then adds the
-- canonical one with the existing values PLUS the two new department permissions.
-- (Mirror of docs/db/back-office-roles.sql STEP 1 with DEPARTMENTS_VIEW/_MANAGE added —
-- if that script's list ever changes, keep this in sync or fold the two into one.)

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
        -- back office: departments (NEW)
        'DEPARTMENTS_VIEW', 'DEPARTMENTS_MANAGE',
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
-- STEP 3 — historical backfill (OPTIONAL; run AFTER ops assign departments)
-- ===========================================================================
-- Stamps the initiator's (newly assigned) department onto their existing back-office
-- work so department-filtered lists show history, not just new rows. Only touches rows
-- still NULL, so it is safe to re-run as more users are assigned. Batch child transactions
-- carry the uploader as initiated_by, so they are covered by the transactions update too.

UPDATE transactions t
SET group_id = u.group_id
FROM users u
WHERE t.initiated_by = u.id
  AND t.group_id IS NULL
  AND u.group_id IS NOT NULL;

UPDATE batches b
SET group_id = u.group_id
FROM users u
WHERE b.initiated_by = u.id
  AND b.group_id IS NULL
  AND u.group_id IS NOT NULL;

UPDATE queued_actions qa
SET group_id = u.group_id
FROM users u
WHERE qa.created_by = u.id
  AND qa.group_id IS NULL
  AND u.group_id IS NOT NULL;

-- ===========================================================================
-- STEP 4 — verification (read-only)
-- ===========================================================================

-- 4.1 The two department permissions exist
SELECT name FROM permissions WHERE name IN ('DEPARTMENTS_VIEW', 'DEPARTMENTS_MANAGE') ORDER BY name;

-- 4.2 System Support Supervisor holds DEPARTMENTS_MANAGE (seeded), and the read-capable
--     roles hold DEPARTMENTS_VIEW (granted via the all-views helper)
SELECT r.name AS role, p.name AS permission
FROM roles r
JOIN role_permissions rp ON rp.role_id = r.id
JOIN permissions p ON p.id = rp.permissions_id
WHERE r.deleted IS NULL AND p.name LIKE 'DEPARTMENTS_%'
ORDER BY r.name, p.name;

-- 4.3 Departments created by ops, with the live user count per department
SELECT g.name, g.description, g.active, count(u.id) AS users
FROM participant_groups g
LEFT JOIN users u ON u.group_id = g.id AND u.deleted IS NULL
WHERE g.deleted IS NULL
GROUP BY g.name, g.description, g.active
ORDER BY g.name;

-- 4.4 Back office maker/checker users still WITHOUT a department (these get cross-department
--     visibility + approval — intended only for admin / system support, not teller / operations)
SELECT u.email,
       string_agg(DISTINCT r.name, ', ') AS roles
FROM users u
JOIN participants pa ON pa.id = u.participant_id AND pa.participant_type = 'BACK_OFFICE'
LEFT JOIN user_roles ur ON ur.user_id = u.id
LEFT JOIN roles r ON r.id = ur.roles_id AND r.deleted IS NULL
WHERE u.deleted IS NULL
  AND u.group_id IS NULL
GROUP BY u.email
ORDER BY u.email;
