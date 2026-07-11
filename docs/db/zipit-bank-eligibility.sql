-- =====================================================================================
-- ZIPIT bank eligibility — auth-profile database
-- =====================================================================================
-- Run this against the AUTH-PROFILE service database (NOT online-banking), in every
-- environment, BEFORE enabling the ZIPIT_ENABLED system setting (admin System Settings
-- screen, in the online-banking DB — runtime toggle, no restart). Until a bank is marked
-- ZIPIT-eligible here, the ZIPIT wizard / beneficiary / standing-order / batch bank lists
-- are empty (online-banking derives them from BankDto.tranTypes containing 'ZIPIT').
--
-- Eligibility is stored on the @ElementCollection Bank.tranTypes — a collection table in
-- the auth-profile schema. Adding 'ZIPIT' is pure data: no auth-profile or online-banking
-- code change. (BankTranType.ZIPIT already exists in core.)
--
-- ⚠️ NEVER run this from an agent — hand it to a human to execute. Fill in the eligible
--    bank bins in STEP 2 (list supplied by the business) before running.
-- =====================================================================================


-- STEP 1 — DISCOVERY: confirm the collection table + column names (they are convention-
-- derived, so verify per environment). Expected something like:
--   table  = bank_tran_types
--   columns = bank_id (FK to bank.bin / bank.id) , tran_types (the enum value)
-- Run this first and read the output; adjust STEP 2/3 identifiers if they differ.
SELECT table_name, column_name, data_type
FROM information_schema.columns
WHERE column_name ILIKE '%tran_type%'
   OR table_name  ILIKE '%tran_type%'
ORDER BY table_name, ordinal_position;

-- Confirm how the collection joins back to the bank (bin vs id):
SELECT c.table_name, c.column_name
FROM information_schema.columns c
WHERE c.table_name = 'bank_tran_types'          -- adjust if STEP 1 shows a different name
ORDER BY c.ordinal_position;


-- STEP 2 — INSERT eligibility rows. Idempotent: only inserts where the ('ZIPIT') row is
-- not already present. Replace the VALUES list with the ZIPIT-eligible bank bins for THIS
-- environment (business-supplied). Adjust the table/column identifiers to match STEP 1.
--
-- If the collection joins by bank.bin:
INSERT INTO bank_tran_types (bank_id, tran_types)
SELECT b.bin, 'ZIPIT'
FROM bank b
WHERE b.bin IN (
    -- <<< REPLACE with the eligible bank bins, e.g.:
    -- '61010', '61012', '61018'
    NULL
)
AND NOT EXISTS (
    SELECT 1 FROM bank_tran_types t
    WHERE t.bank_id = b.bin AND t.tran_types = 'ZIPIT'
);


-- STEP 3 — VERIFY: list every bank now marked ZIPIT-eligible. This is exactly what
-- online-banking's getBanksByTranType(ZIPIT) will return and what the UI bank lists show.
SELECT b.bin, b.name, b.swift_code
FROM bank b
JOIN bank_tran_types t ON t.bank_id = b.bin AND t.tran_types = 'ZIPIT'
ORDER BY b.name;
