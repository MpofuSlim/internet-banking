-- Rollback 1.2.9 -> 1.2.8 — remove the seeded rows the 1.2.8 build cannot map
-- ---------------------------------------------------------------------------
-- WHY: first boot of 1.2.9 seeds SEVEN permission rows whose names the 1.2.8 build's
-- @Enumerated(STRING) SystemPermission enum does not contain:
--   ONBOARDING_VIEW, ONBOARDING_INITIATE, ONBOARDING_APPROVE,
--   CLIENT_MAINTAIN_INITIATE, CLIENT_MAINTAIN_APPROVE,
--   INVOICE_DISCOUNTING_EXPORT, INVOICE_DISCOUNTING_LIMITS_MANAGE
-- Role seeding at boot loads every seeded role's EAGER permission set, and login re-reads a
-- user's permissions on every request (SessionValidityInterceptor), so on the rolled-back build
-- any role or user holding one of these throws
--   "No enum constant SystemPermission.ONBOARDING_INITIATE"
-- — the exact incident that stopped `develop` booting against the shared dev database on
-- 2026-09-05 (see dev-park-onboarding-permissions.sql). Because the grant scripts link these
-- rows to System Support, System Support Supervisor, Auditor and Credit Supervisor, a 1.2.8
-- build started over an un-rolled-back 1.2.9 schema fails at context start, not at first login.
--
-- WHEN: ONLY when rolling online-banking back from 1.2.9 to 1.2.8, BEFORE starting the 1.2.8
-- build. That is ALL 1.2.9 seeds that 1.2.8 cannot read: the new table
-- (back_office_change_requests) and the new nullable/defaulted columns are inert on 1.2.8 and
-- stay. Rolling back further than 1.2.8 additionally needs release-1.2.7-rollback.sql.
--
-- ⚠ audit_logs rows carrying the new AuditAction values (ONBOARDING_*/CLIENT_MAINTENANCE_*
-- request events, INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_*) are append-only and are NOT touched
-- here — the Audit Trail screen on 1.2.8 errors on a page containing them. A clean rollback
-- exists only before any of those actions has been taken; after that, roll FORWARD.
--
-- ⚠ Do NOT have run invoice-discounting-retire-global-rate-settings.sql: 1.2.8 reads those two
-- rows for its pricing panel. The per-supplier rate columns stay and are ignored by 1.2.8.
--
-- Idempotent; safe to re-run. Rolling forward to 1.2.9 later re-seeds the permissions on boot;
-- the grants must then be re-run per the runbook (client-dual-control-role-grants.sql,
-- invoice-discounting-export-role-grant.sql, invoice-discounting-limits-role-grant.sql).
-- ---------------------------------------------------------------------------

BEGIN;

-- STEP 0 — what is about to go (expect up to seven rows; note the link counts)
SELECT p.id, p.name, p.deleted,
       (SELECT count(*) FROM role_permissions rp WHERE rp.permissions_id = p.id) AS role_links,
       (SELECT count(*) FROM user_permissions up WHERE up.permissions_id = p.id) AS user_links
FROM permissions p
WHERE p.name IN ('ONBOARDING_VIEW', 'ONBOARDING_INITIATE', 'ONBOARDING_APPROVE',
                 'CLIENT_MAINTAIN_INITIATE', 'CLIENT_MAINTAIN_APPROVE',
                 'INVOICE_DISCOUNTING_EXPORT', 'INVOICE_DISCOUNTING_LIMITS_MANAGE');

-- STEP 1 — grants first (FK order): role links, then direct user links
DELETE FROM role_permissions rp
USING permissions p
WHERE rp.permissions_id = p.id
  AND p.name IN ('ONBOARDING_VIEW', 'ONBOARDING_INITIATE', 'ONBOARDING_APPROVE',
                 'CLIENT_MAINTAIN_INITIATE', 'CLIENT_MAINTAIN_APPROVE',
                 'INVOICE_DISCOUNTING_EXPORT', 'INVOICE_DISCOUNTING_LIMITS_MANAGE');

DELETE FROM user_permissions up
USING permissions p
WHERE up.permissions_id = p.id
  AND p.name IN ('ONBOARDING_VIEW', 'ONBOARDING_INITIATE', 'ONBOARDING_APPROVE',
                 'CLIENT_MAINTAIN_INITIATE', 'CLIENT_MAINTAIN_APPROVE',
                 'INVOICE_DISCOUNTING_EXPORT', 'INVOICE_DISCOUNTING_LIMITS_MANAGE');

-- STEP 2 — the permission rows themselves. A HARD delete, deliberately: a soft-deleted row is
-- invisible to the app but not to the next 1.2.9 boot's seeding, which would insert a second
-- live row per name (permissions.name has no unique constraint) beside the parked one.
DELETE FROM permissions
WHERE name IN ('ONBOARDING_VIEW', 'ONBOARDING_INITIATE', 'ONBOARDING_APPROVE',
               'CLIENT_MAINTAIN_INITIATE', 'CLIENT_MAINTAIN_APPROVE',
               'INVOICE_DISCOUNTING_EXPORT', 'INVOICE_DISCOUNTING_LIMITS_MANAGE');

COMMIT;

-- Verify — must return 0:
--   SELECT count(*) FROM permissions
--   WHERE name IN ('ONBOARDING_VIEW', 'ONBOARDING_INITIATE', 'ONBOARDING_APPROVE',
--                  'CLIENT_MAINTAIN_INITIATE', 'CLIENT_MAINTAIN_APPROVE',
--                  'INVOICE_DISCOUNTING_EXPORT', 'INVOICE_DISCOUNTING_LIMITS_MANAGE');
