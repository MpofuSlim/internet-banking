-- ============================================================================
-- Purge the retired ROLE_BACK_OFFICE_CREDIT_* permission rows
--
-- The pre-granular back-office build seeded ROLE_BACK_OFFICE_CREDIT_OFFICER and
-- ROLE_BACK_OFFICE_CREDIT_SUPERVISOR. The granular model replaced them with the
-- Credit Officer / Credit Supervisor SEEDED ROLES, so these rows grant nothing
-- the app still checks. This used to ride in the invoice-discounting constraints
-- script (which is gone); kept here so an environment that never ran it can.
--
-- A user who held one of these permissions directly loses nothing real — give
-- them the Credit role via Admin > Users instead.
--
-- FK references are cleared first. Idempotent; a no-op where the rows are gone.
-- ============================================================================

BEGIN;

DELETE FROM user_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name IN (
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR'));

DELETE FROM role_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name IN (
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR'));

DELETE FROM permissions WHERE name IN (
    'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR');

COMMIT;

-- VERIFY — expect ZERO rows:
--   SELECT name FROM permissions
--    WHERE name IN ('ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR');
