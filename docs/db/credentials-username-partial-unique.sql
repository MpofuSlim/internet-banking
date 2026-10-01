-- ============================================================================
-- credentials.username — partial unique index (live rows only)
--
-- The ONLY written record of this DDL. It used to ride in the invoice-discounting
-- constraints script (which is gone); before that, in a schema.sql applied in dev
-- only and then deleted (commit 96b446a).
--
-- WHY: credentials soft-delete. Without a WHERE clause, a soft-deleted row keeps
-- the username slot for ever and recreating that user fails with a duplicate-key
-- violation. JPA @Index cannot express WHERE, so Credential.java declares the
-- index NON-unique and relies on this DDL for the uniqueness rule.
--
-- ⛔ This is NOT the case-insensitive rule, and a lower(username) UNIQUE index
-- must NEVER be added — case-variant usernames exist in production.
--
-- Idempotent: rebuilds only when the index is missing or lacks the WHERE clause.
-- ============================================================================

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_indexes
        WHERE schemaname = current_schema()
          AND indexname = 'credentials_username_index'
          AND indexdef ILIKE '%WHERE (deleted IS NULL)%'
    ) THEN
        ALTER TABLE credentials DROP CONSTRAINT IF EXISTS credentials_username_index;
        DROP INDEX IF EXISTS credentials_username_index;
        CREATE UNIQUE INDEX credentials_username_index
            ON credentials (username) WHERE deleted IS NULL;
    END IF;
END$$;

-- VERIFY — expect one row whose indexdef reads UNIQUE … WHERE (deleted IS NULL):
--   SELECT indexname, indexdef FROM pg_indexes WHERE indexname = 'credentials_username_index';
