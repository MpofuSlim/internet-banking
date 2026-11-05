-- Bank-to-wallet lines whose bank debit was refunded after the wallet credit answered "failed".
--
-- READ-ONLY. Three SELECTs, no writes, safe on production. Run against the online-banking database.
--
-- Why: when the wallet platform's credit call gets no reply it used to answer 004 (or the unmapped 06),
-- although the credit may have landed. Both codes are in service-config.reverseDebitOnlyResponseCodes, so
-- the failed-transaction job raised a DEBIT_REVERSAL for an individual line and the reversal job posted it
-- to the bank. Where the credit HAD landed, the customer kept the wallet credit and got the bank debit
-- back. This lists every line that could be one of those, so each can be checked against the wallet
-- platform's own record of the credit.
--
-- How to read the result:
--   * reversal_status = COMPLETED on an INDIVIDUAL line  -> the refund was posted. Check the wallet: if
--     the credit is there, the customer was paid twice and the amount is owed back.
--   * reversal_status = PENDING / PROCESSING              -> a refund is queued or mid-flight right now.
--   * reversal_type   = BULK_DEBIT_REVERSAL (ABORTED)     -> no money moved; a bulk line is never refunded
--     automatically. Listed because the same unknown outcome applies: the wallet may hold the credit
--     while the batch report shows the line failed.
--   * A 004 / 06 is not always the no-reply case - the wallet platform also answers 004 for a mapped
--     decline. The row does not record how long the credit call ran, so the two are told apart by
--     credit_response_description here and, for certain, by the wallet platform's log for the reference
--     at line_processed (a no-reply credit logs "Outcome UNKNOWN" there).
--
-- Change the window in the three "params" blocks if a different period is wanted.

-- 1. Every candidate line.
WITH params AS (
    SELECT TIMESTAMP '2026-09-01 00:00:00' AS from_ts,
           TIMESTAMP '2026-12-01 00:00:00' AS to_ts
)
SELECT t.created                                        AS line_created,
       t.processed                                      AS line_processed,
       t.reference,
       t.debit_reference,
       t.batch_id,
       COALESCE(t.debit_mode, 'INDIVIDUAL')             AS debit_mode,
       t.client_id,
       t.source_account,
       t.beneficiary_account                            AS wallet,
       t.currency,
       t.amount,
       t.status                                         AS line_status,
       t.response_code                                  AS line_response_code,
       t.debit_response_code,
       t.credit_response_code,
       t.credit_response_description,
       st.type                                          AS reversal_type,
       st.status                                        AS reversal_status,
       st.attempts                                      AS reversal_attempts,
       st.last_attempt                                  AS reversal_last_attempt,
       st.response_code                                 AS reversal_response_code,
       st.response_description                          AS reversal_response_description,
       st.upstream_reference                            AS reversal_upstream_reference
FROM transactions t
         JOIN saf_transactions st ON st.original_transaction_id = t.id AND st.deleted IS NULL
         CROSS JOIN params p
WHERE t.deleted IS NULL
  AND t.type = 'TRANSFER'
  AND t.extended_type = 'BANK_TO_WALLET'
  AND t.credit_response_code IN ('004', '06')
  AND st.type IN ('DEBIT_REVERSAL', 'BULK_DEBIT_REVERSAL')
  AND t.created >= p.from_ts
  AND t.created < p.to_ts
ORDER BY t.created;

-- 2. The size of it: lines and value by reversal outcome.
WITH params AS (
    SELECT TIMESTAMP '2026-09-01 00:00:00' AS from_ts,
           TIMESTAMP '2026-12-01 00:00:00' AS to_ts
)
SELECT st.type                AS reversal_type,
       st.status              AS reversal_status,
       t.credit_response_code,
       t.currency,
       COUNT(*)               AS lines,
       SUM(t.amount)          AS total_amount,
       MIN(t.created)         AS first_line,
       MAX(t.created)         AS last_line
FROM transactions t
         JOIN saf_transactions st ON st.original_transaction_id = t.id AND st.deleted IS NULL
         CROSS JOIN params p
WHERE t.deleted IS NULL
  AND t.type = 'TRANSFER'
  AND t.extended_type = 'BANK_TO_WALLET'
  AND t.credit_response_code IN ('004', '06')
  AND st.type IN ('DEBIT_REVERSAL', 'BULK_DEBIT_REVERSAL')
  AND t.created >= p.from_ts
  AND t.created < p.to_ts
GROUP BY st.type, st.status, t.credit_response_code, t.currency
ORDER BY st.type, st.status, t.credit_response_code, t.currency;

-- 3. The other shape of the same unknown outcome: OUR call to the wallet platform timed out, so the
--    credit code is blank and the line reads failed (006). No reversal is ever raised for these, so query
--    1 cannot see them - but the wallet may hold the credit, and the line is in the batch's Failed
--    Payments file, where a re-upload pays it a second time.
WITH params AS (
    SELECT TIMESTAMP '2026-09-01 00:00:00' AS from_ts,
           TIMESTAMP '2026-12-01 00:00:00' AS to_ts
)
SELECT t.created                            AS line_created,
       t.processed                          AS line_processed,
       t.reference,
       t.debit_reference,
       t.batch_id,
       COALESCE(t.debit_mode, 'INDIVIDUAL') AS debit_mode,
       t.client_id,
       t.beneficiary_account                AS wallet,
       t.currency,
       t.amount,
       t.status                             AS line_status,
       t.response_code                      AS line_response_code,
       t.response_description               AS line_response_description
FROM transactions t
         CROSS JOIN params p
WHERE t.deleted IS NULL
  AND t.type = 'TRANSFER'
  AND t.extended_type = 'BANK_TO_WALLET'
  AND t.debit_response_code = '000'
  AND t.credit_response_code IS NULL
  AND t.status IN ('COMPLETED', 'PROCESSING', 'ERROR')
  AND t.created >= p.from_ts
  AND t.created < p.to_ts
ORDER BY t.created;
