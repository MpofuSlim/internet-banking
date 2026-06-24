-- Standing Orders (Action.STANDING_ORDER) — enum CHECK-constraint migration
-- ---------------------------------------------------------------------------
-- WHY: this project uses Hibernate ddl-auto=update (no Flyway/Liquibase).
-- @Enumerated(EnumType.STRING) columns get a CHECK (col IN (...)) at table-creation
-- time. ddl-auto=update ADDS/WIDENS columns but NEVER regenerates a CHECK constraint,
-- so newly added enum values are rejected at runtime ("violates check constraint
-- <table>_<col>_check"), which the rollback chain can surface as a misleading 405.
--
-- This feature adds:
--   * Action.STANDING_ORDER -> queued_actions.action
--     (persisted in StandingOrderServiceImpl when a standing order needs approval)
--
-- The standing_orders table itself needs no migration — it is a brand-new table, so its
-- own enum CHECKs (StandingOrderStatus, RecurringFrequency) are created correctly at
-- CREATE TABLE. Only the SHARED queued_actions.action constraint predates this release.
--
-- DEPLOY ORDER: run ONCE, BEFORE traffic hits the feature. Can run before the new build
-- starts (it only touches an existing column's constraint). Idempotent — safe to re-run.
-- ---------------------------------------------------------------------------

BEGIN;

-- queued_actions.action — add STANDING_ORDER
-- Self-correcting: instead of DROP ... IF EXISTS on a GUESSED constraint name (which
-- silently no-ops when Hibernate generated a different name, leaving the OLD restrictive
-- CHECK active alongside the new one), look up and drop EVERY check constraint
-- referencing the column from pg_constraint, then add the canonical one.
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'queued_actions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%action%'
    LOOP
        EXECUTE format('ALTER TABLE queued_actions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE queued_actions ADD CONSTRAINT queued_actions_action_check
    CHECK (action IN (
        'AUTH', 'TRANSACTION', 'BATCH_PAYMENT', 'SERVICE_REQUEST',
        'ADD_CLIENT_ACCOUNT', 'REMOVE_CLIENT_ACCOUNT', 'ADD_BENEFICIARY', 'STANDING_ORDER'
    ));

-- MANDATORY verification — raises (and rolls the transaction back) unless the column
-- carries EXACTLY ONE check constraint and it admits the new enum value.
DO $$
BEGIN
    IF (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'queued_actions'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%action%') <> 1 THEN
        RAISE EXCEPTION 'standing-order migration: expected exactly one check constraint on queued_actions.action after rebuild';
    END IF;
    IF (SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conname = 'queued_actions_action_check') NOT LIKE '%STANDING_ORDER%' THEN
        RAISE EXCEPTION 'standing-order migration: rebuilt constraint does not admit STANDING_ORDER';
    END IF;
END $$;

COMMIT;
