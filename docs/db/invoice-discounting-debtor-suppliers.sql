-- Invoice discounting — an anchor's approved supplier list: one live entry per (debtor, supplier)
-- ---------------------------------------------------------------------------
-- WHY: DebtorSupplierServiceImpl.add enforces "a supplier is listed once per debtor" with a
-- check-then-insert (existsByDebtorParticipantIdAndSupplierParticipantId, then save). Two credit
-- officers adding the same supplier to the same anchor at the same moment BOTH read "not listed" and
-- BOTH insert. The list then carries the supplier twice, possibly with two different suggested rates,
-- and the supplier's setup form pre-fills from whichever row happens to sort first.
--
-- This index makes the race impossible at the database. The service catches the resulting
-- constraint violation and re-raises it as the SAME "already on the debtor's approved list" refusal
-- the pre-check produces, so the officer sees one consistent message whichever path refuses them.
--
-- The WHERE clause is deliberately narrow: removal is a soft delete (deleted IS NOT NULL), and a
-- removed supplier may be listed again later — the old row must never block the new one.
--
-- DO YOU NEED TO RUN THIS? YES, on every environment — ddl-auto creates the table but cannot create
-- a partial index. Run any time after the first start on the new build (the table must exist).
--
-- Idempotent; safe to re-run.
--
-- ⚠ If the CREATE fails with "could not create unique index", duplicates already exist. Find them
-- with the query at the bottom and soft-delete all but the oldest per pair before re-running.
-- ---------------------------------------------------------------------------

CREATE UNIQUE INDEX IF NOT EXISTS debtor_suppliers_live_pair_unique
    ON debtor_suppliers (debtor_participant_id, supplier_participant_id)
    WHERE deleted IS NULL;

-- Verify (must list the index):
--   SELECT indexname, indexdef FROM pg_indexes WHERE tablename = 'debtor_suppliers';

-- Pre-existing duplicates, if the CREATE above refuses (must return 0 rows):
--   SELECT debtor_participant_id, supplier_participant_id, count(*)
--   FROM debtor_suppliers
--   WHERE deleted IS NULL
--   GROUP BY debtor_participant_id, supplier_participant_id HAVING count(*) > 1;
