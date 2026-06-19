-- Username case-collision detection (read-only)
-- ---------------------------------------------------------------------------
-- The app now enforces case-INSENSITIVE username uniqueness on create/edit
-- (CredentialRepository.findFirstByUsernameIgnoreCase). This script surfaces any
-- EXISTING rows that differ only in case (e.g. "jdoe" vs "JDoe") — those predate
-- the rule and the app will not auto-fix them. Every query is a SELECT; nothing is
-- mutated, safe to run any number of times.
--
-- Scope: only credentials the app treats as live (deleted IS NULL) — that is what
-- the IgnoreCase lookup matches, so only these can actually collide. Soft-deleted
-- rows are excluded on purpose.
-- ---------------------------------------------------------------------------


-- ===========================================================================
-- 1. Collision groups — lower(username) shared by more than one live credential
-- ===========================================================================
-- EXPECT: zero rows. Any row = a set of usernames that the new rule would now
-- reject as duplicates; decide which user keeps the name and rename the rest.
SELECT lower(username)              AS normalized_username,
       count(*)                     AS colliding_count,
       string_agg(username, ' | ' ORDER BY username) AS actual_usernames
FROM   credentials
WHERE  deleted IS NULL
GROUP  BY lower(username)
HAVING count(*) > 1
ORDER  BY colliding_count DESC, normalized_username;


-- ===========================================================================
-- 2. Per-credential detail for each collision — who owns each variant
-- ===========================================================================
-- EXPECT: zero rows. Use this to identify the actual users behind a collision
-- from query 1 so you know who to contact / which row to rename. Locked/inactive
-- and last-login columns help decide which variant is the live one to keep.
SELECT c.username,
       lower(c.username)            AS normalized_username,
       c.active                     AS credential_active,
       c.locked                     AS credential_locked,
       c.last_login,
       u.id                         AS user_id,
       u.first_name,
       u.last_name,
       u.email,
       u.participant_id,
       u.active                     AS user_active
FROM   credentials c
LEFT   JOIN users u ON u.credential_id = c.id AND u.deleted IS NULL
WHERE  c.deleted IS NULL
AND    lower(c.username) IN (
           SELECT lower(username)
           FROM   credentials
           WHERE  deleted IS NULL
           GROUP  BY lower(username)
           HAVING count(*) > 1
       )
ORDER  BY normalized_username, c.username;
