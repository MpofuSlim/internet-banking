-- Invoice Discounting + Document Attachments — deploy-day schema migration
-- ---------------------------------------------------------------------------
-- ⚠️ MOSTLY SUPERSEDED BY EnumCheckConstraintReconciler (config/, runs at boot).
-- That CommandLineRunner now rebuilds EVERY @Enumerated(STRING) CHECK constraint from its
-- enum on every startup (before data seeding), so the enum-CHECK sections here — §2
-- (queued_actions.action), §3 (permissions.name), and the CHECK rebuild in §6
-- (invoices.status) — are normally UNNECESSARY on any environment running this code.
-- What is STILL required manually:
--   • §4 / §5 partial unique indexes (not CHECKs — the reconciler does not touch indexes)
--   • §6 row UPDATE on an EXISTING DB that already holds invoices in the retired
--     PENDING_BO_APPROVAL / BO_APPROVED states (the reconciler fixes the constraint, not the
--     stored values; the app can't read a row whose enum constant no longer exists)
-- A fresh / dropped-and-recreated DB needs NONE of the enum-CHECK work — boot self-heals it.
-- The sections below are kept for reference and for environments without the reconciler.
-- ---------------------------------------------------------------------------
-- WHY (historical): this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
-- Three classes of change on this branch cannot be applied by ddl-auto:
--   1. CHECK constraints on @Enumerated(STRING) columns are generated at
--      table-creation time only — new enum values are rejected at runtime
--      ("violates check constraint <table>_<col>_check"), which the rollback
--      chain can surface as a misleading 405.
--   2. Partial (filtered) unique indexes — JPA @Index cannot express WHERE
--      clauses, so they ship as manual DDL.
--   3. Environments running ddl-auto=validate get no column adds at all.
--
-- RUN THIS ONCE as part of the invoice-discounting deploy, BEFORE traffic
-- hits the feature. Idempotent: every block is guarded. Safe to re-run.
--
-- NOTE ON CONSTRAINT NAMES: Hibernate names these <table>_<column>_check. If
-- your DB was created by a Hibernate version that generated a different name,
-- find the real one with:
--   SELECT conname FROM pg_constraint
--   WHERE conrelid = '<table>'::regclass AND contype = 'c';
-- and substitute it in the DROP line.
-- ---------------------------------------------------------------------------

BEGIN;

-- 1) participants — the four invoice-discounting columns.
--    The entity carries @ColumnDefault("false") so ddl-auto=update applies the
--    booleans cleanly; this block covers ddl-auto=validate environments and
--    DBs created by builds that predate the annotation.
ALTER TABLE participants
    ADD COLUMN IF NOT EXISTS invoice_discounting_supplier_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS invoice_discounting_debtor_enabled   boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS discounting_supplier_limit           numeric(38,2),
    -- caller-supplied facility expiry cascaded to p_AddRDLimitClients @ExpiryDate (nullable date)
    ADD COLUMN IF NOT EXISTS discounting_supplier_limit_expiry     date,
    ADD COLUMN IF NOT EXISTS discounting_debtor_limit             numeric(38,2),
    -- Bank facility tracking (bank client id + LimitID/RefNo returned by p_AddRDLimitClients)
    ADD COLUMN IF NOT EXISTS bank_client_id                       varchar(255),
    ADD COLUMN IF NOT EXISTS bank_limit_id                        varchar(255),
    ADD COLUMN IF NOT EXISTS bank_limit_ref_no                    varchar(255);

-- 1b) invoices — recourse snapshot + BR disbursement resume state. Nullable adds are safe via
--     ddl-auto; disbursement_attempts is a NOT NULL primitive and carries @ColumnDefault("0")
--     on the entity, mirrored here for validate-mode environments.
ALTER TABLE invoices
    ADD COLUMN IF NOT EXISTS recourse_terms        text,
    ADD COLUMN IF NOT EXISTS loan_account          varchar(255),
    ADD COLUMN IF NOT EXISTS disbursement_attempts integer NOT NULL DEFAULT 0;

-- 2) queued_actions.action — add INVOICE_DISCOUNTING (and STANDING_ORDER, in
--    case this environment predates the standing-orders constraint update).
--    First non-SIMPLE invoice submission inserts the new value.
ALTER TABLE queued_actions DROP CONSTRAINT IF EXISTS queued_actions_action_check;
ALTER TABLE queued_actions ADD CONSTRAINT queued_actions_action_check
    CHECK (action IN (
        'AUTH', 'TRANSACTION', 'BATCH_PAYMENT', 'SERVICE_REQUEST',
        'ADD_CLIENT_ACCOUNT', 'REMOVE_CLIENT_ACCOUNT', 'ADD_BENEFICIARY',
        'STANDING_ORDER', 'INVOICE_DISCOUNTING'
    ));

