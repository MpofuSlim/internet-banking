-- Invoice discounting — retire the two dead global rate settings (OPTIONAL, and NOT at deploy time)
-- ---------------------------------------------------------------------------
-- WHAT: deletes INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE and INVOICE_DISCOUNTING_DEFAULT_FEE_RATE.
-- Per-supplier rates replaced them; no code path reads either key after this release, so these rows
-- are inert. They are deleted only so that nobody later tries to "fix" a pricing problem by editing
-- a key nothing reads.
--
-- ⛔ THIS IS NOT A DEPLOY PREREQUISITE, AND RUNNING IT EARLY IS THE ONE WAY TO MAKE THIS RELEASE
-- HARD TO ROLL BACK. The previous build reads these rows for its pricing panel; delete them and a
-- JAR rollback leaves every supplier with no pricing shown at all. The rows cost nothing while they
-- sit there.
--
-- WHEN TO RUN: per environment, only once the release is confirmed live and rollback is off the
-- table (a week is a fine default). PREREQUISITE: `invoice-discounting-per-supplier-rates.sql` has
-- been run on this environment and its VERIFY 1 returned zero rows — that script reads the values
-- this one destroys.
--
-- Alternative to running it at all: disable the two rows from Admin -> System Settings. A disabled
-- row reads as absent (SystemSettingServiceImpl.readEnabledValue), takes them off the working
-- surface just as well, and is reversible with a click. Prefer that where ops has the screen.
--
-- Idempotent; safe to re-run.
-- ---------------------------------------------------------------------------

-- STEP 0 (pre-flight): confirm the backfill already happened. Expect ZERO rows.
-- A row here is a supplier that has not been priced — STOP and run the backfill script first,
-- because these settings are where its rates would have come from.
--   SELECT id, name, discounting_discount_rate, discounting_fee_rate
--   FROM participants
--   WHERE invoice_discounting_supplier_enabled = true AND deleted IS NULL
--     AND (discounting_discount_rate IS NULL OR discounting_fee_rate IS NULL);

BEGIN;

DELETE FROM system_settings
WHERE setting_key IN ('INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE',
                      'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE');

COMMIT;

-- VERIFY — the dead settings are gone. Expect ZERO rows.
--   SELECT setting_key FROM system_settings
--   WHERE setting_key IN ('INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE',
--                         'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE');
