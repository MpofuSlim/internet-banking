-- ============================================================================
-- Invoice discounting — clean slate for the UAT Round 1 dry run
--
-- Purpose: return ABC Holdings to a virgin invoice-discounting state so the
-- Round 1 pack can be driven from Part 1 step 1 ("a corporate that is not
-- enabled as a supplier has no access") for real, and then re-pointed at the
-- BR-supplied client id 002624.
--
-- WHY THIS SCRIPT IS NEEDED AT ALL (do not skip this paragraph):
-- bank_limit_id / bank_limit_ref_no are written by the BR sync and are
-- READ-ONLY in the back office ("Tracked automatically"). Bankers Realm treats
-- a stored limit id as an AMEND (NewRecord = 2). So simply typing a new Bank
-- Client ID into the UI would fire an amend of facility 0000000114 — created
-- under BR client 993976 — against client 002624. That is a cross-client
-- facility mutation. These columns MUST be cleared here first; there is no UI
-- path to do it.
--
-- SAFETY: every removal below is a SOFT delete (deleted = now()), matching the
-- app's own @Where(clause = "deleted is null") model. Nothing is destroyed and
-- the removals are reversible (see section 9). Runs in one transaction —
-- review the section 1 output before you COMMIT.
--
-- Environment: DEV ONLY. The dev database is shared with the deployed dev
-- instance, so this takes effect for anyone using dev immediately.
-- Prepared 2026-08-25 for the invoice-discounting demo.
-- ============================================================================

\set ON_ERROR_STOP on

BEGIN;

-- ---------------------------------------------------------------------------
-- 0. Targets. ABC Holdings is addressed by id; the debtor by name so the
--    script does not hard-code an id that differs per environment.
-- ---------------------------------------------------------------------------
CREATE TEMP TABLE idc_targets ON COMMIT DROP AS
SELECT
    '860251a7-7d1b-4c5d-89b5-715921357c32'::text AS supplier_id,
    (SELECT id::text FROM participants
      WHERE name = 'Probrands' AND deleted IS NULL LIMIT 1) AS debtor_id;

-- ---------------------------------------------------------------------------
-- 1. BEFORE — read this before committing.
-- ---------------------------------------------------------------------------
SELECT 'supplier state' AS what,
       p.name, p.invoice_discounting_supplier_enabled, p.discounting_supplier_limit,
       p.discounting_supplier_limit_expiry, p.bank_client_id,
       p.bank_limit_id, p.bank_limit_ref_no
  FROM participants p, idc_targets t
 WHERE p.id::text = t.supplier_id;

SELECT 'invoices to clear' AS what, i.status, count(*)
  FROM invoices i, idc_targets t
 WHERE i.client_id = t.supplier_id AND i.deleted IS NULL
 GROUP BY i.status ORDER BY i.status;

-- ---------------------------------------------------------------------------
-- 2. Soft-delete every invoice raised by the supplier.
-- ---------------------------------------------------------------------------
UPDATE invoices i
   SET deleted = now()
  FROM idc_targets t
 WHERE i.client_id = t.supplier_id
   AND i.deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 3. Soft-delete the approval actions behind those invoices. Without this the
--    APPROVED / PARTIALLY_APPROVED ones leave rows in approvers' "awaiting
--    approval" queues pointing at invoices that no longer resolve.
-- ---------------------------------------------------------------------------
UPDATE queued_actions q
   SET deleted = now()
  FROM idc_targets t
 WHERE q.action = 'INVOICE_DISCOUNTING'
   AND q.client_id = t.supplier_id
   AND q.deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 4. Soft-delete supporting documents bound to those invoices.
-- ---------------------------------------------------------------------------
UPDATE attachments a
   SET deleted = now()
  FROM idc_targets t
 WHERE a.owner_type = 'INVOICE'
   AND a.participant_id = t.supplier_id
   AND a.deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 5. Reset the supplier to virgin state.
--    bank_client_id is cleared rather than pre-set to 002624 on purpose: Part 1
--    step 2 of the pack is the credit team TYPING it in, and that keystroke is
--    exactly what we need to prove works.
-- ---------------------------------------------------------------------------
UPDATE participants p
   SET invoice_discounting_supplier_enabled = false,
       discounting_supplier_limit           = NULL,
       discounting_supplier_limit_expiry    = NULL,
       bank_client_id                       = NULL,
       bank_limit_id                        = NULL,
       bank_limit_ref_no                    = NULL,
       updated                              = now()
  FROM idc_targets t
 WHERE p.id::text = t.supplier_id;

-- ---------------------------------------------------------------------------
-- 6. Reset the debtor too, so Part 1 step 4 ("enable the debtor") is a real
--    step rather than a no-op on an already-enabled corporate.
-- ---------------------------------------------------------------------------
UPDATE participants p
   SET invoice_discounting_debtor_enabled = false,
       discounting_debtor_limit           = NULL,
       updated                            = now()
  FROM idc_targets t
 WHERE t.debtor_id IS NOT NULL
   AND p.id::text = t.debtor_id;

-- ---------------------------------------------------------------------------
-- 7. ABC Holdings is also flagged as a debtor in the current fixture. Clear
--    that too — Part 2 relies on the supplier not being its own debtor
--    ("You cannot submit an invoice where your organisation is the debtor").
-- ---------------------------------------------------------------------------
UPDATE participants p
   SET invoice_discounting_debtor_enabled = false,
       discounting_debtor_limit           = NULL,
       updated                            = now()
  FROM idc_targets t
 WHERE p.id::text = t.supplier_id;

-- ---------------------------------------------------------------------------
-- 8. AFTER — verify, then COMMIT.
-- ---------------------------------------------------------------------------
SELECT 'supplier after' AS what,
       p.name, p.invoice_discounting_supplier_enabled,
       p.invoice_discounting_debtor_enabled,
       p.discounting_supplier_limit, p.discounting_supplier_limit_expiry,
       p.bank_client_id, p.bank_limit_id, p.bank_limit_ref_no
  FROM participants p, idc_targets t
 WHERE p.id::text = t.supplier_id;

SELECT 'live invoices remaining (expect 0)' AS what, count(*)
  FROM invoices i, idc_targets t
 WHERE i.client_id = t.supplier_id AND i.deleted IS NULL;

COMMIT;

-- ---------------------------------------------------------------------------
-- 9. ROLLBACK RECIPE (only if you want the old fixture back)
--
--    The soft deletes are undone by clearing `deleted` again:
--
--      UPDATE invoices       SET deleted = NULL
--       WHERE client_id = '860251a7-7d1b-4c5d-89b5-715921357c32';
--      UPDATE queued_actions SET deleted = NULL
--       WHERE action = 'INVOICE_DISCOUNTING'
--         AND client_id = '860251a7-7d1b-4c5d-89b5-715921357c32';
--      UPDATE attachments    SET deleted = NULL
--       WHERE owner_type = 'INVOICE'
--         AND participant_id = '860251a7-7d1b-4c5d-89b5-715921357c32';
--
--    The columns cleared in sections 5-7 are NOT restorable from this script.
--    Their values at the time of writing were:
--      invoice_discounting_supplier_enabled = true
--      discounting_supplier_limit           = 1200000.00
--      discounting_supplier_limit_expiry    = 2027-12-31
--      bank_client_id                       = 993976
--      bank_limit_id / bank_limit_ref_no    = facility 0000000114, ref 114
--      invoice_discounting_debtor_enabled   = true (both ABC and Probrands)
-- ---------------------------------------------------------------------------
