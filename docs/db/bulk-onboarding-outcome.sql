-- =====================================================================================
-- Bulk onboarding (IB-149): the per-row outcome of a file request
-- =====================================================================================
-- back_office_change_requests gains one nullable text column, outcome: JSON, one entry per row of a
-- bulk onboarding file once it is applied. Null for every other request.
--
-- Hibernate (ddl-auto=update) adds the column on boot by itself. Run this only where the schema is
-- not updated automatically, BEFORE the new build starts. Idempotent.
--
-- The two new operation values (BULK_ONBOARD_INDIVIDUALS, BULK_ONBOARD_CORPORATES) need NO SQL:
-- EnumCheckConstraintReconciler widens back_office_change_requests_operation_chk on every boot.
-- =====================================================================================

ALTER TABLE back_office_change_requests ADD COLUMN IF NOT EXISTS outcome text;
