-- ============================================================================
-- Transaction search — pg_trgm GIN indexes (P2-J)
--
-- The client + back-office transaction search is ONE box matched across five
-- columns with LOWER(col) LIKE LOWER('%term%'):
--     reference, narration, beneficiary_account, beneficiary_name, beneficiary_bank_name
-- A leading-wildcard LIKE cannot use a btree, so the old default btrees on these
-- columns (transaction_reference_index, transaction_narration_index,
-- transaction_beneficiary_account_index, transaction_beneficiary_name_index,
-- transaction_beneficiary_bank_name_index) never served the search — they were
-- pure write-amplification. Verified: nothing else queries these columns by
-- equality / prefix / ORDER BY / join. (sourceAccount is NOT a search column and
-- keeps its btree.)
--
-- Fix: pg_trgm GIN indexes on LOWER(col). A trigram GIN DOES serve LIKE '%term%',
-- so the OR'd search becomes a BitmapOr of index scans instead of a 5x seq scan.
-- Indexing LOWER(col) (not the raw column) matches the query's LOWER(col) LIKE ...
-- so the planner can use it. The whole OR must be index-serviceable, so ALL FIVE
-- columns get a trigram index (skipping any one drops the query back to a seq scan).
--
-- ORDER: create the new GIN indexes FIRST (search is never worse mid-migration),
-- then drop the redundant btrees.
--
-- REQUIREMENTS / GOTCHAS:
--   * CREATE EXTENSION pg_trgm needs superuser / rds_superuser. Idempotent.
--   * CREATE INDEX CONCURRENTLY cannot run inside a transaction block — run each
--     statement on its own (disable any "wrap script in a transaction" option).
--   * A CONCURRENTLY build that fails leaves an INVALID index — the final SELECT
--     flags that; drop and rebuild any index with is_valid = false.
--   * The matching @Index annotations were removed from Transaction.java, so on a
--     FRESH db Hibernate ddl-auto no longer creates the btrees; run this script to
--     add the trigram indexes there too.
--
-- Run BEFORE or WITH the deploy of the build that drops the btree @Index
-- annotations. Confirm with the reporting owner that no external BI/DBA query
-- relies on the old btrees before dropping them. PostgreSQL only.
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- 1. New trigram GIN indexes on LOWER(col) — serve the LOWER(col) LIKE '%term%' search.
CREATE INDEX CONCURRENTLY IF NOT EXISTS transaction_reference_trgm_index
    ON transactions USING gin (LOWER(reference) gin_trgm_ops);

CREATE INDEX CONCURRENTLY IF NOT EXISTS transaction_narration_trgm_index
    ON transactions USING gin (LOWER(narration) gin_trgm_ops);

CREATE INDEX CONCURRENTLY IF NOT EXISTS transaction_beneficiary_account_trgm_index
    ON transactions USING gin (LOWER(beneficiary_account) gin_trgm_ops);

CREATE INDEX CONCURRENTLY IF NOT EXISTS transaction_beneficiary_name_trgm_index
    ON transactions USING gin (LOWER(beneficiary_name) gin_trgm_ops);

CREATE INDEX CONCURRENTLY IF NOT EXISTS transaction_beneficiary_bank_name_trgm_index
    ON transactions USING gin (LOWER(beneficiary_bank_name) gin_trgm_ops);

-- 2. Drop the redundant default btrees (only after the trigram indexes above are valid).
--    DROP INDEX CONCURRENTLY also cannot run inside a transaction block.
DROP INDEX CONCURRENTLY IF EXISTS transaction_reference_index;
DROP INDEX CONCURRENTLY IF EXISTS transaction_narration_index;
DROP INDEX CONCURRENTLY IF EXISTS transaction_beneficiary_account_index;
DROP INDEX CONCURRENTLY IF EXISTS transaction_beneficiary_name_index;
DROP INDEX CONCURRENTLY IF EXISTS transaction_beneficiary_bank_name_index;

-- 2b. Refresh planner stats so it costs the new trigram path with up-to-date selectivity
--     (GIN-trigram estimates are rough, but stale stats make it worse). Own statement, not CONCURRENTLY.
ANALYZE transactions;

-- 3. Verify the trigram indexes built valid (indisvalid = true). Rebuild any that are false.
SELECT i.relname AS index_name, idx.indisvalid AS is_valid
FROM pg_class i
JOIN pg_index idx ON idx.indexrelid = i.oid
WHERE i.relname IN (
    'transaction_reference_trgm_index',
    'transaction_narration_trgm_index',
    'transaction_beneficiary_account_trgm_index',
    'transaction_beneficiary_name_trgm_index',
    'transaction_beneficiary_bank_name_trgm_index'
);

-- 4. Sanity — confirm the search now uses a bitmap index scan, not a seq scan:
-- EXPLAIN (ANALYZE, BUFFERS)
-- SELECT * FROM transactions
-- WHERE deleted IS NULL AND client_id = '<a-participant-id>'
--   AND (LOWER(reference) LIKE LOWER('%test%') ESCAPE '\'
--     OR LOWER(narration) LIKE LOWER('%test%') ESCAPE '\'
--     OR LOWER(beneficiary_account) LIKE LOWER('%test%') ESCAPE '\'
--     OR LOWER(beneficiary_name) LIKE LOWER('%test%') ESCAPE '\'
--     OR LOWER(beneficiary_bank_name) LIKE LOWER('%test%') ESCAPE '\');
