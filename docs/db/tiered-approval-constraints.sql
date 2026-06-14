-- Tiered Approval (AuthType.TIERED) — enum CHECK-constraint migration
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
-- @Enumerated(EnumType.STRING) columns get a CHECK (col IN (...)) at table-creation
-- time. ddl-auto=update ADDS/WIDENS columns but NEVER regenerates a CHECK constraint,
-- so newly added enum values are rejected at runtime ("violates check constraint
-- <table>_<col>_check"), which the rollback chain can surface as a misleading 405.
--
-- This feature adds:
--   * AuthType.TIERED            -> participants.auth_type  AND  queued_actions.auth_type
--   * @Version optimistic lock   -> queued_actions.version  (see STEP 2 below)
--
-- LEFTOVERS FROM EARLY QA BUILDS (safe to ignore; optional cleanup):
--   * participants.parallel_approval, queued_actions.parallel_approval,
--     queued_actions.current_tier — columns from the abandoned sequential/parallel design;
--     ddl-auto never drops columns. Optional: ALTER TABLE ... DROP COLUMN ... once verified.
--   * queued_actions.status rows in TIER_* states are normalised by STEP 1 below.
--
-- DEPLOY ORDER — this script is TWO steps with different timing:
--   STEP 1 (constraints): run ONCE, BEFORE traffic hits the feature. Can run before the
--           new build starts.
--   STEP 2 (version backfill + unique index): can only run AFTER the new build has
--           started once — ddl-auto creates the version column and the approval_tiers
--           table on startup; they do not exist before that.
-- Both steps are idempotent. Safe to re-run. If the release is ever rolled back and
-- rolled forward again, RE-RUN STEP 2: rows written by the old build in between get
-- version = NULL again.
-- ---------------------------------------------------------------------------

-- ===========================================================================
-- STEP 1 — enum CHECK constraints (run BEFORE traffic, old or new build running)
-- ===========================================================================
-- Self-correcting: instead of DROP ... IF EXISTS on a GUESSED constraint name (which
-- silently no-ops when Hibernate generated a different name, leaving the OLD restrictive
-- CHECK active alongside the new one), each block looks up and drops EVERY check
-- constraint referencing the column from pg_constraint, then adds the canonical one.

BEGIN;

-- 1) participants.auth_type  — add TIERED
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'participants'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%auth_type%'
    LOOP
        EXECUTE format('ALTER TABLE participants DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE participants ADD CONSTRAINT participants_auth_type_check
    CHECK (auth_type IN ('SIMPLE', 'BASIC', 'EXTENDED', 'TIERED'));

-- 2) queued_actions.auth_type — add TIERED
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'queued_actions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%auth_type%'
    LOOP
        EXECUTE format('ALTER TABLE queued_actions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE queued_actions ADD CONSTRAINT queued_actions_auth_type_check
    CHECK (auth_type IN ('SIMPLE', 'BASIC', 'EXTENDED', 'TIERED'));

-- 3) queued_actions.status — rebuild with the canonical 6 values. Early QA builds used
-- per-tier intermediate statuses (TIER_1_PARTIAL .. TIER_5_PARTIAL); the authority-threshold
-- model replaced them with plain PARTIALLY_APPROVED, so normalise any QA rows FIRST — rows
-- left in TIER_* would fail entity hydration (enum value gone) and the new CHECK.
UPDATE queued_actions SET status = 'PARTIALLY_APPROVED' WHERE status LIKE 'TIER\_%' ESCAPE '\';
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'queued_actions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%status%'
    LOOP
        EXECUTE format('ALTER TABLE queued_actions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE queued_actions ADD CONSTRAINT queued_actions_status_check
    CHECK (status IN (
        'PENDING', 'EXPIRED', 'REJECTED', 'APPROVED', 'PARTIALLY_APPROVED', 'CANCELLED'
    ));

-- MANDATORY verification — raises (and rolls the transaction back) unless each column
-- carries EXACTLY ONE check constraint and it admits the new enum values.
DO $$
BEGIN
    IF (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'participants'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%auth_type%') <> 1
    OR (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'queued_actions'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%auth_type%') <> 1
    OR (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'queued_actions'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%status%') <> 1 THEN
        RAISE EXCEPTION 'tiered-approval migration: expected exactly one check constraint per column after rebuild';
    END IF;
    IF (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'participants_auth_type_check') NOT LIKE '%TIERED%'
    OR (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'queued_actions_auth_type_check') NOT LIKE '%TIERED%'
    OR (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'queued_actions_status_check') NOT LIKE '%PARTIALLY_APPROVED%' THEN
        RAISE EXCEPTION 'tiered-approval migration: rebuilt constraints do not admit the new enum values';
    END IF;
    IF EXISTS (SELECT 1 FROM queued_actions WHERE status LIKE 'TIER\_%' ESCAPE '\') THEN
        RAISE EXCEPTION 'tiered-approval migration: TIER_* statuses remain after normalisation';
    END IF;
END $$;

COMMIT;

-- ===========================================================================
-- STEP 2 — run AFTER the new build's first start
-- ===========================================================================

-- 2a) queued_actions.version backfill
-- WHY: QueuedAction gained @Version (optimistic lock). ddl-auto adds the column as
-- nullable, leaving every PRE-EXISTING row with version = NULL. Hibernate's versioned
-- UPDATE is "... WHERE id = ? AND version = ?" — binding NULL matches zero rows, so
-- EVERY write to a pre-deploy row (approve / reject / cancel / expire, including
-- existing BASIC and EXTENDED actions in flight) fails with
-- ObjectOptimisticLockingFailureException until this backfill runs.

UPDATE queued_actions SET version = 0 WHERE version IS NULL;

-- 2b) one live tier per (participant, level)
-- WHY: tier-level uniqueness is enforced only by request-level validation; two
-- concurrent back-office saves can interleave and land duplicate live rows for the
-- same level, after which tier routing silently picks an arbitrary one. A plain unique
-- constraint can't express this (soft-deleted rows must be allowed to repeat the
-- level), and ddl-auto can't create partial indexes — hence deploy SQL.

CREATE UNIQUE INDEX IF NOT EXISTS approval_tiers_participant_level_live_uq
    ON approval_tiers (participant_id, tier_level) WHERE deleted IS NULL;

-- Verify (must return 0):
--   SELECT count(*) FROM queued_actions WHERE version IS NULL;
-- Verify (must return 1):
--   SELECT count(*) FROM pg_indexes WHERE indexname = 'approval_tiers_participant_level_live_uq';
