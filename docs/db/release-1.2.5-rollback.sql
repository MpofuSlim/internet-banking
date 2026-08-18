-- Rollback 1.2.5 -> 1.2.2 — remove seeded rows the 1.2.2 build cannot map
-- ---------------------------------------------------------------------------
-- WHY: first boot of 1.2.5 seeds permission rows (and two new roles) whose names the 1.2.2
-- build's @Enumerated(STRING) SystemPermission enum does not contain. Permissions are
-- EAGER-loaded on login and re-read every request (SessionValidityInterceptor), so on the
-- rolled-back build any role holding one throws "No enum constant SystemPermission..." —
-- sign-in and the Roles admin screen break. queued_actions and client_feature_settings rows
-- in the new enum values break their screens the same way.
--
-- WHEN: ONLY when rolling online-banking back from 1.2.5 (or 1.2.3/1.2.4) to 1.2.2, BEFORE
-- starting the 1.2.2 build. Covers the whole 1.2.2 -> 1.2.5 jump: the resubmit pair (1.2.3)
-- plus the repair/reprocess and invoice-discounting permissions (1.2.5).
--
-- ⚠ audit_logs rows carrying the new AuditAction values are append-only and are NOT touched
-- here — audit-viewer pages containing them will error on 1.2.2. A clean rollback exists
-- only before the new features have been exercised; after that, roll FORWARD.
--
-- Idempotent; safe to re-run. Rolling forward to 1.2.5 later re-seeds everything deleted
-- here (grants excepted — re-run the grant scripts per the runbook).
-- ---------------------------------------------------------------------------

BEGIN;

-- 1. Grants first (FK order), then the permission rows themselves.
--    The new permissions are all BACK_OFFICE-category, held via roles only — client users
--    and profile-access links carry client permissions, never these — so role_permissions
--    is the only grant table involved.
DELETE FROM role_permissions rp
USING permissions p
WHERE rp.permissions_id = p.id
  AND p.name IN (
        'STP_MESSAGE_RESUBMIT_INITIATE',  'STP_MESSAGE_RESUBMIT_APPROVE',
        'STP_MESSAGE_REPAIR_INITIATE',    'STP_MESSAGE_REPAIR_APPROVE',
        'STP_MESSAGE_REPROCESS_INITIATE', 'STP_MESSAGE_REPROCESS_APPROVE',
        'INVOICE_DISCOUNTING_VIEW', 'INVOICE_DISCOUNTING_PROCESS', 'INVOICE_DISCOUNTING_APPROVE'
  );

DELETE FROM permissions
WHERE name IN (
        'STP_MESSAGE_RESUBMIT_INITIATE',  'STP_MESSAGE_RESUBMIT_APPROVE',
        'STP_MESSAGE_REPAIR_INITIATE',    'STP_MESSAGE_REPAIR_APPROVE',
        'STP_MESSAGE_REPROCESS_INITIATE', 'STP_MESSAGE_REPROCESS_APPROVE',
        'INVOICE_DISCOUNTING_VIEW', 'INVOICE_DISCOUNTING_PROCESS', 'INVOICE_DISCOUNTING_APPROVE'
  );

-- 2. The two roles new in 1.2.5. Soft delete (the @Where(deleted is null) filter hides them
--    from 1.2.2). After step 1 they hold only CORPORATES_VIEW, so even a stale reference is
--    harmless. If any staff member was assigned one, reassign them FIRST:
--      SELECT u.username, r.name FROM users u
--      JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.roles_id
--      WHERE r.name IN ('Credit Officer', 'Credit Supervisor');
UPDATE roles SET deleted = now()
WHERE name IN ('Credit Officer', 'Credit Supervisor') AND deleted IS NULL;

-- 3. queued_actions in Action values 1.2.2 does not know. These are 1.2.3+ feature requests
--    being rolled back with their feature — deleting them is the rollback (an in-flight
--    request would have to be re-raised after rolling forward again). Child approval events
--    first (queued_action_events.action_id references the parent).
DELETE FROM queued_action_events e
USING queued_actions q
WHERE e.action_id = q.id
  AND q.action IN ('STP_MESSAGE_RESUBMIT', 'STP_MESSAGE_REPAIR', 'STP_MESSAGE_REPROCESS',
                   'INVOICE_DISCOUNTING');

DELETE FROM queued_actions
WHERE action IN ('STP_MESSAGE_RESUBMIT', 'STP_MESSAGE_REPAIR', 'STP_MESSAGE_REPROCESS',
                 'INVOICE_DISCOUNTING');

-- 4. Client-feature rows for features 1.2.2 does not know (present only if ops toggled them).
DELETE FROM client_feature_settings
WHERE feature IN ('USD_CASH_REQUESTS', 'INVOICE_DISCOUNTING');

COMMIT;

-- Inert on 1.2.2, deliberately left alone: stp_message_action_requests (table unknown to
-- 1.2.2), invoices + attachment tables, the new participants columns, the §4 partial
-- unique indexes, rtgs holiday rows.

-- Verify — all four should return 0:
--   SELECT count(*) FROM permissions WHERE name LIKE 'STP_MESSAGE_RE%' OR name LIKE 'INVOICE_DISCOUNTING_%';
--   SELECT count(*) FROM roles WHERE name IN ('Credit Officer','Credit Supervisor') AND deleted IS NULL;
--   SELECT count(*) FROM queued_actions WHERE action IN ('STP_MESSAGE_RESUBMIT','STP_MESSAGE_REPAIR','STP_MESSAGE_REPROCESS','INVOICE_DISCOUNTING');
--   SELECT count(*) FROM client_feature_settings WHERE feature IN ('USD_CASH_REQUESTS','INVOICE_DISCOUNTING');
