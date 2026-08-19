-- =====================================================================================
-- Telegraphic transfer: purpose_of_payment free text -> PurposeOfPayment enum
-- TEST / UAT DATABASES ONLY - TT has never shipped to production, so no prod run exists.
--
-- Round 3 UAT: International Banking classify every wire as a payment for goods or
-- for services, so purpose_of_payment converted from free text to an
-- @Enumerated(STRING) column ('GOODS' / 'SERVICES'). Hibernate cannot read a value that
-- is not an enum constant, so any pre-existing UAT wire still carrying prose breaks
-- EVERY read that hydrates it - not just its own details page: the back-office queue
-- and CSV export bulk-attach TT requests (findByTransactionIdIn), so ONE prose row
-- 500s the whole queue page and the whole download.
--
-- APPROACH (decided 2026-08-19): TT is not live anywhere, every existing wire is
-- throwaway UAT data - DROP the table and let the new build recreate it clean.
-- Hibernate ddl-auto=update recreates the table on boot and EnumCheckConstraintReconciler
-- builds the purpose CHECK purely from the enum values, with no legacy prose literals
-- baked in (its rebuild is widen-only: any prose still on disk at boot would live in the
-- constraint forever). The old TELEGRAPHIC transactions are soft-deleted so no wire is
-- left orphaned without its TT detail row.
--
-- Run PRE-BOOT (before the new build starts), for the reconciler reason above.
-- =====================================================================================

BEGIN;

-- STEP 0: what will be removed (expect only UAT test wires)
SELECT id, transaction_id, purpose_of_payment
FROM telegraphic_transfer_requests;

-- STEP 1: drop the detail table - the new build recreates it with the enum column,
-- amount_basis, and a clean CHECK constraint.
DROP TABLE IF EXISTS telegraphic_transfer_requests;

-- STEP 2: soft-delete the old TELEGRAPHIC test transactions so nothing references a
-- detail row that no longer exists (every @Where(deleted is null) query stops seeing them).
UPDATE transactions
SET deleted = NOW()
WHERE extended_type = 'TELEGRAPHIC'
  AND deleted IS NULL;

COMMIT;

-- STEP 3: verify - must return 0
SELECT COUNT(*) AS remaining_live_telegraphic_transactions
FROM transactions
WHERE extended_type = 'TELEGRAPHIC'
  AND deleted IS NULL;

-- Alternative (NOT used): keep the old test wires by reclassifying prose purposes as
-- GOODS (UPDATE ... SET purpose_of_payment = 'GOODS' WHERE purpose_of_payment NOT IN
-- ('GOODS','SERVICES')). Rejected because amount_basis stays NULL on them and the
-- reclassification is a lie the export would repeat; fresh Round-3 wires exercise the
-- queue better.
