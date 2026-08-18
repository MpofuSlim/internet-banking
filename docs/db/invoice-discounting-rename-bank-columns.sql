-- Invoice Discounting — migrate facility columns br_* -> bank_*
-- ---------------------------------------------------------------------------
-- The Participant fields brClientId / brLimitId / brLimitRefNo were renamed to
-- bankClientId / bankLimitId / bankLimitRefNo (clearer than the "br" abbreviation).
--
-- FLOW (ddl-auto=update):
--   1. Deploy the renamed code and let it boot — Hibernate ADDS the new columns
--      bank_client_id / bank_limit_id / bank_limit_ref_no (empty). The old br_*
--      columns remain (ddl-auto never drops), with their data orphaned.
--   2. Run THIS script ONCE to copy the values across and drop the old columns.
--
-- A fresh DB never had br_* — this is a harmless no-op there. Idempotent: guarded on
-- the old columns still existing, COALESCE so it never clobbers values the app has
-- already written; safe to re-run.
-- ---------------------------------------------------------------------------

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_name = 'participants' AND column_name = 'br_client_id') THEN

        -- move data from the old columns into the new ones (only where not already set)
        UPDATE participants
           SET bank_client_id    = COALESCE(bank_client_id,    br_client_id),
               bank_limit_id      = COALESCE(bank_limit_id,     br_limit_id),
               bank_limit_ref_no  = COALESCE(bank_limit_ref_no, br_limit_ref_no)
         WHERE br_client_id IS NOT NULL
            OR br_limit_id IS NOT NULL
            OR br_limit_ref_no IS NOT NULL;

        -- drop the retired columns
        ALTER TABLE participants
            DROP COLUMN IF EXISTS br_client_id,
            DROP COLUMN IF EXISTS br_limit_id,
            DROP COLUMN IF EXISTS br_limit_ref_no;
    END IF;
END$$;

-- Verify (expect the bank_* columns only):
-- SELECT column_name FROM information_schema.columns
--  WHERE table_name = 'participants' AND column_name LIKE '%limit%' OR column_name LIKE 'bank_%';
