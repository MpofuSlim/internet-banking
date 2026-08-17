-- Invoice Discounting — migrate retired status row values (BO -> BANK)
-- ---------------------------------------------------------------------------
-- WHY: the BO->BANK enum rename (PENDING_BO_APPROVAL -> PENDING_BANK_APPROVAL,
-- BO_APPROVED -> BANK_APPROVED) renames the Java constants, but existing
-- invoices rows still hold the OLD string values. The renamed @Enumerated(STRING)
-- enum cannot map them, so the BO invoices list query 500s:
--   InvalidDataAccessApiUsageException: No enum constant ...InvoiceStatus.BO_APPROVED
--
-- The EnumCheckConstraintReconciler already rebuilt invoices_status_check to the
-- NEW value set at boot (NOT VALID, so it skipped existing rows) — only the stored
-- row values need migrating. The target values below are in the rebuilt CHECK, so
-- these UPDATEs pass. Idempotent: re-running is a no-op once migrated.
--
-- This is the row-migration half of §6 in invoice-discounting-constraints.sql,
-- extracted so it can run standalone against a DB already booted by this code.
-- ---------------------------------------------------------------------------

BEGIN;

UPDATE invoices SET status = 'PENDING_BANK_APPROVAL' WHERE status = 'PENDING_BO_APPROVAL';
UPDATE invoices SET status = 'BANK_APPROVED'          WHERE status = 'BO_APPROVED';

COMMIT;

-- Verify (expect zero rows):
-- SELECT id, invoice_number, status FROM invoices WHERE status IN ('PENDING_BO_APPROVAL', 'BO_APPROVED');
