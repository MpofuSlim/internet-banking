-- Telegraphic Transfer — descriptive rename, DB clean-slate
-- ---------------------------------------------------------------------------
-- The telegraphic-transfer code was renamed from the cryptic "Tt"/"TT" abbreviation to the
-- spelled-out "TelegraphicTransfer", which also renames the table tt_requests ->
-- telegraphic_transfer_requests.
--
-- Telegraphic Transfer has NOT shipped to any environment, so tt_requests only ever contains
-- throwaway dev/QA data. The simplest, correct migration everywhere is therefore to DROP the old
-- table and let Hibernate (ddl-auto=update) create the new one empty on the next boot. The
-- EnumCheckConstraintReconciler then rebuilds its CHECK constraints automatically — no rename ALTER,
-- no constraint SQL needed.
--
-- Run ONCE, before the new build boots. Idempotent.
-- ---------------------------------------------------------------------------

-- Drop the old table (ddl-auto recreates it as telegraphic_transfer_requests, empty).
DROP TABLE IF EXISTS tt_requests;

-- Optional — also clear the dev/QA telegraphic transactions and their back-office reviews so the
-- queue and lists start empty (the rows above were test data). Skip if you want to keep them; the
-- now-orphaned telegraphic transactions simply show no TT detail row.
-- DELETE FROM back_office_review_events
--   WHERE review_id IN (SELECT id FROM back_office_reviews WHERE resource_type = 'TELEGRAPHIC_TRANSFER');
-- DELETE FROM back_office_reviews WHERE resource_type = 'TELEGRAPHIC_TRANSFER';
-- DELETE FROM transactions WHERE extended_type = 'TELEGRAPHIC';

-- Do NOT drop international_banks (keeps the seeded bank directory) or back_office_reviews wholesale
-- (shared with invoice discounting).
--
-- Config-server keys to rename to match the new property names (no DB; config team):
--   tt-notifications-enabled      -> telegraphic-transfer-notifications-enabled
--   tt-notification-recipients    -> telegraphic-transfer-notification-recipients
--   tt-notification-cc-recipients -> telegraphic-transfer-notification-cc-recipients
--   tt-supported-currencies       -> telegraphic-transfer-supported-currencies
--   tt-purpose-codes              -> telegraphic-transfer-purpose-codes
--
-- Attachment category VALUES 'TT_SUPPORTING' / 'TT_RESPONSE' are enum values (not a table); left as-is.
