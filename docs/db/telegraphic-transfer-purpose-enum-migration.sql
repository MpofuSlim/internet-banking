-- =====================================================================================
-- Telegraphic transfer: purpose_of_payment free text -> PurposeOfPayment enum
-- TEST / UAT DATABASES ONLY - TT has never shipped to production, so no prod run exists.
--
-- Round 3 UAT: International Banking classify every wire as a payment for goods or
-- for services, so purpose_of_payment converted from free text to an
-- @Enumerated(STRING) column ('GOODS' / 'SERVICES'). Hibernate cannot read a value that
-- is not an enum constant, so any pre-existing UAT wire still carrying prose breaks its
-- own details page after the deploy.
--
-- Run PRE-BOOT (before the new build starts): the EnumCheckConstraintReconciler rebuilds
-- the column's CHECK from the enum values UNION what is on disk, so cleaning the data
-- first keeps the constraint clean from day one instead of widening it with old prose.
--
-- The old test wires are kept (they exercise the back-office queue); their purpose is
-- nominally reclassified as GOODS - acceptable because every row predating this change
-- is throwaway UAT data. amount_basis stays NULL on them (added the same release);
-- the UI hides the row when it is absent.
-- =====================================================================================

-- STEP 0: what will be touched (expect only UAT test wires)
SELECT id, transaction_id, purpose_of_payment
FROM telegraphic_transfer_requests
WHERE purpose_of_payment NOT IN ('GOODS', 'SERVICES');

-- STEP 1: reclassify legacy free-text purposes (idempotent)
UPDATE telegraphic_transfer_requests
SET purpose_of_payment = 'GOODS'
WHERE purpose_of_payment NOT IN ('GOODS', 'SERVICES');

-- STEP 2: verify - must return 0
SELECT COUNT(*) AS remaining_non_enum_rows
FROM telegraphic_transfer_requests
WHERE purpose_of_payment NOT IN ('GOODS', 'SERVICES');
