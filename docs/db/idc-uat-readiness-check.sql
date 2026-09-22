-- ============================================================================
-- Invoice discounting — READ-ONLY readiness check before an end-to-end UAT run
--
-- Run AFTER idc-uat-clean-slate.sql, on the same database (the one behind
-- 13.247.249.182:7095). Nothing here writes. Each block says what it must
-- show; a block that shows otherwise names the script or screen that fixes it.
--
-- What it covers is exactly what the clean slate deliberately leaves alone:
-- the feature switch, the permission rows and who holds them, the deploy SQL
-- of earlier rounds, the recipient rows, and the login fixtures the pack names.
-- Prepared 2026-09-22.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Feature switch. INVOICE_DISCOUNTING must be ON for CORPORATE (a type rule,
--    participant_id IS NULL). Expect one row, enabled = true. Anything else →
--    Admin → Client Features, switch Corporate on (no restart). A per-client
--    override row for the supplier/anchor should NOT exist — one that says
--    false silently hides the feature from that one client.
-- ---------------------------------------------------------------------------
SELECT 'feature switch' AS check_, participant_type, participant_id, enabled
  FROM client_feature_settings
 WHERE feature = 'INVOICE_DISCOUNTING' AND deleted IS NULL
 ORDER BY participant_id NULLS FIRST;

-- ---------------------------------------------------------------------------
-- 2. Permission rows seeded by the build. Expect all SIX names. A missing
--    back-office one means the site is not running the Round-3 build; a
--    ROLE_CLIENT_CONFIRM_INVOICE description that is the bare enum name →
--    run invoice-discounting-confirm-invoice-permission.sql.
-- ---------------------------------------------------------------------------
SELECT 'permissions' AS check_, name, description
  FROM permissions
 WHERE name IN ('INVOICE_DISCOUNTING_VIEW', 'INVOICE_DISCOUNTING_PROCESS',
                'INVOICE_DISCOUNTING_APPROVE', 'INVOICE_DISCOUNTING_EXPORT',
                'INVOICE_DISCOUNTING_LIMITS_MANAGE', 'ROLE_CLIENT_CONFIRM_INVOICE')
   AND deleted IS NULL
 ORDER BY name;

-- ---------------------------------------------------------------------------
-- 3. Which back-office roles carry which invoice permission. Expect:
--      Credit Officer     → VIEW, PROCESS
--      Credit Supervisor  → VIEW, PROCESS, APPROVE, EXPORT
--      LIMITS_MANAGE      → NO seeded role by design; it must have been granted
--                           to the credit role that sizes facilities
--                           (invoice-discounting-limits-role-grant.sql) — or
--                           only ROLE_ADMIN can do Part 1.
-- ---------------------------------------------------------------------------
SELECT 'role grants' AS check_, r.name AS role_, string_agg(p.name, ', ' ORDER BY p.name) AS invoice_permissions
  FROM roles r
  JOIN role_permissions rp ON rp.role_id = r.id
  JOIN permissions p       ON p.id = rp.permissions_id
 WHERE r.deleted IS NULL
   AND p.name LIKE 'INVOICE_DISCOUNTING_%'
 GROUP BY r.name
 ORDER BY r.name;

-- ---------------------------------------------------------------------------
-- 4. The pack's back-office logins and what they can actually do (A4).
--    Part 1 needs LIMITS_MANAGE on beatrice/malcom (or ROLE_ADMIN).
--    Part 4 needs PROCESS on wmaumbe/cnyamadzawo and APPROVE on dmadya/lkuwaza,
--    and the reviewer MUST differ from the approver (dual control).
-- ---------------------------------------------------------------------------
SELECT 'bo logins' AS check_, c.username, u.active,
       string_agg(DISTINCT r.name, ', ') AS roles,
       string_agg(DISTINCT p.name, ', ') FILTER (WHERE p.name LIKE 'INVOICE_DISCOUNTING_%' OR p.name = 'ROLE_ADMIN')
           AS effective_invoice_authority
  FROM users u
  JOIN credentials c            ON c.id = u.credential_id
  LEFT JOIN user_roles ur       ON ur.user_id = u.id
  LEFT JOIN roles r             ON r.id = ur.roles_id AND r.deleted IS NULL
  LEFT JOIN role_permissions rp ON rp.role_id = r.id
  LEFT JOIN permissions p       ON p.id = rp.permissions_id
 WHERE u.deleted IS NULL
   AND c.username IN ('beatrice.InnBucks', 'malcom.InnBucks',
                      'wmaumbe', 'cnyamadzawo', 'dmadya', 'lkuwaza')
 GROUP BY c.username, u.active
 ORDER BY c.username;

-- ---------------------------------------------------------------------------
-- 5. The client fixture. Supplier + anchor must exist, be CORPORATE, active,
--    and the anchor must NOT be the supplier. Note each one's auth type — the
--    pack's Part 3 "under each of the anchor's approval rules" depends on it,
--    and a TIERED anchor whose tiers miss the invoice amount parks the
--    submission (BO "Resend to Debtor" is the recovery).
-- ---------------------------------------------------------------------------
SELECT 'clients' AS check_, name, participant_type, active, auth_type, two_factor_auth_enabled
  FROM participants
 WHERE deleted IS NULL
   AND name IN ('ABC Holdings', 'Probrands')
 ORDER BY name;

