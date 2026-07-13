# Scheduled Jobs

**Last Updated:** May 2026

This document describes all background jobs that run automatically in the InnBucks Online Banking application. These jobs handle asynchronous transaction processing, maintenance tasks, and automated reporting.

## Table of Contents

- [Overview](#overview)
- [Transaction Processing Jobs](#transaction-processing-jobs)
- [Maintenance Jobs](#maintenance-jobs)
- [Reporting Jobs](#reporting-jobs)
- [Job Configuration Summary](#job-configuration-summary)
- [Performance Considerations](#performance-considerations)
- [Known Issues & TODOs](#known-issues--todos)
- [Monitoring & Debugging](#monitoring--debugging)
- [Testing Jobs Locally](#testing-jobs-locally)






## Overview

The application uses **Spring Scheduler** (`@Scheduled` annotation) to run background jobs at fixed intervals or on cron schedules. Jobs are defined in the `jobs/` package and run independently of user requests.

**Job Classes:**
- `TransactionProcessor.java` - Transaction and batch processing
- `TokenProcessor.java` - Token cleanup
- `ReportsProcessor.java` - Automated report generation
- `StandingOrderProcessor.java` - Monthly standing-order execution






## Transaction Processing Jobs

**Class:** `TransactionProcessor.java`
**Location:** `src/main/java/zw/co/innbucks/online/banking/jobs/`

### 1. Pending Batch Transactions Processor

**Method:** `processPendingBatchTransactions()`
**Schedule:** Fixed delay of 3000ms (3 seconds)
**Initial Delay:** 4500ms

**Purpose:**
Processes approved batch transactions that are ready for execution.

**Process:**
1. Query database for transactions with status `AUTH_APPROVED` or `BULK_DEBIT_APPROVED`
2. Filter for transfer types: `INTERNAL`, `BANK_TO_WALLET`, `WALLET_TO_BANK`, `RTGS`
3. Limit results to `tranPollerLimit` (default: 100)
4. For each transaction:
   - If INTERNAL/BANK_TO_WALLET/WALLET_TO_BANK: Validate beneficiary account
   - If RTGS: Validate beneficiary bank
   - If valid: Process transaction via `processApprovedTransaction()`
   - If invalid: Mark as COMPLETED with error
5. Update transaction status in database

**Parallel Processing:**
- Uses `parallelStream()` for concurrent processing
- Each transaction processed independently

**Error Handling:**
- Exceptions caught per transaction
- Failed transactions marked with status `ERROR`
- Error logged but doesn't stop processing of other transactions

**Configuration:**
```yaml
app:
  job:
    schedule:
      pending-batch-transactions: 3000
```






### 2. Pending Beneficiary Verification Processor

**Method:** `processPendingVerificationBatchTransactions()`
**Schedule:** Fixed delay of 2000ms (2 seconds)
**Initial Delay:** 2000ms

**Purpose:**
Verifies beneficiary account details for transactions in `PENDING_VERIFICATION` status.

**Process:**
1. Query transactions with status `PENDING_VERIFICATION`
2. For INTERNAL, BANK_TO_WALLET, WALLET_TO_BANK transactions only
3. Call `isBeneficiaryAccountValid()` for each transaction
4. If valid: Update status to `INITIATED`
5. If invalid: Update status to `ERROR`

**Use Case:**
When batch entries are uploaded with entry-level validation mode, accounts need to be verified asynchronously before processing.

**Validation:**
- Calls core banking service for account lookup
- Checks if account exists and currency matches
- Stores beneficiary name from response

**Configuration:**
```yaml
app:
  job:
    schedule:
      pending-beneficiary-verification: 2000
```






### 3. Batch Reporter

**Method:** `processBatchReporter()`
**Schedule:** Fixed delay of 3000ms (3 seconds)
**Initial Delay:** 4500ms

**Purpose:**
Monitors batch processing progress and updates batch status when all transactions complete.

**Process:**
1. Query batches with status `AUTH_APPROVED`, `PENDING_VERIFICATION`, or `BULK_DEBIT_APPROVED`
2. For each batch:
   - Get transaction summary (total, successful, failed, verified counts)
   - If all transactions processed: Mark batch as `COMPLETED`
   - If all verification complete: Move batch to `INITIATED`
   - Generate report (TODO - not yet implemented)

**Batch Completion Logic:**
```
IF (successful + failed == total) THEN
    batch.status = COMPLETED
ELSE IF (verified + failed == total) AND status == PENDING_VERIFICATION THEN
    IF (verified > 0) THEN
        batch.status = INITIATED
    ELSE
        batch.status = COMPLETED
```

**TODO Comment:**
```java
// Line 181: //todo generate report and send to initiator
```

**Configuration:**
```yaml
app:
  job:
    schedule:
      batch-reporter: 3000
```






### 4. Pending Bulk Debit Batches Processor

**Method:** `processPendingBulkDebitBatches()`
**Schedule:** Fixed delay of 4500ms (4.5 seconds)
**Initial Delay:** 6000ms

**Purpose:**
Processes bulk debit for batch payments (single debit for all batch entries).

**Process:**
1. Query batches with status `PENDING_BULK_DEBIT`
2. For each batch:
   - Get total amount from batch summary
   - Create bulk debit transaction
   - Process via core banking service
   - If successful: Update status to `BULK_DEBIT_APPROVED`
   - If failed: Update status to `BULK_DEBIT_FAILED`
3. Sync individual transaction statuses

**Bulk Debit Transaction:**
```java
TransactionDto.builder()
    .amount(batchSummary.getTotalAmount())
    .sourceAccount(batch.getSourceAccount())
    .narration("Bulk Debit - " + batch.getReference())
    .transactionType(TransactionTypeDto.TRANSFER)
    .extendedType(ExtendedTypeDto.INTERNAL_BULK_DEBIT)
    .build()
```

**IMTT Waiver:**
If batch has IMTT (tax) waived, adds to additional data:
```java
if (batch.isImttWaived()) {
    tranRequest.getAdditionalData().put(IMTT_WAIVED, "TRUE");
    tranRequest.getAdditionalData().put(IMTT_WAIVER_REASON, batch.getImttWaiverReason());
}
```

**Configuration:**
```yaml
app:
  job:
    schedule:
      pending-bulk-debit-batches: 4500
```






### 5. Failed Transactions Processor (SAF)

**Method:** `processFailedTransactions()`
**Schedule:** Fixed delay of 30000ms (30 seconds)
**Initial Delay:** 30000ms

**Purpose:**
Creates Store-and-Forward (SAF) reversal entries for failed transactions.

**Process:**
1. Query failed transactions from last 2 hours with no SAF entries
2. Based on response code, create reversal entry:
   - If in `reverseDebitOnlyResponseCodes`: Create debit reversal
   - If in `reverseCreditResponseCodes`: Create debit and credit reversal (TODO)
3. Add SAF transaction to transaction entity

**SAF Types:**
- `DEBIT_REVERSAL` - For regular debits
- `BULK_DEBIT_REVERSAL` - For bulk debits
- (Credit reversal not yet implemented)

**Response Code Logic:**
```java
if (reverseDebitOnlyResponseCodes.contains(transaction.getCreditResponseCode())) {
    // Create debit reversal
} else if (reverseCreditResponseCodes.contains(transaction.getCreditResponseCode())) {
    // TODO: implement debit and credit reversal
}
```

**TODO Comment:**
```java
// Line 304: //todo impl debit and credit reversal
```

**Configuration:**
```yaml
app:
  job:
    schedule:
      saf-transactions: 30000
```






### 6. Pending Reversals Processor

**Method:** `processPendingReversals()`
**Schedule:** Fixed delay of 70000ms (70 seconds)
**Initial Delay:** 45000ms

**Purpose:**
Processes pending SAF (Store-and-Forward) reversal transactions.

**Process:**
1. Query SAF transactions with status `PENDING`
2. For each SAF transaction:
   - Check if max reversal attempts not exceeded
   - Increment attempt counter
   - Based on SAF type:
     - `DEBIT_REVERSAL`: Send reversal to BankersRealm
     - `BULK_DEBIT_REVERSAL`: Mark as `INITIATED` for batch processing
   - Update status based on response
3. If max attempts exceeded: Mark as `ABORTED`

**Reversal Logic:**
```java
if (attempts < maxReversalAttempts) {
    switch (safTransaction.getType()) {
        case DEBIT_REVERSAL:
            // Send reversal request
            var reversalResponse = bankersRealmClient.postTransaction(reversal);
            mapSafResponse(reversalResponse, safTransaction, serviceConfig);
        case BULK_DEBIT_REVERSAL:
            // Mark for bulk processing
            safTransaction.setStatus(TranStatus.INITIATED);
    }
} else {
    safTransaction.setStatus(TranStatus.ABORTED);
}
```

**Configuration:**
```yaml
app:
  job:
    schedule:
      reversals: 70000

service-config:
  max-reversal-attempts: 25
  reversal-window-hours: 1
```

### ZIPIT Reconciliation Processor

**Method:** `reconcileProcessingZipitTransactions()`
**Schedule:** Fixed delay of 60000ms (60 seconds)
**Initial Delay:** 30000ms

**Purpose:**
Settles ZIPIT transfers left in `PROCESSING` — a synchronous two-leg send can return `009` (still
processing), time out, or return an unknown code, in which case online-banking parks the transfer in
`PROCESSING` rather than guessing (the money may have moved). This job resolves the true outcome via a
zimswitch ENQUIRY. Cluster-guarded by a Hazelcast `FencedLock` (only one node polls per cycle).

**Process:**
1. Fetch ZIPIT transactions in `PROCESSING` older than the grace window (`zipitReconciliationGraceMinutes`).
2. For each, send `ENQUIRY / TRANSACTION / originalReference` to zimswitch-integration.
   - `000` settled → `COMPLETED` (+ customer confirmation email)
   - `006` failed → `ERROR` (zimswitch owns the reversal)
   - `004` never received → `ERROR` (safe to fail — the send never reached the switch)
   - `009` / unknown → leave `PROCESSING` for a later cycle
3. A send still unresolved past `zipitReconciliationEscalationHours` is logged loudly for back office.
   **ENQUIRY is read-only and safe to repeat — the transfer is NEVER re-sent (a resend duplicates to `094`).**

**Configuration:**
```yaml
app:
  job:
    schedule:
      zipit-status-check: 60000

service-config:
  zipit-reconciliation-grace-minutes: 2
  zipit-reconciliation-escalation-hours: 24
```

> **Rollout flag:** the ZIPIT on/off switch is a **runtime system setting** (`ZIPIT_ENABLED`), NOT a
> `service-config` value — toggle it from the admin **System Settings** screen with no restart. Absent
> or disabled → ZIPIT is off (sidebar link hidden, `/transfer/zipit` redirects, initiation rejected).






### 7. Bulk Debit Reversals Processor

**Method:** `processPendingBulkDebitReversals()`
**Schedule:** Fixed delay of 900000ms (15 minutes)
**Initial Delay:** 600000ms (10 minutes)

**Purpose:**
Groups and processes bulk debit reversals by batch.

**Process:**
1. Query SAF transactions with status `INITIATED`
2. Group transactions by `batchId`
3. Calculate total reversal amount per batch
4. For each batch:
   - Create bulk credit transaction (reversal of bulk debit)
   - Process via core banking service
   - Update all SAF transactions for that batch

**Grouping Logic:**
```java
Map<String, BigDecimal> totalAmountByBatch = safTransactions.stream()
    .map(SafTransaction::getTransaction)
    .filter(tran -> tran.getBatchId() != null)
    .collect(Collectors.groupingBy(
        Transaction::getBatchId,
        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
    ));
```

**Bulk Reversal Transaction:**
```java
TransactionDto.builder()
    .amount(totalAmount)
    .destinationAccount(batch.getSourceAccount())  // Credit back to source
    .reference(batch.getDebitReference())
    .narration("Bulk Debit Reversal - " + batch.getReference())
    .transactionType(TransactionTypeDto.TRANSFER)
    .extendedType(ExtendedTypeDto.INTERNAL_BULK_CREDIT)
    .build()
```

**Configuration:**
```yaml
app:
  job:
    schedule:
      bulk-debit-reversals: 900000
```






### 8. SWIFT Messages Processor

**Method:** `processPendingSwiftMessages()`
**Schedule:** Multiple cron schedules
- Every 5 minutes between 9-11 AM, Monday to Friday
- Exactly at 12:10 PM, Monday to Friday (RTGS cut-off)

**Cron Expression:**
```java
@Schedules({
    @Scheduled(cron = "0 */5 9-11 ? * MON-FRI"),  // Every 5 min 9-11 AM
    @Scheduled(cron = "0 10 12 ? * MON-FRI")      // RTGS cut-off at 12:10 PM
})
```

**Purpose:**
Sends SWIFT notification messages for RTGS transactions.

**Process:**
1. Query RTGS transactions pending SWIFT notification
2. For each transaction:
   - Build SWIFT message with transaction details
   - Add sender and receiver information
   - Send via TrustlinkClient
   - Update notification status

**Message Details:**
```java
TransactionDto.builder()
    .messageType(MessageType.NOTIFICATION)
    .paymentType(PaymentTypeDto.NONE)
    .transactionType(TransactionTypeDto.TRANSFER)
    .extendedType(ExtendedTypeDto.RTGS)
    .additionalData(Map.of(
        SENDER_FULL_NAME, participantName,
        RECEIVER_FULL_NAME, beneficiaryName,
        RECEIVER_BANK_NAME, beneficiaryBankName,
        RECEIVER_BANK_SWIFT_CODE, swiftCode
    ))
    .build()
```

**Status Updates:**
- Success or "094" response: Mark as `SUBMITTED`
- Failure: Log error, keep in pending for retry




### 9. Standing Order Processor

**Class:** `StandingOrderProcessor.java`
**Method:** `processStandingOrders()`
**Schedule:** `0 */1 7-17 * * MON-FRI` (every minute, Mon–Fri 07:00–17:59 Africa/Harare)
**Override:** `app.job.schedule.standing-orders` config property

**Purpose:**
Executes due monthly standing orders. The 07:00 start gives ~2h cushion before Trustlink's 09:00 RTGS dispatch window so same-day RTGS settlement is achievable.

**Process:**
1. Fetch active standing orders where `nextExecutionDate <= today` and status in `ACTIVE` or `RETRYING`.
2. For each order, acquire a Hazelcast `FencedLock` keyed by schedule ID (prevents double-execution across clustered instances).
3. Inside the lock, build a `Transaction` from the schedule template:
   - `requireAuthPerExecution=false`: process via `transactionService.processApprovedTransaction(...)` immediately.
   - `requireAuthPerExecution=true`: queue an `Action.TRANSACTION` for client approval (per-execution maker-checker), occurrence still counted as dispatched.
4. On success: increment `completedOccurrences`, reset `currentRetryCount` and `consecutiveFailures` to 0, advance `nextMonthlyDate` by one month (capped to `executionDay`), set `nextExecutionDate = nextMonthlyDate`. If `totalOccurrences` reached or `endDate` passed, mark `COMPLETED` and clear `nextExecutionDate`.
5. On failure: if `currentRetryCount < 2`, increment retry count, set `nextExecutionDate = nextBusinessDay(today)`, status `RETRYING`, send retry-scheduled email. After exhausting retries, increment `consecutiveFailures`, advance `nextMonthlyDate` past this occurrence (skip), send failure email. After 3 consecutive failed occurrences, status → `PAUSED` and send auto-pause email.

**Invariants:**
- All date computations use `ZoneId.of("Africa/Harare")` regardless of JVM timezone.
- `executionDay` is capped at 28 to avoid Feb / short-month surprises (set at creation time).
- `markCompletedIfTerminal` is invoked from success, exhausted-retries, and resume paths to consistently transition to COMPLETED.
- 12-month / 12-occurrence cap (inclusive) enforced at validation, not at runtime.

### 10. Invoice Disbursement Processor

**Class:** `InvoiceDisbursementProcessor.java`
**Method:** `processPendingDisbursements()`
**Schedule:** `0 */5 8-17 ? * MON-FRI` (every 5 min, Mon–Fri 08:00–17:59)
**Override:** `app.job.schedule.invoice-disbursement` config property

**Purpose:**
Drives BankersRealm disbursement for BO-approved invoices. The BO confirm click only marks
`BANK_APPROVED` — this job moves the money, so a BR outage never blocks or hangs back-office
approvals.

**Process:**
1. Fetch invoices in `BANK_APPROVED` (fresh) or `SUBMITTED` (retry), oldest first.
2. Skip + record a failure when the supplier has no `brClientId` (set on the BO Invoice
   Discounting tab) — retried once configured.
3. Claim the attempt BEFORE the remote call: status → `SUBMITTED`, `disbursementAttempts++`,
   save. A crash mid-call still counts as an attempt.
4. One `BankersRealmClient.postTransaction` request (`LOAN`/`DISBURSEMENT` +
   `INVOICE_DISCOUNTING_DETAILS` payload) runs the whole BR chain server-side:
   overdraft application → sanction → transfer from the loan account to the settlement
   account. Amount = `min(approvedAmount, amount)`; OD expiry = invoice due date.
5. Resume ids returned by BR persist after EVERY attempt (`externalReference` =
   applicationId, `loanAccount`, `externalStatus` = APPLIED|SANCTIONED) — a retry resumes
   at the first incomplete BR stage instead of duplicating applications.
6. On success: `DISBURSED` + `disbursedAt`/`disbursedAmount`/`disbursementReference`
   (BR batch:serial), initiator notified by email.
7. On failure: stays `SUBMITTED` for the next tick; after
   `serviceConfig.invoiceDisbursementMaxAttempts` (default 5) → `ERROR` with the last
   reason on the invoice. Per-invoice try/catch — one bad invoice never halts the queue.






## Maintenance Jobs

**Class:** `TokenProcessor.java`
**Location:** `src/main/java/zw/co/innbucks/online/banking/jobs/`

### Token Cleanup Job

**Method:** `deleteDeviceTokens()`
**Schedule:** Cron expression from configuration
**Default:** `0 0/20 * * * ?` (Every 20 minutes)

**Purpose:**
Deletes expired authentication tokens to keep database clean.

**Process:**
1. Calculate cutoff time: `now - defaultTokenExpiry` (typically 10 minutes ago)
2. Delete all tokens with `expiryDate` before cutoff
3. Applies to `AuthToken` entities used for 2FA

**SQL Logic:**
```sql
DELETE FROM auth_tokens
WHERE expiry_date < (NOW() - INTERVAL '10 minutes')
  AND deleted IS NULL;
```

**Configuration:**
```yaml
service-config:
  token-cleaner-cron-schedule: "0 0/20 * * * ?"  # Every 20 minutes
  default-token-expiry: 10  # minutes
```

### Attachment Session Cleanup Job

**Class:** `AttachmentSessionCleanupJob.java`
**Schedule:** `0 0 * * * *` (hourly, 24/7 — deliberately NOT business-hours-gated so the 24h
session TTL is honoured promptly)
**Override:** `app.job.schedule.attachment-session-cleanup` config property

**Purpose:**
Reaps expired/abandoned chunked-upload sessions (the F1 upload-first flow leaves orphan
sessions behind when a wizard submission is rejected or abandoned — by design).

**Process:**
1. Find upload sessions past `expiresAt` (24h TTL) that never completed.
2. Delete the staged chunk directory under `attachments.upload.root` and mark the session expired.
3. Does NOT reap committed blobs under `attachments.fs.root` — only staging artifacts.






## Audit Trail Jobs

**Classes:** `AuditFallbackRetryJob.java`, `AuditPartitionManagementJob.java`
**Location:** `src/main/java/zw/co/innbucks/online/banking/jobs/`

### Audit Fallback Retry

**Method:** `replayFallbackRecords()`
**Schedule:** `app.job.schedule.audit-fallback-retry`
**Default:** `0 */5 * * * *` (every 5 minutes)

**Purpose:**
Replays audit records that could not reach the database when they happened. `AuditEventListener`
spills them to a JSONL file (`service-config.auditFallbackFile`) rather than losing them.

**Process — the order is load-bearing:**
1. **ROTATE** the live file to `<file>.processing` (atomic move). NEVER read the live file: the
   listener keeps appending while the job runs, so reading in place loses the lines that arrive
   mid-read or replays them twice.
2. **READ** the work file. One corrupt line is logged and skipped, never fatal.
3. **SAVE** the records to `audit_logs`.
4. **DISCARD** the work file. On failure, the records go **back** on the live file first — dropping
   them would destroy exactly what the fallback exists to protect.

A work file left behind by a dead run is finished before any new records are taken.

**Alerting:** the job logs an ERROR when the fallback file passes 10 MB — audit records are not
reaching the database.

### Audit Partition Management

**Method:** `ensurePartitions()`
**Schedule:** `app.job.schedule.audit-partition-management`
**Default:** `0 0 1 1 * *` (01:00 on the 1st of the month)

**Purpose:**
Keeps `audit_logs`' monthly partitions ahead of the calendar. **A row whose `created` falls outside
every partition is REJECTED** — the day the partitions run out, the audit trail silently stops
recording. The job keeps a two-month runway and logs an ERROR (with the exact SQL) if it cannot.

**Requires** DDL rights on `audit_logs` for the app's DB user. If ops policy denies that, ship the
`CREATE TABLE … PARTITION OF` statements as scheduled deploy SQL instead.

⚠️ **The job DELETES NOTHING.** Retention is a business decision, and dropping a partition destroys a
month of audit history irreversibly. Partitions older than 12 months are reported at WARN; a human
archives and drops them.

## Reporting Jobs

**Class:** `ReportsProcessor.java`
**Location:** `src/main/java/zw/co/innbucks/online/banking/jobs/`
**Profile:** Only runs in `prod` profile

```java
@Profile({"prod"})
public class ReportsProcessor {
    // Jobs only run in production
}
```






### 1. Weekday RTGS Reports

**Methods:** `morningRtgsReport()`, `midMorningRtgsReport()`, `endOfDayRtgsReport()`
**Schedules (Monday to Friday):**
- `0 0 8 * * MON-FRI` — 08:00 AM
- `0 0 10 * * MON-FRI` — 10:00 AM
- `0 15 12 * * MON-FRI` — 12:15 PM (after the 12:10 PM Trustlink cut-off)

**Purpose:**
Gives the RTGS team multiple intra-day snapshots so they can track float positions in advance of the 12:10 PM cut-off. Each run is **cumulative** — it reports every RTGS transaction processed since the previous weekday's 12:10 PM cut-off, up to the current snapshot time.

**Process:**
1. Calculate time range for this run (start is always the previous weekday's 12:10 PM; Monday rolls back to Friday 12:10 PM):
   - 08:00 run: previous weekday 12:10 PM → today 08:00 AM
   - 10:00 run: previous weekday 12:10 PM → today 10:00 AM
   - 12:15 run: previous weekday 12:10 PM → today 12:10 PM (full picture post cut-off)
2. Query RTGS transactions in time range
3. Group by currency (USD, ZWG)
4. Generate CSV report for each currency
5. Email reports to rtgs@innbucks.co.zw

**CSV Headers:**
- Processed Date/Time
- Participant Name
- Source Account
- Currency
- Amount
- Beneficiary Bank
- Beneficiary Account
- Beneficiary Name
- Narration
- Reference

**Recipients (Configurable via ServiceConfig):**
- To: `service-config.rtgs-report-recipients`
- CC: `service-config.rtgs-report-cc-recipients`

**Note:** Sends empty reports if no transactions for a currency.






### 2. Daily Payroll Report

**Method:** `dailyPayrollReportExtract()`
**Schedule:** Cron `0 0 6 * * *` (6:00 AM daily)

**Purpose:**
Generates daily report of payroll transactions.

**Process:**
1. Get all payroll transactions from previous day (midnight to midnight)
2. Generate CSV with transaction details
3. Email to payroll team

**CSV Headers:**
- Processed Date/Time
- Participant Name
- Extended Type
- Currency
- Amount
- Beneficiary Bank (InnBucks for internal, bank name for RTGS)
- Beneficiary Account
- Reference

**Recipients (Configurable via ServiceConfig):**
- To: `service-config.payroll-report-recipients`
- CC: `service-config.payroll-report-cc-recipients`






### 3. Daily Transactions Extract

**Method:** `dailyTransactionsExtract()`
**Schedule:** Cron `0 30 6 * * *` (6:30 AM daily)

**Purpose:**
Generates daily reconciliation report of all processed transactions.

**Process:**
1. Get all processed transactions from previous day
2. Generate CSV with full transaction details
3. Email to reconciliations team

**CSV Headers:**
- Processed Date/Time
- Extended Type
- Source Account
- Currency
- Amount
- Beneficiary Bank
- Beneficiary Account
- Narration
- Reference
- Response Code
- Response Description

**Recipients (Configurable via ServiceConfig):**
- To: `service-config.transactions-report-recipients`
- CC: `service-config.transactions-report-cc-recipients`






### 4. Weekly Online Banking Usage Report

**Method:** `weeklyPrivateBankingUsageReport()`
**Schedule:** Cron `0 45 6 * * MON` (6:45 AM every Monday)

**Purpose:**
Generates weekly usage report for private banking (MPA) accounts.

**Process:**
1. Query online banking activity for "MPA" account type
2. Generate CSV with user activity details
3. Email to business team

**CSV Headers:**
- Account Number
- Name
- Email
- Mobile Number
- Registered On
- Last Login On
- Last Transaction On

**Recipients (Configurable via ServiceConfig):**
- To: `service-config.private-banking-activity-report-recipients`
- CC: `service-config.private-banking-activity-report-cc-recipients`




### 5. Monthly Transaction Summary Report

**Method:** `monthlyTransactionSummaryReport()`
**Schedule:** Cron `0 0 5 1 * *` (5:00 AM on the 1st of each month)

**Purpose:**
Generates a monthly summary report of all successful transactions grouped by type, currency, and IMTT waiver reason.

**Process:**
1. Calculate date range for the previous month
2. Query aggregated transaction data:
   - Group by extended_type, currency, and imtt_waiver_reason
   - Sum amounts and count transactions
   - Only include successful transactions (response_code = '000')
3. Generate CSV report with summary data
4. Email to operations team

**CSV Headers:**
- Type (ExtendedType)
- Currency
- Total Amount
- Count
- IMTT Waiver Reason

**SQL Query:**
```sql
SELECT extended_type AS type,
       currency,
       SUM(amount) AS totalAmount,
       COUNT(t.id) AS count,
       COALESCE(imtt_waiver_reason, 'n/a') AS imttWaiverReason
FROM transactions AS t
JOIN participants AS p ON t.client_id = p.id
WHERE processed >= :startDate
  AND processed < :endDate
  AND response_code = '000'
GROUP BY extended_type, currency, imtt_waiver_reason
```

**Recipients (Configurable via ServiceConfig):**
- To: `service-config.transaction-summary-report-recipients`
- CC: `service-config.transaction-summary-report-cc-recipients`

**Use Case:**
Provides management with a high-level view of transaction volumes and values across different transaction types and currencies for the previous month, useful for business analysis and regulatory reporting.






## Job Configuration Summary

| Job | Interval/Cron | Initial Delay | Purpose |
|-----|---------------|---------------|---------|
| **Pending Batch Transactions** | 3s | 4.5s | Process approved batches |
| **Beneficiary Verification** | 2s | 2s | Verify account details |
| **Batch Reporter** | 3s | 4.5s | Update batch status |
| **Pending Bulk Debit** | 4.5s | 6s | Process bulk debits |
| **Failed Transactions (SAF)** | 30s | 30s | Create reversals |
| **Pending Reversals** | 70s | 45s | Process reversals |
| **Bulk Debit Reversals** | 15min | 10min | Process bulk reversals |
| **SWIFT Messages** | 5min (9-11 AM) + 12:10 PM | N/A | Send SWIFT notifications (12:10 PM is RTGS cut-off) |
| **Standing Orders** | Every 1min, Mon–Fri 07:00–17:59 | N/A | Execute due monthly standing orders |
| **Token Cleanup** | Every 20min | N/A | Delete expired tokens |
| **Audit Fallback Retry** | Every 5min | N/A | Replay audit records that missed the database |
| **Audit Partition Management** | 01:00 1st of month | N/A | Keep audit_logs partitions two months ahead (deletes nothing) |
| **RTGS Reports** | 08:00, 10:00, 12:15 PM weekdays | N/A | Cumulative intra-day RTGS reports since previous cut-off |
| **Payroll Report** | 6:05 AM daily | N/A | Daily payroll report |
| **Transactions Extract** | 6:30 AM daily | N/A | Daily reconciliation |
| **Usage Report** | 6:45 AM Monday | N/A | Weekly usage report |
| **Transaction Summary** | 5:00 AM 1st of month | N/A | Monthly transaction summary |






## Performance Considerations

### Parallel Processing

**Parallel Streams Used:**
```java
transactions.parallelStream().forEach(transaction -> {
    // Process each transaction concurrently
});
```

**Pros:**
- Faster processing for large batches
- Better CPU utilization

**Cons:**
- Potential thread contention
- Database connection pool usage
- Harder to debug

**Recommendation:**
- Monitor thread pool size
- Watch database connection pool
- Consider sequential processing for high-traffic periods






### Database Impact

**High-Frequency Jobs:**
- Pending batch transactions (every 3s)
- Beneficiary verification (every 2s)
- Batch reporter (every 3s)

**Mitigation:**
- Limit query results (`tranPollerLimit = 100`)
- Use indexed queries
- Proper connection pooling






### Error Isolation

**Per-Transaction Error Handling:**
```java
transactions.parallelStream().forEach(transaction -> {
    try {
        processTransaction(transaction);
    } catch (Exception e) {
        transaction.setStatus(ERROR);
        log.error("Error processing transaction", e);
    } finally {
        updateTransactionAsync(transaction);
    }
});
```

**Benefit:**
- One failed transaction doesn't stop others
- All transactions get updated even on error






## Known Issues & TODOs

### Pending TODOs

**1. Stale Batches Cleanup (Lines 264-270)**
```java
//todo add job for stale batches
//batches without transactions - mark as invalid
//batch with all transactions cancelled or rejected - mark as completed
//batches not actioned in 2 weeks will be expired
```

**2. Stale Transactions Cleanup (Lines 269-270)**
```java
//todo add job for stale transactions
//transactions not actioned in 2 weeks will be expired
```

**3. Batch Report Generation (Line 181)**
```java
//todo generate report and send to initiator
```

**4. Debit and Credit Reversal (Line 304)**
```java
//todo impl debit and credit reversal
```

**5. Transaction Processed Date (Lines 162, 166)**
```java
//todo set processed date and time here
```






### ~~Issue: Hardcoded Email Addresses~~ (RESOLVED)

**Location:** `ReportsProcessor.java`

**Status:** ✅ **FIXED** - Email recipients are now configurable via `ServiceConfig.java`

**Solution:**
All report email recipients have been moved to configuration properties:
```yaml
service-config:
  payroll-report-recipients: ["bjerahuni@innbucks.co.zw"]
  payroll-report-cc-recipients: []
  transactions-report-recipients: ["reconciliations@innbucks.co.zw"]
  transactions-report-cc-recipients: []
  rtgs-report-recipients: ["rtgs@innbucks.co.zw"]
  rtgs-report-cc-recipients: []
  private-banking-activity-report-recipients: ["nmandingaisa@innbucks.co.zw", "tchikutirwe@innbucks.co.zw"]
  private-banking-activity-report-cc-recipients: []
  transaction-summary-report-recipients: ["operations@innbucks.co.zw"]
  transaction-summary-report-cc-recipients: []
```

**Benefits:**
- Email recipients configurable per environment
- No code changes required to update recipients
- Supports separate To and CC lists for each report type






### Issue: Job Overlap Risk

**Problem:**
Jobs with 2-3 second intervals can overlap if processing takes longer.

**Example:**
```java
@Scheduled(fixedDelayString = "${app.job.schedule.pending-batch-transactions:3000}")
```

**Mitigation:**
- `fixedDelay` waits for previous execution to complete
- Not an issue unless processing time > interval

**Monitor:**
- Job execution duration
- Database query performance
- Thread pool utilization






## Monitoring & Debugging

### Logging

**Job Start/End Logs:**
```java
log.info("Processing {} pending batch transaction(s)", transactions.size());
// ... processing ...
log.info("Pending batch transactions poller has completed");
```

**Error Logs:**
```java
log.error("Error processing batch transaction {}", transaction.getBatchId(), e);
```

**Debug Logs:**
```java
log.debug("No pending batch transactions found for processing");
```

**Log Levels:**
- **INFO:** Job start/end, counts
- **WARN:** Business logic warnings
- **ERROR:** Exceptions and failures
- **DEBUG:** No work to do






### Metrics to Track

**Transaction Processing:**
- Transactions processed per minute
- Average processing time
- Success vs failure rate
- SAF reversal success rate

**Batch Processing:**
- Batches completed per hour
- Average batch size
- Bulk debit success rate

**Job Performance:**
- Job execution duration
- Jobs running concurrently
- Database query time
- Thread pool usage






## Testing Jobs Locally

### Adjust Intervals for Testing

**application-dev.yaml:**
```yaml
app:
  job:
    schedule:
      pending-batch-transactions: 10000  # 10 seconds instead of 3
      pending-beneficiary-verification: 10000
      batch-reporter: 15000
```

### Disable Jobs in Tests

**application-test.yaml:**
```yaml
spring:
  task:
    scheduling:
      enabled: false  # Disable all scheduled jobs in tests
```

### Manual Job Execution

```java
@Autowired
private TransactionProcessor transactionProcessor;

@Test
public void testBatchProcessing() {
    // Manually trigger job
    transactionProcessor.processPendingBatchTransactions();

    // Assert results
    verify(transactionService).processApprovedTransaction(any());
}
```

---

**Document Version:** 1.0
**Last Updated:** January 2026
**Related Documents:**
- [Transaction Flow](../flows/transaction-flow.md)
- [Batch Payment Flow](../flows/batch-payment-flow.md)
- [Integrations](integrations.md)
