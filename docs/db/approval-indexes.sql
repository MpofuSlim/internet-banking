-- ============================================================================
-- Approval-engine indexes — close two unindexed hot paths on the queued-action
-- tables. Backs both the live app and the incident diagnostic/cleanup scripts.
--
--   1. queued_action_events(action_id) — events are loaded by their parent action
--      on EVERY approval and detail load (the @OneToMany FK) and joined/self-joined
--      in the diagnostics. The table had NO indexes at all.
--   2. queued_actions(resource_id, client_id) — getActionByResource(resourceId,
--      clientId) runs on every approval + detail load; resource_id was unindexed.
--
-- Run this BEFORE deploying the build that adds the matching @Index annotations.
-- The index NAMES match the entity annotations, so once these exist Hibernate's
-- ddl-auto sees them and does NOT try to build them itself (a non-concurrent
-- CREATE INDEX at boot would lock the table during the deploy).
--
-- CONCURRENTLY = no write-blocking lock while the index builds — safe on a live
-- DB. NOTE: CREATE INDEX CONCURRENTLY cannot run inside a transaction block; run
-- each statement on its own (most clients do this by default — disable any
-- "wrap in transaction" / autocommit-off option for this script). PostgreSQL.
-- ============================================================================

CREATE INDEX CONCURRENTLY IF NOT EXISTS queued_action_event_action_id_index
    ON queued_action_events (action_id);

CREATE INDEX CONCURRENTLY IF NOT EXISTS queued_action_resource_id_index
    ON queued_actions (resource_id, client_id);

-- Verify both built successfully (indisvalid = true). A CONCURRENTLY build that
-- fails leaves an INVALID index that must be dropped and rebuilt.
SELECT i.relname AS index_name, idx.indisvalid AS is_valid
FROM pg_class i
JOIN pg_index idx ON idx.indexrelid = i.oid
WHERE i.relname IN ('queued_action_event_action_id_index', 'queued_action_resource_id_index');
