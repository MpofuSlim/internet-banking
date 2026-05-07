-- Postgres-specific schema migrations that JPA annotations cannot express.
-- Currently NOT auto-applied. To enable on startup, add to application.yaml:
--
--   spring:
--     sql:
--       init:
--         mode: always
--     jpa:
--       defer-datasource-initialization: true
--
-- Without those flags, this file is dormant — apply contents manually per
-- environment (dev, UAT, prod) when bringing up a new deployment, or when
-- making schema changes that need to ship alongside code.
--
-- Each block must be idempotent: guard with IF NOT EXISTS or DO blocks that
-- detect the desired end state and skip when already applied. Spring runs
-- this on every startup once the flags above are set.

-- credentials.username partial unique index.
-- Required because:
--   1. Credentials use soft delete (deleted IS NOT NULL marks removed rows).
--   2. JPA @Index cannot express partial indexes (WHERE deleted IS NULL),
--      so Credential.java has @Index without unique = true and relies on
--      this DDL for the uniqueness rule.
--   3. Without the partial index, soft-deleted rows occupy the username
--      slot forever and recreating a deleted user fails with a duplicate
--      key violation.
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
