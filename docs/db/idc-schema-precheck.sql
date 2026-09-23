-- ============================================================================
-- Invoice discounting — schema move PRE-CHECK (run on EVERY environment BEFORE
-- deploying the build that moves invoice discounting onto the idc_* tables)
--
-- WHY: the new build does NOT migrate data. It creates empty idc_invoices,
-- idc_debtor_suppliers and idc_facilities and never reads the old invoices,
-- debtor_suppliers or participants.* discounting columns again. That is only
-- safe where there is nothing in the old places worth keeping.
--
--   PRODUCTION — every "must be 0" row MUST read 0. If one does not, STOP: the
--                "fresh tables" premise is false there and a copy step has to
--                be written first. Do not deploy.
--   DEV / UAT  — non-zero is expected and accepted: that data is discarded (credit
--                re-captures every facility after the switch).
--
-- READ-ONLY on real data: the only write is a session TEMP table holding the
-- results (so the script runs where some old tables or columns were never
-- created — a column that is absent simply counts as empty).
-- Works in psql, pgAdmin and DBeaver.
-- ============================================================================

CREATE TEMP TABLE idc_precheck (
    ord        int,
    check_name text,
    found      bigint,
    expect     text
) ON COMMIT PRESERVE ROWS;

DO $$
DECLARE
    n bigint;
BEGIN
    -- 1. live invoices, any status
    IF to_regclass('invoices') IS NULL THEN
        n := 0;
    ELSE
        EXECUTE 'SELECT count(*) FROM invoices WHERE deleted IS NULL' INTO n;
    END IF;
    INSERT INTO idc_precheck VALUES (1, 'live invoices (old table)', n, 'must be 0 on PROD');

    -- 2. live anchor approved-supplier rows (the table only exists from the anchor-led build on)
    IF to_regclass('debtor_suppliers') IS NULL THEN
        n := 0;
    ELSE
        EXECUTE 'SELECT count(*) FROM debtor_suppliers WHERE deleted IS NULL' INTO n;
    END IF;
    INSERT INTO idc_precheck VALUES (2, 'live approved-supplier rows (old table)', n, 'must be 0 on PROD');

    -- 3. participants carrying ANY discounting configuration. to_jsonb reads a missing column as
    --    null, so the check runs whichever build last created the participants columns.
    SELECT count(*) INTO n
      FROM participants p
     WHERE p.deleted IS NULL
       AND (   coalesce((to_jsonb(p) ->> 'invoice_discounting_supplier_enabled')::boolean, false)
            OR coalesce((to_jsonb(p) ->> 'invoice_discounting_debtor_enabled')::boolean, false)
            OR to_jsonb(p) ->> 'discounting_supplier_limit'        IS NOT NULL
            OR to_jsonb(p) ->> 'discounting_supplier_limit_expiry' IS NOT NULL
            OR to_jsonb(p) ->> 'discounting_discount_rate'         IS NOT NULL
            OR to_jsonb(p) ->> 'discounting_fee_rate'              IS NOT NULL
            OR to_jsonb(p) ->> 'discounting_debtor_limit'          IS NOT NULL
            OR to_jsonb(p) ->> 'bank_client_id'                    IS NOT NULL
            OR to_jsonb(p) ->> 'bank_facility_account'             IS NOT NULL
            OR to_jsonb(p) ->> 'bank_limit_id'                     IS NOT NULL
            OR to_jsonb(p) ->> 'bank_limit_ref_no'                 IS NOT NULL);
    INSERT INTO idc_precheck VALUES (3, 'participants with discounting config', n, 'must be 0 on PROD');

    -- 4. information only: open approval actions that would point at dropped invoices
    SELECT count(*) INTO n
      FROM queued_actions
     WHERE action IN ('INVOICE_DISCOUNTING', 'INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION')
       AND deleted IS NULL;
    INSERT INTO idc_precheck VALUES (4, 'live invoice approval actions', n, 'info — soft-deleted by the drop script');

    -- 5. information only: the retired global rate settings the drop script deletes
    SELECT count(*) INTO n
      FROM system_settings
     WHERE setting_key IN ('INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE', 'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE');
    INSERT INTO idc_precheck VALUES (5, 'retired DEFAULT_*_RATE setting rows', n, 'info — deleted by the drop script');

    -- 6. information only: has the new build already booted here?
    SELECT count(*) INTO n
      FROM information_schema.tables
     WHERE table_schema = current_schema()
       AND table_name IN ('idc_invoices', 'idc_debtor_suppliers', 'idc_facilities');
    INSERT INTO idc_precheck VALUES (6, 'idc_* tables already present', n, 'info — 0 before the first boot, 3 after');
END$$;

SELECT check_name, found, expect FROM idc_precheck ORDER BY ord;

-- On a DEV/UAT box, the detail behind check 3 (credit re-captures these after the switch — keep
-- this output as the record of what each facility held):
--   SELECT p.name, to_jsonb(p) - 'id' - 'created' - 'updated' - 'deleted' AS config
--     FROM participants p
--    WHERE p.deleted IS NULL
--      AND (coalesce((to_jsonb(p) ->> 'invoice_discounting_supplier_enabled')::boolean, false)
--           OR coalesce((to_jsonb(p) ->> 'invoice_discounting_debtor_enabled')::boolean, false)
--           OR to_jsonb(p) ->> 'bank_client_id' IS NOT NULL)
--    ORDER BY p.name;
