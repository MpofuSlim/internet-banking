-- ============================================================================
-- Stuck-approval diagnostic — requests locked on PARTIALLY_APPROVED by the
-- "poison event" bug (fixed in AuthorizationServiceImpl.findUserPriorEvent).
--
-- Background: an approval event is persisted as APPROVED *before* the one-time
-- code is checked. A wrong/expired code threw a checked exception that COMMITTED
-- (jakarta @Transactional), leaving an APPROVED event with no COMPLETED state — a
-- "poison" event. It never counted toward finalising the request, yet it locked
-- that approver out of trying again, so the request could sit unfinalised forever.
--
-- These queries are READ-ONLY. They identify affected records so the right people
-- can be asked to re-approve once the fix is deployed. Run as-is; nothing is
-- mutated. Do NOT force-complete these in SQL — re-approval through the app is
-- what actually sends the payment and notifies stakeholders.
--
-- Run order: deploy the fix FIRST, then use these to chase the re-approvals.
-- ============================================================================

-- 1) ALL action types affected (service requests, transfers, batches, beneficiaries,
--    standing orders). One row per stuck action, naming the locked-out approver.
SELECT qa.id              AS action_id,
       qa.action,
       qa.client_id,
       qa.status          AS action_status,
       qa.auth_type,
       qa.resource_id,
       poison.created_by  AS locked_out_user,
       poison.created     AS failed_attempt_at,
       (SELECT count(*) FROM queued_action_events ce
         WHERE ce.action_id = qa.id AND ce.deleted IS NULL
           AND ce.status = 'APPROVED' AND ce.state = 'COMPLETED') AS genuine_approvals
FROM queued_actions qa
JOIN queued_action_events poison
  ON poison.action_id = qa.id
 AND poison.deleted IS NULL
 AND poison.status = 'APPROVED'
 AND poison.state IS NULL                       -- the poison marker (APPROVED but never COMPLETED)
WHERE qa.deleted IS NULL
  AND qa.status IN ('PARTIALLY_APPROVED', 'PENDING')   -- not yet finalised
ORDER BY qa.created;

-- 2) The service payment requests specifically (the reported symptom), with the
--    client-facing reference so support can match them to the complaint.
SELECT sr.reference,
       sr.id              AS service_request_id,
       sr.status,
       sr.amount,
       sr.currency,
       sr.initiator_name,
       sr.created,
       poison.created_by  AS locked_out_approver
FROM service_requests sr
JOIN queued_actions qa
  ON qa.resource_id = sr.id
 AND qa.action = 'SERVICE_REQUEST'
 AND qa.deleted IS NULL
JOIN queued_action_events poison
  ON poison.action_id = qa.id
 AND poison.deleted IS NULL
 AND poison.status = 'APPROVED'
 AND poison.state IS NULL
WHERE sr.deleted IS NULL
  AND sr.status = 'PARTIALLY_APPROVED'
ORDER BY sr.created;

-- 3) (Optional) Headcount per action type, to size the clean-up effort.
SELECT qa.action, count(DISTINCT qa.id) AS stuck_count
FROM queued_actions qa
JOIN queued_action_events poison
  ON poison.action_id = qa.id
 AND poison.deleted IS NULL
 AND poison.status = 'APPROVED'
 AND poison.state IS NULL
WHERE qa.deleted IS NULL
  AND qa.status IN ('PARTIALLY_APPROVED', 'PENDING')
GROUP BY qa.action
ORDER BY stuck_count DESC;
