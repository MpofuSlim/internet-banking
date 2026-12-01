-- Bank-to-wallet transfers that were debited, declined by the wallet, and never refunded.
--
-- READ-ONLY. Two SELECTs, no writes, safe on production. Run against the online-banking database.
--
-- Why: the reversal of a bank-to-wallet's bank debit used to be written by the failed-transactions job
-- alone, and that job looks at transfers CAPTURED in the last two hours. A transfer - or a row of a batch
-- debited row by row - that waited longer than that for its approver was debited at the bank, declined by
-- the wallet platform, and got no reversal row at all. Nothing recorded that the customer was owed the
-- money. The dispatch now writes the row itself as the wallet's answer arrives
-- (TransactionServiceImpl.giveBackDeclinedBankToWallet), but that covers new transfers only: nothing goes
-- back for the ones this lists.
--
-- How to read the result:
--   * Every row of query 1 is a customer who was debited and not credited, with no refund on record.
--     Check the wallet platform's own record for the reference first - the answer means "not credited",
--     but it is the wallet's record that says so for certain - and then refund by hand.
--   * hours_waited is how long the transfer sat between capture and payment.
--   * A row captured in the last two hours may simply not have been picked up by the job yet (it runs
--     every 30 seconds): look again a minute later.
--   * Lines of a batch paid from ONE debit (debit_mode BULK) are not listed. Their money is in the bank's
--     bulk disbursement pool, not out of a customer's account twice over; see docs/flows/batch-payment-flow.md.
--
-- Set two things in BOTH "params" blocks: the window, and YOUR environment's
-- service-config.reverse-debit-only-response-codes - the wallet answers that are refunded automatically.
-- The list below is the one production served on 2026-12-01.

-- 1. Every transfer that was owed a refund and has none on record.
WITH params AS (
    SELECT TIMESTAMP '2026-01-01 00:00:00'          AS from_ts,
           TIMESTAMP '2027-01-01 00:00:00'          AS to_ts,
           ARRAY ['004', '001', '61', '51', '06']   AS refunded_answers
)
SELECT t.created                                                             AS line_created,
       t.processed                                                           AS line_processed,
       ROUND(EXTRACT(EPOCH FROM (t.processed - t.created)) / 3600.0, 1)      AS hours_waited,
       t.reference,
       t.batch_id,
       t.client_id,
       t.source_account,
       t.beneficiary_account                                                 AS wallet,
       t.currency,
       t.amount,
       t.status                                                              AS line_status,
       t.response_code                                                       AS line_response_code,
       t.debit_response_code,
       t.credit_response_code,
       t.credit_response_description
FROM transactions t
         LEFT JOIN saf_transactions st ON st.original_transaction_id = t.id AND st.deleted IS NULL
         CROSS JOIN params p
WHERE t.deleted IS NULL
  AND t.type = 'TRANSFER'
  AND t.extended_type = 'BANK_TO_WALLET'
  AND COALESCE(t.debit_mode, 'INDIVIDUAL') <> 'BULK'
  AND t.debit_response_code = '000'
  AND t.credit_response_code = ANY (p.refunded_answers)
  AND st.id IS NULL
  AND t.created >= p.from_ts
  AND t.created < p.to_ts
ORDER BY t.created;

-- 2. The size of it: transfers and value by currency and wallet answer.
WITH params AS (
    SELECT TIMESTAMP '2026-01-01 00:00:00'          AS from_ts,
           TIMESTAMP '2027-01-01 00:00:00'          AS to_ts,
           ARRAY ['004', '001', '61', '51', '06']   AS refunded_answers
)
SELECT t.currency,
       t.credit_response_code,
       COUNT(*)        AS transfers,
       SUM(t.amount)   AS total_amount,
       MIN(t.created)  AS first_captured,
       MAX(t.created)  AS last_captured
FROM transactions t
         LEFT JOIN saf_transactions st ON st.original_transaction_id = t.id AND st.deleted IS NULL
         CROSS JOIN params p
WHERE t.deleted IS NULL
  AND t.type = 'TRANSFER'
  AND t.extended_type = 'BANK_TO_WALLET'
  AND COALESCE(t.debit_mode, 'INDIVIDUAL') <> 'BULK'
  AND t.debit_response_code = '000'
  AND t.credit_response_code = ANY (p.refunded_answers)
  AND st.id IS NULL
  AND t.created >= p.from_ts
  AND t.created < p.to_ts
GROUP BY t.currency, t.credit_response_code
ORDER BY t.currency, t.credit_response_code;
