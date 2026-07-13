-- =====================================================================================
-- ZIPIT rollout flag — online-banking database (system_settings)
-- =====================================================================================
-- Seeds the ZIPIT_ENABLED feature flag DISABLED in each environment. After deploy, an admin
-- flips it on from the System Settings screen (or via PUT /api/admin/system-settings/key/ZIPIT_ENABLED)
-- — a runtime toggle, no restart. Absent/disabled → ZIPIT is off everywhere (sidebar link hidden,
-- /transfer/zipit redirects, initiation/standing-order/batch rejected).
--
-- Prerequisite: run docs/db/zipit-bank-eligibility.sql (auth-profile DB) FIRST, otherwise the bank
-- lists are empty when the flag is turned on.
--
-- Idempotent: only inserts when the row is absent. Run against the ONLINE-BANKING database.
-- =====================================================================================

INSERT INTO system_settings (id, setting_key, setting_value, description, json_value, enabled, created, updated)
SELECT gen_random_uuid()::text, 'ZIPIT_ENABLED', NULL,
       'Enables ZIPIT instant interbank transfers (single, beneficiaries, standing orders, batches)',
       false, false, now(), now()
WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'ZIPIT_ENABLED');

-- Verify:
SELECT setting_key, enabled, description FROM system_settings WHERE setting_key = 'ZIPIT_ENABLED';
