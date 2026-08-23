-- STP repair INITIATE — grant to the seeded Operations Officer role (design change 2026-08-19)
-- ---------------------------------------------------------------------------
-- WHY: ops decided repair follows the same maker-checker split as resubmit and reprocess —
-- the OFFICER proposes the beneficiary corrections, a SUPERVISOR approves against a
-- current-versus-proposed comparison with 2FA. This REVERSES the 1.2.5 supervisor-both-halves
-- design (and supersedes the dev-only officer purge in the footer of
-- stp-repair-reprocess-role-grants.sql — do not run that purge any more).
-- SeededRole.OPERATIONS_OFFICER carries the permission from 1.2.8, but role seeding never
-- updates an existing role, so every already-seeded environment needs this grant.
--
-- WHEN TO RUN: any time — the STP_MESSAGE_REPAIR_INITIATE permission row has existed since
-- the 1.2.5 first boot, so this does not wait for a deploy. NOTE the behaviour changes at
-- GRANT time, not deploy time: officers can raise repairs from the moment this runs, even on
-- a 1.2.6/1.2.7 build. Bites live sessions on their next request.
--
-- Idempotent; safe to re-run. No-op on an environment whose Operations Officer role first
-- seeds on 1.2.8+ (it seeds complete).
-- ---------------------------------------------------------------------------

BEGIN;

INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM (VALUES
        ('Operations Officer', 'STP_MESSAGE_REPAIR_INITIATE')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;

-- Verify — expect 2 rows: Operations Officer (this grant) AND Operations Supervisor, which has
-- held the permission since the 1.2.5 grants / consolidated 1.2.7 SQL and keeps it (approval
-- still requires a supervisor). Only Operations Officer missing means this grant did not apply.
--   SELECT r.name AS role, p.name AS permission
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE p.name = 'STP_MESSAGE_REPAIR_INITIATE'
--   ORDER BY r.name;
