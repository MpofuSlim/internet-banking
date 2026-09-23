-- ============================================================================
-- Invoice discounting — clean slate for an end-to-end UAT run (Round 3 model)
--
-- Purpose: return the WHOLE environment to a virgin invoice-discounting state
-- so the Round-3 pack (docs/uat/invoice-discounting-uat-pack.md) can be driven
-- from Part 1 step 1.1 for real: no anchor lists anyone, no supplier is
-- enabled, no invoice exists, and the first thing credit does is type in the
-- BR client id and the facility account.
--
-- What it clears (every row on the environment, not just one client):
--   1. idc_invoices                  — every invoice, any status
--   2. queued_actions                — the supplier-approval AND debtor-confirmation
--                                      actions behind them (stale ones otherwise sit in
--                                      approvers' queues pointing at nothing)
--   3. attachments                   — the supporting documents (owner_type = INVOICE)
--   4. back_office_reviews (+events) — the bank-side timeline container per invoice
--   5. idc_debtor_suppliers          — every anchor's approved-supplier list
--   6. idc_facilities                — every corporate's facility (supplier/debtor flags,
--                                      limits, expiry, rates, bank client id, facility
--                                      account, BR limit ids). No row = everything off.
--
-- WHY THE BR LIMIT IDS ARE CLEARED (read before running):
-- bank_limit_id / bank_limit_ref_no are written by the BR sync and are READ-ONLY
-- in the back office. With a stored id the next limit save AMENDS that facility
-- (NewRecord = 2); with a null id it CREATES one (NewRecord = 1). Cleared, the
-- run starts with a genuine "facility created at the bank" (pack 1.8). The
-- trade: BankersRealm still holds every limit earlier rounds created (client
-- 002624 among them). Re-enabling a supplier under a BR client id that ALREADY
-- has a limit raises a SECOND limit on that client — BR-3 (2026-09-16) showed
-- two limits on one account apply the charge twice. So EITHER use a BR client
-- id / OD account that has never been enabled from this portal, OR ask BR to
-- retire the old limit first. If you must keep one supplier's existing facility,
-- run section 6b for it instead of plain section 6.
--
-- NOT touched, on purpose:
--   - audit_logs (append-only; the trail of earlier rounds stays)
--   - attachment_upload_sessions (expire on their own; unbound ones are inert)
--   - user_profile_access (pBanda.ABC's link to the anchor is a login fixture,
--     not invoice state)
--   - client_feature_settings (the INVOICE_DISCOUNTING feature switch — check it
--     with idc-uat-readiness-check.sql, do not reset it)
--   - the files behind the attachments in object storage (orphaned, harmless)
--
-- SAFETY: every removal is a SOFT delete (deleted = now()), matching the app's
-- @Where(clause = "deleted is null") model; the partial unique indexes on
-- idc_invoices, idc_debtor_suppliers and idc_facilities are all scoped to
-- deleted IS NULL, so numbers, pairs and facilities can be re-created straight away. Runs in ONE transaction and COMMITS
-- at the end — the BEFORE output in section 1 is your record of what went, and
-- section 9 undoes it. To look before you leap, run section 1 on its own first.
--
-- psql ONLY: the \set line below is psql syntax and a hard error in pgAdmin /
-- DBeaver — delete it there.
--
-- Environment: the database behind the UAT site (13.247.249.182:7095). It is
-- shared with everyone using that site, so this takes effect immediately for all.
-- Prepared 2026-09-22 for the Round-3 end-to-end run; moved onto the idc_*
-- tables 2026-09-23. Supersedes the Round-1 version of 2026-08-25.
-- ============================================================================

\set ON_ERROR_STOP on

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. BEFORE — read this before committing.
-- ---------------------------------------------------------------------------
SELECT 'invoices to clear' AS what, i.status, count(*)
  FROM idc_invoices i
 WHERE i.deleted IS NULL
 GROUP BY i.status ORDER BY i.status;

SELECT 'approval actions to clear' AS what, q.action, q.status, count(*)
  FROM queued_actions q
 WHERE q.action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION')
   AND q.deleted IS NULL
 GROUP BY q.action, q.status ORDER BY q.action, q.status;

SELECT 'approved-supplier lists to clear' AS what,
       d.name AS anchor, s.name AS supplier, ds.suggested_discount_rate, ds.suggested_fee_rate
  FROM idc_debtor_suppliers ds
  JOIN participants d ON d.id = ds.debtor_participant_id
  JOIN participants s ON s.id = ds.supplier_participant_id
 WHERE ds.deleted IS NULL
 ORDER BY d.name, s.name;

SELECT 'facilities to clear' AS what,
       p.name, f.supplier_enabled AS supplier, f.debtor_enabled AS debtor,
       f.supplier_limit, f.supplier_limit_expiry, f.discount_rate, f.fee_rate, f.debtor_limit,
       f.bank_client_id, f.bank_facility_account, f.bank_limit_id, f.bank_limit_ref_no
  FROM idc_facilities f
  JOIN participants p ON p.id = f.participant_id
 WHERE f.deleted IS NULL
 ORDER BY p.name;

