-- =====================================================================================
-- CONSOLIDATED deploy SQL for the 1.2.2 -> 1.2.7 line, in ONE file.
-- Closes the whole SQL debt regardless of which earlier scripts were already run:
-- every statement is IDEMPOTENT — a step that was already done is silently skipped,
-- so the file is safe to run (and re-run) on any environment: dev, UAT or production.
--
-- It has TWO sections with different timing. Run the file twice, or split it:
--
--   SECTION A  ->  BEFORE deploying/booting the 1.2.7 build   (TT table drop, guarded)
--   SECTION B  ->  AFTER the first start on the 1.2.7 build   (indexes + role grants;
--                  the grant JOINs silently insert NOTHING until boot has seeded the
--                  new permission rows — running B too early does no harm, it just
--                  has to be run again after boot)
--
-- Supersedes running these individually: telegraphic-transfer-purpose-enum-migration.sql,
-- stp-message-action-pending-unique.sql, invoice-discounting-constraints.sql (§4+§5),
-- stp-resubmit-role-grants.sql, stp-repair-reprocess-role-grants.sql,
-- stp-messages-export-role-grant.sql — their WHY headers remain the documentation.
--
-- NOT in this file (deliberately):
--   * RTGS holiday-calendar seed — business data; enter via Back Office -> RTGS Holidays
--     if the screen is empty.
--   * stp-repair-initiate-officer-grant.sql is FOLDED IN below (B4): repair became
--     officer-initiate / supervisor-approve by ops decision 2026-08-19. The old dev-only
--     officer purge in stp-repair-reprocess-role-grants.sql is SUPERSEDED — never run it.
--   * Rollback — that is docs/db/release-1.2.7-rollback.sql (1.2.7 -> 1.2.6).
-- =====================================================================================


-- =====================================================================================
-- SECTION A — RUN BEFORE DEPLOYING / BOOTING 1.2.7
-- =====================================================================================
-- Telegraphic transfer: purpose_of_payment became an @Enumerated(STRING) column
-- ('GOODS'/'SERVICES'). A pre-existing row still carrying free text cannot be hydrated by
-- the new build — ONE such row 500s the whole back-office TT queue and CSV export. TT has
-- never been live (feature dark everywhere), so every existing wire is throwaway test data:
-- the fix is to DROP the detail table (recreated clean by ddl-auto on boot, with the CHECK
-- rebuilt purely from the enum) and soft-delete the old test wires so none is left
-- orphaned without its detail row.
--
-- Guarded so it is a NO-OP everywhere it does not apply:
--   * production (table exists since 1.2.2 but has zero rows)  -> nothing happens
--   * an environment already migrated / already booted on 1.2.7 -> nothing happens
--   * dev/UAT with old free-text wires                          -> table dropped + wires
--     soft-deleted (this is the one case; run BEFORE boot so the enum-CHECK reconciler
--     never bakes the old prose literals into the rebuilt constraint)

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = current_schema()
                 AND table_name = 'telegraphic_transfer_requests') THEN
        IF EXISTS (SELECT 1 FROM telegraphic_transfer_requests
                   WHERE purpose_of_payment NOT IN ('GOODS', 'SERVICES')) THEN
            -- old free-text wires exist: retire the whole TT test data set
            UPDATE transactions
            SET deleted = NOW()
            WHERE extended_type = 'TELEGRAPHIC'
              AND deleted IS NULL;
            DROP TABLE telegraphic_transfer_requests;
        END IF;
    END IF;
END $$;

-- Verify A — 0 rows, or "relation does not exist" (both fine; boot recreates the table):
--   SELECT COUNT(*) FROM telegraphic_transfer_requests
--   WHERE purpose_of_payment NOT IN ('GOODS','SERVICES');


-- =====================================================================================
-- SECTION B — RUN AFTER THE FIRST START ON 1.2.7
-- =====================================================================================

-- B1. STP message actions — one in-flight request per SWIFT message (owed since 1.2.3).
--     ddl-auto creates the table but cannot create a partial index; without it, two makers
--     racing on the same message both get a PENDING row (duplicate approver emails, second
--     approval lands FAILED after the first already instructed trustlink).
--     ⚠ If this CREATE refuses with "could not create unique index", duplicates already
--     exist — find them with the query in the verify block and cancel all but the oldest
--     per message, then re-run.
CREATE UNIQUE INDEX IF NOT EXISTS stp_message_action_requests_pending_unique
    ON stp_message_action_requests (swift_message_id)
    WHERE status = 'PENDING_AUTHORIZATION' AND deleted IS NULL;

-- B2. Invoices — active invoice-number uniqueness (owed since 1.2.5). The only real defence
--     against the concurrent duplicate-submission race; terminal/soft-deleted rows free the
--     number for resubmission.
CREATE UNIQUE INDEX IF NOT EXISTS uk_invoices_active_number_debtor_client
    ON invoices (invoice_number, debtor_participant_id, client_id)
    WHERE status NOT IN ('REJECTED', 'CANCELLED', 'COMPLETED', 'ERROR')
      AND deleted IS NULL;

-- B3. credentials.username partial unique index (owed since 1.2.5). Credentials soft-delete:
--     without it a soft-deleted row occupies the username slot forever. JPA cannot express
--     the WHERE clause. (Deliberately case-SENSITIVE — live data has case-variant username
--     groups; NEVER make this lower(username).)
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
END $$;

