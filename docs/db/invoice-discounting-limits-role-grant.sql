-- Invoice discounting — credit-team split: grant INVOICE_DISCOUNTING_LIMITS_MANAGE
-- ---------------------------------------------------------------------------
-- WHY: UAT round 1 (section J): "there is need for specific rights within the credit team".
-- INVOICE_DISCOUNTING_PROCESS used to gate BOTH sizing a client's facility AND reviewing the
-- invoices drawn against it, so the two jobs could not be held by different people. Setting a
-- limit now needs INVOICE_DISCOUNTING_LIMITS_MANAGE. Credit Officer and Credit Supervisor
-- deliberately do NOT carry it — that separation is the whole point.
--
-- NO SEEDED ROLE CARRIES IT EITHER (decision 2026-08-28). The credit team is still confirming
-- who does this job, so shipping a "Credit Limits Officer" role would have pre-empted that by
-- handing the capability to whoever already held the role's name. It is granted by hand instead,
-- and SeededRoleTest.DELIBERATELY_ADMIN_ONLY records the decision so the gap reads as deliberate.
--
-- WHAT NEEDS NO SQL: the INVOICE_DISCOUNTING_LIMITS_MANAGE permission ROW is created on the first
-- boot of this build (AppConfig.setUpPermissions walks SystemPermission with postIfNotFound, every
-- boot). So there is nothing to run before the deploy, and nothing to run to create the permission.
--
-- ⚠️ DEPLOY WINDOW. The moment the new build starts, /api/back-office/client/*/invoice-discounting
-- stops answering to INVOICE_DISCOUNTING_PROCESS, so until the permission is granted to somebody
-- ONLY ROLE_ADMIN can set a discounting limit. Close it from Admin -> Roles (add the permission to
-- whichever role credit confirms) — this script is only the scripted equivalent for environments
-- where doing it by hand is awkward. Either way it bites live sessions on their next request
-- (SessionValidityInterceptor), so nobody has to sign out and back in.
--
-- WHEN TO RUN: after the first boot of this build, per environment, ONCE CREDIT HAS CONFIRMED WHO
-- SIZES FACILITIES. Idempotent; safe to re-run.
-- ---------------------------------------------------------------------------

-- STEP 0 (pre-flight): the boot created the permission. Expect exactly one row.
--   SELECT name FROM permissions WHERE name = 'INVOICE_DISCOUNTING_LIMITS_MANAGE';
-- No row means the new build has not booted here yet — STOP, deploy first.

-- STEP 1 — PICK ONE. Both are idempotent; running the wrong one grants nothing dangerous, but
-- prefer 1A: a role is visible on the Roles screen, whereas a direct user grant is invisible
-- there and is the kind of access nobody remembers to revoke.

-- 1A (PREFERRED): add the permission to an existing back-office role.
-- EDIT THE ROLE NAME — it must match roles.name exactly as it appears in Admin -> Roles.
BEGIN;

INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name = 'INVOICE_DISCOUNTING_LIMITS_MANAGE'
WHERE r.deleted IS NULL
  AND r.name = 'REPLACE WITH THE ROLE CREDIT CONFIRMS'
  AND NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
      );

COMMIT;

-- 1B (only if credit names PEOPLE rather than a role): grant it directly to named users.
-- EDIT THE EMAIL LIST. Deliberately not pre-filled — the UAT names are not the production ones.
-- BEGIN;
--
-- INSERT INTO user_permissions (user_id, permissions_id)
-- SELECT u.id, p.id
-- FROM users u
-- JOIN participants pa ON pa.id = u.participant_id AND pa.participant_type = 'BACK_OFFICE'
-- JOIN permissions p   ON p.name = 'INVOICE_DISCOUNTING_LIMITS_MANAGE'
-- WHERE u.deleted IS NULL
--   AND lower(u.email) IN (
--         'first.limits.officer@innbucks.co.zw',
--         'second.limits.officer@innbucks.co.zw'
--       )
--   AND NOT EXISTS (
--         SELECT 1 FROM user_permissions up
--         WHERE up.user_id = u.id AND up.permissions_id = p.id
--       );
--
-- COMMIT;

-- VERIFY 1 — who can now set limits, by either route. An EMPTY result means the limit form is
-- still shut to everyone but ROLE_ADMIN.
--   SELECT u.email, coalesce(r.name, 'DIRECT GRANT') AS via
--   FROM users u
--   LEFT JOIN user_roles ur       ON ur.user_id = u.id
--   LEFT JOIN roles r             ON r.id = ur.roles_id AND r.deleted IS NULL
--   LEFT JOIN role_permissions rp ON rp.role_id = r.id
--   LEFT JOIN permissions rpp     ON rpp.id = rp.permissions_id
--   LEFT JOIN user_permissions up ON up.user_id = u.id
--   LEFT JOIN permissions upp     ON upp.id = up.permissions_id
--   WHERE u.deleted IS NULL
--     AND 'INVOICE_DISCOUNTING_LIMITS_MANAGE' IN (coalesce(rpp.name, ''), coalesce(upp.name, ''))
--   ORDER BY u.email;

-- VERIFY 2 — the separation actually holds. Expect ZERO rows: nobody should hold BOTH
-- INVOICE_DISCOUNTING_LIMITS_MANAGE and INVOICE_DISCOUNTING_PROCESS, or the split is decorative.
-- A row here is a person who can size a facility AND review what is drawn against it. That may be
-- a deliberate small-team compromise — but it should be a decision, not a surprise.
--   SELECT u.email
--   FROM users u
--   JOIN user_roles ur       ON ur.user_id = u.id
--   JOIN roles r             ON r.id = ur.roles_id AND r.deleted IS NULL
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p       ON p.id = rp.permissions_id
--   WHERE u.deleted IS NULL
--     AND p.name IN ('INVOICE_DISCOUNTING_LIMITS_MANAGE', 'INVOICE_DISCOUNTING_PROCESS')
--   GROUP BY u.email
--   HAVING count(DISTINCT p.name) = 2;
