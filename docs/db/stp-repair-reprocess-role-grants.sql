-- STP repair + reprocess permissions — grant to the seeded Operations roles
-- ---------------------------------------------------------------------------
-- WHY: role seeding (AppConfig.setUpRoles -> RoleService.postIfNotFound) CREATES a missing role
-- with its full permission set but NEVER updates one that already exists. Any environment whose
-- Operations Officer / Operations Supervisor roles were seeded by an earlier build therefore
-- never receives the four STP repair/reprocess permissions added in 1.2.5 — both maker-checker
-- verbs are unreachable for exactly the roles they were built for (only ROLE_ADMIN break-glass
-- works).
--
-- WHAT: grants per SeededRole (repair INITIATE deliberately does NOT go to the officer —
-- editing beneficiary data is supervisor work on BOTH halves; maker ≠ checker still forces a
-- second supervisor to approve):
--   * Operations Officer     -> STP_MESSAGE_REPROCESS_INITIATE               (the maker half)
--   * Operations Supervisor  -> STP_MESSAGE_REPROCESS_INITIATE + APPROVE
--                               + STP_MESSAGE_REPAIR_INITIATE + APPROVE
--
-- WHEN TO RUN: AFTER the 1.2.5 build has started once — startup seeds the permission rows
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
        ('Operations Officer',    'STP_MESSAGE_REPROCESS_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPROCESS_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPROCESS_APPROVE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPAIR_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPAIR_APPROVE')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;

-- Verify — expect 5 rows (officer/REPROCESS_INITIATE; supervisor/REPROCESS_INITIATE+APPROVE
-- and REPAIR_INITIATE+APPROVE):
--   SELECT r.name AS role, p.name AS permission
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE p.name IN ('STP_MESSAGE_REPAIR_INITIATE',    'STP_MESSAGE_REPAIR_APPROVE',
--                    'STP_MESSAGE_REPROCESS_INITIATE', 'STP_MESSAGE_REPROCESS_APPROVE')
--   ORDER BY r.name, p.name;

-- DEV-ONLY realignment: dev QA temporarily granted STP_MESSAGE_REPAIR_INITIATE to the
-- Operations Officer role before the design settled on supervisor-both-halves. Run this
-- DELETE on dev ONLY (a no-op everywhere the grant never existed):
--   DELETE FROM role_permissions rp
--   USING roles r, permissions p
--   WHERE rp.role_id = r.id AND rp.permissions_id = p.id
--     AND r.name = 'Operations Officer' AND r.deleted IS NULL
--     AND p.name = 'STP_MESSAGE_REPAIR_INITIATE';
