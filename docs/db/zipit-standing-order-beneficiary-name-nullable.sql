-- =====================================================================================
-- ZIPIT standing orders — relax standing_orders.beneficiary_name to nullable
-- =====================================================================================
-- Run against the ONLINE-BANKING database in every environment, BEFORE enabling the
-- ZIPIT_ENABLED system setting (otherwise every ZIPIT standing order fails to save).
--
-- Why this script exists: Hibernate ddl-auto=update ADDS and WIDENS columns but NEVER
-- drops an existing NOT NULL. Dropping @Column(nullable = false) from
-- StandingOrder.beneficiaryName therefore leaves the live column NOT NULL, and a ZIPIT
-- standing order (which carries no beneficiary name — the destination bank resolves it)
-- fails on INSERT with:
--   ERROR: null value in column "beneficiary_name" of relation "standing_orders"
--          violates not-null constraint
--
-- RTGS standing orders still require a beneficiary name; that rule is enforced in the
-- service layer (StandingOrderServiceImpl.validateStandingOrder), not the column
-- constraint. INTERNAL resolves the name via account inquiry.
--
-- Companion to docs/db/zipit-beneficiary-account-name-nullable.sql, which does the same
-- for beneficiaries.account_name.
--
-- Safe/idempotent: DROP NOT NULL is a no-op if the column is already nullable.
-- =====================================================================================

ALTER TABLE standing_orders ALTER COLUMN beneficiary_name DROP NOT NULL;

-- Verify:
-- SELECT column_name, is_nullable FROM information_schema.columns
--  WHERE table_name = 'standing_orders' AND column_name = 'beneficiary_name';
--  -> is_nullable should be 'YES'
