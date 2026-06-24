-- ============================================================================
-- POST-DEPLOY 1/5 — SERVICE REQUESTS (cash instructions)
-- Run this first: it's the reported case. Self-contained; scoped to ONE table.
--
-- Run the sections in order:
--   A) WORKLIST   (read-only) — stuck requests + who is locked out (who to contact)
--   B) PREVIEW    (read-only) — what the display cleanup will change
--   C) APPLY      (transaction) — strip poisoned names from approved_by
--   D) VERIFY     (read-only) — re-run B; expect zero rows
--
-- "Poison" = an approval that never completed: status='APPROVED', state IS NULL,
-- with no COMPLETED approval by the same user on the same action. It does not
-- count toward the quorum and (pre-fix) locked that approver out. PostgreSQL.
-- Display cleanup is SAFE: approved_by is display-only; name match is fail-safe
-- (a non-match strips nothing); idempotent. It does NOT finalise anything —
-- finalisation is the locked-out approver re-approving in the app.
-- ============================================================================


-- ----------------------------------------------------------------------------
-- A) WORKLIST (read-only) — each stuck service request + the locked-out approver.
-- ----------------------------------------------------------------------------
SELECT sr.reference,
       sr.id              AS service_request_id,
       sr.status,
       sr.amount,
       sr.currency,
       sr.initiator_name,
       sr.created,
       coalesce(u.first_name,'') || ' ' || coalesce(u.last_name,'') AS locked_out_approver,
       poison.created_by  AS locked_out_user_id
FROM service_requests sr
JOIN queued_actions qa
  ON qa.resource_id = sr.id AND qa.action = 'SERVICE_REQUEST' AND qa.deleted IS NULL
JOIN queued_action_events poison
  ON poison.action_id = qa.id AND poison.deleted IS NULL
 AND poison.status = 'APPROVED' AND poison.state IS NULL
 AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                 WHERE c.action_id = poison.action_id AND c.created_by = poison.created_by
                   AND c.deleted IS NULL AND c.status = 'APPROVED' AND c.state = 'COMPLETED')
JOIN users u ON u.id = poison.created_by
WHERE sr.deleted IS NULL AND sr.status = 'PARTIALLY_APPROVED'
ORDER BY sr.created;


-- ----------------------------------------------------------------------------
-- B) DISPLAY CLEANUP — PREVIEW (read-only). Confirm new_approved_by drops the
-- poisoned name and keeps genuine approver(s) unchanged. If new = current, the
-- name didn't match getFullName() (fail-safe) — nothing will be touched there.
-- ----------------------------------------------------------------------------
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
SELECT sr.reference, sr.id AS service_request_id, sr.approved_by AS current_approved_by,
       array_to_string(array(
           SELECT tok FROM unnest(string_to_array(sr.approved_by, ';')) AS tok
           WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
       ), ';') AS new_approved_by
FROM service_requests sr
JOIN queued_actions qa ON qa.resource_id = sr.id AND qa.action='SERVICE_REQUEST'
WHERE sr.deleted IS NULL AND sr.status = 'PARTIALLY_APPROVED' AND coalesce(sr.approved_by,'') <> ''
  AND qa.id IN (SELECT action_id FROM poison)
  AND sr.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(sr.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
ORDER BY sr.created;


-- ----------------------------------------------------------------------------
-- C) APPLY (run inside a transaction; review the row count vs B, then COMMIT):
--      BEGIN;
--        <the UPDATE below>
--      COMMIT;   -- or ROLLBACK;
-- ----------------------------------------------------------------------------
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
UPDATE service_requests sr
SET approved_by = array_to_string(array(
        SELECT tok FROM unnest(string_to_array(sr.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
FROM queued_actions qa
WHERE qa.resource_id = sr.id AND qa.action='SERVICE_REQUEST'
  AND qa.id IN (SELECT action_id FROM poison)
  AND sr.deleted IS NULL AND sr.status = 'PARTIALLY_APPROVED' AND coalesce(sr.approved_by,'') <> ''
  AND sr.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(sr.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';');


-- ----------------------------------------------------------------------------
-- D) VERIFY — re-run section B. Expect ZERO rows (all poisoned names stripped).
-- Then work section A's list: each locked_out_approver re-approves in the app
-- to finalise the request (only that runs the actual processing).
-- ----------------------------------------------------------------------------
