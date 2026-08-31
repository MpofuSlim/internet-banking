-- Back office change requests — one in-flight request per target
-- ---------------------------------------------------------------------------
-- WHY: BackOfficeChangeRequestServiceImpl enforces "one pending request per record per operation"
-- with a check-then-insert (findFirstByTargetIdAndOperationAndStatus, then post). Two officers
-- capturing the same change to the same user, account link or client at the same moment BOTH read
-- "nothing pending" and BOTH insert. The checker is then handed two conflicting proposals for one
-- record, and whichever is approved second silently overwrites the first — on a record that decides
-- who may move a client's money.
--
-- The OPERATION is part of the key, not just the record. Several operations target the client id
-- itself (details, status, convert-to-individual, delete-an-individual), so a key on the record
-- alone would let a routine details edit sitting in the queue block an urgent deactivation of the
-- same client — the one change nobody can afford to have queued behind another. A change to the
-- same record by a DIFFERENT operation is still caught when it is applied, by the before-snapshot
-- comparison, which is the check that actually prevents overwriting somebody else's work.
--
-- This index makes the race impossible at the database. The service catches the resulting
-- constraint violation and re-raises it as the SAME "there is already a pending request" refusal the
-- pre-check produces, so the maker sees one consistent message whichever path refuses them.
--
-- The WHERE clause is deliberately narrow: only PENDING_AUTHORIZATION rows are constrained, so a
-- record may be changed again and again over its life (each earlier request sitting at
-- APPROVED / REJECTED / CANCELLED / FAILED / COMPLETED), and a soft-deleted row never blocks a fresh
-- request. Requests that CREATE something have no target yet and carry a NULL target_id, which a
-- unique index never constrains — several new users may be captured for one client at once, which is
-- exactly how onboarding works.
--
-- DO YOU NEED TO RUN THIS? YES, on every environment — ddl-auto creates the table but cannot create
-- a partial index. Run any time after the first start on the new build.
--
-- Idempotent; safe to re-run.
--
-- ⚠ If the CREATE fails with "could not create unique index", duplicates already exist. Find them
-- with the query at the bottom and cancel all but the oldest per record and operation before
-- re-running.
-- ---------------------------------------------------------------------------

CREATE UNIQUE INDEX IF NOT EXISTS back_office_change_requests_pending_unique
    ON back_office_change_requests (target_id, operation)
    WHERE status = 'PENDING_AUTHORIZATION' AND deleted IS NULL;

-- Verify (must list the index):
--   SELECT indexname, indexdef FROM pg_indexes
--   WHERE tablename = 'back_office_change_requests';

-- Pre-existing duplicates, if the CREATE above refuses (must return 0 rows):
--   SELECT target_id, operation, count(*)
--   FROM back_office_change_requests
--   WHERE status = 'PENDING_AUTHORIZATION' AND deleted IS NULL AND target_id IS NOT NULL
--   GROUP BY target_id, operation HAVING count(*) > 1;
