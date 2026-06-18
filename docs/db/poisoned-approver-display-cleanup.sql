-- ============================================================================
-- "Approved By" display cleanup — strip poisoned approvers from approved_by.
--
-- WHY: when an approval was recorded but never completed (a "poison" event:
-- status='APPROVED', state IS NULL — from the pre-fix merge-orphan save), the
-- approver's name was still appended to the resource's approved_by display list.
-- So the UI shows that person as "Approved ✓" while the request sits on
-- PARTIALLY_APPROVED, which is confusing and makes "please approve again" look
-- wrong. This script removes ONLY the names of approvers whose approval on that
-- action never completed, so the page honestly shows the approvals that count.
--
-- SAFE because:
--   * approved_by is DISPLAY-ONLY — the approval engine decides off the events,
--     never off this string. Editing it cannot affect money, status or quorum.
--   * It strips a name ONLY if that user has a state=NULL approval AND NO
--     COMPLETED approval on the same action (so a later genuine re-approval is
--     never removed).
--   * Name match is fail-safe: the name is recomputed to match getFullName()
--     exactly (capitalize first letter of first+last). If it doesn't match a
--     stored token, NOTHING is removed (the preview shows new = current). It can
--     never corrupt a genuine approver's entry — worst case it no-ops.
--   * The UPDATE only touches rows where the value actually changes (idempotent;
--     safe to re-run). When the poisoned approver later re-approves, their name
--     returns — this time backed by a real COMPLETED approval.
--
-- ORDER: deploy the findUserPriorEvent fix, run STEP 1 (preview), eyeball it, then
-- run STEP 2 inside a transaction and COMMIT only if the counts/values look right.
-- PostgreSQL. READ-ONLY until STEP 2.
-- ============================================================================


-- ----------------------------------------------------------------------------
-- STEP 1 — PREVIEW (read-only). Confirm new_approved_by drops the poisoned
-- name(s) and keeps the genuine approver(s) byte-for-byte. If new = current for a
-- row, the name didn't match getFullName() — check that user's first/last name.
-- ----------------------------------------------------------------------------
WITH poison AS (
    -- users whose approval on an action never completed (poison only, no COMPLETED)
    SELECT DISTINCT ev.action_id,
           btrim(coalesce(upper(left(u.first_name,1)) || substr(u.first_name,2), '')
                 || ' ' ||
                 coalesce(upper(left(u.last_name,1)) || substr(u.last_name,2), '')) AS full_name
    FROM queued_action_events ev
    JOIN users u ON u.id = ev.created_by
    WHERE ev.deleted IS NULL
      AND ev.status = 'APPROVED'
      AND ev.state IS NULL
      AND NOT EXISTS (
          SELECT 1 FROM queued_action_events c
          WHERE c.action_id = ev.action_id
            AND c.created_by = ev.created_by
            AND c.deleted IS NULL
            AND c.status = 'APPROVED'
            AND c.state = 'COMPLETED')
)
SELECT source, record_id, status, current_approved_by, new_approved_by
FROM (
    SELECT 'service_requests' AS source, t.id AS record_id, t.status::text AS status,
           t.approved_by AS current_approved_by,
           array_to_string(array(
               SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
               WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
           ), ';') AS new_approved_by
    FROM service_requests t
    JOIN queued_actions qa ON qa.resource_id = t.id AND qa.action = 'SERVICE_REQUEST'
    WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> '' AND qa.id IN (SELECT action_id FROM poison)

    UNION ALL
    SELECT 'transactions', t.id, t.status::text, t.approved_by,
           array_to_string(array(
               SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
               WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
           ), ';')
    FROM transactions t
    JOIN queued_actions qa ON qa.resource_id = t.id AND qa.action = 'TRANSACTION'
    WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> '' AND qa.id IN (SELECT action_id FROM poison)

    UNION ALL
    SELECT 'batches', t.id, t.status::text, t.approved_by,
           array_to_string(array(
               SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
               WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
           ), ';')
    FROM batches t
    JOIN queued_actions qa ON qa.resource_id = t.id AND qa.action = 'BATCH_PAYMENT'
    WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> '' AND qa.id IN (SELECT action_id FROM poison)

    UNION ALL
    SELECT 'beneficiaries', t.id, t.status::text, t.approved_by,
           array_to_string(array(
               SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
               WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
           ), ';')
    FROM beneficiaries t
    JOIN queued_actions qa ON qa.resource_id = t.id AND qa.action = 'ADD_BENEFICIARY'
    WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> '' AND qa.id IN (SELECT action_id FROM poison)

    UNION ALL
    SELECT 'standing_orders', t.id, t.status::text, t.approved_by,
           array_to_string(array(
               SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
               WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
           ), ';')
    FROM standing_orders t
    JOIN queued_actions qa ON qa.resource_id = t.id AND qa.action = 'STANDING_ORDER'
    WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> '' AND qa.id IN (SELECT action_id FROM poison)
) preview
WHERE current_approved_by IS DISTINCT FROM new_approved_by   -- only rows that would change
ORDER BY source, record_id;


