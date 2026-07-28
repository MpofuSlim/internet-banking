-- Individual (retail) banking — deploy SQL
--
-- WHEN: run AFTER the new build has started once, then have staff re-login.
--
-- WHY THIS IS NEEDED AT ALL
-- The app seeds the two new permission ROWS itself on boot (AppConfig.setUpPermissions iterates
-- SystemPermission), and EnumCheckConstraintReconciler rebuilds the permissions.name CHECK from the enum
-- on every boot — so there is NO manual ALTER and NO permission insert to do here.
--
-- What the app does NOT do is add new permissions to EXISTING roles. AppConfig.setUpRoles calls
-- RoleServiceImpl.postIfNotFound: a seeded role is inserted once and never touched again, deliberately,
-- so that a permission set an operator edited at runtime survives restarts. The consequence is that on an
-- environment where the roles already exist (i.e. every environment except a brand new database),
-- INDIVIDUALS_VIEW / INDIVIDUALS_MANAGE reach NOBODY except ROLE_ADMIN until the grants below are run.
--
-- Symptom if skipped: the Individuals menu item and pages are invisible to every back office user, and the
-- onboarding endpoint returns 403 — for staff whose role the code says should have it.
--
-- The client feature matrix needs no permission work: its table is created by ddl-auto (new table, so no
-- ALTER trap), its cells are seeded on boot from the ClientFeature enum defaults, and its admin screen
-- rides the existing SYSTEM_SETTINGS_VIEW / SYSTEM_SETTINGS_MANAGE permissions the roles already hold.
-- It DOES need the two partial unique indexes in STEP 5 — JPA cannot express them, and without them a
-- simultaneous multi-instance boot can duplicate a matrix cell and make a toggle silently ineffective.
--
-- Idempotent: safe to re-run.

-- STEP 1 — sanity check: the permission rows must already exist (the app seeds them on boot).
-- Expect 2 rows. If you get 0, the new build has not started yet — start it, then run this script.
SELECT name FROM permissions WHERE name IN ('INDIVIDUALS_VIEW', 'INDIVIDUALS_MANAGE');

-- STEP 2 — grant INDIVIDUALS_VIEW to the roles that can already open a client's ACCOUNTS.
--
-- Keyed on CORPORATE_ACCOUNTS_VIEW, NOT on CORPORATES_VIEW. An individual's landing tab is its linked
-- accounts, served by the shared /api/back-office/accounts/** API, which is gated on CORPORATE_ACCOUNTS_VIEW.
-- Granting INDIVIDUALS_VIEW to a role without it (Teller, Operations Officer) produces a page that renders
-- and then 403s its own accounts table. Matches SeededRole, where INDIVIDUALS_VIEW now reaches System
-- Support, System Support Supervisor and Auditor through allViews() only.
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.name = 'INDIVIDUALS_VIEW'
WHERE r.deleted IS NULL
  AND EXISTS (SELECT 1
              FROM role_permissions rp
                       JOIN permissions cp ON cp.id = rp.permissions_id
              WHERE rp.role_id = r.id
                AND cp.name = 'CORPORATE_ACCOUNTS_VIEW')
  AND NOT EXISTS (SELECT 1
                  FROM role_permissions rp2
                  WHERE rp2.role_id = r.id
                    AND rp2.permissions_id = p.id);

-- STEP 3 — grant INDIVIDUALS_MANAGE to the roles that already administer corporate profiles.
-- (System Support and System Support Supervisor — i.e. the roles holding CORPORATE_DETAILS_MANAGE.)
INSERT INTO role_permissions (role_id, permissions_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.name = 'INDIVIDUALS_MANAGE'
WHERE r.deleted IS NULL
  AND EXISTS (SELECT 1
              FROM role_permissions rp
                       JOIN permissions cp ON cp.id = rp.permissions_id
              WHERE rp.role_id = r.id
                AND cp.name = 'CORPORATE_DETAILS_MANAGE')
  AND NOT EXISTS (SELECT 1
                  FROM role_permissions rp2
                  WHERE rp2.role_id = r.id
                    AND rp2.permissions_id = p.id);

-- STEP 4 — verify. Expect INDIVIDUALS_VIEW on the corporate-viewing roles and INDIVIDUALS_MANAGE on the
-- two System Support roles.
SELECT r.name AS role, p.name AS permission
FROM roles r
         JOIN role_permissions rp ON rp.role_id = r.id
         JOIN permissions p ON p.id = rp.permissions_id
WHERE p.name IN ('INDIVIDUALS_VIEW', 'INDIVIDUALS_MANAGE')
ORDER BY r.name, p.name;

-- STEP 5 — enforce one row per matrix cell.
--
-- seedMissingCells() is a check-then-insert and runs on EVERY instance's boot, so two instances starting
-- together can each insert the same type rule. A duplicate is corrosive rather than loud: applyTypeRule
-- updates whichever row findFirst returns while resolution may read the other, so a toggle appears to save
-- and silently does not take effect. Partial indexes, because NULLs are distinct in Postgres — a plain
-- UNIQUE(feature, participant_type, participant_id) would NOT stop duplicate type rules, and JPA cannot
-- express a partial index, so it must live here.
CREATE UNIQUE INDEX IF NOT EXISTS client_feature_settings_type_rule_uniq
    ON client_feature_settings (feature, participant_type)
    WHERE participant_id IS NULL AND deleted IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS client_feature_settings_client_override_uniq
    ON client_feature_settings (feature, participant_id)
    WHERE participant_id IS NOT NULL AND deleted IS NULL;

-- If either index fails to create, duplicates already exist — find and remove them before retrying:
--   SELECT feature, participant_type, count(*) FROM client_feature_settings
--   WHERE participant_id IS NULL AND deleted IS NULL GROUP BY 1,2 HAVING count(*) > 1;

-- STEP 6 — verify the feature matrix seeded itself on boot. Expect **30 rows**: 15 features x 2 client
-- types (participant_id IS NULL = the type-level rule).
--
-- Corporates are enabled on everything they use today; individuals only on the retail-appropriate ones.
-- FIVE features are legitimately OFF for CORPORATES TOO and that is not a fault to be corrected here:
-- TELEGRAPHIC_TRANSFER, ZIPIT, MULTI_PROFILE_ACCESS, ZIMRA_CUSTOMS_DUTY and ZIMRA_DOMESTIC_TAX all ship
-- dark and are turned on from Admin > Client Features when each is ready. Switching one on with SQL here
-- skips that decision.
SELECT feature, participant_type, enabled
FROM client_feature_settings
WHERE participant_id IS NULL
ORDER BY feature, participant_type;
