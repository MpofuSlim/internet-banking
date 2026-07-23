-- =====================================================================================
-- ZIPIT bank eligibility — auth-profile database — VERIFY ONLY
-- =====================================================================================
-- ⚠️ THIS SCRIPT NO LONGER INSERTS ANYTHING, AND MUST NOT.
--
-- ZIPIT is already live on other channels and the eligible banks are ALREADY CONFIGURED
-- in the auth-profile database. There is nothing to seed. An earlier revision of this
-- script carried an INSERT with a placeholder bin list; running it would have written
-- junk eligibility rows into a live database. It has been reduced to a read-only
-- pre-flight check.
--
-- Run this against the AUTH-PROFILE service database (NOT online-banking) BEFORE flipping
-- the ZIPIT_ENABLED system setting in an environment, to confirm that environment can
-- actually offer ZIPIT. Online-banking derives every ZIPIT bank list (wizard, beneficiary,
-- standing order, batch) from BankDto.tranTypes containing 'ZIPIT' — so if this returns no
-- rows, the ZIPIT bank picker will be EMPTY and the feature is unusable.
--
-- If it DOES return no rows, do NOT invent a bin list here: go back to the business for
-- the eligible banks, and treat it as a go-live blocker.
--
-- ⚠️ NEVER run this from an agent — hand it to a human to execute.
-- =====================================================================================


-- STEP 1 — Every bank this environment will offer for ZIPIT. This is exactly what
-- online-banking's getBanksByTranType(ZIPIT) returns and what the UI bank lists show.
-- Expect a non-empty list (dev showed 27 banks, including the mobile-money participants).
SELECT b.bin, b.name, b.swift_code
FROM bank b
JOIN bank_tran_types t ON t.bank_id = b.bin AND t.tran_types = 'ZIPIT'
ORDER BY b.name;


-- STEP 2 — Sanity-check the count against RTGS. ZIPIT should be BROADER than RTGS: it adds
-- the mobile-money participants (Ecocash, OneMoney, O'mari, Telecel, InnBucks …) and drops
-- banks that are RTGS-only. A ZIPIT count of zero, or one suspiciously equal to RTGS, means
-- the eligibility data is wrong — stop and check with the business before enabling ZIPIT.
SELECT t.tran_types AS tran_type, COUNT(*) AS bank_count
FROM bank_tran_types t
WHERE t.tran_types IN ('ZIPIT', 'RTGS')
GROUP BY t.tran_types
ORDER BY t.tran_types;
