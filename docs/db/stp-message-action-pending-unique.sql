-- STP message actions — one in-flight request per SWIFT message
-- ---------------------------------------------------------------------------
-- WHY: BackOfficeStpMessageActionServiceImpl.requestResubmit enforces "one pending action per
-- message" with a check-then-insert (findFirstBySwiftMessageIdAndStatus, then post). Two operations
-- officers raising a resubmit on the same message at the same moment BOTH read "nothing pending"
-- and BOTH insert. The result is two PENDING_AUTHORIZATION rows on one payment: approvers get
-- duplicate emails, and the second approval lands FAILED after the first has already instructed
-- trustlink — a coordination mess on a live payment, which is exactly what the guard exists to stop.
--
-- This index makes the race impossible at the database. The service catches the resulting
-- constraint violation and re-raises it as the SAME "There is already a pending action on this
-- message" ValidationException the pre-check produces, so the maker sees one consistent message
-- whichever path refuses them.
--
-- The WHERE clause is deliberately narrow: only PENDING_AUTHORIZATION rows are constrained, so a
-- message may be resubmitted again and again over its life (each earlier request sitting at
-- APPROVED / REJECTED / CANCELLED / FAILED / COMPLETED), and a soft-deleted row never blocks a
-- fresh request.
--
-- DO YOU NEED TO RUN THIS? YES, on every environment — ddl-auto creates the table but cannot
-- create a partial index. Run any time after the first start on the new build.
--
-- Idempotent; safe to re-run.
--
-- ⚠ If the CREATE fails with "could not create unique index", duplicates already exist. Find them
-- with the query at the bottom and cancel all but the oldest per message before re-running.
-- ---------------------------------------------------------------------------

CREATE UNIQUE INDEX IF NOT EXISTS stp_message_action_requests_pending_unique
    ON stp_message_action_requests (swift_message_id)
    WHERE status = 'PENDING_AUTHORIZATION' AND deleted IS NULL;

-- Verify (must list the index):
--   SELECT indexname, indexdef FROM pg_indexes
--   WHERE tablename = 'stp_message_action_requests';

-- Pre-existing duplicates, if the CREATE above refuses (must return 0 rows):
--   SELECT swift_message_id, count(*)
--   FROM stp_message_action_requests
--   WHERE status = 'PENDING_AUTHORIZATION' AND deleted IS NULL
--   GROUP BY swift_message_id HAVING count(*) > 1;
