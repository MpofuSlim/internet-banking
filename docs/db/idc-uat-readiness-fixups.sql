-- ============================================================================
-- Invoice discounting — fix-ups the readiness check found on the UAT database
-- (13.247.249.182:7095), 2026-09-22. Run AFTER idc-uat-clean-slate.sql.
--
-- Each section is lifted from the deploy script named beside it, so the
-- environment ends up exactly where those scripts would have left it. All
-- idempotent; one transaction.
--
-- Findings this answers (readiness check block → fix):
--   2  ROLE_CLIENT_CONFIRM_INVOICE carries the FIRST wording   → section 1
--   3  NO role holds INVOICE_DISCOUNTING_LIMITS_MANAGE, so only ROLE_ADMIN
--      can do Part 1 (enable the anchor, size the facility)   → section 2
--   7  the partial unique indexes are missing                  → section 3
--   9  the retired global DEFAULT_*_RATE rows are still there  → section 4
-- ============================================================================

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. Confirm Invoice permission wording
--    (= docs/db/invoice-discounting-confirm-invoice-permission.sql)
-- ---------------------------------------------------------------------------
UPDATE permissions
SET description = 'Allows you to confirm invoices that suppliers submit against your organisation for discounting (users who can approve transactions can confirm without it)'
WHERE name = 'ROLE_CLIENT_CONFIRM_INVOICE';

-- ---------------------------------------------------------------------------
-- 2. Who sizes facilities on this environment
--    (= docs/db/invoice-discounting-limits-role-grant.sql, role filled in)
--
--    No seeded role carries LIMITS_MANAGE by design (credit has not yet named
--    who sizes facilities in production — pack section J asks). For the UAT
--    run it goes on Credit Supervisor: beatrice.InnBucks (the pack's Part 1
--    login), dmadya and lkuwaza. malcom.InnBucks is a Credit Officer and will
--    NOT get it — take him off Part 1 in A4, or change the role name below.
--    Sizing a facility and approving invoices against it are still different
--    permissions; this only decides which role holds the sizing one here.
-- ---------------------------------------------------------------------------
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name = 'INVOICE_DISCOUNTING_LIMITS_MANAGE'
WHERE r.deleted IS NULL
  AND r.name = 'Credit Supervisor'
  AND NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
      );

-- ---------------------------------------------------------------------------
-- 3. The partial unique indexes — one in-flight invoice per (number, anchor,
--    supplier) (pack 2.7), one live approved-supplier row per pair, one live
--    facility per client (= docs/db/idc-schema-indexes.sql)
-- ---------------------------------------------------------------------------
CREATE UNIQUE INDEX IF NOT EXISTS idc_invoices_active_number_unique
    ON idc_invoices (invoice_number, debtor_participant_id, supplier_participant_id)
    WHERE status NOT IN ('REJECTED', 'CANCELLED', 'COMPLETED', 'ERROR')
      AND deleted IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idc_debtor_suppliers_live_pair_unique
    ON idc_debtor_suppliers (debtor_participant_id, supplier_participant_id)
    WHERE deleted IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idc_facilities_live_participant_unique
    ON idc_facilities (participant_id)
    WHERE deleted IS NULL;

-- ---------------------------------------------------------------------------
-- 4. Retire the global default rates — nothing reads them since pricing went
--    per supplier; a stale enabled row on the settings screen invites an
--    admin to "fix" a rate there and see nothing change
--    (idc-schema-drop-legacy.sql deletes them too)
-- ---------------------------------------------------------------------------
DELETE FROM system_settings
WHERE setting_key IN ('INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE',
                      'INVOICE_DISCOUNTING_DEFAULT_FEE_RATE');

COMMIT;

-- Verify — re-run blocks 2, 3, 7 and 9 of idc-uat-readiness-check.sql. Expect:
--   block 3: Credit Supervisor now lists INVOICE_DISCOUNTING_LIMITS_MANAGE
--   block 7: all three index names
--   block 9: no DEFAULT_*_RATE rows
-- A Credit Supervisor already signed in should sign out and back in before
-- Part 1, so the new grant is on their session for certain.
