-- Invoice discounting CSV export permission — grant to the seeded Credit Supervisor role
-- ---------------------------------------------------------------------------
-- WHY: role seeding (AppConfig.setUpRoles -> RoleService.postIfNotFound) CREATES a missing role
-- with its full permission set but NEVER updates one that already exists. Any environment whose
-- Credit Supervisor role was seeded by an earlier build therefore never receives
-- INVOICE_DISCOUNTING_EXPORT — the Export CSV button on the Invoices screen 403s for exactly the
-- role it was built for (only ROLE_ADMIN break-glass works). Same trap the STP export grant hit
-- (see stp-messages-export-role-grant.sql) and the under-provisioned-role incident of 2026-06-17.
--
-- WHAT: grants per SeededRole (supervisor ONLY — the file carries client names and settlement
-- accounts out of the system, so taking a copy is supervisor-level; the Credit Officer keeps
-- on-screen VIEW and the retry action, but not the download):
--   * Credit Supervisor  -> INVOICE_DISCOUNTING_EXPORT
--
-- WHEN TO RUN: AFTER the new build has started once — startup seeds the permission row
-- (postIfNotFound), and the JOIN below silently inserts nothing while it does not exist yet.
-- On an environment where the Credit Supervisor role has never been seeded this is a no-op:
-- first boot creates it complete.
--
-- Idempotent; safe to re-run. Mandate changes bite the NEXT REQUEST of a live session
-- (SessionValidityInterceptor) — no re-login needed.
-- ---------------------------------------------------------------------------

BEGIN;

INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM (VALUES
        ('Credit Supervisor', 'INVOICE_DISCOUNTING_EXPORT')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;

-- Verify — expect 1 row (Credit Supervisor / INVOICE_DISCOUNTING_EXPORT):
--   SELECT r.name AS role, p.name AS permission
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE p.name = 'INVOICE_DISCOUNTING_EXPORT'
--   ORDER BY r.name;
