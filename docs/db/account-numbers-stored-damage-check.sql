-- Account-number guard (1.3.0) — READ-ONLY pre-deploy check of what is already stored
-- ---------------------------------------------------------------------------
-- WHY: from 1.3.0 every destination account a client sends from a file or a form is judged by
-- AccountNumbers before approval: a spreadsheet number that has lost digits ("9.14E+12"), a real
-- decimal (an amount), any character outside letters / digits / '-' / a leading '+', or a value with
-- no digit at all is REFUSED. Spacing, a leading quote and a trailing ".00" are repaired, not refused.
--
-- New input is judged as it arrives. STORED values are the risk on day one:
--   * a saved beneficiary is immutable and reused by every transfer to it — a stored account the
--     guard refuses blocks that client's transfers until they archive it and add it again;
--   * an ACTIVE standing order is the template for every occurrence — from 1.3.0 an order whose
--     stored account the guard refuses is PAUSED the next time it is due (before any money moves)
--     and the initiator is emailed; a repairable one (spacing, ".00") runs with the repaired number.
--
-- Run BEFORE the deploy on the target environment. Zero rows = nothing to do. A hit on a
-- beneficiary is a client to warn (archive + re-add); a hit on a standing order is one to re-create
-- with the correct account (or to expect paused, with the email, on its next due date).
--
-- Read-only. Nothing here changes data.
-- ---------------------------------------------------------------------------

-- 1. Values the guard REFUSES (anything outside letters, digits, '-', a leading '+'; or no digit).
--    The three repairs (spacing, a leading quote, a trailing ".00") are applied first, exactly as
--    normalize does, so a repairable value is not listed here.
SELECT 'beneficiary'    AS source, id, client_id, account_number AS account, created
FROM   beneficiaries
WHERE  deleted IS NULL
  AND  status = 'ACTIVE'
  AND  (   regexp_replace(regexp_replace(regexp_replace(account_number, '\s', '', 'g'), '^[''`]+', ''), '\.0+$', '') !~ '^\+?[A-Za-z0-9-]+$'
        OR account_number !~ '[0-9]' )
UNION ALL
SELECT 'standing_order', id, client_id, beneficiary_account, created
FROM   standing_orders
WHERE  deleted IS NULL
  AND  status IN ('ACTIVE', 'RETRYING', 'PAUSED')
  AND  (   regexp_replace(regexp_replace(regexp_replace(beneficiary_account, '\s', '', 'g'), '^[''`]+', ''), '\.0+$', '') !~ '^\+?[A-Za-z0-9-]+$'
        OR beneficiary_account !~ '[0-9]' )
ORDER  BY source, created;

-- 2. Values the guard REPAIRS silently (spacing, a leading quote, a trailing ".00"). Informational:
--    the next transfer / occurrence goes out with the repaired number, which is the intended one.
SELECT 'beneficiary'    AS source, id, client_id, account_number AS account
FROM   beneficiaries
WHERE  deleted IS NULL AND status = 'ACTIVE'
  AND  (account_number ~ '\s' OR account_number ~ '^[''`]' OR account_number ~ '\.0+$')
UNION ALL
SELECT 'standing_order', id, client_id, beneficiary_account
FROM   standing_orders
WHERE  deleted IS NULL AND status IN ('ACTIVE', 'RETRYING', 'PAUSED')
  AND  (beneficiary_account ~ '\s' OR beneficiary_account ~ '^[''`]' OR beneficiary_account ~ '\.0+$');
