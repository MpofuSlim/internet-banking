-- Client dual control — grant the capture and approve permissions
-- ---------------------------------------------------------------------------
-- WHY: back office changes to a client — creating users, linking and unlinking accounts, editing
-- company details, rewriting approval tiers, granting profile access, onboarding an individual — no
-- longer apply when the operator clicks save. They are captured and applied only after a SECOND
-- officer approves, and initial login credentials are emailed at that approval and nowhere else.
--
-- Four new permissions carry that split, plus a fifth that only watches:
--   ONBOARDING_INITIATE        capture an onboarding step (client user, account link, approval
--                              tiers, a new individual profile)
--   ONBOARDING_APPROVE         decide one
--   CLIENT_MAINTAIN_INITIATE   capture a change to a client that already exists (details, status,
--                              user details/mandate/status, user delete, account unlink, profile
--                              access, convert to individual, delete an individual profile)
--   CLIENT_MAINTAIN_APPROVE    decide one
--   ONBOARDING_VIEW            open the Client Approvals queue read-only (an auditor, a team lead,
--                              a support desk) — acts on nothing
--
-- ⚠️ DEPLOY WINDOW — THIS IS THE ONE THAT BITES. The moment the new build starts, those endpoints
-- STOP answering to the permissions that used to reach them (CORPORATE_USERS_MANAGE,
-- CORPORATE_ACCOUNTS_MANAGE, CORPORATE_DETAILS_MANAGE, PROFILE_ACCESS_MANAGE, INDIVIDUALS_MANAGE,
-- APPROVAL_TIERS_MANAGE). Until the capture permissions are granted, the people who do this work
-- every day get Access denied on screens they had yesterday, and only ROLE_ADMIN can act.
-- RUN THIS IN THE SAME RESTART WINDOW AS THE DEPLOY.
--
-- WHAT NEEDS NO SQL: the four permission ROWS are created on the first boot of this build (the
-- startup permission sync walks the permission catalog every boot). The seeded roles also gain them
-- automatically ONLY on an environment where those roles are seeded fresh — seeding never overwrites
-- a role that already exists, which is every environment that has been live. So on any existing
-- environment the grants below are what actually hands the capability out.
--
-- STEP 0 (pre-flight): the boot created the permissions. Expect five rows.
--   SELECT name FROM permissions
--   WHERE name IN ('ONBOARDING_INITIATE','ONBOARDING_APPROVE',
--                  'CLIENT_MAINTAIN_INITIATE','CLIENT_MAINTAIN_APPROVE','ONBOARDING_VIEW');
-- Fewer than five means the new build has not booted here yet — STOP, deploy first.
--
-- STEP 0b (pre-flight): see who is about to lose their screens, so you can check the result after.
--   SELECT r.name AS role, string_agg(p.name, ', ' ORDER BY p.name) AS holds
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p ON p.id = rp.permissions_id
--   WHERE r.deleted IS NULL
--     AND p.name IN ('CORPORATE_USERS_MANAGE','CORPORATE_ACCOUNTS_MANAGE','CORPORATE_DETAILS_MANAGE',
--                    'PROFILE_ACCESS_MANAGE','INDIVIDUALS_MANAGE','APPROVAL_TIERS_MANAGE')
--   GROUP BY r.name ORDER BY r.name;
--
-- Idempotent; safe to re-run. Grants bite live sessions on the holder's next request, so nobody has
-- to sign out and back in.
-- ---------------------------------------------------------------------------

BEGIN;

