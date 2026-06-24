-- ============================================================================
-- POST-DEPLOY 2/5 — TRANSACTIONS (transfers)
-- Self-contained; scoped to ONE table. Sections in order: A worklist (read-only)
-- -> B preview (read-only) -> C apply (transaction) -> D verify. See 1-service-requests.sql
-- for the full explanation of "poison" events and why the cleanup is safe. PostgreSQL.
-- ============================================================================


-- A) WORKLIST (read-only) — stuck transfers + the locked-out approver.
SELECT t.reference,
       t.id               AS transaction_id,
       t.status,
       t.amount,
       t.currency,
       t.initiator_name,
       t.beneficiary_name,
       t.created,
       coalesce(u.first_name,'') || ' ' || coalesce(u.last_name,'') AS locked_out_approver,
       poison.created_by  AS locked_out_user_id
FROM transactions t
JOIN queued_actions qa
  ON qa.resource_id = t.id AND qa.action = 'TRANSACTION' AND qa.deleted IS NULL
JOIN queued_action_events poison
  ON poison.action_id = qa.id AND poison.deleted IS NULL
 AND poison.status = 'APPROVED' AND poison.state IS NULL
 AND NOT EXISTS (SELECT 1 FROM queued_action_events c
                 WHERE c.action_id = poison.action_id AND c.created_by = poison.created_by
                   AND c.deleted IS NULL AND c.status = 'APPROVED' AND c.state = 'COMPLETED')
JOIN users u ON u.id = poison.created_by
WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED'
ORDER BY t.created;


-- B) DISPLAY CLEANUP — PREVIEW (read-only).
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
SELECT t.reference, t.id AS transaction_id, t.approved_by AS current_approved_by,
       array_to_string(array(
           SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
           WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
       ), ';') AS new_approved_by
FROM transactions t
JOIN queued_actions qa ON qa.resource_id = t.id AND qa.action='TRANSACTION'
WHERE t.deleted IS NULL AND t.status = 'PARTIALLY_APPROVED' AND coalesce(t.approved_by,'') <> ''
  AND qa.id IN (SELECT action_id FROM poison)
  AND t.approved_by IS DISTINCT FROM array_to_string(array(
        SELECT tok FROM unnest(string_to_array(t.approved_by, ';')) AS tok
        WHERE btrim(tok) NOT IN (SELECT full_name FROM poison p WHERE p.action_id = qa.id)
    ), ';')
ORDER BY t.created;


-- C) APPLY (inside a transaction; review row count vs B, then COMMIT):
--      BEGIN;  <UPDATE below>  COMMIT;   -- or ROLLBACK;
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


-- D) VERIFY — re-run section B; expect ZERO rows. Then work section A: each
-- locked_out_approver re-approves in the app to finalise.
