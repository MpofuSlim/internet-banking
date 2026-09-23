-- ============================================================================
-- Invoice discounting — carry each client's EXISTING BankersRealm limit ids onto
-- its idc_facilities row (dev / UAT; run AFTER the idc build first boots and
-- BEFORE idc-schema-drop-legacy.sql, which drops the columns this reads)
--
-- WHY: the idc build migrates no data, so a re-captured supplier starts with no
-- bank_limit_id. Its first limit save then asks BankersRealm to CREATE a limit
-- (NewRecord = 1) for a client that already has one, and BR refuses it —
-- BREXDB555001, "overdraft facility limit maintenance failed" (found live
-- 2026-09-23 on client 105605, which holds limit 0000000120 from 22 Sep). With
-- the ids carried across, the save AMENDS the existing limit (NewRecord = 2), as
-- it did before the move.
--
-- Carries ONLY the bank's identifiers (client id, limit id, limit ref). Flags,
-- limits, rates, expiry and the facility account stay as credit re-captures
-- them — a carried facility is created ALL OFF. PROD needs none of this: its
-- pre-check read 0 configured clients.
--
-- Idempotent: fills a facility's limit ids only while they are empty, and
-- creates a facility only for a client that has none. One transaction.
-- ============================================================================

BEGIN;

-- BEFORE — the clients whose limit ids will be carried
SELECT p.name, p.bank_client_id, p.bank_limit_id, p.bank_limit_ref_no,
       f.id IS NOT NULL AS has_facility, f.bank_limit_id AS facility_limit_id
  FROM participants p
  LEFT JOIN idc_facilities f ON f.participant_id = p.id AND f.deleted IS NULL
 WHERE p.deleted IS NULL
   AND p.bank_limit_id IS NOT NULL
 ORDER BY p.name;

-- 1. Clients credit has already re-captured: fill the ids on their facility
UPDATE idc_facilities f
   SET bank_limit_id     = p.bank_limit_id,
       bank_limit_ref_no = p.bank_limit_ref_no,
       bank_client_id    = coalesce(f.bank_client_id, p.bank_client_id),
       updated           = now()
  FROM participants p
 WHERE p.id = f.participant_id
   AND f.deleted IS NULL
   AND p.deleted IS NULL
   AND p.bank_limit_id IS NOT NULL
   AND f.bank_limit_id IS NULL;

-- 2. Clients not yet re-captured: an ALL-OFF facility carrying only the bank ids
INSERT INTO idc_facilities (id, participant_id, supplier_enabled, debtor_enabled,
                            bank_client_id, bank_limit_id, bank_limit_ref_no, created, updated)
SELECT gen_random_uuid()::text, p.id, false, false,
       p.bank_client_id, p.bank_limit_id, p.bank_limit_ref_no, now(), now()
  FROM participants p
 WHERE p.deleted IS NULL
   AND p.bank_limit_id IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM idc_facilities f
                    WHERE f.participant_id = p.id AND f.deleted IS NULL);

-- AFTER — every row must show the facility carrying the participant's limit id
SELECT p.name, p.bank_limit_id AS old_limit_id, f.bank_limit_id AS facility_limit_id,
       f.bank_limit_ref_no, f.supplier_enabled
  FROM participants p
  JOIN idc_facilities f ON f.participant_id = p.id AND f.deleted IS NULL
 WHERE p.deleted IS NULL
   AND p.bank_limit_id IS NOT NULL
 ORDER BY p.name;

COMMIT;
