-- Transaction hardening — @Version optimistic lock + PROCESSING claim status
-- ---------------------------------------------------------------------------
-- WHY (version): Transaction gained @Version (optimistic lock), guarding concurrent
-- status writes (user cancel vs scheduled job, double submits) the same way
-- QueuedAction already does. ddl-auto=update adds the column as nullable, leaving
-- every PRE-EXISTING row with version = NULL. Hibernate's versioned UPDATE is
-- "... WHERE id = ? AND version = ?" — binding NULL matches zero rows, so EVERY
-- write to a pre-deploy transaction (approval, cancellation, job processing,
-- notification review) fails with ObjectOptimisticLockingFailureException until
-- the backfill in STEP 2 runs.
--
-- WHY (status CHECK): the approval flow now CLAIMS a transaction with
-- status = 'PROCESSING' before dispatching the core-banking call. The enum value
-- has existed in TranStatus but was never WRITTEN — environments whose transactions
-- table predates the value have a CHECK constraint that rejects it (ddl-auto never
-- regenerates CHECKs). STEP 1 rebuilds the constraint with the full enum list.
-- A row STUCK in PROCESSING means the app died mid-call — PARK it for back-office
-- reconciliation (the money may or may not have moved upstream); nothing retries
-- it automatically.
--
-- DEPLOY ORDER:
--   STEP 1 (status CHECK): run ONCE, BEFORE traffic hits the new build.
--   STEP 2 (version backfill): run AFTER the new build's first start — ddl-auto
--           creates the version column on startup; it does not exist before that.
-- Both steps are idempotent. Safe to re-run. If the release is ever rolled back
-- and rolled forward again, RE-RUN STEP 2: rows written by the old build in
-- between get version = NULL again.
-- ---------------------------------------------------------------------------

-- ===========================================================================
-- STEP 1 — transactions.status CHECK constraint (run BEFORE traffic)
-- ===========================================================================
-- Self-correcting: drops EVERY check constraint referencing the column (Hibernate
-- may have generated an unpredictable name), then adds the canonical one with the
-- full TranStatus enum list.

BEGIN;

DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'transactions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%status%'
    LOOP
        EXECUTE format('ALTER TABLE transactions DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE transactions ADD CONSTRAINT transactions_status_check
    CHECK (status IN ('ABORTED', 'ERROR', 'PENDING', 'EXPIRED', 'APPROVED', 'REJECTED',
                      'COMPLETED', 'CANCELLED', 'INITIATED', 'PENDING_VERIFICATION',
                      'PENDING_BULK_DEBIT', 'SCHEDULED', 'SUBMITTED', 'PROCESSING',
                      'AUTH_APPROVED', 'BULK_DEBIT_FAILED', 'BULK_DEBIT_APPROVED',
                      'PARTIALLY_APPROVED'));

COMMIT;

-- Verify (must include 'PROCESSING'):
--   SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'transactions_status_check';

-- ===========================================================================
-- STEP 2 — version backfill (run AFTER the new build's first start)
-- ===========================================================================

UPDATE transactions SET version = 0 WHERE version IS NULL;

-- Verify (must return 0):
--   SELECT count(*) FROM transactions WHERE version IS NULL;

-- ===========================================================================
-- OPERATIONS — parked-row watch (run ad hoc / wire into monitoring)
-- ===========================================================================
-- A transaction stuck in PROCESSING means the app died between claiming it and
-- recording the core-banking outcome. Nothing retries it automatically — verify
-- with the upstream whether the money moved, then resolve manually.
--   SELECT id, client_id, amount, currency, source_account, beneficiary_account, updated
--   FROM transactions
--   WHERE status = 'PROCESSING' AND updated < now() - interval '15 minutes'
--   ORDER BY updated;
