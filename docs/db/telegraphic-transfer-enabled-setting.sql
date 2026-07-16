-- =====================================================================================
-- Telegraphic Transfer rollout flag — online-banking database (system_settings)
-- =====================================================================================
-- Seeds the TELEGRAPHIC_TRANSFER_ENABLED feature flag DISABLED in each environment. After deploy, an
-- admin flips it on from the System Settings screen (or via
-- PUT /api/admin/system-settings/key/TELEGRAPHIC_TRANSFER_ENABLED) — a runtime toggle, no restart.
-- Absent/disabled → telegraphic transfer is off for clients (sidebar link hidden,
-- /transfer/telegraphic redirects, initiation rejected server-side).
--
-- Outbound international payments are a new money rail, so the feature ships DARK: the code deploys
-- inert and is switched on per environment only once the go-live prerequisites are in place.
--
-- Prerequisites before turning it ON:
--   1. The production international bank (SWIFT/BIC) directory is loaded — `international_banks` is
--      created empty and there is NO admin upload screen; an empty table makes the wizard unusable.
--   2. service-config `telegraphic-transfer-notification-recipients` is set, else the International
--      Banking team receive no email for a submitted application (it is skipped with a WARN only).
--   3. The `International Banking Officer` and `International Banking Supervisor` roles are assigned
--      to at least TWO distinct back-office users — the same person may never both process and
--      approve a request.
--   4. TIERED clients have approval tiers configured for every enabled telegraphic-transfer currency,
--      else authorisation fails with "Approval tiers not configured for currency: X".
--
-- Idempotent: only inserts when the row is absent. Run against the ONLINE-BANKING database.
-- =====================================================================================

INSERT INTO system_settings (id, setting_key, setting_value, description, json_value, enabled, created, updated)
SELECT gen_random_uuid()::text, 'TELEGRAPHIC_TRANSFER_ENABLED', NULL,
       'Enables Telegraphic Transfer (outbound international payments) for clients',
       false, false, now(), now()
WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'TELEGRAPHIC_TRANSFER_ENABLED');

-- Verify:
SELECT setting_key, enabled, description FROM system_settings WHERE setting_key = 'TELEGRAPHIC_TRANSFER_ENABLED';