-- ---------------------------------------------------------------------------
-- 2. Every invoice.
-- ---------------------------------------------------------------------------
UPDATE idc_invoices
   SET deleted = now()
 WHERE deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 3. The approval actions behind them — both legs. The debtor-confirmation
--    action is queued against the ANCHOR's participant, so this is filtered
--    on the action type, not on a client.
-- ---------------------------------------------------------------------------
UPDATE queued_actions
   SET deleted = now()
 WHERE action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION')
   AND deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 4. Supporting documents bound to invoices.
-- ---------------------------------------------------------------------------
UPDATE attachments
   SET deleted = now()
 WHERE owner_type = 'INVOICE'
   AND deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 5. The bank-side review timeline per invoice (container + its events).
--    back_office_reviews carries a NON-partial unique (resource_type,
--    resource_id); new invoices get new ids, so a soft delete is enough.
-- ---------------------------------------------------------------------------
UPDATE back_office_review_events e
   SET deleted = now()
  FROM back_office_reviews r
 WHERE e.review_id = r.id
   AND r.resource_type = 'INVOICE_DISCOUNTING'
   AND e.deleted IS NULL;

UPDATE back_office_reviews
   SET deleted = now()
 WHERE resource_type = 'INVOICE_DISCOUNTING'
   AND deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 6. Every anchor's approved-supplier list, then every corporate's facility.
--    Pack 1.2/1.3 re-enable the anchor and re-capture the list; 1.8
--    re-enables the supplier by TYPING the client id and facility account —
--    those keystrokes are what the run proves, so nothing is pre-set here.
--    The first save of each client then creates a fresh facility row.
-- ---------------------------------------------------------------------------
UPDATE idc_debtor_suppliers
   SET deleted = now()
 WHERE deleted IS NULL;

UPDATE idc_facilities
   SET deleted = now()
 WHERE deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 6b. OPTIONAL — keep ONE supplier's existing BR facility (amend, not create).
--     Use this INSTEAD of the idc_facilities UPDATE in section 6 when the run
--     re-uses a BR client id that already has a limit at the bank: it clears
--     every OTHER facility, and resets this one to all-off while keeping its
--     three bank ids.
--
--   UPDATE idc_facilities
--      SET deleted = now()
--    WHERE deleted IS NULL
--      AND participant_id <> (SELECT id FROM participants WHERE name = 'ABC Holdings' AND deleted IS NULL);
--
--   UPDATE idc_facilities
--      SET supplier_enabled = false, debtor_enabled = false,
--          supplier_limit = NULL, supplier_limit_expiry = NULL,
--          discount_rate = NULL, fee_rate = NULL, debtor_limit = NULL,
--          bank_facility_account = NULL, updated = now()
--    WHERE deleted IS NULL
--      AND participant_id = (SELECT id FROM participants WHERE name = 'ABC Holdings' AND deleted IS NULL);
--
--     With the ids kept, pack 1.8 exercises the AMEND path (NewRecord = 2),
--     not the create — say so on the pack.
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- 7. AFTER — every count must be 0, then COMMIT.
-- ---------------------------------------------------------------------------
SELECT 'live invoices (expect 0)' AS what, count(*) FROM idc_invoices WHERE deleted IS NULL
UNION ALL
SELECT 'live invoice actions (expect 0)', count(*) FROM queued_actions
 WHERE action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION') AND deleted IS NULL
UNION ALL
SELECT 'live invoice documents (expect 0)', count(*) FROM attachments
 WHERE owner_type = 'INVOICE' AND deleted IS NULL
UNION ALL
SELECT 'live invoice reviews (expect 0)', count(*) FROM back_office_reviews
 WHERE resource_type = 'INVOICE_DISCOUNTING' AND deleted IS NULL
UNION ALL
SELECT 'live approved-supplier rows (expect 0)', count(*) FROM idc_debtor_suppliers WHERE deleted IS NULL
UNION ALL
SELECT 'corporates still enabled (expect 0)', count(*) FROM idc_facilities
 WHERE deleted IS NULL
   AND (supplier_enabled OR debtor_enabled);

COMMIT;

-- ---------------------------------------------------------------------------
-- 8. After COMMIT: nothing is cached on the app side for these tables, so the
--    site reflects the reset on the next page load — no restart needed.
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- 9. ROLLBACK RECIPE (only if the old fixture is wanted back). The soft
--    deletes are undone by clearing `deleted` for rows stamped in this run —
--    substitute the timestamp the run wrote (SELECT max(deleted) FROM idc_invoices):
--
--      UPDATE idc_invoices              SET deleted = NULL WHERE deleted = '<ts>';
--      UPDATE queued_actions            SET deleted = NULL WHERE deleted = '<ts>';
--      UPDATE attachments               SET deleted = NULL WHERE deleted = '<ts>';
--      UPDATE back_office_review_events SET deleted = NULL WHERE deleted = '<ts>';
--      UPDATE back_office_reviews       SET deleted = NULL WHERE deleted = '<ts>';
--      UPDATE idc_debtor_suppliers      SET deleted = NULL WHERE deleted = '<ts>';
--      UPDATE idc_facilities            SET deleted = NULL WHERE deleted = '<ts>';
--
--    Every facility is soft-deleted, not blanked, so it comes back whole.
-- ---------------------------------------------------------------------------
