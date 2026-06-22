-- NOT NULL boolean columns — SQL DEFAULT backfill / safety net
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase). Several
-- @Column(nullable = false) primitive BOOLEAN fields were added to ALREADY-POPULATED
-- tables WITHOUT @ColumnDefault. The Java field initializer (= true / = false) does NOT
-- translate to a SQL DEFAULT, so Hibernate emits:
--     ALTER TABLE <t> ADD COLUMN <c> boolean NOT NULL
-- which PostgreSQL REJECTS on any table that already has rows — silently leaving the
-- column unsynced and breaking every query against that entity at runtime. Two of these
-- columns gate 2FA enforcement, so a bad sync is also a security risk.
--
-- PRIMARY FIX is in the entities: add @ColumnDefault("true"/"false") (and @Builder.Default)
-- mirroring the Java default. With that annotation the new build emits
--     ALTER TABLE <t> ADD COLUMN <c> boolean NOT NULL DEFAULT <x>
-- which succeeds on populated tables. See:
--   domain/model/Participant.java   (twoFactorAuthEnabled, rtgsStpEnabled)        -> true
--   domain/model/QueuedAction.java  (twoFactorAuthEnabled)                        -> true
--   domain/model/Batch.java         (multiSourceAccount, imttWaived,
--                                    beneficiaryDetailsOnStatement)               -> false
--   domain/model/Transaction.java   (imttWaived, beneficiaryDetailsOnStatement)  -> false
--   domain/model/User.java          (termsAccepted, twoFactorAuthEnabled)        -> false
--   domain/model/StandingOrder.java (beneficiaryDetailsOnStatement, imttWaived)  -> false
--
-- THIS SCRIPT is a defensive SAFETY NET for environments where the OLD build (no
-- @ColumnDefault) already ran and added a column WITHOUT a default. It SETs the SQL
-- DEFAULT on columns that already exist and backfills any NULLs. It does NOT create
-- missing columns — if the prior ALTER failed, the column is absent and the new
-- @ColumnDefault build will create it correctly on startup, so this script just skips it.
--
-- NAMING-STRATEGY NOTE (important): the physical naming strategy is config-server driven
-- and not knowable from static inspection — and the repo is internally ambiguous
-- (EnumCheckConstraintReconciler documents IDENTITY/camelCase naming, e.g. "authType",
-- while tiered-approval-constraints.sql targets snake_case "auth_type"). To avoid baking
-- in a wrong guess, each column below is resolved against information_schema.columns by
-- matching BOTH the camelCase (identity) and snake_case candidates, then the ACTUAL
-- physical name is used. The script therefore works regardless of which strategy is live
-- and can never create a phantom wrong-named column.
--
-- DEPLOY ORDER: run ONCE, BEFORE the new build starts (or alongside it). Idempotent —
-- safe to re-run. Re-running after a rollback/roll-forward is harmless.
-- ---------------------------------------------------------------------------

BEGIN;

DO $$
DECLARE
    rec        record;
    actual_col text;
    updated    bigint;
