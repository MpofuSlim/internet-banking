-- =====================================================================================
-- Telegraphic Transfer — Round 1 feedback (payment basis, beneficiary building name,
-- per-document type). Schema migration.
--
-- ADDITIVE AND NON-DESTRUCTIVE. It drops no table and deletes no row. Every statement is
-- idempotent — running it twice changes nothing the second time.
--
-- WHY THIS REPLACED A "CLEAN SLATE" SCRIPT
-- An earlier draft of this migration dropped the five TT-owned tables and let ddl-auto
-- recreate them, which was defensible while TT had never shipped and held only throwaway
-- data. Telegraphic Transfer SHIPPED in release 1.1.6. Dropping those tables now would
-- destroy live wire applications and their supporting documents, and would take invoice
-- discounting, proof-of-payment and KYC attachments with it — they share those tables.
-- The clean-slate script has been deleted. If you find a copy in an old worktree, do not
-- run it.
--
-- WHAT ddl-auto DOES AND DOES NOT DO FOR THIS RELEASE
--   beneficiary_building_name  nullable varchar    -> ddl-auto ADDs it. Nothing to do here.
--   attachments.document_type            (nullable enum) -> ddl-auto ADDs it. Nothing to do.
--   attachment_upload_sessions.document_type            -> ddl-auto ADDs it. Nothing to do.
--   enum CHECK constraints                              -> EnumCheckConstraintReconciler
--       rebuilds every string-enum CHECK from its enum on each boot, so the new
--       PaymentBasis and TelegraphicTransferDocumentType values need no constraint SQL.
--   payment_basis   NOT NULL  -> @ColumnDefault('ADVANCE_PAYMENT') on the entity makes the
--       ALTER succeed against a populated table. Existing rows land on ADVANCE_PAYMENT,
--       which is wrong for any that are really credit terms — PART B fixes those.
--   payment_type    NOT NULL -> nullable  -> ddl-auto NEVER drops a NOT NULL. PART A must.
--
-- Run PART A before the new build boots; run PART B after its first boot. Neither part is
-- optional on a database that already contains telegraphic transfers.
-- =====================================================================================


-- -------------------------------------------------------------------------------------
-- STEP 0 — pre-flight. Read this before you run anything.
-- Tells you whether this database has any telegraphic transfers at all. If tt_count is 0
-- (a fresh environment, or one where TT was never switched on), both parts below are
-- harmless no-ops and there is nothing to correct.
-- -------------------------------------------------------------------------------------
SELECT
    (SELECT count(*) FROM telegraphic_transfer_requests)                                AS tt_count,
    (SELECT count(*) FROM telegraphic_transfer_requests WHERE bill_of_entry_no IS NOT NULL)
                                                                                        AS tt_with_bill_of_entry,
    (SELECT is_nullable FROM information_schema.columns
      WHERE table_name = 'telegraphic_transfer_requests' AND column_name = 'payment_type')
                                                                                        AS payment_type_nullable,
    (SELECT count(*) FROM information_schema.columns
      WHERE table_name = 'telegraphic_transfer_requests' AND column_name = 'payment_basis')
                                                                                        AS payment_basis_exists;


-- =====================================================================================
-- PART A — run BEFORE the new build boots.
--
-- Credit-terms wires carry no full/part payment type, so payment_type must become
-- nullable. Hibernate will not do this for us: ddl-auto adds and widens columns, it never
-- relaxes a NOT NULL. Left undone, the database keeps enforcing the old rule and the first
-- credit-terms transfer a client submits fails to insert.
--
-- Safe to run against the OLD build while it is still serving: relaxing a constraint can
-- never break code that was already satisfying it.
-- =====================================================================================

ALTER TABLE telegraphic_transfer_requests
    ALTER COLUMN payment_type DROP NOT NULL;   -- no-op if already nullable


-- =====================================================================================
-- PART B — run AFTER the new build's first boot.
--
-- payment_basis does not exist until ddl-auto has added it, which is why this cannot run
-- with PART A. Every pre-existing request was captured before a basis was ever asked for,
-- so the ALTER's default put all of them on ADVANCE_PAYMENT. The ones carrying a Bill of
-- Entry number are credit-terms payments and are relabelled here.
--
-- The predicate cannot touch a request captured by the new build: an advance payment has
-- its bill_of_entry_no cleared on save (TransactionServiceImpl.applyPaymentBasis), so a row
-- with both a Bill of Entry AND an ADVANCE_PAYMENT basis can only be a legacy row. That is
-- what makes this safe to re-run.
-- =====================================================================================

UPDATE telegraphic_transfer_requests
   SET payment_basis = 'CREDIT_TERMS'
 WHERE bill_of_entry_no IS NOT NULL
   AND payment_basis = 'ADVANCE_PAYMENT';


-- -------------------------------------------------------------------------------------
-- STEP C — verify, after PART B.
--
-- Expected:
--   payment_type_nullable    = YES
--   advance_with_bill_of_entry = 0   (nothing left mislabelled)
--   basis_null                 = 0   (the NOT NULL holds)
-- The basis split is informational — eyeball it against what International Banking expect
-- to see for the requests they have already captured.
-- -------------------------------------------------------------------------------------
SELECT
    (SELECT is_nullable FROM information_schema.columns
      WHERE table_name = 'telegraphic_transfer_requests' AND column_name = 'payment_type')
                                                                                        AS payment_type_nullable,
    (SELECT count(*) FROM telegraphic_transfer_requests
      WHERE bill_of_entry_no IS NOT NULL AND payment_basis = 'ADVANCE_PAYMENT')         AS advance_with_bill_of_entry,
    (SELECT count(*) FROM telegraphic_transfer_requests WHERE payment_basis IS NULL)    AS basis_null;

SELECT payment_basis, count(*) AS requests
  FROM telegraphic_transfer_requests
 GROUP BY payment_basis
 ORDER BY payment_basis;
