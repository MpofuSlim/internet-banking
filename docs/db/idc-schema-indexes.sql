-- ============================================================================
-- Invoice discounting — partial unique indexes on the idc_* tables
--
-- RUN: once per environment, AFTER the build that creates the idc_* tables has
-- booted there at least once (ddl-auto creates the tables; it cannot create a
-- unique index with a WHERE clause, which is why these are hand-run). Before
-- that first boot the tables do not exist and this script errors — harmless,
-- run it again after the boot.
--
-- The tables are new and empty, so every CREATE succeeds and takes no time.
-- Idempotent; safe to re-run.
--
-- Each index backstops a service-level pre-check against the race two
-- simultaneous requests can win:
--   1. idc_invoices          — one IN-FLIGHT invoice per (number, debtor, supplier).
--                              A terminal invoice's number may be reused on
--                              resubmit. ⚠️ The status list MUST match
--                              InvoiceDiscountingServiceImpl.TERMINAL_STATUSES.
--   2. idc_debtor_suppliers  — one live approved-supplier row per (anchor, supplier);
--                              removal is a soft delete, so a pair may be listed again.
--   3. idc_facilities        — one live facility per participant. Two officers saving
--                              a never-configured client in the same instant would
--                              otherwise each create one.
-- ============================================================================

BEGIN;

CREATE UNIQUE INDEX IF NOT EXISTS idc_invoices_active_number_unique
    ON idc_invoices (invoice_number, debtor_participant_id, supplier_participant_id)
    WHERE status NOT IN ('REJECTED', 'CANCELLED', 'COMPLETED', 'ERROR')
      AND deleted IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idc_debtor_suppliers_live_pair_unique
    ON idc_debtor_suppliers (debtor_participant_id, supplier_participant_id)
    WHERE deleted IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idc_facilities_live_participant_unique
    ON idc_facilities (participant_id)
    WHERE deleted IS NULL;

COMMIT;

-- VERIFY — expect 3 rows:
--   SELECT tablename, indexname FROM pg_indexes
--    WHERE indexname IN ('idc_invoices_active_number_unique',
--                        'idc_debtor_suppliers_live_pair_unique',
--                        'idc_facilities_live_participant_unique')
--    ORDER BY indexname;
