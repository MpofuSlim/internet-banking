-- Invoice discounting — backfill per-supplier rates (REQUIRED, and it is the only required half)
-- ---------------------------------------------------------------------------
-- WHY: UAT round 1 — I5 "allow it to be set by credit" and J3 "when setting the limit, interest
-- rate must be set as well". A supplier's discount rate and processing fee are now credit's to set
-- on the corporate's Invoice Discounting tab, and they are the ONLY source: the global settings
-- INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE / _DEFAULT_FEE_RATE are gone from the code, and keeping
-- them as a fallback would quietly re-price every supplier nobody had priced individually.
--
-- ⚠️ RUN THIS BEFORE OR IMMEDIATELY AFTER the deploy, on every environment that has a supplier.
-- Two things go wrong for an enabled supplier left without rates:
--   1. its invoice submission form shows NO pricing panel at all, and the invoice records no
--      pricing (the submission still succeeds — a blank quote beats an invented one); and
--   2. the NEXT save of that corporate's Invoice Discounting tab is refused with "Discount rate
--      and fee rate are required when enabled as a supplier", because the guard checks the
--      resulting state, exactly like the existing supplier-limit-expiry guard.
--
-- This script only COPIES the outgoing global values onto each enabled supplier, so every supplier
-- keeps being quoted precisely what it was being quoted the day before the deploy.
--
-- ⛔ IT DELIBERATELY DOES NOT DELETE THE GLOBAL SETTING ROWS. Retiring them is a SEPARATE, OPTIONAL
-- script — `invoice-discounting-retire-global-rate-settings.sql` — to be run only once the release
-- is confirmed and rollback is off the table. Deleting them at deploy time makes a JAR rollback
-- one-way for pricing: the previous build reads the missing rows as null and shows every supplier
-- no pricing panel at all. Nothing in this build reads them, so leaving them in place for a while
-- costs nothing.
--
-- Idempotent: only fills rates that are still NULL, so re-running never overwrites a rate credit
-- has since set by hand.
-- ---------------------------------------------------------------------------

-- STEP 0 (pre-flight): what is about to be copied, and onto whom.
--   SELECT setting_key, setting_value, enabled FROM system_settings
--   WHERE setting_key IN ('INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE',
--                         'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE')
--     AND deleted IS NULL;
--
--   SELECT id, name, discounting_discount_rate, discounting_fee_rate
--   FROM participants
--   WHERE invoice_discounting_supplier_enabled = true AND deleted IS NULL;
--
-- ⚠️ If STEP 0 returns no settings rows (or they are disabled), the backfill copies NULL and changes
-- nothing. That is not a failure — it means this environment never had global rates — but every
-- enabled supplier listed above must then be given rates BY HAND from Admin -> the corporate's
-- Invoice Discounting tab before it can submit a priced invoice.
--
-- ⚠️ Same applies if only ONE of the two settings exists or is enabled: the other rate stays NULL
-- and the supplier is still rate-less. VERIFY 1 below is what catches that.

BEGIN;

-- Carry the outgoing global rates onto every currently enabled supplier.
UPDATE participants p
SET discounting_discount_rate = COALESCE(
        p.discounting_discount_rate,
        (SELECT s.setting_value::numeric FROM system_settings s
          WHERE s.setting_key = 'INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE'
            AND s.enabled AND s.deleted IS NULL)),
    discounting_fee_rate = COALESCE(
        p.discounting_fee_rate,
        (SELECT s.setting_value::numeric FROM system_settings s
          WHERE s.setting_key = 'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE'
            AND s.enabled AND s.deleted IS NULL))
WHERE p.invoice_discounting_supplier_enabled = true
  AND p.deleted IS NULL
  AND (p.discounting_discount_rate IS NULL OR p.discounting_fee_rate IS NULL);

COMMIT;

-- VERIFY 1 — every enabled supplier now has both rates. Expect ZERO rows. Any row here is a
-- supplier whose invoices will record no pricing and whose config tab will refuse its next save;
-- give it rates by hand from the corporate's Invoice Discounting tab.
--   SELECT id, name, discounting_discount_rate, discounting_fee_rate
--   FROM participants
--   WHERE invoice_discounting_supplier_enabled = true AND deleted IS NULL
--     AND (discounting_discount_rate IS NULL OR discounting_fee_rate IS NULL);
