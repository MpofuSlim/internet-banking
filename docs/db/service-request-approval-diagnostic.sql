-- ============================================================================
-- Single service-request approval diagnostic.
-- Pulls EVERYTHING needed to explain why a request is stuck on PARTIALLY_APPROVED:
-- the request, its queued action (auth type / tier), every approval event with the
-- critical status-vs-state distinction, and the tier quorum snapshot.
--
-- READ-ONLY. Replace the placeholder in EACH query below with the service request id
-- (the same id used in the URL / passed to the detail page). PostgreSQL.
--
-- What to look for in the EVENTS result (query C):
--   * status = 'APPROVED' AND state = 'COMPLETED'  -> a genuine, finalised approval
--   * status = 'APPROVED' AND state IS NULL         -> a "poison" event: an approval whose gate
--        never finished (a failed 2FA check, or a pre-fix merge-orphan save). Tell-tale: state AND
--        response_description are both null. It counts for nothing but used to block re-approval.
--   * status = 'APPROVED' AND state = 'FAILED'      -> a refused attempt (e.g. self-approval)
-- Count the COMPLETED ones and compare against what completion needs:
--   * EXTENDED  -> needs 2 COMPLETED approvals by 2 different users
--   * TIERED    -> needs the required_approvals for the action's required_tier (query D)
-- ============================================================================

-- A) The service request itself
SELECT id, reference, status, type, amount, currency,
       initiated_by, initiator_name, approved_by, rejected_by,
       response_code, response_description, created, updated
FROM service_requests
WHERE id = 'REPLACE_WITH_SERVICE_REQUEST_ID';

-- B) The queued action driving its approval (auth type + tier are the key fields)
SELECT id AS action_id, action, auth_type, status AS action_status,
       required_tier, client_id, group_id, two_factor_auth_enabled,
       resource_id, version, created, updated
FROM queued_actions
WHERE resource_id = 'REPLACE_WITH_SERVICE_REQUEST_ID'
  AND action = 'SERVICE_REQUEST';
-- (no deleted filter on purpose — show it even if soft-deleted/cancelled)

-- C) EVERY approval event on that action, in order. THIS is the decisive result.
--    deleted column included so we can see if any event was soft-removed.
SELECT e.created          AS event_time,
       e.created_by       AS approver,
       e.status           AS approval_status,   -- APPROVED / REJECTED
       e.state            AS gate_state,        -- COMPLETED / FAILED / NULL(poison)
       e.tier_level,
       e.reference,
       e.response_description,
       e.deleted
FROM queued_action_events e
JOIN queued_actions qa ON qa.id = e.action_id
WHERE qa.resource_id = 'REPLACE_WITH_SERVICE_REQUEST_ID'
  AND qa.action = 'SERVICE_REQUEST'
ORDER BY e.created;

-- D) Tier quorum snapshot (only populated for TIERED actions). Tells us how many
--    approvals the action requires at each level, captured when it was created.
SELECT q.queued_action_id, q.tier_level, q.required_approvals
FROM queued_action_tier_quorum q
JOIN queued_actions qa ON qa.id = q.queued_action_id
WHERE qa.resource_id = 'REPLACE_WITH_SERVICE_REQUEST_ID'
  AND qa.action = 'SERVICE_REQUEST'
ORDER BY q.tier_level;

-- E) Summary: completed vs poison vs failed counts for the action, at a glance.
SELECT qa.auth_type,
       qa.required_tier,
       qa.status AS action_status,
       count(*) FILTER (WHERE e.status='APPROVED' AND e.state='COMPLETED') AS completed_approvals,
       count(*) FILTER (WHERE e.status='APPROVED' AND e.state IS NULL)     AS poison_events,
       count(*) FILTER (WHERE e.state='FAILED')                            AS failed_events,
       count(*) FILTER (WHERE e.status='REJECTED')                         AS rejections
FROM queued_actions qa
LEFT JOIN queued_action_events e ON e.action_id = qa.id AND e.deleted IS NULL
WHERE qa.resource_id = 'REPLACE_WITH_SERVICE_REQUEST_ID'
  AND qa.action = 'SERVICE_REQUEST'
GROUP BY qa.auth_type, qa.required_tier, qa.status;