-- 3) permissions.name — adopt the granular back office permission catalog PLUS the three
--    invoice-discounting review permissions this branch adds. AppConfig.seedInitialData()
--    (a CommandLineRunner) inserts every SystemPermission row at boot, so the rebuilt CHECK
--    must admit them or the app refuses to start. This is the SUPERSET constraint: it
--    supersedes BOTH back-office-roles.sql STEP 1 AND back-office-departments.sql (it adds
--    INVOICE_DISCOUNTING_* and DEPARTMENTS_VIEW/DEPARTMENTS_MANAGE on top of the granular
--    catalog). If you apply any of these manual CHECKs, apply THIS one LAST so an earlier,
--    narrower list can't strip the newer permissions. (On any environment running this code
--    the point is moot — EnumCheckConstraintReconciler rebuilds this CHECK from SystemPermission
--    on the next boot regardless of order.)
--
-- 3a) Purge the retired ROLE_BACK_OFFICE_CREDIT_* rows the pre-granular build seeded — the
--     granular model replaces them with the Credit Officer / Supervisor SEEDED ROLES. Clear
--     FK references first; no-op on clean environments. A dev/QA user who held one directly
--     loses that access — re-assign the Credit role via Admin > Users.
DELETE FROM user_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name IN (
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR'));
DELETE FROM role_permissions WHERE permissions_id IN (
    SELECT id FROM permissions WHERE name IN (
        'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR'));
DELETE FROM permissions WHERE name IN (
    'ROLE_BACK_OFFICE_CREDIT_OFFICER', 'ROLE_BACK_OFFICE_CREDIT_SUPERVISOR');

ALTER TABLE permissions DROP CONSTRAINT IF EXISTS permissions_name_check;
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
        -- back office: invoice discounting review (NEW on this branch)
        'INVOICE_DISCOUNTING_VIEW', 'INVOICE_DISCOUNTING_PROCESS', 'INVOICE_DISCOUNTING_APPROVE',
        -- back office: approval tiers / administration
        'APPROVAL_TIERS_VIEW', 'APPROVAL_TIERS_MANAGE',
        'SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE',
        'USERS_VIEW', 'USERS_MANAGE', 'ROLES_VIEW', 'ROLES_MANAGE',
        'DEPARTMENTS_VIEW', 'DEPARTMENTS_MANAGE',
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

-- 4) invoices — duplicate-prevention backstop. The DB unique constraint was
--    deliberately dropped so terminal-status records (REJECTED / CANCELLED /
--    COMPLETED / ERROR) can have their invoice number reused on resubmit; the
--    application-layer check in InvoiceDiscountingServiceImpl.initiate gives
--    the friendly rejection. This partial index closes the remaining
--    concurrent-submission race: the loser's transaction rolls back whole
--    (invoice + attachment binding), so no partial state is left behind.
--    Keep the status list in sync with InvoiceDiscountingServiceImpl.TERMINAL_STATUSES.
CREATE UNIQUE INDEX IF NOT EXISTS uk_invoices_active_number_debtor_client
    ON invoices (invoice_number, debtor_participant_id, client_id)
    WHERE status NOT IN ('REJECTED', 'CANCELLED', 'COMPLETED', 'ERROR')
      AND deleted IS NULL;

-- 5) credentials.username partial unique index. Rides this branch because the
--    dormant schema.sql that documented it was deleted (commit 96b446a) after
--    being applied in dev only. Required because credentials soft-delete:
--    without it, a soft-deleted row occupies the username slot forever and
--    recreating that user fails with a duplicate-key violation. JPA @Index
--    cannot express the WHERE clause, so Credential.java declares the index
--    non-unique and relies on this DDL for the uniqueness rule.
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

-- 6) invoices.status — rename the back-office review states from BO to BANK
--    (PENDING_BO_APPROVAL -> PENDING_BANK_APPROVAL, BO_APPROVED -> BANK_APPROVED) so the
--    customer-facing status never exposes the "BO" acronym. The @Enumerated(STRING) CHECK
--    constraint is generated by Hibernate at table-creation time and is NOT updated by
--    ddl-auto. Order matters: drop the constraint FIRST so the UPDATE can write the new
--    values, migrate the existing rows, then rebuild the constraint with the full current
--    InvoiceStatus set. Idempotent — safe to re-run.
ALTER TABLE invoices DROP CONSTRAINT IF EXISTS invoices_status_check;

UPDATE invoices SET status = 'PENDING_BANK_APPROVAL' WHERE status = 'PENDING_BO_APPROVAL';
UPDATE invoices SET status = 'BANK_APPROVED'          WHERE status = 'BO_APPROVED';

ALTER TABLE invoices ADD CONSTRAINT invoices_status_check
    CHECK (status IN (
        'INITIATED', 'PARTIALLY_APPROVED', 'APPROVED', 'ON_HOLD',
        'PENDING_BANK_APPROVAL', 'BANK_APPROVED', 'SUBMITTED', 'DISBURSED',
        'MATURED', 'COMPLETED', 'OVERDUE', 'REJECTED', 'CANCELLED', 'ERROR'
    ));

COMMIT;

-- ---------------------------------------------------------------------------
-- LEGACY CLEANUP — ONLY for environments (dev / UAT) that ran builds older
-- than the 2026-05-08 supplier/debtor redesign or the 2026-05-10 attachments
-- landing. Fresh production schemas need NONE of this. ddl-auto never drops
-- columns, and the leftover NOT NULL columns block inserts (this bit dev
-- twice: debtors.debtor_id and attachment_upload_sessions.owner_id).
-- Review each line against the target DB before running.
-- ---------------------------------------------------------------------------
-- ALTER TABLE invoices DROP CONSTRAINT IF EXISTS uk_invoice_number_debtor_client;
-- ALTER TABLE invoices DROP COLUMN IF EXISTS debtor_id;
-- ALTER TABLE invoices DROP COLUMN IF EXISTS external_invoice_id;
-- ALTER TABLE invoices DROP COLUMN IF EXISTS external_deal_id;
-- ALTER TABLE invoices DROP COLUMN IF EXISTS document_path;
-- ALTER TABLE invoices DROP COLUMN IF EXISTS document_name;
-- ALTER TABLE participants DROP COLUMN IF EXISTS invoice_discounting_enabled;
-- ALTER TABLE participants DROP COLUMN IF EXISTS discounting_facility_limit;
-- DROP TABLE IF EXISTS debtors;
-- ALTER TABLE attachment_upload_sessions ALTER COLUMN owner_id DROP NOT NULL;
