-- Rollback 1.2.7 -> 1.2.6 — remove the seeded row the 1.2.6 build cannot map
-- ---------------------------------------------------------------------------
-- WHY: first boot of 1.2.7 seeds the STP_MESSAGES_EXPORT permission row, whose name the
-- 1.2.6 build's @Enumerated(STRING) SystemPermission enum does not contain. Permissions are
-- EAGER-loaded on login and re-read every request (SessionValidityInterceptor), so on the
-- rolled-back build any role holding it (Operations Supervisor after the grant script)
-- throws "No enum constant SystemPermission.STP_MESSAGES_EXPORT" — sign-in for those users
-- and the Roles admin screen break.
--
-- WHEN: ONLY when rolling online-banking back from 1.2.7 to 1.2.6, BEFORE starting the
-- 1.2.6 build. That is ALL 1.2.7 seeds: no new roles, no new Action values, no new client
-- features. (Rolling back further than 1.2.6 additionally needs release-1.2.5-rollback.sql.)
--
-- ⚠ audit_logs rows carrying the new STP_MESSAGES_EXPORTED value are append-only and are
-- NOT touched here — audit-viewer pages containing them will error on 1.2.6. A clean
-- rollback exists only before an export has been taken; after that, roll FORWARD.
--
-- Telegraphic-transfer data needs nothing: 1.2.6 reads purpose_of_payment as free text
-- ('GOODS'/'SERVICES' rows display raw but harmlessly) and ignores the amount_basis column.
-- TT is dark in production, so no live rows exist anyway.
--
-- Idempotent; safe to re-run. Rolling forward to 1.2.7 later re-seeds the permission on
-- boot (the grant excepted — re-run stp-messages-export-role-grant.sql per the runbook).
-- ---------------------------------------------------------------------------

BEGIN;

-- Grants first (FK order), then the permission row. BACK_OFFICE-category, held via roles
-- only, so role_permissions is the only grant table involved.
DELETE FROM role_permissions rp
USING permissions p
WHERE rp.permissions_id = p.id
  AND p.name = 'STP_MESSAGES_EXPORT';

DELETE FROM permissions
WHERE name = 'STP_MESSAGES_EXPORT';

COMMIT;

-- Verify — must return 0:
--   SELECT count(*) FROM permissions WHERE name = 'STP_MESSAGES_EXPORT';