BEGIN
    FOR rec IN
        SELECT * FROM (VALUES
            -- table,            camelCase (identity) candidate,    snake_case candidate,                default
            ('participants',     'twoFactorAuthEnabled',            'two_factor_auth_enabled',           'true'),
            ('participants',     'rtgsStpEnabled',                  'rtgs_stp_enabled',                  'true'),
            ('queued_actions',   'twoFactorAuthEnabled',            'two_factor_auth_enabled',           'true'),
            ('batches',          'multiSourceAccount',              'multi_source_account',              'false'),
            ('batches',          'imttWaived',                      'imtt_waived',                       'false'),
            ('batches',          'beneficiaryDetailsOnStatement',   'beneficiary_details_on_statement',  'false'),
            ('transactions',     'imttWaived',                      'imtt_waived',                       'false'),
            ('transactions',     'beneficiaryDetailsOnStatement',   'beneficiary_details_on_statement',  'false'),
            ('users',            'termsAccepted',                   'terms_accepted',                    'false'),
            ('users',            'twoFactorAuthEnabled',            'two_factor_auth_enabled',           'false'),
            ('standing_orders',  'beneficiaryDetailsOnStatement',   'beneficiary_details_on_statement',  'false'),
            ('standing_orders',  'imttWaived',                      'imtt_waived',                       'false'),
            ('standing_orders',  'requireAuthPerExecution',         'require_auth_per_execution',        'false'),
            -- Added alongside the remediation grep sweep: NOT NULL booleans on existing populated
            -- tables that the original Phase 1 table omitted (zimra/system-setting features).
            ('client_accounts',  'zimraTaxAccount',                 'zimra_tax_account',                 'false'),
            ('system_settings',  'jsonValue',                       'json_value',                        'false'),
            ('system_settings',  'enabled',                         'enabled',                           'true')
        ) AS t(tbl, camel_col, snake_col, dflt)
    LOOP
        -- Resolve the ACTUAL physical column name (identity camelCase OR snake_case).
        SELECT column_name INTO actual_col
        FROM information_schema.columns
        WHERE table_name = rec.tbl
          AND column_name IN (rec.camel_col, rec.snake_col)
        ORDER BY (column_name = rec.camel_col) DESC   -- prefer the identity form if both somehow exist
        LIMIT 1;

        IF actual_col IS NULL THEN
            RAISE NOTICE 'SKIP  %.% — column not present yet; the @ColumnDefault build will create it with the correct DEFAULT on first startup.',
                rec.tbl, rec.camel_col;
            CONTINUE;
        END IF;

        -- 1) Ensure the SQL DEFAULT exists (idempotent).
        EXECUTE format('ALTER TABLE %I ALTER COLUMN %I SET DEFAULT %s', rec.tbl, actual_col, rec.dflt);

        -- 2) Backfill any NULLs (only possible if the column was somehow added nullable).
        EXECUTE format('UPDATE %I SET %I = %s WHERE %I IS NULL', rec.tbl, actual_col, rec.dflt, actual_col);
        GET DIAGNOSTICS updated = ROW_COUNT;

        RAISE NOTICE 'OK    %.% (physical: "%") -> DEFAULT %, % NULL row(s) backfilled',
            rec.tbl, rec.camel_col, actual_col, rec.dflt, updated;
    END LOOP;
END $$;

COMMIT;

-- ---------------------------------------------------------------------------
-- VERIFICATION (run after the new build's first startup; expect a DEFAULT on each row,
-- and zero NULLs). Adjust the IN-list to whichever physical form your DB actually uses.
-- ---------------------------------------------------------------------------
-- SELECT table_name, column_name, column_default, is_nullable
-- FROM information_schema.columns
-- WHERE (table_name, column_name) IN (
--     ('participants','twoFactorAuthEnabled'), ('participants','two_factor_auth_enabled'),
--     ('participants','rtgsStpEnabled'),       ('participants','rtgs_stp_enabled'),
--     ('queued_actions','twoFactorAuthEnabled'),('queued_actions','two_factor_auth_enabled'),
--     ('batches','multiSourceAccount'),        ('batches','multi_source_account'),
--     ('batches','imttWaived'),                ('batches','imtt_waived'),
--     ('batches','beneficiaryDetailsOnStatement'), ('batches','beneficiary_details_on_statement'),
--     ('transactions','imttWaived'),           ('transactions','imtt_waived'),
--     ('transactions','beneficiaryDetailsOnStatement'), ('transactions','beneficiary_details_on_statement'),
--     ('users','termsAccepted'),               ('users','terms_accepted'),
--     ('users','twoFactorAuthEnabled'),        ('users','two_factor_auth_enabled'),
--     ('standing_orders','beneficiaryDetailsOnStatement'), ('standing_orders','beneficiary_details_on_statement'),
--     ('standing_orders','imttWaived'),        ('standing_orders','imtt_waived')
-- )
-- ORDER BY table_name, column_name;
