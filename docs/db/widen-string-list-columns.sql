-- StringListConverter columns (approved_by / rejected_by / notification_emails) are joined into ONE
-- string, so they grow with the approver count and the notification list — and the varchar(255)
-- default has overflowed in production: a cash instruction with 10 notification emails (~330 chars)
-- failed its INSERT with "value too long for type character varying(255)" (2026-08-19). approved_by
-- has the same ceiling: seven approvals' worth of user ids already exceeds 255.
--
-- The entities now declare @Column(columnDefinition = "text") so NEW environments create text
-- directly, but Hibernate ddl-auto=update NEVER alters an existing column's type — every existing
-- environment needs this one-time ALTER.
--
-- Safe/idempotent: varchar -> text is a metadata-only change (no table rewrite, no lock beyond a
-- brief ACCESS EXCLUSIVE), and re-running on an already-text column is a harmless no-op.
-- NOTE: service_requests.notification_emails was already widened by hand in production on
-- 2026-08-21 — re-running it here is fine.
--
-- Each ALTER still queues for a brief ACCESS EXCLUSIVE lock, and everything on that table queues
-- behind the request — on transactions/batches a long-running report could stall the app. The
-- lock_timeout below aborts any ALTER that cannot get its lock quickly; the script is idempotent,
-- so just re-run it (avoid a long-report window on the busy tables).

SET lock_timeout = '5s';

ALTER TABLE service_requests        ALTER COLUMN approved_by         TYPE text;
ALTER TABLE service_requests        ALTER COLUMN rejected_by         TYPE text;
ALTER TABLE service_requests        ALTER COLUMN notification_emails TYPE text;

ALTER TABLE service_request_batches ALTER COLUMN approved_by         TYPE text;
ALTER TABLE service_request_batches ALTER COLUMN rejected_by         TYPE text;
ALTER TABLE service_request_batches ALTER COLUMN notification_emails TYPE text;

ALTER TABLE beneficiaries           ALTER COLUMN approved_by         TYPE text;
ALTER TABLE beneficiaries           ALTER COLUMN rejected_by         TYPE text;

ALTER TABLE batches                 ALTER COLUMN approved_by         TYPE text;
ALTER TABLE batches                 ALTER COLUMN rejected_by         TYPE text;

ALTER TABLE standing_orders         ALTER COLUMN approved_by         TYPE text;
ALTER TABLE standing_orders         ALTER COLUMN rejected_by         TYPE text;

ALTER TABLE transactions            ALTER COLUMN approved_by         TYPE text;
ALTER TABLE transactions            ALTER COLUMN rejected_by         TYPE text;

-- invoices is deliberately NOT here: invoice discounting moved to idc_invoices, which is created with
-- text columns from the annotation, and the old invoices table is dropped by idc-schema-drop-legacy.sql
-- (an ALTER on it after that would error and abort this whole script).

-- Verify (every row should say 'text'):
-- SELECT table_name, column_name, data_type FROM information_schema.columns
--  WHERE column_name IN ('approved_by', 'rejected_by', 'notification_emails')
--    AND table_name IN ('service_requests', 'service_request_batches', 'beneficiaries',
--                       'batches', 'standing_orders', 'transactions')
--  ORDER BY table_name, column_name;