-- B4. Role grants — reconcile BOTH Operations roles to their FULL seeded permission set.
--     Role seeding (RoleService.postIfNotFound) creates a missing role complete but NEVER
--     updates one that already exists, so a role seeded by an older build is missing every
--     permission added since. This one statement closes the 1.2.2 debt (STP_MESSAGES_VIEW,
--     RTGS_HOLIDAYS_VIEW), the 1.2.3 debt (resubmit pair), the 1.2.5 debt (repair/reprocess
--     — repair INITIATE is officer-level since the 2026-08-19 ops decision, its APPROVE stays
--     supervisor) and the 1.2.7 debt (STP_MESSAGES_EXPORT, supervisor only: the CSV carries
--     client accounts and names out of the system).
--     The lists are copied from SeededRole.java — the design end-state. If operations has
--     DELIBERATELY narrowed one of these roles on this environment, review before running.
--     Grants bite live sessions on their NEXT REQUEST (SessionValidityInterceptor) — no
--     re-login needed.
BEGIN;

INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM (VALUES
        -- Operations Officer — full seeded set
        ('Operations Officer',    'RTGS_VIEW'),
        ('Operations Officer',    'TRANSFER_VIEW'),
        ('Operations Officer',    'TRANSFER_INITIATE'),
        ('Operations Officer',    'BATCH_VIEW'),
        ('Operations Officer',    'BATCH_INITIATE'),
        ('Operations Officer',    'CORPORATES_VIEW'),
        ('Operations Officer',    'STP_MESSAGES_VIEW'),
        ('Operations Officer',    'RTGS_HOLIDAYS_VIEW'),
        ('Operations Officer',    'STP_MESSAGE_RESUBMIT_INITIATE'),
        ('Operations Officer',    'STP_MESSAGE_REPROCESS_INITIATE'),
        ('Operations Officer',    'STP_MESSAGE_REPAIR_INITIATE'),
        -- Operations Supervisor — officer set plus approvals and export
        ('Operations Supervisor', 'RTGS_VIEW'),
        ('Operations Supervisor', 'TRANSFER_VIEW'),
        ('Operations Supervisor', 'TRANSFER_INITIATE'),
        ('Operations Supervisor', 'BATCH_VIEW'),
        ('Operations Supervisor', 'BATCH_INITIATE'),
        ('Operations Supervisor', 'CORPORATES_VIEW'),
        ('Operations Supervisor', 'STP_MESSAGES_VIEW'),
        ('Operations Supervisor', 'RTGS_HOLIDAYS_VIEW'),
        ('Operations Supervisor', 'STP_MESSAGE_RESUBMIT_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPROCESS_INITIATE'),
        ('Operations Supervisor', 'TRANSFER_APPROVE'),
        ('Operations Supervisor', 'RTGS_APPROVE'),
        ('Operations Supervisor', 'BATCH_APPROVE'),
        ('Operations Supervisor', 'STP_MESSAGE_RESUBMIT_APPROVE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPROCESS_APPROVE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPAIR_INITIATE'),
        ('Operations Supervisor', 'STP_MESSAGE_REPAIR_APPROVE'),
        ('Operations Supervisor', 'STP_MESSAGES_EXPORT')
     ) AS g(role_name, permission_name)
JOIN roles r       ON r.name = g.role_name AND r.deleted IS NULL
JOIN permissions p ON p.name = g.permission_name
WHERE NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
  );

COMMIT;


-- =====================================================================================
-- VERIFY (after Section B)
-- =====================================================================================
-- 1. Both partial indexes exist:
--   SELECT indexname FROM pg_indexes
--   WHERE indexname IN ('stp_message_action_requests_pending_unique',
--                       'uk_invoices_active_number_debtor_client',
--                       'credentials_username_index');
--
-- 2. The Operations roles hold their full seeded sets (expect 11 officer / 18 supervisor):
--   SELECT r.name AS role, COUNT(*) AS granted
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE r.name IN ('Operations Officer', 'Operations Supervisor') AND r.deleted IS NULL
--     AND p.name IN ('RTGS_VIEW','TRANSFER_VIEW','TRANSFER_INITIATE','BATCH_VIEW',
--                    'BATCH_INITIATE','CORPORATES_VIEW','STP_MESSAGES_VIEW',
--                    'RTGS_HOLIDAYS_VIEW','STP_MESSAGE_RESUBMIT_INITIATE',
--                    'STP_MESSAGE_REPROCESS_INITIATE','TRANSFER_APPROVE','RTGS_APPROVE',
--                    'BATCH_APPROVE','STP_MESSAGE_RESUBMIT_APPROVE',
--                    'STP_MESSAGE_REPROCESS_APPROVE','STP_MESSAGE_REPAIR_INITIATE',
--                    'STP_MESSAGE_REPAIR_APPROVE','STP_MESSAGES_EXPORT')
--   GROUP BY r.name ORDER BY r.name;
--
-- 3. If B1 refused — pre-existing duplicate pending actions (must return 0 rows, then re-run):
--   SELECT swift_message_id, count(*)
--   FROM stp_message_action_requests
--   WHERE status = 'PENDING_AUTHORIZATION' AND deleted IS NULL
--   GROUP BY swift_message_id HAVING count(*) > 1;
