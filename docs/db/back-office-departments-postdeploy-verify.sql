-- Back Office Department Segregation — POST-DEPLOY VERIFICATION (read-only)
-- ---------------------------------------------------------------------------
-- Run this AFTER the new build is up to confirm the deploy landed, regardless of
-- what order the runbook steps actually ran in. EVERY query here is a SELECT —
-- nothing is mutated, safe to run any number of times.
--
-- Each check states the EXPECTED result. Anything else = follow the "if wrong" note.
-- Checks A–F confirm the deploy itself; check G diagnoses the live "supervisors
-- aren't getting approval notifications" symptom.
-- ---------------------------------------------------------------------------


-- ===========================================================================
-- A. STEP 1 landed — permissions.name CHECK allows the new department values
-- ===========================================================================
-- EXPECT: both columns TRUE.
-- If FALSE: the CHECK was never widened. (The app could only have booted if the
-- constraint already allowed the values OR seeding silently no-op'd — investigate;
-- a FALSE here means a future enum add on this column will fail seeding.)
SELECT
    bool_or(def LIKE '%DEPARTMENTS_VIEW%')   AS check_has_departments_view,
    bool_or(def LIKE '%DEPARTMENTS_MANAGE%') AS check_has_departments_manage
FROM (
    SELECT pg_get_constraintdef(oid) AS def
    FROM pg_constraint
    WHERE conrelid = 'permissions'::regclass AND contype = 'c'
) c;


-- ===========================================================================
-- B. Service seeded the two permission ROWS
-- ===========================================================================
-- EXPECT: exactly 2 rows (DEPARTMENTS_MANAGE, DEPARTMENTS_VIEW).
-- If <2: startup permission seeding did not complete — check boot logs for a
-- permissions_name_check violation (means A failed before this build started).
SELECT name FROM permissions
WHERE name IN ('DEPARTMENTS_VIEW', 'DEPARTMENTS_MANAGE')
ORDER BY name;


-- ===========================================================================
-- C. ddl-auto created the schema (participant_groups + group_id columns)
-- ===========================================================================
-- C.1 group_id column present on all four tables. EXPECT: 4 rows.
-- If <4: the new build never booted against this DB, or ddl-auto is disabled.
SELECT table_name, column_name, is_nullable
FROM information_schema.columns
WHERE column_name = 'group_id'
  AND table_name IN ('users', 'transactions', 'batches', 'queued_actions')
ORDER BY table_name;

-- C.2 participant_groups exists with its expected columns (name, description, active).
-- EXPECT: rows for name / participant_id / description / active (+ audit columns).
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_name = 'participant_groups'
ORDER BY ordinal_position;


-- ===========================================================================
-- D. Seeded role grants for the new permissions
-- ===========================================================================
-- EXPECT: 'System Support Supervisor' -> DEPARTMENTS_MANAGE (and DEPARTMENTS_VIEW),
--         every read-capable back office role -> DEPARTMENTS_VIEW.
-- If System Support Supervisor lacks DEPARTMENTS_MANAGE: the seeded-role grant did
-- not run — nobody can manage departments in the UI.
SELECT r.name AS role, p.name AS permission
FROM roles r
JOIN role_permissions rp ON rp.role_id = r.id
JOIN permissions p ON p.id = rp.permissions_id
WHERE r.deleted IS NULL AND p.name LIKE 'DEPARTMENTS_%'
ORDER BY r.name, p.name;


-- ===========================================================================
-- E. Departments created by ops + live user count per department
-- ===========================================================================
-- EXPECT: one row per department ops created, with how many users sit in each.
-- Zero rows = no departments created yet (segregation is inert until they exist).
SELECT g.name, g.description, g.active, count(u.id) AS users
FROM participant_groups g
LEFT JOIN users u ON u.group_id = g.id AND u.deleted IS NULL
WHERE g.deleted IS NULL
GROUP BY g.name, g.description, g.active
ORDER BY g.name;


-- ===========================================================================
-- F. Back office maker/checkers still WITHOUT a department
-- ===========================================================================
-- These users get cross-department visibility + approval (intended ONLY for
-- admin / system support). Confirm every name listed is meant to be unscoped.
-- A teller/operations user here = segregation not yet biting for them.
SELECT u.email,
       string_agg(DISTINCT r.name, ', ') AS roles
FROM users u
JOIN participants pa ON pa.id = u.participant_id AND pa.participant_type = 'BACK_OFFICE'
LEFT JOIN user_roles ur ON ur.user_id = u.id
LEFT JOIN roles r ON r.id = ur.roles_id AND r.deleted IS NULL
WHERE u.deleted IS NULL
  AND u.group_id IS NULL
GROUP BY u.email
ORDER BY u.email;


-- ===========================================================================
-- G. NOTIFICATION DIAGNOSTIC — why a teller's supervisor may not be notified
-- ===========================================================================
-- The approval-required email targets holders of TRANSFER_APPROVE for the
-- participant (TransactionServiceImpl.initiate). Mirrors the recipient query
-- (permission held directly OR via a role). For every back office user it shows:
--   * department        — their group (NULL = cross-department)
--   * roles             — assigned roles
--   * can_approve_transfer — TRUE iff they would be emailed/eligible to approve
--
-- READ IT THIS WAY:
--   * A supervisor with can_approve_transfer = FALSE  -> NO EMAIL (root cause of
--     "not getting notification"); their role/permission migration didn't grant
--     TRANSFER_APPROVE. Assign them the Teller/Operations Supervisor role (or the
--     permission) via Admin > Users.
--   * Supervisor TRUE but in a DIFFERENT department than the teller -> they DO get
--     the email but approval is refused by segregation. Align departments, or this
--     is working as designed.
SELECT u.email,
       g.name AS department,
       string_agg(DISTINCT r.name, ', ') AS roles,
       bool_or(p.name = 'TRANSFER_APPROVE' OR rperm.name = 'TRANSFER_APPROVE') AS can_approve_transfer
FROM users u
JOIN participants pa            ON pa.id = u.participant_id AND pa.participant_type = 'BACK_OFFICE'
LEFT JOIN participant_groups g  ON g.id = u.group_id AND g.deleted IS NULL
LEFT JOIN user_roles ur         ON ur.user_id = u.id
LEFT JOIN roles r               ON r.id = ur.roles_id AND r.deleted IS NULL
LEFT JOIN role_permissions rp   ON rp.role_id = r.id
LEFT JOIN permissions rperm     ON rperm.id = rp.permissions_id
LEFT JOIN user_permissions up   ON up.user_id = u.id
LEFT JOIN permissions p         ON p.id = up.permissions_id
WHERE u.deleted IS NULL
GROUP BY u.email, g.name
ORDER BY u.email;