-- ---------------------------------------------------------------------------
-- 6. Who can act for each fixture client — the pack's tim.ABC (initiate) and
--    pBanda.ABC (approve), plus whoever confirms for the anchor. A confirmer
--    is any anchor user holding ROLE_CLIENT_APPROVE_TRANSACTION, or one holding
--    ROLE_CLIENT_CONFIRM_INVOICE, whether on the home mandate (user_permissions)
--    or through a profile link (user_profile_access_permissions). Expect at
--    least ONE confirmer row for the anchor, or Part 3 cannot start (pack A4,
--    "to be confirmed before the session").
-- ---------------------------------------------------------------------------
SELECT 'home mandates' AS check_, pa.name AS client, c.username, u.active,
       string_agg(p.name, ', ' ORDER BY p.name) AS permissions
  FROM users u
  JOIN credentials c        ON c.id = u.credential_id
  JOIN participants pa      ON pa.id = u.participant_id
  LEFT JOIN user_permissions up ON up.user_id = u.id
  LEFT JOIN permissions p   ON p.id = up.permissions_id
                           AND p.name IN ('ROLE_CLIENT_INITIATE_TRANSACTION',
                                          'ROLE_CLIENT_APPROVE_TRANSACTION',
                                          'ROLE_CLIENT_CONFIRM_INVOICE')
 WHERE u.deleted IS NULL
   AND pa.deleted IS NULL
   AND pa.name IN ('ABC Holdings', 'Probrands')
 GROUP BY pa.name, c.username, u.active
 ORDER BY pa.name, c.username;

SELECT 'profile links' AS check_, pa.name AS acts_for, c.username, upa.active,
       string_agg(p.name, ', ' ORDER BY p.name) AS link_permissions
  FROM user_profile_access upa
  JOIN users u              ON u.id = upa.user_id AND u.deleted IS NULL
  JOIN credentials c        ON c.id = u.credential_id
  JOIN participants pa      ON pa.id = upa.participant_id
  LEFT JOIN user_profile_access_permissions upp ON upp.user_profile_access_id = upa.id
  LEFT JOIN permissions p   ON p.id = upp.permissions_id
 WHERE upa.deleted IS NULL
   AND pa.name IN ('ABC Holdings', 'Probrands')
 GROUP BY pa.name, c.username, upa.active
 ORDER BY pa.name, c.username;

-- ---------------------------------------------------------------------------
-- 7. Deploy SQL of earlier rounds. Expect the partial unique index on
--    debtor_suppliers (else invoice-discounting-debtor-suppliers.sql) and the
--    active-invoice uniqueness index (else invoice-discounting-constraints.sql
--    was never run — the build predates it).
-- ---------------------------------------------------------------------------
SELECT 'indexes' AS check_, tablename, indexname
  FROM pg_indexes
 WHERE indexname IN ('debtor_suppliers_live_pair_unique', 'uk_invoices_active_number_debtor_client')
 ORDER BY indexname;

-- ---------------------------------------------------------------------------
-- 8. Round-3 columns exist (proves the site booted the Round-3 build against
--    this database at least once — ddl-auto adds them). Expect 4 rows.
-- ---------------------------------------------------------------------------
SELECT 'round-3 columns' AS check_, table_name, column_name
  FROM information_schema.columns
 WHERE (table_name = 'participants' AND column_name = 'bank_facility_account')
    OR (table_name = 'invoices'     AND column_name IN ('supplier_approved_at', 'bank_charge_amount', 'debtor_confirmed_by'))
 ORDER BY table_name, column_name;

-- ---------------------------------------------------------------------------
-- 9. Notification recipients. Runtime rows win over config-server; absent or
--    disabled → the serviceConfig value (staging config-server carries
--    invoiceReviewNotificationRecipients = creditoperations@innbucks.co.zw and
--    NO register recipients). Set/confirm both from Admin → System Settings
--    before Part 4 (4.x "pending review" email) and the 07:00 register (4.14):
--      INVOICE_REVIEW_NOTIFICATION_RECIPIENTS / _CC_RECIPIENTS
--      INVOICE_DISBURSEMENT_REGISTER_RECIPIENTS / _CC_RECIPIENTS
-- ---------------------------------------------------------------------------
SELECT 'recipients' AS check_, setting_key, enabled, setting_value
  FROM system_settings
 WHERE setting_key LIKE 'INVOICE_%'
   AND deleted IS NULL
 ORDER BY setting_key;

-- ---------------------------------------------------------------------------
-- 10. Pending-action headroom. maxUserPendingActions (default 5) counts a
--     maker's OPEN actions; after the clean slate tim.ABC should have none.
--     Expect 0 rows.
-- ---------------------------------------------------------------------------
SELECT 'open actions per maker' AS check_, q.created_by, q.action, count(*)
  FROM queued_actions q
 WHERE q.deleted IS NULL
   AND q.status = 'PENDING'
   AND q.created_by IN (SELECT u.id FROM users u JOIN credentials c ON c.id = u.credential_id
                         WHERE c.username IN ('tim.ABC', 'pBanda.ABC'))
 GROUP BY q.created_by, q.action;
