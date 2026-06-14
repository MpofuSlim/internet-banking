-- Telegraphic Transfer — enum CHECK-constraint migration
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
-- @Enumerated(EnumType.STRING) columns get a CHECK (col IN (...)) at table-creation
-- time. ddl-auto=update ADDS/WIDENS columns but NEVER regenerates a CHECK constraint,
-- so newly added enum values are rejected at runtime ("violates check constraint
-- <table>_<col>_check"), which the rollback chain can surface as a misleading 405.
--
-- This feature adds:
--   * ExtendedType.TELEGRAPHIC                       -> transactions.extended_type
--   * SystemPermission.ROLE_BACK_OFFICE_TT_OFFICER   -> permissions.name
--   * SystemPermission.ROLE_BACK_OFFICE_TT_SUPERVISOR-> permissions.name
--
-- The permissions rebuild is NOT optional: AppConfig.setUpPermissions() INSERTs the new
-- SystemPermission values at every startup, so the new build fails its permission seeding
-- on first boot unless this runs first.
--
-- NOT touched: standing_orders.extended_type carries the same enum CHECK, but nothing
-- writes TELEGRAPHIC standing orders (deliberately out of scope) — leave it until/unless
-- that changes. queued_actions is untouched (TT reuses Action.TRANSACTION).
--
-- New tables (back_office_reviews, back_office_review_events, tt_requests,
-- international_banks) are created complete by ddl-auto on first start — no SQL needed.
--
-- DEPLOY ORDER: run ONCE, BEFORE the new build starts. Idempotent — safe to re-run.
-- ---------------------------------------------------------------------------

BEGIN;

-- 1) transactions.extended_type — add TELEGRAPHIC
-- Self-correcting: look up and drop EVERY check constraint referencing the column
-- (guessed names silently no-op when Hibernate generated a different one).
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'transactions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%extended_type%'
    LOOP
        EXECUTE format('ALTER TABLE transactions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE transactions ADD CONSTRAINT transactions_extended_type_check
    CHECK (extended_type IN (
        'RTGS', 'INTERNAL', 'OWN_ACCOUNT', 'WALLET_TO_BANK', 'BANK_TO_WALLET',
        'PAYMENT', 'TELEGRAPHIC'
    ));

-- 2) permissions.name — add the two TT roles
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'permissions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%name%'
    LOOP
        EXECUTE format('ALTER TABLE permissions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE permissions ADD CONSTRAINT permissions_name_check
    CHECK (name IN (
        'ROLE_ADMIN',
        'ROLE_BACK_OFFICE', 'ROLE_BACK_OFFICE_ADMIN',
        'ROLE_BACK_OFFICE_SYSTEM_SUPPORT', 'ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
        'ROLE_BACK_OFFICE_TELLER', 'ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
        'ROLE_BACK_OFFICE_OPERATIONS_OFFICER', 'ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR',
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR',
        'ROLE_BACK_OFFICE_TT_OFFICER', 'ROLE_BACK_OFFICE_TT_SUPERVISOR',
        'ROLE_CLIENT', 'ROLE_CLIENT_ACCOUNT_BALANCE', 'ROLE_CLIENT_ACCOUNT_STATEMENT',
        'ROLE_CLIENT_INITIATE_TRANSACTION', 'ROLE_CLIENT_APPROVE_TRANSACTION',
        'ROLE_CLIENT_VIEW_TRANSACTIONS'
    ));

-- MANDATORY verification — raises (and rolls the transaction back) unless each column
-- carries EXACTLY ONE check constraint and it admits the new enum values.
DO $$
BEGIN
    IF (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'transactions'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%extended_type%') <> 1
    OR (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'permissions'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%name%') <> 1 THEN
        RAISE EXCEPTION 'telegraphic-transfer migration: expected exactly one check constraint per column after rebuild';
    END IF;
    IF (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'transactions_extended_type_check') NOT LIKE '%TELEGRAPHIC%'
    OR (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'permissions_name_check') NOT LIKE '%ROLE_BACK_OFFICE_TT_OFFICER%' THEN
        RAISE EXCEPTION 'telegraphic-transfer migration: rebuilt constraints do not admit the new enum values';
    END IF;
END $$;

COMMIT;
