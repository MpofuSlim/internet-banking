-- STP resubmit permissions — grant to the seeded Operations roles
-- ---------------------------------------------------------------------------
-- WHY: role seeding (AppConfig.setUpRoles -> RoleService.postIfNotFound) CREATES a missing role
-- with its full permission set but NEVER updates one that already exists. Any environment whose
-- Operations Officer / Operations Supervisor roles were seeded by an earlier build therefore
-- never receives the two STP resubmit permissions added in 1.2.3 — the resubmit maker-checker
-- is unreachable for exactly the roles it was built for (only ROLE_ADMIN break-glass works).
--
-- WHAT: grants per SeededRole:
--   * Operations Officer     -> STP_MESSAGE_RESUBMIT_INITIATE            (the maker half)
--   * Operations Supervisor  -> STP_MESSAGE_RESUBMIT_INITIATE + APPROVE  (officer set + approval)
--
-- WHEN TO RUN: AFTER the 1.2.3 build has started once — startup seeds the permission rows
-- (postIfNotFound), and the JOIN below silently inserts nothing while they do not exist yet.
-- On an environment where the Operations roles have never been seeded this is a no-op:
-- first boot creates them complete.
--
-- Idempotent; safe to re-run. Mandate changes bite the NEXT REQUEST of a live session
-- (SessionValidityInterceptor) — no re-login needed.
-- ---------------------------------------------------------------------------

BEGIN;

-- The VALUES list is joined FIRST: a JOIN ... ON may only reference aliases already introduced
-- to its left (referencing `g` before it exists is a hard Postgres error and inserts nothing).
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM (VALUES
        ('Operations Officer',    'STP_MESSAGE_RESUBMIT_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_RESUBMIT_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_RESUBMIT_APPROVE')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;

-- Verify — expect 3 rows (officer/INITIATE, supervisor/INITIATE, supervisor/APPROVE):
--   SELECT r.name AS role, p.name AS permission
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE p.name IN ('STP_MESSAGE_RESUBMIT_INITIATE', 'STP_MESSAGE_RESUBMIT_APPROVE')
--   ORDER BY r.name, p.name;
