-- Telegraphic Transfer — enum CHECK-constraint migration
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
-- @Enumerated(EnumType.STRING) columns get a CHECK (col IN (...)) at table-creation
-- time. ddl-auto=update ADDS/WIDENS columns but NEVER regenerates a CHECK constraint,
-- so newly added enum values are rejected at runtime ("violates check constraint
-- <table>_<col>_check"), which the rollback chain can surface as a misleading 405.
--
-- This feature adds:
--   * ExtendedType.TELEGRAPHIC                          -> transactions.extended_type
--   * Six GRANULAR back office permissions              -> permissions.name
--       TELEGRAPHIC_TRANSFER_VIEW / _PROCESS / _APPROVE
--       INVOICE_DISCOUNTING_VIEW  / _PROCESS / _APPROVE
--     (telegraphic transfer adopts the granular permission model that landed on develop;
--      invoice discounting is migrated to granular here too, since it shares the same
--      back office SecurityConfig the granular rewrite rebuilt). The two officer/supervisor
--      roles ship as SEEDED roles (International Banking Officer/Supervisor, Credit
--      Officer/Supervisor) — composed from these permissions at startup, NOT as new
--      permission rows.
--
-- The permissions rebuild is NOT optional: AppConfig.setUpPermissions() INSERTs the new
-- SystemPermission values at every startup, so the new build fails its permission seeding
-- on first boot unless this runs first. This supersedes back-office-roles.sql STEP 1 — it
-- rebuilds the SAME constraint with the granular catalog PLUS these six values.
--
-- Pre-granular TT/Credit builds seeded ROLE_BACK_OFFICE_TT_* / ROLE_BACK_OFFICE_CREDIT_* as
-- permission rows. The granular model replaces them with SEEDED ROLES, so STEP 2a purges
-- those dead rows before the constraint is rebuilt without them. (The eight real
-- ROLE_BACK_OFFICE_* bundles stay — live users sit on them and migrate to roles at startup.)
--
-- NOT touched: standing_orders.extended_type carries the same enum CHECK, but nothing
-- writes TELEGRAPHIC standing orders (deliberately out of scope) — leave it until/unless
-- that changes. queued_actions is untouched (TT reuses Action.TRANSACTION).
--
-- New tables (back_office_reviews, back_office_review_events, tt_requests,
-- international_banks) are created complete by ddl-auto on first start — no SQL needed.
--
-- SINCE THE develop MERGE: EnumCheckConstraintReconciler now runs at boot and rebuilds the
-- CHECK on every @Enumerated(EnumType.STRING) column (widen-only, from the enum ∪ stored values).
-- It covers BOTH columns this script rebuilds (transactions.extended_type and permissions.name —
-- Permission.name is @Enumerated STRING), so STEP 1 and STEP 2b are now belt-and-suspenders:
-- the app self-heals those CHECKs at startup. STEP 2a is NOT covered — the reconciler never
-- DELETEs rows, and its widen-only union would otherwise re-admit the retired ROLE_BACK_OFFICE_TT_*/
-- CREDIT_* values into the rebuilt CHECK. So if you skip the rest, STILL run STEP 2a, and run it
-- BEFORE first boot so the reconciler rebuilds permissions.name without those dead values.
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

-- 2a) Purge the retired feature-branch permission rows (ROLE_BACK_OFFICE_TT_* / CREDIT_*).
-- The granular model replaces them with the International Banking / Credit SEEDED ROLES, so
-- the rows are dead. Clear their join-table references first (FK), then the rows themselves.
-- No-op on clean environments. NOTE: a dev/QA user who held one of these directly loses that
-- access — re-assign the matching seeded role via Admin > Users.
DELETE FROM user_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name IN (
        'ROLE_BACK_OFFICE_TT_OFFICER', 'ROLE_BACK_OFFICE_TT_SUPERVISOR',
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR'));
DELETE FROM role_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name IN (
        'ROLE_BACK_OFFICE_TT_OFFICER', 'ROLE_BACK_OFFICE_TT_SUPERVISOR',
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR'));
DELETE FROM permissions WHERE name IN (
    'ROLE_BACK_OFFICE_TT_OFFICER', 'ROLE_BACK_OFFICE_TT_SUPERVISOR',
    'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR');

-- 2b) permissions.name — granular catalog (develop) + the six new TT/IDC values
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
        -- system
        'ROLE_ADMIN',
        -- back office: corporates
        'CORPORATES_VIEW', 'CORPORATE_ACCOUNTS_VIEW', 'CORPORATE_ACCOUNTS_MANAGE',
        'CORPORATE_TRANSACTIONS_VIEW', 'CORPORATE_AUTHORIZATIONS_VIEW',
        'CORPORATE_USERS_VIEW', 'CORPORATE_USERS_MANAGE',
        'CORPORATE_BENEFICIARIES_VIEW', 'CORPORATE_STANDING_ORDERS_VIEW',
        'CORPORATE_ZIMRA_VIEW', 'CORPORATE_DETAILS_VIEW', 'CORPORATE_DETAILS_MANAGE',
        -- back office: transfers / RTGS / batch / ZIMRA
        'TRANSFER_VIEW', 'TRANSFER_INITIATE', 'TRANSFER_APPROVE',
        'RTGS_VIEW', 'RTGS_APPROVE',
        'BATCH_VIEW', 'BATCH_INITIATE', 'BATCH_APPROVE',
        'ZIMRA_VIEW', 'ZIMRA_PROCESS',
        -- back office: telegraphic transfer + invoice discounting review (NEW)
        'TELEGRAPHIC_TRANSFER_VIEW', 'TELEGRAPHIC_TRANSFER_PROCESS', 'TELEGRAPHIC_TRANSFER_APPROVE',
        'INVOICE_DISCOUNTING_VIEW', 'INVOICE_DISCOUNTING_PROCESS', 'INVOICE_DISCOUNTING_APPROVE',
        -- back office: approval tiers / administration
        'APPROVAL_TIERS_VIEW', 'APPROVAL_TIERS_MANAGE',
        'SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE',
        'USERS_VIEW', 'USERS_MANAGE', 'ROLES_VIEW', 'ROLES_MANAGE',
        -- client (unchanged)
        'ROLE_CLIENT', 'ROLE_CLIENT_ACCOUNT_BALANCE', 'ROLE_CLIENT_ACCOUNT_STATEMENT',
        'ROLE_CLIENT_INITIATE_TRANSACTION', 'ROLE_CLIENT_APPROVE_TRANSACTION',
        'ROLE_CLIENT_VIEW_TRANSACTIONS',
        -- legacy bundles (retired; rows migrate at startup — drop in the cleanup release)
        'ROLE_BACK_OFFICE', 'ROLE_BACK_OFFICE_ADMIN',
        'ROLE_BACK_OFFICE_SYSTEM_SUPPORT', 'ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
        'ROLE_BACK_OFFICE_TELLER', 'ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
        'ROLE_BACK_OFFICE_OPERATIONS_OFFICER', 'ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR'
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
        WHERE conname = 'permissions_name_check') NOT LIKE '%TELEGRAPHIC_TRANSFER_PROCESS%'
    OR (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'permissions_name_check') NOT LIKE '%INVOICE_DISCOUNTING_PROCESS%' THEN
        RAISE EXCEPTION 'telegraphic-transfer migration: rebuilt constraints do not admit the new enum values';
    END IF;
END $$;

COMMIT;
