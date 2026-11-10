-- Bank ZIMRA tax (back office) — readiness check
-- ---------------------------------------------------------------------------
-- READ-ONLY. Every statement is a SELECT; nothing here changes a row. Run it by hand, before
-- granting ZIMRA_TAX_PAY_INITIATE / ZIMRA_TAX_PAY_APPROVE to anyone, and again after finance's
-- first registration.
--
-- WHY: the bank's own ZIMRA registration and tax payments live on the BACK-OFFICE participant
-- itself (its tin / taxpayer_name, and client_accounts rows flagged zimra_tax_account). This
-- checks the three things the feature silently depends on, none of which the application can
-- tell you from a screen:
--   1. There is exactly ONE back-office participant.
--   2. Its approval type is NOT SIMPLE. Under SIMPLE the maker's own capture is approved in the
--      same breath, so a bank tax payment would need no second person. (A maker without the
--      approve permission is refused instead, which stops payments altogether.)
--   3. Whether it runs 2FA: with it off, finance confirm a registration and a checker approves
--      a payment with no one-time code.
-- Account numbers are shown by their last four digits only.
-- ---------------------------------------------------------------------------

-- 1. The back-office participant. EXPECT: exactly one row; auth_type BASIC, EXTENDED or TIERED
--    (never SIMPLE); tin and taxpayer_name NULL before the first registration.
SELECT p.id,
       p.name,
       p.auth_type,
       p.two_factor_auth_enabled,
       p.tin,
       p.taxpayer_name
FROM participants p
WHERE p.participant_type = 'BACK_OFFICE'
  AND p.deleted IS NULL;

-- 2. Accounts linked to the back-office participant. EXPECT: no rows before the first
--    registration. After it: one row per nominated account, read_only_account = false,
--    zimra_tax_account = true (false on an account a later registration dropped — the row is
--    kept on purpose). A 6-character number is a general-ledger account; branch_id is the branch
--    it posts in (blank = head office).
SELECT a.id,
       right(a.account_number, 4)  AS account_last_four,
       length(a.account_number)    AS account_number_length,
       a.name                      AS holder_name,
       a.currency,
       a.account_type,
       a.branch_id,
       a.branch_name,
       a.read_only_account,
       a.zimra_tax_account,
       a.created
FROM client_accounts a
JOIN participants p ON p.id = a.participant_id
WHERE p.participant_type = 'BACK_OFFICE'
  AND p.deleted IS NULL
  AND a.deleted IS NULL
ORDER BY a.created;

-- 3. Migration: any OTHER participant registered under the same TIN as the back office (the
--    old "bank corporate"). ZIMRA holds ONE account set per TIN — whichever side registered
--    last — so two local registrations of one TIN disagree with ZIMRA about one of them.
--    EXPECT after migration: the corporate still listed here until someone clears it, but with
--    its ZIMRA domestic tax feature switched OFF (query 5).
SELECT p.id,
       p.name,
       p.participant_type,
       p.tin,
       p.taxpayer_name
FROM participants p
WHERE p.deleted IS NULL
  AND p.tin IS NOT NULL
  AND trim(p.tin) IN (SELECT trim(b.tin)
                      FROM participants b
                      WHERE b.participant_type = 'BACK_OFFICE'
                        AND b.deleted IS NULL
                        AND b.tin IS NOT NULL)
ORDER BY p.participant_type, p.name;

-- 4. Every TIN registered on more than one participant, whoever they are. EXPECT: no rows.
SELECT trim(p.tin)                                   AS tin,
       count(*)                                      AS participants,
       string_agg(p.name, ' | ' ORDER BY p.name)     AS names
FROM participants p
WHERE p.deleted IS NULL
  AND p.tin IS NOT NULL
  AND trim(p.tin) <> ''
GROUP BY trim(p.tin)
HAVING count(*) > 1;

-- 5. Tax accounts still nominated on those other participants (query 3). These can still pay
--    domestic tax from the client side until the corporate's ZIMRA domestic tax feature is
--    switched off on its Details tab.
SELECT p.name                      AS participant,
       right(a.account_number, 4)  AS account_last_four,
       a.currency,
       a.zimra_tax_account
FROM client_accounts a
JOIN participants p ON p.id = a.participant_id
WHERE a.deleted IS NULL
  AND a.zimra_tax_account = true
  AND p.deleted IS NULL
  AND p.participant_type <> 'BACK_OFFICE'
  AND p.tin IS NOT NULL
  AND trim(p.tin) IN (SELECT trim(b.tin)
                      FROM participants b
                      WHERE b.participant_type = 'BACK_OFFICE'
                        AND b.deleted IS NULL
                        AND b.tin IS NOT NULL)
ORDER BY p.name;

-- 6. Who holds the two permissions, and whether anyone holds BOTH. EXPECT: named finance staff
--    only; nobody in both columns (maker and checker must be different people — the system
--    refuses a maker approving their own payment, but one person holding both halves can
--    still approve a colleague's and capture their own).
SELECT u.username,
       r.name                                                        AS role,
       bool_or(pm.name = 'ZIMRA_TAX_PAY_INITIATE')                   AS can_capture_and_register,
       bool_or(pm.name = 'ZIMRA_TAX_PAY_APPROVE')                    AS can_approve
FROM users u
JOIN user_roles ur        ON ur.user_id = u.id
JOIN roles r              ON r.id = ur.roles_id AND r.deleted IS NULL
JOIN role_permissions rp  ON rp.role_id = r.id
JOIN permissions pm       ON pm.id = rp.permissions_id
WHERE u.deleted IS NULL
  AND pm.name IN ('ZIMRA_TAX_PAY_INITIATE', 'ZIMRA_TAX_PAY_APPROVE')
GROUP BY u.username, r.name
ORDER BY u.username;
