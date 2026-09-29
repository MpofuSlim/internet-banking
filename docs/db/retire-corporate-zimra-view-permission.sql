-- ============================================================================
-- Purge the retired CORPORATE_ZIMRA_VIEW permission row
--
-- The back-office "ZIMRA Registration" tab is gone: corporate clients now
-- nominate their own ZIMRA TIN and tax-paying accounts from the client side,
-- and the permission that opened the tab no longer exists in the application.
--
-- ⚠️ MUST RUN BEFORE THE NEW BUILD BOOTS, IN EVERY ENVIRONMENT (PROD INCLUDED).
-- Boot seeding inserted a `permissions` row for this constant in every
-- environment, and the seeded read-only roles (System Support, System Support
-- Supervisor, Auditor) were granted every back-office _VIEW, so `role_permissions`
-- links it too. Permission names are loaded as an enum: once the constant is
-- gone, loading any role still carrying this row fails with
-- "No enum constant ... CORPORATE_ZIMRA_VIEW". The start-up seeder loads every
-- seeded role, so THE APPLICATION WILL NOT START until this has run.
--
-- Rolling back to an older build re-seeds the permission ROW at boot, but NOT
-- the role grants: seeded roles are insert-if-absent and never updated, so
-- after a rollback only ROLE_ADMIN reaches the old tab until the grants are
-- re-applied by hand. Do NOT rebuild permissions_name_check by hand: the reconciler
-- keeps on-disk values (widen-only) and a lingering literal in the CHECK is
-- harmless.
--
-- FK references are cleared first (user grants, role bundles and the
-- multi-profile link grants — the last defensively, a client permission set
-- should never have carried it). Idempotent; a no-op where the row is gone.
-- ============================================================================

BEGIN;

DELETE FROM user_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name = 'CORPORATE_ZIMRA_VIEW');

DELETE FROM role_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name = 'CORPORATE_ZIMRA_VIEW');

DELETE FROM user_profile_access_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name = 'CORPORATE_ZIMRA_VIEW');

DELETE FROM permissions WHERE name = 'CORPORATE_ZIMRA_VIEW';

COMMIT;

-- VERIFY — expect ZERO rows:
--   SELECT name FROM permissions WHERE name = 'CORPORATE_ZIMRA_VIEW';
