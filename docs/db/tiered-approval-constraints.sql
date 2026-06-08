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
--   * ActionStatus.TIER_*_* (9)  -> queued_actions.status
--
-- RUN THIS ONCE as part of the tiered-approval deploy, BEFORE traffic hits the feature.
-- Idempotent: DROP ... IF EXISTS then ADD. Safe to re-run.
--
-- NOTE ON CONSTRAINT NAMES: Hibernate names these <table>_<column>_check. If your DB was
-- created by a Hibernate version that generated a different name, find the real one with:
--   SELECT conname FROM pg_constraint
--   WHERE conrelid = 'queued_actions'::regclass AND contype = 'c';
-- and substitute it in the DROP line.
-- ---------------------------------------------------------------------------

BEGIN;

-- 1) participants.auth_type  — add TIERED
ALTER TABLE participants DROP CONSTRAINT IF EXISTS participants_auth_type_check;
ALTER TABLE participants ADD CONSTRAINT participants_auth_type_check
    CHECK (auth_type IN ('SIMPLE', 'BASIC', 'EXTENDED', 'TIERED'));

-- 2) queued_actions.auth_type — add TIERED
ALTER TABLE queued_actions DROP CONSTRAINT IF EXISTS queued_actions_auth_type_check;
ALTER TABLE queued_actions ADD CONSTRAINT queued_actions_auth_type_check
    CHECK (auth_type IN ('SIMPLE', 'BASIC', 'EXTENDED', 'TIERED'));

-- 3) queued_actions.status — add the TIERED intermediate states
ALTER TABLE queued_actions DROP CONSTRAINT IF EXISTS queued_actions_status_check;
ALTER TABLE queued_actions ADD CONSTRAINT queued_actions_status_check
    CHECK (status IN (
        'PENDING', 'EXPIRED', 'REJECTED', 'APPROVED', 'PARTIALLY_APPROVED', 'CANCELLED',
        'TIER_1_PARTIAL', 'TIER_1_APPROVED',
        'TIER_2_PARTIAL', 'TIER_2_APPROVED',
        'TIER_3_PARTIAL', 'TIER_3_APPROVED',
        'TIER_4_PARTIAL', 'TIER_4_APPROVED',
        'TIER_5_PARTIAL'
    ));

COMMIT;

-- Verify (each should report the new values in its definition):
--   SELECT conname, pg_get_constraintdef(oid) FROM pg_constraint
--   WHERE conname IN ('participants_auth_type_check',
--                     'queued_actions_auth_type_check',
--                     'queued_actions_status_check');
