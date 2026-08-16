-- STP resubmit permissions — refresh the seeded descriptions
-- ---------------------------------------------------------------------------
-- WHY: PermissionServiceImpl seeds via postIfNotFound — an existing row is returned UNCHANGED, so
-- an edited description in the SystemPermission enum never reaches a permission that has already
-- been seeded. The back office reads the DESCRIPTION COLUMN (not the enum) when it renders the
-- permission pickers, so without this the screens keep showing the old wording forever.
--
-- What changed: the initiate description said "a failed outbound STP message", which reads
-- narrower than the actual rule — a SUBMITTED message that TrustLink has since rejected
-- out-of-band is resubmitable too (RESUBMITABLE_STATUSES = SUBMITTED, FAILED, ERROR). Someone
-- staffing the role would reasonably conclude the permission does not cover that case.
--
-- DO YOU NEED TO RUN THIS? Only where the two STP permissions have ALREADY been seeded (dev, and
-- any environment that booted an R3 build before this change). On an environment seeding them for
-- the first time the enum text is inserted directly and this is a no-op.
--
-- Idempotent; safe to re-run.
-- ---------------------------------------------------------------------------

UPDATE permissions
SET description = 'Request that an outbound STP message be sent to TrustLink again'
WHERE name = 'STP_MESSAGE_RESUBMIT_INITIATE';

UPDATE permissions
SET description = 'Approve or reject STP message resubmit requests'
WHERE name = 'STP_MESSAGE_RESUBMIT_APPROVE';

-- Verify (both rows must show the new wording):
--   SELECT name, description FROM permissions
--   WHERE name IN ('STP_MESSAGE_RESUBMIT_INITIATE', 'STP_MESSAGE_RESUBMIT_APPROVE');
