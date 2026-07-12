-- =====================================================================================
-- audit_logs — post-deploy verification   (online-banking database)
-- =====================================================================================
-- Run AFTER docs/db/audit-logs-ownership.sql and after the app has been RESTARTED once
-- (the partition job and the enum reconciler both run on startup).
--
-- Plain SQL, no parameters. Read-only — nothing here changes anything.
-- =====================================================================================


-- ---------------------------------------------------------------------------------
-- 1. Ownership + privileges — the fix held?
-- ---------------------------------------------------------------------------------
SELECT has_table_privilege('online-banking-admin', 'audit_logs', 'INSERT')      AS can_insert,       -- t
       has_table_privilege('online-banking-admin', 'audit_logs', 'SELECT')      AS can_select,       -- t
       has_schema_privilege('online-banking-admin', current_schema(), 'CREATE') AS can_create_parts; -- t


-- ---------------------------------------------------------------------------------
-- 2. ANY table in this schema NOT owned by the app user?
-- ---------------------------------------------------------------------------------
-- Catch-all for the same trap elsewhere. Every other table was created by Hibernate AS the app
-- user, so it should own all of them. Anything a DBA hand-created will show up here — and will
-- have the identical "permission denied" problem the moment the app writes to it.
-- EXPECT: zero rows.
SELECT c.relname AS table_name,
       pg_get_userbyid(c.relowner) AS owner
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = current_schema()
  AND c.relkind IN ('r', 'p')                     -- ordinary + partitioned tables
  AND pg_get_userbyid(c.relowner) <> 'online-banking-admin'
ORDER BY 1;


-- ---------------------------------------------------------------------------------
-- 3. Partition runway — is the job creating them?
-- ---------------------------------------------------------------------------------
-- The job runs at startup AND monthly, keeping a rolling runway ahead of the current month.
-- Confirm the boot log said:  "Audit partition audit_logs_YYYY_MM is in place"
-- and NOT:                    "COULD NOT CREATE AUDIT PARTITION ..."
--
-- Every partition must also be owned by the app user, or the NEXT one cannot be attached.
SELECT inhrelid::regclass          AS partition,
       pg_get_userbyid(c.relowner) AS owner
FROM pg_inherits i
JOIN pg_class c ON c.oid = i.inhrelid
WHERE i.inhparent = 'audit_logs'::regclass
ORDER BY 1;
-- Check the LAST one covers a month comfortably in the future. When the calendar passes it,
-- PostgreSQL REJECTS every audit insert and the trail stops recording.


-- ---------------------------------------------------------------------------------
-- 4. ⚠️ Did the enum reconciler add CHECK constraints to audit_logs?
-- ---------------------------------------------------------------------------------
-- audit-trail.sql deliberately created this table with NO CHECK on action/category/result, so that
-- adding a new AuditAction never needs a DDL change. Before the ownership fix the reconciler COULD
-- NOT alter this table (permission denied → benign WARN). Now that the app owns it, it CAN.
--
-- EXPECT: zero rows = the documented design (no CHECK). Rows here = the reconciler has taken over
-- the constraint. That still works (it is widen-only and rebuilds from the enum at every boot,
-- before anything writes) — but it means a future AuditAction depends on that ALTER succeeding on
-- every boot, forever. If it ever fails once, every insert carrying the new action is rejected and
-- the trail silently falls back to disk.
SELECT conname,
       pg_get_constraintdef(oid) AS definition
FROM pg_constraint
WHERE conrelid = 'audit_logs'::regclass
  AND contype = 'c'
ORDER BY conname;


-- ---------------------------------------------------------------------------------
-- 5. Is the trail actually recording, and did the backlog replay?
-- ---------------------------------------------------------------------------------
SELECT count(*) FILTER (WHERE created >= current_date)                    AS records_today,
       count(*)                                                           AS records_total,
       max(created)                                                       AS last_record
FROM audit_logs;

-- On the app server, all three should hold:
--   * /var/log/apps/audit-fallback.jsonl           gone or empty
--   * /var/log/apps/audit-fallback.jsonl.rejected  DOES NOT EXIST  (its existence = real audit loss)
--   * /admin/audit/dashboard health strip reads "Recording"
--
-- NOTE: the health strip clears on the FALLBACK FILE, not on the database — so "Recording" coming
-- back is NOT by itself proof the backlog replayed (the job also clears a file it judges corrupt).
-- Prove a replay by querying for a record you KNOW failed, at its ORIGINAL timestamp.
