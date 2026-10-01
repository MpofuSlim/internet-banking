-- Invoice discounting — the debtor's Confirm Invoice permission: refresh the seeded description
-- ---------------------------------------------------------------------------
-- WHY: PermissionServiceImpl seeds via postIfNotFound — an existing row is returned UNCHANGED, so a
-- description set in the SystemPermission enum never reaches a permission that has already been
-- seeded. The corporate user mandate screen renders the DESCRIPTION column, and an environment that
-- booted a build in which ROLE_CLIENT_CONFIRM_INVOICE was seeded with its bare name shows exactly
-- that bare name beside the toggle.
--
-- DO YOU NEED TO RUN THIS? Wherever the permission was seeded by an earlier build: with the bare
-- name (dev, 2026-09-16) or with the first wording, which predates the rule that transaction
-- approvers confirm too (2026-09-17). An environment seeding it for the first time inserts the enum
-- text directly and this is a no-op.
--
-- Idempotent; safe to re-run.
-- ---------------------------------------------------------------------------

UPDATE permissions
SET description = 'Allows you to confirm invoices that suppliers submit against your organisation for discounting (users who can approve transactions can confirm without it)'
WHERE name = 'ROLE_CLIENT_CONFIRM_INVOICE';

-- Verify (must show the wording above):
--   SELECT name, description FROM permissions WHERE name = 'ROLE_CLIENT_CONFIRM_INVOICE';
