-- ============================================================================================
-- DEV ONLY — park the ONBOARDING_* permission rows so `develop` can boot against the shared dev DB
-- ============================================================================================
-- Symptom (2026-09-05, develop):
--   Application run failed
--   InvalidDataAccessApiUsageException: No enum constant
--     zw.co.innbucks.online.banking.domain.enums.SystemPermission.ONBOARDING_INITIATE
--
-- Cause: the feature/onboarding-maker-checker worktree seeded ONBOARDING_VIEW / _INITIATE / _APPROVE
-- into `permissions` when it was last booted against this database. `develop` has no such enum
-- constants, so the role seeding at boot cannot map the rows and the context fails.
--
-- Approach: REVERSIBLE. The rows are soft-deleted (the entity's @Where(deleted is null) hides them
-- from every JPA load, including Role/User permission collections) and their role/user links are
-- copied to a backup table and removed. Nothing is hard-deleted. STEP 3 restores everything for the
-- day the onboarding branch is booted against this DB again.
--
-- Runs in one transaction; re-runnable (a second run finds nothing to park).
-- ============================================================================================

BEGIN;

-- STEP 0 — what is about to be parked (expect the three ONBOARDING_* rows + any links)
SELECT p.id, p.name, p.deleted,
       (SELECT count(*) FROM role_permissions rp WHERE rp.permissions_id = p.id) AS role_links,
       (SELECT count(*) FROM user_permissions up WHERE up.permissions_id = p.id) AS user_links
FROM permissions p
WHERE p.name LIKE 'ONBOARDING_%';

-- STEP 1 — back up the links, then remove them (the collection loads must not see the rows either)
CREATE TABLE IF NOT EXISTS dev_parked_onboarding_permission_links (
    link_table     text        NOT NULL,   -- 'role_permissions' | 'user_permissions'
    owner_id       varchar     NOT NULL,   -- role_id | user_id
    permissions_id varchar     NOT NULL,
    parked_at      timestamp   NOT NULL DEFAULT now()
);

INSERT INTO dev_parked_onboarding_permission_links (link_table, owner_id, permissions_id)
SELECT 'role_permissions', rp.role_id, rp.permissions_id
FROM role_permissions rp
JOIN permissions p ON p.id = rp.permissions_id
WHERE p.name LIKE 'ONBOARDING_%';

INSERT INTO dev_parked_onboarding_permission_links (link_table, owner_id, permissions_id)
SELECT 'user_permissions', up.user_id, up.permissions_id
FROM user_permissions up
JOIN permissions p ON p.id = up.permissions_id
WHERE p.name LIKE 'ONBOARDING_%';

DELETE FROM role_permissions rp
USING permissions p
WHERE p.id = rp.permissions_id AND p.name LIKE 'ONBOARDING_%';

DELETE FROM user_permissions up
USING permissions p
WHERE p.id = up.permissions_id AND p.name LIKE 'ONBOARDING_%';

-- STEP 2 — soft-delete the permission rows
UPDATE permissions
SET deleted = now()
WHERE name LIKE 'ONBOARDING_%' AND deleted IS NULL;

-- Verify: expect 0 live ONBOARDING_* rows, and the backup table holds the links
SELECT count(*) AS live_onboarding_rows FROM permissions WHERE name LIKE 'ONBOARDING_%' AND deleted IS NULL;
SELECT link_table, count(*) FROM dev_parked_onboarding_permission_links GROUP BY link_table;

COMMIT;

-- ============================================================================================
-- STEP 3 — RESTORE (run ONLY when booting feature/onboarding-maker-checker against this DB again)
-- ============================================================================================
-- BEGIN;
-- UPDATE permissions SET deleted = NULL WHERE name LIKE 'ONBOARDING_%';
-- INSERT INTO role_permissions (role_id, permissions_id)
--   SELECT owner_id, permissions_id FROM dev_parked_onboarding_permission_links WHERE link_table = 'role_permissions'
--   ON CONFLICT DO NOTHING;
-- INSERT INTO user_permissions (user_id, permissions_id)
--   SELECT owner_id, permissions_id FROM dev_parked_onboarding_permission_links WHERE link_table = 'user_permissions'
--   ON CONFLICT DO NOTHING;
-- DROP TABLE dev_parked_onboarding_permission_links;
-- COMMIT;
--
-- Note: the onboarding branch's own boot seeding would also recreate the permissions and the role
-- grants, so STEP 3 mainly preserves any hand-made per-user grants.