-- STEP 1 — the MAKER half. Every role that can currently change a client keeps being able to
-- capture that change; it simply no longer applies on its own. This is deliberately mechanical:
-- withhold it from somebody who has the old permission and you have taken their job away, not
-- tightened a control.
INSERT INTO role_permissions (role_id, permissions_id)
SELECT DISTINCT r.id, target.id
FROM roles r
JOIN role_permissions rp ON rp.role_id = r.id
JOIN permissions held ON held.id = rp.permissions_id
JOIN permissions target ON target.name IN ('ONBOARDING_INITIATE', 'CLIENT_MAINTAIN_INITIATE')
WHERE r.deleted IS NULL
  AND held.name IN ('CORPORATE_USERS_MANAGE', 'CORPORATE_ACCOUNTS_MANAGE', 'CORPORATE_DETAILS_MANAGE',
                    'PROFILE_ACCESS_MANAGE', 'INDIVIDUALS_MANAGE', 'APPROVAL_TIERS_MANAGE')
  AND NOT EXISTS (
        SELECT 1 FROM role_permissions existing
        WHERE existing.role_id = r.id AND existing.permissions_id = target.id
      );

-- STEP 2 — the CHECKER half. EDIT THE ROLE NAME before running: it must match roles.name exactly as
-- it appears in Admin -> Roles, and it must NOT be a role whose members also capture, or the same
-- person holds both halves. (The engine still refuses anyone approving their own capture, so this
-- would not break dual control outright — but a team where everybody holds both is a team where the
-- second pair of eyes is whoever is free, not whoever is senior.)
--
-- The supervisor role that oversees client administration is the intended home. On a freshly seeded
-- environment System Support Supervisor already carries both approve permissions and this step is a
-- no-op.
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name IN ('ONBOARDING_APPROVE', 'CLIENT_MAINTAIN_APPROVE')
WHERE r.deleted IS NULL
  AND r.name = 'System Support Supervisor'
  AND NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
      );

-- STEP 3 — the WATCHERS. ONBOARDING_VIEW opens the queue read-only and acts on nothing, so nothing
-- breaks without it: a capturer or an approver can already open the queue on their own permission.
-- It matters only where somebody must watch the queue without being able to touch it. On a fresh
-- environment System Support seeds it via allViews(); on a live one seeding never rewrites an
-- existing role, so without this step the read-only view reaches nobody. Granted to the
-- read-everything role and to the two client-administration roles, so the people who work in this
-- queue keep seeing it even if their capture rights are later withdrawn.
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name = 'ONBOARDING_VIEW'
WHERE r.deleted IS NULL
  AND r.name IN ('Auditor', 'System Support', 'System Support Supervisor')
  AND NOT EXISTS (
        SELECT 1 FROM role_permissions rp
        WHERE rp.role_id = r.id AND rp.permissions_id = p.id
      );

COMMIT;

-- Verify — every role that could change a client can now capture one (must return 0 rows):
--   SELECT r.name
--   FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions held ON held.id = rp.permissions_id
--   WHERE r.deleted IS NULL
--     AND held.name IN ('CORPORATE_USERS_MANAGE','CORPORATE_ACCOUNTS_MANAGE','CORPORATE_DETAILS_MANAGE',
--                       'PROFILE_ACCESS_MANAGE','INDIVIDUALS_MANAGE','APPROVAL_TIERS_MANAGE')
--     AND NOT EXISTS (
--           SELECT 1 FROM role_permissions rp2
--           JOIN permissions p2 ON p2.id = rp2.permissions_id
--           WHERE rp2.role_id = r.id AND p2.name = 'CLIENT_MAINTAIN_INITIATE');
--
-- Verify — somebody can approve (must return at least one role):
--   SELECT r.name FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p ON p.id = rp.permissions_id
--   WHERE r.deleted IS NULL AND p.name IN ('ONBOARDING_APPROVE','CLIENT_MAINTAIN_APPROVE');
-- No row means every captured change will sit in the queue with nobody able to decide it.
--
-- Verify — the watchers (expect Auditor, System Support, System Support Supervisor):
--   SELECT r.name FROM roles r
--   JOIN role_permissions rp ON rp.role_id = r.id
--   JOIN permissions p ON p.id = rp.permissions_id
--   WHERE r.deleted IS NULL AND p.name = 'ONBOARDING_VIEW' ORDER BY r.name;
