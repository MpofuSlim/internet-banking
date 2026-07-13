-- Which permission rows does the new CHECK constraint reject?
-- ---------------------------------------------------------------------------
-- Run this when STEP 1 of multi-profile-access.sql fails with
--   "check constraint permissions_name_check ... is violated by some row"
--
-- Cause: the database holds a permissions.name value that is NOT in the SystemPermission
-- enum on this branch — typically a value seeded while running a DIFFERENT feature branch
-- (e.g. INVOICE_DISCOUNTING_*), which AppConfig.setUpPermissions() inserted at the time and
-- nothing has ever removed. The rows are harmless to the app (nothing resolves them) but the
-- CHECK rebuild cannot ignore them.
--
-- Read-only. Safe to run any time.
-- ---------------------------------------------------------------------------

-- 1. The offending rows: every permission name the new constraint would reject.
--    (Keep this list in sync with STEP 1 of multi-profile-access.sql.)
SELECT p.name,
       p.description,
       p.deleted IS NOT NULL AS soft_deleted
FROM permissions p
WHERE p.name NOT IN (
    'ROLE_ADMIN',
    'CORPORATES_VIEW', 'CORPORATE_ACCOUNTS_VIEW', 'CORPORATE_ACCOUNTS_MANAGE',
    'CORPORATE_TRANSACTIONS_VIEW', 'CORPORATE_AUTHORIZATIONS_VIEW',
    'CORPORATE_USERS_VIEW', 'CORPORATE_USERS_MANAGE',
    'PROFILE_ACCESS_VIEW', 'PROFILE_ACCESS_MANAGE',
    'CORPORATE_BENEFICIARIES_VIEW', 'CORPORATE_STANDING_ORDERS_VIEW',
    'CORPORATE_ZIMRA_VIEW', 'CORPORATE_DETAILS_VIEW', 'CORPORATE_DETAILS_MANAGE',
    'TRANSFER_VIEW', 'TRANSFER_INITIATE', 'TRANSFER_APPROVE',
    'RTGS_VIEW', 'RTGS_APPROVE',
    'TELEGRAPHIC_TRANSFER_VIEW', 'TELEGRAPHIC_TRANSFER_PROCESS', 'TELEGRAPHIC_TRANSFER_APPROVE',
    'BATCH_VIEW', 'BATCH_INITIATE', 'BATCH_APPROVE',
    'ZIMRA_VIEW', 'ZIMRA_PROCESS',
    'APPROVAL_TIERS_VIEW', 'APPROVAL_TIERS_MANAGE',
    'SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE',
    'USERS_VIEW', 'USERS_MANAGE', 'ROLES_VIEW', 'ROLES_MANAGE',
    'DEPARTMENTS_VIEW', 'DEPARTMENTS_MANAGE',
    'AUDIT_VIEW', 'AUDIT_EXPORT',
    'ROLE_CLIENT', 'ROLE_CLIENT_ACCOUNT_BALANCE', 'ROLE_CLIENT_ACCOUNT_STATEMENT',
    'ROLE_CLIENT_INITIATE_TRANSACTION', 'ROLE_CLIENT_APPROVE_TRANSACTION',
    'ROLE_CLIENT_VIEW_TRANSACTIONS',
    'ROLE_BACK_OFFICE', 'ROLE_BACK_OFFICE_ADMIN',
    'ROLE_BACK_OFFICE_SYSTEM_SUPPORT', 'ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
    'ROLE_BACK_OFFICE_TELLER', 'ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
    'ROLE_BACK_OFFICE_OPERATIONS_OFFICER', 'ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR'
)
ORDER BY p.name;

-- 2. Is anything still holding those permissions? If BOTH counts are 0 for every row above,
--    they are orphans and can simply be deleted. If a role or user still holds one, DO NOT
--    delete it — add the value to the CHECK list instead (it means the feature is live here).
SELECT p.name,
       count(DISTINCT rp.role_id) AS held_by_roles,
       count(DISTINCT up.user_id) AS held_by_users
FROM permissions p
LEFT JOIN role_permissions rp ON rp.permissions_id = p.id
LEFT JOIN user_permissions up ON up.permissions_id = p.id
WHERE p.name NOT IN (
    -- same list as above; kept short here on purpose — query 1 already named them.
    SELECT unnest(ARRAY[
        'ROLE_ADMIN','CORPORATES_VIEW','CORPORATE_ACCOUNTS_VIEW','CORPORATE_ACCOUNTS_MANAGE',
        'CORPORATE_TRANSACTIONS_VIEW','CORPORATE_AUTHORIZATIONS_VIEW','CORPORATE_USERS_VIEW',
        'CORPORATE_USERS_MANAGE','PROFILE_ACCESS_VIEW','PROFILE_ACCESS_MANAGE',
        'CORPORATE_BENEFICIARIES_VIEW','CORPORATE_STANDING_ORDERS_VIEW','CORPORATE_ZIMRA_VIEW',
        'CORPORATE_DETAILS_VIEW','CORPORATE_DETAILS_MANAGE','TRANSFER_VIEW','TRANSFER_INITIATE',
        'TRANSFER_APPROVE','RTGS_VIEW','RTGS_APPROVE','TELEGRAPHIC_TRANSFER_VIEW',
        'TELEGRAPHIC_TRANSFER_PROCESS','TELEGRAPHIC_TRANSFER_APPROVE','BATCH_VIEW','BATCH_INITIATE',
        'BATCH_APPROVE','ZIMRA_VIEW','ZIMRA_PROCESS','APPROVAL_TIERS_VIEW','APPROVAL_TIERS_MANAGE',
        'SYSTEM_SETTINGS_VIEW','SYSTEM_SETTINGS_MANAGE','USERS_VIEW','USERS_MANAGE','ROLES_VIEW',
        'ROLES_MANAGE','DEPARTMENTS_VIEW','DEPARTMENTS_MANAGE','AUDIT_VIEW','AUDIT_EXPORT',
        'ROLE_CLIENT','ROLE_CLIENT_ACCOUNT_BALANCE','ROLE_CLIENT_ACCOUNT_STATEMENT',
        'ROLE_CLIENT_INITIATE_TRANSACTION','ROLE_CLIENT_APPROVE_TRANSACTION',
        'ROLE_CLIENT_VIEW_TRANSACTIONS','ROLE_BACK_OFFICE','ROLE_BACK_OFFICE_ADMIN',
        'ROLE_BACK_OFFICE_SYSTEM_SUPPORT','ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR',
        'ROLE_BACK_OFFICE_TELLER','ROLE_BACK_OFFICE_TELLER_SUPERVISOR',
        'ROLE_BACK_OFFICE_OPERATIONS_OFFICER','ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR'
    ])
)
GROUP BY p.name
ORDER BY p.name;
