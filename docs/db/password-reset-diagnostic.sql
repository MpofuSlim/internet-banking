-- ============================================================================
-- Password reset diagnostic — "resets are not working, no error message".
--
-- READ-ONLY. PostgreSQL. Run on the environment where the complaint came from.
--
-- WHY THIS SCRIPT SPLITS THE PROBLEM IN TWO
-- initiatePasswordReset does exactly two things, in this order:
--   1. INSERT a row into password_reset_tokens   (synchronous — fails loudly)
--   2. notificationService.sendEmail(...)        (@Async + try/catch → SILENT)
-- So the presence of a token row for the affected user is the fork in the road:
--   * token row EXISTS, user never got the mail -> step 2. Mail/SMTP problem.
--     The staff member still saw "Password reset link has been sent" because the
--     send is fire-and-forget and its only trace is a log line (see below).
--   * NO token row                              -> step 1 never ran. The click did
--     not reach the server: JS error on the page, 403 from the permission rule, or
--     the staff member is on a screen whose button posts somewhere else.
--
-- Matching log line on the app server when step 2 fails (grep the app log):
--   "Error sending notification"        (NotificationServiceImpl, ob-async thread)
-- ============================================================================

-- A) Resolve the affected user. Replace with the username OR email you were given.
SELECT u.id            AS user_id,
       c.username,
       u.email,
       u.msisdn,
       u.participant_id,
       u.active        AS user_active,
       c.locked        AS credential_locked,
       c.active        AS credential_active,
       c.login_attempts,
       u.deleted       AS user_deleted,
       u.created,
       u.updated
FROM users u
         LEFT JOIN credentials c ON c.id = u.credential_id
WHERE lower(c.username) = lower('REPLACE_WITH_USERNAME')
   OR lower(u.email) = lower('REPLACE_WITH_EMAIL');
-- NOTE: usernames are NOT unique case-insensitively in this database — if this
-- returns more than one row, pick the id that matches the email before continuing.

-- B) THE DECISIVE RESULT: every reset token minted for that user.
--    A row created at the time staff clicked = the server did its half.
--    No row = the request never landed; stop here and look at the browser console
--    / access log for that click instead of at the mail server.
SELECT t.id,
       t.token,
       t.created                       AS issued_at,
       t.expiry_date,
       t.expiry_date < now()           AS expired,
       t.deleted                       AS consumed_or_removed
FROM password_reset_tokens t
WHERE t.user_id = 'REPLACE_WITH_USER_ID'
ORDER BY t.created DESC;
-- The row is DELETED (hard delete) once the reset completes — so a token that is
-- simply absent after a successful reset is correct. Compare against query D.

-- C) Volume check across the whole environment: are resets landing at all since the
--    release? If yesterday's count collapses to zero, the break is server-side; if
--    it is normal, tokens are being minted and the failure is downstream (email).
SELECT date_trunc('day', created) AS day,
       count(*)                   AS tokens_issued
FROM password_reset_tokens
WHERE created >= now() - interval '14 days'
GROUP BY 1
ORDER BY 1 DESC;
-- Include soft-deleted/consumed rows — this counts what was ISSUED, not what survives.

-- D) The audit trail's own account of the same window. PASSWORD_RESET_REQUESTED is
--    written when staff initiate; PASSWORD_RESET_COMPLETED when the client finishes
--    setting the new password. The gap between the two counts is the story:
--      requested > 0, completed = 0 -> nobody is reaching the link (email or link broken)
--      requested = 0                -> the initiate click is not reaching the server
--      both > 0                     -> resets ARE working; the complaint is narrower
SELECT date_trunc('day', created) AS day,
       action,
       result,
       count(*)
FROM audit_logs
WHERE action IN ('PASSWORD_RESET_REQUESTED', 'PASSWORD_RESET_COMPLETED')
  AND created >= now() - interval '14 days'
GROUP BY 1, 2, 3
ORDER BY 1 DESC, 2;

-- E) Per-user detail for the same two actions — who initiated, from where, and
--    whether the client ever came back and completed it.
SELECT created,
       action,
       result,
       username,
       user_id,
       participant_id,
       ip_address,
       failure_reason,
       details
FROM audit_logs
WHERE action IN ('PASSWORD_RESET_REQUESTED', 'PASSWORD_RESET_COMPLETED')
  AND created >= now() - interval '3 days'
ORDER BY created DESC
LIMIT 100;

-- F) Sanity check on the audit pipeline itself before trusting D and E: if recording
--    was switched off, "no PASSWORD_RESET_REQUESTED rows" means nothing.
SELECT key, enabled, value, updated
FROM system_settings
WHERE key = 'AUDIT_ENABLED';
-- isFeatureEnabled reads the ENABLED column, not value. An absent row reads as OFF.
