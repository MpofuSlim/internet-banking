-- ZIPIT beneficiaries carry no account-holder name (the destination bank resolves it), so the
-- beneficiaries.account_name column must allow NULL. Hibernate ddl-auto=update never DROPs a NOT NULL
-- constraint, so this one-time ALTER is required — run it once per environment before/at the ZIPIT release.
--
-- RTGS/INTERNAL beneficiaries still require an account name; that rule is enforced in the service layer
-- (BeneficiaryServiceImpl.validateBeneficiaryFields), not the column constraint.
--
-- Safe/idempotent: DROP NOT NULL is a no-op if the column is already nullable.

ALTER TABLE beneficiaries ALTER COLUMN account_name DROP NOT NULL;

-- Verify:
-- SELECT column_name, is_nullable FROM information_schema.columns
--  WHERE table_name = 'beneficiaries' AND column_name = 'account_name';
--  -> is_nullable should be 'YES'
