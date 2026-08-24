-- ============================================================================
-- Individual login-user email drift fix.
--
-- PostgreSQL. Run on each environment where the drift is observed.
--
-- WHY THIS EXISTS
-- An individual profile stores the same address twice: participants.email (the
-- profile contact, editable on the back-office Basic information card) and
-- users.email (the login user). Until the code fix in updateClientDetails,
-- editing the Basic information email updated ONLY the participant row - so a
-- corrected address was cosmetic. Password-reset links and 2FA codes are sent
-- to users.email, so the affected client kept receiving (or not receiving)
-- security email at the OLD address, which may not even be deliverable.
--
-- The code fix keeps the two in sync from now on; this script repairs rows
-- that drifted before it shipped. The fix direction is user := participant,
-- because the participant side is the one staff corrected on screen.
--
-- No restart needed: SessionValidityInterceptor re-issues the principal from
-- the database on the user's next request, so a live session picks up the new
-- email immediately.
-- ============================================================================

-- A) DETECTION - every individual whose login-user email differs from the
--    profile email. Review this list before fixing anything: the fix assumes
--    the PARTICIPANT side is correct, so eyeball each pair first.
SELECT p.id                AS participant_id,
       p.name,
       c.username,
       p.email             AS participant_email,
       u.email             AS user_email,
       u.updated           AS user_last_updated
FROM participants p
         JOIN users u ON u.participant_id = p.id AND u.deleted IS NULL
         LEFT JOIN credentials c ON c.id = u.credential_id
WHERE p.participant_type = 'INDIVIDUAL'
  AND p.deleted IS NULL
  AND lower(coalesce(p.email, '')) <> lower(coalesce(u.email, ''));

-- B) TARGETED FIX - the reported case (username RURAMAIM). Guarded on
--    individual type and on the emails actually differing, so re-running is a
--    no-op. RETURNING shows exactly what was written - expect ONE row.
UPDATE users u
SET email   = p.email,
    updated = now()
FROM participants p,
     credentials c
WHERE p.id = u.participant_id
  AND c.id = u.credential_id
  AND lower(c.username) = lower('RURAMAIM')
  AND p.participant_type = 'INDIVIDUAL'
  AND u.deleted IS NULL
  AND lower(coalesce(p.email, '')) <> lower(coalesce(u.email, ''))
RETURNING u.id AS user_id, u.email AS new_user_email;

-- C) OPTIONAL BULK FIX - repairs EVERY drifted individual from query A in one
--    statement. Only run after reviewing A: if any row's PARTICIPANT email is
--    the wrong one, fix that participant on the Basic information card first
--    (the code fix now syncs the user), then run this for the rest.
-- UPDATE users u
-- SET email   = p.email,
--     updated = now()
-- FROM participants p
-- WHERE p.id = u.participant_id
--   AND p.participant_type = 'INDIVIDUAL'
--   AND p.deleted IS NULL
--   AND u.deleted IS NULL
--   AND lower(coalesce(p.email, '')) <> lower(coalesce(u.email, ''))
-- RETURNING u.id AS user_id, u.email AS new_user_email;

-- D) VERIFY - rerun query A; it must return zero rows for the fixed users.