-- ----------------------------------------------------------------------------
-- STEP 2 — APPLY. Run inside a transaction. Review the row counts each UPDATE
-- reports against STEP 1, then COMMIT. ROLLBACK if anything looks off.
--
--   BEGIN;
--     <the five UPDATEs below>
--   -- check the reported row counts, then:
--   COMMIT;   -- or ROLLBACK;
--
-- Each UPDATE repeats the same `poison` CTE (a CTE is scoped to one statement)
-- and only writes rows whose value actually changes (IS DISTINCT FROM), so it is
-- idempotent and re-runnable.
-- ----------------------------------------------------------------------------

-- service_requests
WITH poison AS (
    SELECT DISTINCT ev.action_id,
           btrim(coalesce(upper(left(u.first_name,1)) || substr(u.first_name,2), '') || ' ' ||
                 coalesce(upper(left(u.last_name,1)) || substr(u.last_name,2), '')) AS full_name
    FROM queued_action_events ev JOIN users u ON u.id = ev.created_by
    WHERE ev.deleted IS NULL AND ev.status='APPROVED' AND ev.state IS NULL
      AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                      WHERE c.action_id=ev.action_id AND c.created_by=ev.created_by
                        AND c.deleted IS NULL AND c.status='APPROVED' AND c.state='COMPLETED')
)
UPDATE service_requests t
SET approved_by = array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
FROM queued_actions qa
WHERE qa.resource_id = t.id AND qa.action='SERVICE_REQUEST'
  AND qa.id IN (SELECT action_id FROM poison)
  AND t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> ''
  AND t.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';');

-- transactions
WITH poison AS (
    SELECT DISTINCT ev.action_id,
           btrim(coalesce(upper(left(u.first_name,1)) || substr(u.first_name,2), '') || ' ' ||
                 coalesce(upper(left(u.last_name,1)) || substr(u.last_name,2), '')) AS full_name
    FROM queued_action_events ev JOIN users u ON u.id = ev.created_by
    WHERE ev.deleted IS NULL AND ev.status='APPROVED' AND ev.state IS NULL
      AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                      WHERE c.action_id=ev.action_id AND c.created_by=ev.created_by
                        AND c.deleted IS NULL AND c.status='APPROVED' AND c.state='COMPLETED')
)
UPDATE transactions t
SET approved_by = array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
FROM queued_actions qa
WHERE qa.resource_id = t.id AND qa.action='TRANSACTION'
  AND qa.id IN (SELECT action_id FROM poison)
  AND t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> ''
  AND t.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';');

-- batches
WITH poison AS (
    SELECT DISTINCT ev.action_id,
           btrim(coalesce(upper(left(u.first_name,1)) || substr(u.first_name,2), '') || ' ' ||
                 coalesce(upper(left(u.last_name,1)) || substr(u.last_name,2), '')) AS full_name
    FROM queued_action_events ev JOIN users u ON u.id = ev.created_by
    WHERE ev.deleted IS NULL AND ev.status='APPROVED' AND ev.state IS NULL
      AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                      WHERE c.action_id=ev.action_id AND c.created_by=ev.created_by
                        AND c.deleted IS NULL AND c.status='APPROVED' AND c.state='COMPLETED')
)
UPDATE batches t
SET approved_by = array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
FROM queued_actions qa
WHERE qa.resource_id = t.id AND qa.action='BATCH_PAYMENT'
  AND qa.id IN (SELECT action_id FROM poison)
  AND t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> ''
  AND t.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';');

-- beneficiaries
WITH poison AS (
    SELECT DISTINCT ev.action_id,
           btrim(coalesce(upper(left(u.first_name,1)) || substr(u.first_name,2), '') || ' ' ||
                 coalesce(upper(left(u.last_name,1)) || substr(u.last_name,2), '')) AS full_name
    FROM queued_action_events ev JOIN users u ON u.id = ev.created_by
    WHERE ev.deleted IS NULL AND ev.status='APPROVED' AND ev.state IS NULL
      AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                      WHERE c.action_id=ev.action_id AND c.created_by=ev.created_by
                        AND c.deleted IS NULL AND c.status='APPROVED' AND c.state='COMPLETED')
)
UPDATE beneficiaries t
SET approved_by = array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
FROM queued_actions qa
WHERE qa.resource_id = t.id AND qa.action='ADD_BENEFICIARY'
  AND qa.id IN (SELECT action_id FROM poison)
  AND t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> ''
  AND t.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';');

-- standing_orders
WITH poison AS (
    SELECT DISTINCT ev.action_id,
           btrim(coalesce(upper(left(u.first_name,1)) || substr(u.first_name,2), '') || ' ' ||
                 coalesce(upper(left(u.last_name,1)) || substr(u.last_name,2), '')) AS full_name
    FROM queued_action_events ev JOIN users u ON u.id = ev.created_by
    WHERE ev.deleted IS NULL AND ev.status='APPROVED' AND ev.state IS NULL
      AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                      WHERE c.action_id=ev.action_id AND c.created_by=ev.created_by
                        AND c.deleted IS NULL AND c.status='APPROVED' AND c.state='COMPLETED')
)
UPDATE standing_orders t
SET approved_by = array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
FROM queued_actions qa
WHERE qa.resource_id = t.id AND qa.action='STANDING_ORDER'
  AND qa.id IN (SELECT action_id FROM poison)
  AND t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> ''
  AND t.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';');

-- ----------------------------------------------------------------------------
-- STEP 3 — VERIFY (read-only). Re-run STEP 1's preview: it should now return
-- ZERO rows (every poisoned name has been stripped; nothing left to change).
-- ----------------------------------------------------------------------------
