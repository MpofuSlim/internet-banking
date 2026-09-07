-- ============================================================================================
-- DEV ONLY — backfill initiator_name on client change requests captured before the column existed
-- ============================================================================================
-- Rows captured on the shared dev database before 2026-09-04 evening predate the
-- back_office_change_requests.initiator_name column. The screens still show who captured them
-- (the DTO falls back to a live user lookup), but the queue's free-text search reads the column,
-- so those rows cannot be found by staff name — "Fari" returns nothing on a pending row that
-- plainly says "Initiated by Fari Retail Teller".
--
-- Production never has such rows: the feature ships dark and no build without the column was
-- ever deployed there, so this is not a release step. Run it once against dev (or delete the
-- rows) so QA of the search is not fooled by history.
--
-- Idempotent: only rows still missing the name are touched.

-- STEP 0 — what will change
SELECT r.id, r.operation, r.client_name, r.display_name, r.status, r.created, r.created_by,
       trim(concat_ws(' ', u.first_name, u.last_name)) AS backfill_name
FROM back_office_change_requests r
LEFT JOIN users u ON u.id = r.created_by
WHERE r.initiator_name IS NULL
ORDER BY r.created;

-- STEP 1 — backfill from the maker's user record
-- BEGIN;
-- UPDATE back_office_change_requests r
-- SET initiator_name = trim(concat_ws(' ', u.first_name, u.last_name))
-- FROM users u
-- WHERE u.id = r.created_by
--   AND r.initiator_name IS NULL
--   AND trim(concat_ws(' ', u.first_name, u.last_name)) <> '';
-- COMMIT;

-- STEP 2 — verify: expect zero rows whose maker still exists
SELECT count(*) AS still_unnamed
FROM back_office_change_requests r
JOIN users u ON u.id = r.created_by
WHERE r.initiator_name IS NULL;
