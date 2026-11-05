-- Unconfirmed wallet transfers permission — grant to the seeded Operations Supervisor role
-- ---------------------------------------------------------------------------
-- WHY: role seeding (AppConfig.setUpRoles -> RoleService.postIfNotFound) CREATES a missing role
-- with its full permission set but NEVER updates one that already exists. Any environment whose
-- Operations Supervisor role was seeded by an earlier build therefore never receives
-- WALLET_OUTCOME_PROCESS — the Unconfirmed Wallet Transfers screen and its dashboard chip stay
-- hidden from exactly the role they were built for (only ROLE_ADMIN break-glass works), and the
-- transfers held there keep their batches open with nobody able to settle them.
--
-- WHAT: grants per SeededRole (supervisor ONLY — settling a held transfer refunds, credits or
-- closes a payment on one person's word, so it is supervisor-level):
--   * Operations Supervisor  -> WALLET_OUTCOME_PROCESS
--
-- WHEN TO RUN: AFTER the new build has started once — startup seeds the permission row
-- (postIfNotFound), and the JOIN below silently inserts nothing while it does not exist yet.
-- On an environment where the Operations Supervisor role has never been seeded this is a no-op:
-- first boot creates it complete.
--
-- Idempotent; safe to re-run. Mandate changes bite the NEXT REQUEST of a live session
-- (SessionValidityInterceptor) — no re-login needed.
-- ---------------------------------------------------------------------------

BEGIN;

INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM (VALUES
        ('Operations Supervisor', 'WALLET_OUTCOME_PROCESS')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;

-- Verify — expect 1 row (Operations Supervisor / WALLET_OUTCOME_PROCESS):
--   SELECT r.name AS role, p.name AS permission
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE p.name = 'WALLET_OUTCOME_PROCESS'
--   ORDER BY r.name;
