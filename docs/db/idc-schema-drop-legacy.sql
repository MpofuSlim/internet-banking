-- ============================================================================
-- Invoice discounting — drop the pre-idc_* tables and participants columns
--
-- ⛔ RUN ONLY WHEN ROLLBACK IS OFF THE TABLE on this environment: the new build
-- is live, confirmed, and nobody will redeploy an older one. The older build
-- reads exactly what this drops; after it runs, a rollback JAR 500s on every
-- invoice page (it would recreate EMPTY tables, not the data).
--
-- ⚠️ SHARED DEV DATABASE: the local dev profile and the deployed dev instance use
-- the same Postgres. Do NOT run this on dev while the DEPLOYED dev instance is
-- still the old build — its invoice pages 500 until it is redeployed.
--
-- ⚠️ widen-string-list-columns.sql no longer carries its two invoices lines, so it
-- is safe to run before or after this. An OLD copy of that script (from a release
-- runbook) still has them and will ERROR once this has run.
--
-- Prerequisite: idc-schema-precheck.sql ran on this environment BEFORE the deploy
-- and, on PROD, read 0 on all three "must be 0" rows. On DEV / UAT,
-- idc-carry-bank-limit-ids.sql ran first — this script drops the participants
-- columns it reads, and without the carried ids every re-captured supplier's
-- first limit save is refused by BankersRealm as a duplicate limit.
--
-- What it does, in one transaction:
--   1. BEFORE counts — keep the output as the record of what went
--   2. soft-deletes (never deletes) the approval actions, documents and bank
--      review timeline rows that point at the dropped invoices, so approvers'
--      queues and the attachment lists stop showing items that link to nothing
--   3. drops the old invoices / debtor_suppliers tables (and the Round-1
--      "debtors" table dev still carries)
--   4. drops the discounting columns off participants (the current ones and the
--      older names dev/UAT still carry)
--   5. deletes the retired INVOICE_DISCOUNTING_DEFAULT_*_RATE setting rows —
--      nothing has read them since pricing went per supplier (1.2.9)
--   6. dev/UAT legacy: relaxes attachment_upload_sessions.owner_id if it still
--      carries the NOT NULL an early build left behind
--   7. AFTER — verify
--
-- Idempotent (IF EXISTS everywhere); psql ONLY for the \set line — delete it in
-- pgAdmin / DBeaver.
-- ============================================================================

\set ON_ERROR_STOP on

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. BEFORE
-- ---------------------------------------------------------------------------
SELECT 'old tables still present' AS what, string_agg(t, ', ') AS tables
  FROM unnest(ARRAY['invoices', 'debtor_suppliers', 'debtors']) AS t
 WHERE to_regclass(t) IS NOT NULL;

SELECT 'live invoice approval actions' AS what, count(*)
  FROM queued_actions
 WHERE action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION')
   AND deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 2. Orphans of the dropped invoices — SOFT delete (mirrors idc-uat-clean-slate.sql §2-5).
--    The new invoices carry new ids, so nothing here can collide with them.
-- ---------------------------------------------------------------------------
UPDATE queued_actions
   SET deleted = now()
 WHERE action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION')
   AND deleted IS NULL
   AND resource_id NOT IN (SELECT id FROM idc_invoices);

UPDATE attachments
   SET deleted = now()
 WHERE owner_type = 'INVOICE'
   AND deleted IS NULL
   AND owner_id NOT IN (SELECT id FROM idc_invoices);

UPDATE back_office_review_events e
   SET deleted = now()
  FROM back_office_reviews r
 WHERE e.review_id = r.id
   AND r.resource_type = 'INVOICE_DISCOUNTING'
   AND r.resource_id NOT IN (SELECT id FROM idc_invoices)
   AND e.deleted IS NULL;

UPDATE back_office_reviews
   SET deleted = now()
 WHERE resource_type = 'INVOICE_DISCOUNTING'
   AND resource_id NOT IN (SELECT id FROM idc_invoices)
   AND deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 3. The old tables
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS invoices;
DROP TABLE IF EXISTS debtor_suppliers;
DROP TABLE IF EXISTS debtors;

-- ---------------------------------------------------------------------------
-- 4. The discounting columns on participants — current names, then the older
--    names dev/UAT still carry (ddl-auto never drops a column)
-- ---------------------------------------------------------------------------
ALTER TABLE participants
    DROP COLUMN IF EXISTS invoice_discounting_supplier_enabled,
    DROP COLUMN IF EXISTS invoice_discounting_debtor_enabled,
    DROP COLUMN IF EXISTS discounting_supplier_limit,
    DROP COLUMN IF EXISTS discounting_supplier_limit_expiry,
    DROP COLUMN IF EXISTS discounting_discount_rate,
    DROP COLUMN IF EXISTS discounting_fee_rate,
    DROP COLUMN IF EXISTS discounting_debtor_limit,
    DROP COLUMN IF EXISTS bank_client_id,
    DROP COLUMN IF EXISTS bank_facility_account,
    DROP COLUMN IF EXISTS bank_limit_id,
    DROP COLUMN IF EXISTS bank_limit_ref_no,
    DROP COLUMN IF EXISTS invoice_discounting_enabled,
    DROP COLUMN IF EXISTS discounting_facility_limit,
    DROP COLUMN IF EXISTS br_client_id,
    DROP COLUMN IF EXISTS br_limit_id,
    DROP COLUMN IF EXISTS br_limit_ref_no;

-- ---------------------------------------------------------------------------
-- 5. The retired global rate settings
-- ---------------------------------------------------------------------------
DELETE FROM system_settings
 WHERE setting_key IN ('INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE',
                       'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE');

-- ---------------------------------------------------------------------------
-- 6. Dev/UAT legacy — an early attachments build left owner_id NOT NULL, which
--    blocks the upload-first sessions. A no-op wherever it is already nullable.
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
                WHERE table_schema = current_schema()
                  AND table_name = 'attachment_upload_sessions'
                  AND column_name = 'owner_id'
                  AND is_nullable = 'NO') THEN
        ALTER TABLE attachment_upload_sessions ALTER COLUMN owner_id DROP NOT NULL;
    END IF;
END$$;

-- ---------------------------------------------------------------------------
-- 7. AFTER — every count must be 0, and all three idc_* tables present, then COMMIT
-- ---------------------------------------------------------------------------
SELECT 'old tables left (expect 0)' AS what, count(*)
  FROM unnest(ARRAY['invoices', 'debtor_suppliers', 'debtors']) AS t
 WHERE to_regclass(t) IS NOT NULL
UNION ALL
SELECT 'discounting columns left on participants (expect 0)', count(*)
  FROM information_schema.columns
 WHERE table_schema = current_schema()
   AND table_name = 'participants'
   AND (column_name LIKE '%discounting%' OR column_name LIKE 'bank\_%' OR column_name LIKE 'br\_%')
UNION ALL
SELECT 'orphaned live invoice actions (expect 0)', count(*)
  FROM queued_actions
 WHERE action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION')
   AND deleted IS NULL
   AND resource_id NOT IN (SELECT id FROM idc_invoices)
UNION ALL
SELECT 'idc_* tables present (expect 3)', count(*)
  FROM information_schema.tables
 WHERE table_schema = current_schema()
   AND table_name IN ('idc_invoices', 'idc_debtor_suppliers', 'idc_facilities');

COMMIT;
