-- Online Banking 1.1.0 — re-map legacy queued_actions.action value after enum rename
-- ---------------------------------------------------------------------------
-- WHY: Action.BATCH_TRANSACTIONS was renamed to Action.BATCH_PAYMENT on 2025-05-02
-- (commit ebd3b13). The Java enum changed; historical queued_actions rows kept the old
-- literal 'BATCH_TRANSACTIONS'. Two consequences today:
--   1. Those rows are unreadable by JPA — there is no Action.BATCH_TRANSACTIONS constant,
--      so loading one throws "No enum constant ... Action.BATCH_TRANSACTIONS".
--   2. The 1.1.0 EnumCheckConstraintReconciler rebuilt queued_actions_action_chk from the
--      CURRENT enum (which no longer lists BATCH_TRANSACTIONS), so any UPDATE touching such
--      a row — including the STEP 2 version backfill — fails with:
--        new row for relation "queued_actions" violates check constraint "queued_actions_action_chk"
--
-- FIX: re-map the renamed value to its current name. Pure rename, semantically identical;
-- also makes the rows JPA-readable again. 'BATCH_PAYMENT' is already an allowed value, so the
-- UPDATE passes the CHECK — no need to drop the constraint. Idempotent; safe to re-run.
--
-- SCOPE: this fixes the one KNOWN renamed value. If any OTHER enum column holds a value the
-- current enum no longer names, the reconciler will have narrowed its CHECK the same way and
-- the next UPDATE to such a row will fail too. Run step 0 to look for them, and see the note
-- at the bottom about the durable code fix.
-- ---------------------------------------------------------------------------

-- 0. (diagnostic) distinct enum literals currently stored in queued_actions — eyeball each
--    against the current Java enum (Action / ActionStatus / AuthType) to catch any other
--    renamed value before it errors. Anything here that is not a current constant is a landmine.
SELECT 'action'    AS col, action       AS value, count(*) AS rows FROM queued_actions GROUP BY action
UNION ALL
SELECT 'status'    AS col, status::text  AS value, count(*) AS rows FROM queued_actions GROUP BY status
UNION ALL
SELECT 'auth_type' AS col, auth_type::text AS value, count(*) AS rows FROM queued_actions GROUP BY auth_type
ORDER BY col, value;

-- 1. (pre-check) how many legacy rows to re-map?
SELECT count(*) AS legacy_batch_rows FROM queued_actions WHERE action = 'BATCH_TRANSACTIONS';

-- 2. Re-map the renamed value.
UPDATE queued_actions SET action = 'BATCH_PAYMENT' WHERE action = 'BATCH_TRANSACTIONS';

-- 3. Re-run the STEP 2 version backfill that the legacy rows had blocked.
UPDATE queued_actions SET version = 0 WHERE version IS NULL;

-- 4. Verify — both must return 0.
SELECT count(*) AS remaining_legacy FROM queued_actions WHERE action = 'BATCH_TRANSACTIONS';
SELECT count(*) AS null_versions    FROM queued_actions WHERE version IS NULL;
