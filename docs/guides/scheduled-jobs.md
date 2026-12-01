# Scheduled Jobs

**Last Updated:** July 2026

This document describes all background jobs that run automatically in the InnBucks Online Banking application. These jobs handle asynchronous transaction processing, maintenance tasks, and automated reporting.

## Table of Contents

- [Overview](#overview)
- [Transaction Processing Jobs](#transaction-processing-jobs)
- [Maintenance Jobs](#maintenance-jobs)
- [Audit Trail Jobs](#audit-trail-jobs)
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
- `ReportsProcessor.java` - Automated report generation (prod profile only)
- `StandingOrderProcessor.java` - Monthly standing-order execution
- `AuditFallbackRetryJob.java` - Replays audit records that missed the database
- `AuditPartitionManagementJob.java` - Keeps `audit_logs` partitions ahead of the calendar
- `AttachmentSessionCleanupJob.java` - Purges expired attachment upload sessions

**How the pollers dispatch work:** the `TransactionProcessor` jobs fan out on a **bounded, named thread
pool** (`batch-processor-N`, sized by `service-config.batch-processor-threads`, default **10**) via
`CompletableFuture.runAsync(…, batchExecutor)`, then `join()` before the tick ends. **They do NOT use
`parallelStream()`** — and must not: `parallelStream` runs on the ForkJoin common pool, which is sized
by CPU count. These tasks are I/O-bound calls to a bank, not CPU work, so CPU-count parallelism is both
the wrong number and a pool shared with the rest of the JVM.






## Transaction Processing Jobs

**Class:** `TransactionProcessor.java`
**Location:** `src/main/java/zw/co/innbucks/online/banking/jobs/`

### 1. Pending Batch Transactions Processor

**Method:** `processPendingBatchTransactions()`
**Schedule:** Fixed delay of 3000ms (3 seconds)
**Initial Delay:** 4500ms

**Purpose:**
Processes approved batch transactions that are ready for execution.

**Cluster guard:** the whole run is wrapped in a Hazelcast `FencedLock`
(`pending-batch-transactions-poller`) — the same-account serialization below only holds cluster-wide
if one node dispatches per cycle: the per-row claim stops a double debit of the same row, but two
nodes claiming *different* rows of the same account would still debit it concurrently. A node that
misses the lock skips the cycle; the per-row claims remain as the double-debit guard.

> ⚠ **Ops notes on the lock:** it has **no lease** — a hard-killed node (`kill -9`, OOM) mid-cycle
> stalls ALL batch dispatch cluster-wide until Hazelcast evicts the member (~60 s, up to the CP
> session TTL). Money-safe: claimed rows park in `PROCESSING` per the normal contract. And during a
> **rolling deploy** a not-yet-replaced old node still dispatches with its own rules — the
> serialization/parallelism guarantees only hold once the last old node is gone.

**Process:**
1. Query database for transactions with status `AUTH_APPROVED` or `BULK_DEBIT_APPROVED`
2. Filter for transfer types: `INTERNAL`, `BANK_TO_WALLET`, `WALLET_TO_BANK`, `RTGS`, `ZIPIT`
3. Limit results to `tranPollerLimit` (default: **200**)
4. Fetch the RTGS and ZIPIT bank lists **once per cycle** (not per transaction)
5. **Group for dispatch** — serialized by source account ONLY for entries whose dispatch debits a
   customer bank account at core banking (`debitMode` INDIVIDUAL or null, bank source): it locks the
   account row per debit (debit + balance check), so concurrent debits against one account deadlock
   its DB under load (SQL Server 1205) and fail entries that would have succeeded seconds apart.
   **BULK children and wallet-sourced entries each run alone** (full pool parallelism) — a bulk child
   never debits the source at dispatch (the basket was debited in one movement; INTERNAL pays out as
   `BULK_DISBURSEMENT` against a GL, RTGS makes no bank call, ZIPIT goes preApproved), and a
   wallet-sourced debit runs at Veengu where this contention does not occur. The wallet test is the
   same predicate `processRequest` routes on, so grouping cannot disagree with routing.
6. For each transaction:
   - **CLAIM it first** (see below). Lost the claim → skip, touch nothing.
   - Resolve the source account name if missing (multi-source batches)
   - If INTERNAL/BANK_TO_WALLET/WALLET_TO_BANK: validate the beneficiary account — **skipped for
     `PRE_APPROVAL` batches**, whose entries were already verified (name resolved, msisdn swapped)
     by the verification poller; re-asking doubles the core-banking traffic for the same answer
   - If RTGS/ZIPIT: validate the beneficiary bank against **that rail's** eligibility list
   - If valid: process via `processApprovedTransaction()`
   - If invalid: mark COMPLETED with the error
7. Persist status — **only for rows we claimed and did not dispatch**

**Atomic claim — this is what stops a double debit:**
```java
if (transactionService.claimForProcessing(transaction.getId()) == 0) return;   // another node won
```
On a multi-node cluster two pollers select the same approved rows. The claim flips
`AUTH_APPROVED`/`BULK_DEBIT_APPROVED` → `PROCESSING` **in one statement**, so only the node whose UPDATE
matched (rowcount 1) proceeds. A loser sees 0 and skips: no double debit, and no payable row wrongly
`ERROR`ed by losing an optimistic-lock race mid-dispatch. The unclaimed row is **never saved** — the
winner owns it, and writing our stale copy would clobber it.

**Concurrency:** `CompletableFuture.runAsync(…, batchExecutor)` on the bounded `batch-processor-N` pool.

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

service-config:
  tran-poller-limit: 200
  batch-processor-threads: 10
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
      pending-beneficicary-verification: 2000   # sic — the typo is IN THE CODE
```
⚠️ **Spell it exactly as the code reads it.** `TransactionProcessor` reads
`${app.job.schedule.pending-beneficicary-verification:2000}` — "benefici**ca**ry". The correctly-spelt
key is **inert**: set it and the job silently keeps its 2000ms default.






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

**TODO:** `//todo generate report and send to initiator`

**Also self-heals orphaned children:** an `@Async` `syncBatchApproval` can be lost, leaving children in
`INITIATED`/`PENDING_BULK_DEBIT` while the batch sits `AUTH_APPROVED`/`BULK_DEBIT_APPROVED`. The reporter
re-runs the sync (a no-op when already in step, because the update queries filter on source status).

**Audit:** terminal batches are recorded — `BATCH_PROCESSED` on COMPLETED, `BATCH_FAILED` on
BULK_DEBIT_FAILED/ERROR. In-flight passes are not, or the settlements would be buried in noise.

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
   - **CLAIM it**: `claimForBulkDebit(id, PENDING_BULK_DEBIT → PROCESSING_BULK_DEBIT)`. Only the node
     whose UPDATE matches (rowcount 1) proceeds; every other node sees 0 and skips, so **the basket is
     debited exactly once**.
   - Heal any children stranded in `INITIATED` into `PENDING_BULK_DEBIT` **before** computing the
     amount — otherwise they are dispatched but never funded
   - Post ONE debit for the **fundable** amount
   - If successful: `BULK_DEBIT_APPROVED`. If failed: `BULK_DEBIT_FAILED`
3. Sync individual transaction statuses

⚠️ **A crash after the claim PARKS the batch in `PROCESSING_BULK_DEBIT`. There is no auto-retry** — the
poller only picks up `PENDING_BULK_DEBIT`. Back office reconciles it by hand. That is the deliberate
trade: an automatic retry of a debit whose outcome we do not know is how a basket gets debited twice.

**The basket carries the BATCH's own transfer type — not a generic bulk-debit one.** Bankers-realm picks
the suspense off the envelope, and the debit must land in the same suspense the children are later paid
out of:

| Batch type | Basket `extendedType` | Lands in | Children paid by |
|------------|----------------------|----------|------------------|
| `ZIPIT_TRANSFER` | `ZIPIT` (via `postZipitBulkDebit`, **bypassing** `processRequest`, which routes all ZIPIT to zimswitch) | ZimSwitch suspense | zimswitch credits each child, sent `preApproved` |
| `RTGS_TRANSFER` | `RTGS` | RTGS suspense | a Trustlink notification per child |
| everything else | `INTERNAL_BULK_DEBIT` | the bulk disbursement pool | bankers-realm pays each child out of it (`BULK_DISBURSEMENT`) |

**Amount = the FUNDABLE sum, not the batch total.** `batchSummary.getBulkDebitAmount()` sums only the
`PENDING_BULK_DEBIT` children — per-entry rejected/failed children must not be charged.

```java
TransactionDto.builder()
    .amount(TransactionUtil.getAmountInMinorCurrency(batchSummary.getBulkDebitAmount()))
    .sourceAccount(batch.getSourceAccount())
    .reference(TransactionUtil.getStan())          // becomes batch.debitReference
    .narration("Bulk Debit - " + batch.getReference())
    .transactionType(TransactionTypeDto.TRANSFER)
    .extendedType(basketExtendedType)              // ZIPIT | RTGS | INTERNAL_BULK_DEBIT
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

⚠️ **This job is the net, not the mechanism.** "Failed in the last 2 hours" is measured from when a payment
was **captured**, so a payment that waited longer than that for its approver was never found here. The dispatch
therefore writes the reversal row itself, as the wallet platform's answer arrives and **before that answer is
saved** (`TransactionServiceImpl.giveBackDeclinedBankToWallet`): the query below selects on the saved answer and
on there being no row, so it never sees such a transfer without its row and never writes a second one. What is
left for this job is a row the dispatch could not write — for a payment captured in the last two hours only;
the dispatch's ERROR says to check, and to refund by hand if no reversal appears.

**`009` is never a refusal here either**, whatever `reverseDebitOnlyResponseCodes` holds: the wallet's answer is
saved a beat before the line is marked held, so the job can read a line that is not held yet, and a reversal
written for it would be sent once the line was settled as paid.

Payments this job missed before the dispatch wrote the row itself are listed, read-only, by
`docs/db/declined-bank-to-wallet-without-reversal.sql`.

**Process:**
1. Query failed transactions from the last 2 hours with no SAF entries
2. If the credit response code is in `reverseDebitOnlyResponseCodes`, create a SAF entry:
   - `DebitMode.BULK` → type `BULK_DEBIT_REVERSAL`, **status `ABORTED` immediately** (see below)
   - otherwise → type `DEBIT_REVERSAL`, status `PENDING`
3. If the code is in `reverseCreditResponseCodes` → **nothing happens** (unimplemented TODO)
4. Add the SAF entry to the transaction

⚠️ **A `BULK_DEBIT_REVERSAL` is born dead.** Bulk-debit reversals are disabled, so the entry is created
`ABORTED` with "Bulk debit reversals are disabled" and a log line calling for manual intervention. It is
never attempted. Reversing the basket debit would unwind the **whole** basket, so a child that fails
after the basket debit strands its funds in the suspense until back office moves them by hand.

**This job never queues a batch entry's refund**, whatever `service-config.bulk-entry-refund-enabled` says.
With that switch on, the refund of a bank-to-wallet entry the wallet declined is queued by the dispatch itself,
as the answer arrives and before it is saved (`processBankToWallet`) — so this job does not see such an entry
without its row. It must not write a second one: it has no claim (two schedulers would each write a row), and
it only looks back two hours from when a batch was uploaded. An entry it does find without a row is written
`ABORTED` ("The entry's refund was not queued …") with an ERROR and a `TRANSACTION_REFUND_NOT_AUTOMATIC` audit
record on the entry. No other row this job writes off is recorded from here: such an entry was already spoken
for when the wallet's answer arrived (`giveBackDeclinedBankToWallet`), whenever its batch was uploaded.

**SAF Types:**
- `DEBIT_REVERSAL` — individual debits; the only type that is actually posted upstream
- `BULK_DEBIT_REVERSAL` — created `ABORTED`; manual intervention
- Credit reversal — **not implemented** (`//todo impl debit and credit reversal`), so
  `reverse-credit-response-codes` is configured but inert

**Configuration:**
```yaml
app:
  jobschedule:                 # sic — no dot after "job". The typo is IN THE CODE.
    saf-transactions: 30000
```
⚠️ The code reads `${app.jobschedule.saf-transactions:30000}`. The sane-looking
`app.job.schedule.saf-transactions` is **inert** — set it and the job silently keeps its 30s default.

⚠️ `service-config.reverse-debit-only-response-codes` defaults to **empty**, and with it empty this job
creates no reversal for anything. Start-up logs an ERROR when that is the case — see
[configuration.md](configuration.md).






### 6. Pending Reversals Processor

**Method:** `processPendingReversals()`
**Schedule:** Fixed delay of 70000ms (70 seconds)
**Initial Delay:** 45000ms

**Purpose:**
Processes pending SAF (Store-and-Forward) reversal transactions.

**Process:**
1. Query SAF transactions with status `PENDING`
2. **CLAIM** each row (`PENDING` → `PROCESSING`); a node that loses the claim skips, so an upstream
   reversal is posted at most once per cycle
3. Three reasons a claimed row is not sent in this run, none of which spends an attempt:
   - its payment is **held** (awaiting an outcome) → handed back `PENDING`, for as long as the hold lasts
   - its payment **reads paid** (`COMPLETED` + `000`) → `ABORTED` ("Not reversed: the payment reads paid")
     with an ERROR. A payment that went through is never reversed, however its row came to be queued
   - the row was written in the last two minutes and its payment still reads `PROCESSING` → handed back
     `PENDING` for one more run. A reversal queued at the dispatch exists a beat before the payment's own
     outcome is saved; sent in that beat, the `debitReversed` mark it leaves would be overwritten by that
     save. Only a fresh row waits, so a payment left `PROCESSING` for good still gets its money back
4. If attempts remain: increment the counter, stamp `lastAttempt`, then by SAF type:
   - `DEBIT_REVERSAL` — post the reversal to BankersRealm when the original was `BANK_TO_WALLET`, and to
     the **wallet platform** when it was `WALLET_TO_BANK` (`reverseWalletDebit`, the withdrawal marked
     `REVERSAL`); other extended types are not reversed here. When the upstream approves it, the original
     transaction is marked `debitReversed` — by id, on its own (`markDebitReversed`); the job never
     re-saves the transaction, because the copy it holds may be stale
   - ⛔ A `WALLET_TO_BANK` row found while `wallet-debit-reversal-enabled` is **off** (the switch was turned
     off after it was queued) is set `ABORTED` ("Wallet debit reversals are switched off") and logged at
     ERROR: nothing is sent, and the refund is back office's
   - `BULK_DEBIT_REVERSAL` — set `ABORTED` ("Bulk debit reversals are disabled"); manual intervention.
     With `bulk-entry-refund-enabled` on, an entry of an INTERNAL basket is instead refunded on its own
     (`refundBulkEntry`): a `BULK_DISBURSEMENT` of its amount from the pool to the paying account, sent
     **once** — `000` completes it; a refusal, an empty reply or silence ends it `ABORTED` with the reason
     and an ERROR; only a request that provably never left is tried again. First it reads the entry again
     (an entry whose outcome is not saved yet makes the row wait), refuses an entry with more than one
     refund row, and takes the dispatch run's lock (`pending-batch-transactions-poller`) — the refund posts
     to the same pool row as every payout. Once one refund cannot be put to the bank (no answer, unreachable,
     or a dispatch run holds the lock), **no more refunds are sent in that run**
5. If max attempts exceeded: `ABORTED`, with an ERROR naming the payment as owed a manual refund. The row
   was queued because the customer is owed that money; it is not given up on in silence
6. Persist **durably** (`put()`, not the lossy async update) — a lost write would leave a claimed row
   stuck in `PROCESSING` and never re-polled
7. Record how the refund ENDED on the payment's own audit trail: `TRANSACTION_REFUND_COMPLETED` for a row
   closed on `000`, `TRANSACTION_REFUND_FAILED` for one that was aborted or closed on any other answer. A row
   handed back `PENDING` records nothing — it has not ended. Recorded after that save, and even if the save
   fails: the upstream's answer is what happened to the money. See
   [audit-trail.md](audit-trail.md#refund-records)

A reversal the upstream answers with one of `reversal-final-response-codes` is closed (`COMPLETED`, never tried
again) without the payment being marked as given back. That is right for "already reversed" and wrong to leave
unseen for anything else, so it too is logged at ERROR, with the answer (`reportReversalClosedUnpaid`), and
its audit record says what to check rather than that a refund is owed.

An error nobody foresaw is caught, logged and written on the row as "Error processing request" — but only on
a row this run has decided nothing about. A row the run has already ended, or marked (before its request went)
as possibly sent, keeps what is written on it: that is what stops the refund being made a second time by hand.

**Reversal Logic:**
```java
if (maxReversalAttempts > safTransaction.getAttempts()) {
    switch (safTransaction.getType()) {
        case DEBIT_REVERSAL -> {
            var reversal = getReversalReversal(originalTran);
            if (ExtendedType.BANK_TO_WALLET == originalTran.getExtendedType()) {
                var reversalResponse = bankersRealmClient.postTransaction(reversal);
                mapSafResponse(reversalResponse, safTransaction, serviceConfig);
                if (TransactionUtil.isSuccessful(reversalResponse)) {
                    recordDebitGivenBack(originalTran);   // debit_reversed = true, written by id
                }
            }
        }
        case BULK_DEBIT_REVERSAL -> safTransaction.setStatus(TranStatus.ABORTED);   // disabled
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
   - `025` never received (`ResponseCodes.TRAN_ORIGINAL_NOT_FOUND`) → `ERROR` `025` (safe to fail — the send never
     reached the switch)
   - `009` / any other code, `004` included → leave `PROCESSING` for a later cycle. ⚠️ So zimswitch-integration's
     `025` change MUST deploy first or together: a zimswitch that still answers `004` for a never-received send
     leaves it polling to the attempt cap instead of failing it.
3. A send still unresolved past `zipitReconciliationEscalationHours` is logged loudly for back office.
   **ENQUIRY is read-only and safe to repeat — the transfer is NEVER re-sent (a resend duplicates to `094`).**
4. Past `zipitReconciliationMaxAttempts` enquiries, **stop and PARK** the row for manual back-office
   reconciliation. zimswitch answers `009` indefinitely for a `DEBIT_FAILED` row, so an unresolvable send
   would otherwise be enquired forever at the head of the oldest-first, page-limited queue — starving
   every send behind it. Each enquiry stamps `updated` and the grace window gates re-checks off
   `updated`, so the effective interval is the grace window (2 min), not the 60s cron: 1440 ≈ 48h,
   deliberately well past the 24h escalation so back office is warned long before we give up.

**Configuration:**
```yaml
app:
  job:
    schedule:
      zipit-status-check: 60000

service-config:
  zipit-reconciliation-grace-minutes: 2
  zipit-reconciliation-escalation-hours: 24
  zipit-reconciliation-max-attempts: 1440
```

> **Feature gate:** the ZIPIT on/off switch is a **client feature matrix** cell (`ClientFeature.ZIPIT`),
> NOT a `service-config` value — toggle it from the admin **Client Features** screen with no restart, per
> client type or for a single client. Off → ZIPIT is unavailable to that client (sidebar link hidden,
> `/transfer/zipit` redirects, initiation rejected).

### Held Wallet Outcome Processor

**Method:** `reconcileHeldWalletTransactions()`
**Schedule:** Fixed delay of 60000ms (60 seconds)
**Initial Delay:** 40000ms

**Purpose:**
Settles bank-to-wallet and wallet-to-bank lines **held** because the wallet platform answered `009`
("still being processed") or our call timed out: the line sits `PROCESSING` with response code `009`
(`WalletLegOutcome.isHeld`) and the money may have moved. **Ships OFF** — switch it on per environment
only once veengu-integration 1.3.8+ (the consent enquiry it reads; in production since 2026-11-10) is on
every node there; while it is off, held lines wait for back office, who settle every one
the job does not (all of them while it is off) on **Unconfirmed Payments**
(`/back-office/transactions/wallet-outcomes`, `WALLET_OUTCOME_PROCESS`).

**Process:**
1. Fetch held lines that carry the wallet platform's consent id (`upstreamReference`), not enquired within
   the interval, attempts left — oldest first, page-limited by `tran-poller-limit`. A line held on our own
   read timeout has no consent id and is **never** enquired (its reference is shared by every line of a bulk
   batch); back office settles it. Nor is a bank-to-wallet whose BANK DEBIT got no answer
   (`BANK_DEBIT_UNCONFIRMED`): the wallet has not been asked for anything yet. A single-request transfer the
   bank never answered (`SingleLegOutcome`) has no job at all — the bank is never enquired.
2. Per row, **claim-then-process** (no cluster lock — Hazelcast CP is off): a conditional UPDATE counts the
   attempt and stamps `updated`; only the node that gets 1 enquires. The claim never changes status, so a
   crash after it costs one attempt and needs no stale sweeper.
3. `ENQUIRY / TRANSACTION` to the wallet platform keyed on the consent id. Only `000` / `006` whose
   `upstreamReference` is that consent (or `<consent>.<epoch>`) is a verdict; everything else, `025`
   (not found) included, leaves the line held.
   - bank-to-wallet `000` → `COMPLETED` (+ confirmation); `006` → `COMPLETED` `006` + the bank debit's
     reversal row, written in the same transaction (bulk child: `ABORTED`, manual)
   - wallet-to-bank `006` → `COMPLETED` `006`, nothing moved; `000` → the line is claimed for its bank
     credit, which is sent **once**. An unanswered credit is never re-sent; back office confirms it by hand.
4. Past `wallet-outcome-enquiry-max-attempts` the line is logged once at ERROR and left for back office.

**Configuration:**
```yaml
app:
  job:
    schedule:
      wallet-outcome-check: 60000

service-config:
  wallet-outcome-enquiry-enabled: false
  wallet-outcome-enquiry-interval-seconds: 60
  wallet-outcome-enquiry-max-attempts: 45
```

### Held Utility Payment Processor

**Method:** `reconcileHeldUtilityPayments()`
**Schedule:** Fixed delay of 60000ms (60 seconds)
**Initial Delay:** 50000ms

**Purpose:**
Settles utility (bill) payments **held** because utility-aggregator answered `009` (the provider has not
confirmed, after the customer was debited) or our call timed out after it may have left: `PROCESSING` + `009`
on a `UTILITY` (`UtilityPaymentOutcome.isHeld`). A dispatch answered `096` (the aggregator does not know) is
held the same way, stored as `009`. **Ships ON.** ⚠️ The utility-aggregator build that answers `025`/`009` —
and `000` only for a payment the provider accepted — MUST be live first: a retired `004` is read as "ask
again", but an older aggregator answers `000` for a payment some billers refused, which this side cannot detect.

**Process:**
1. Fetch held payments dispatched more than the grace window ago (`processed`), not enquired within the
   interval (`updated`), attempts left — oldest first, page-limited by `tran-poller-limit`.
2. Per row, **claim-then-process** (no cluster lock): a conditional UPDATE repeating all three conditions counts
   the attempt and stamps `updated`; only the node that gets 1 enquires. Status is untouched, so a crash after
   the claim costs one attempt and needs no stale sweeper.
3. `ENQUIRY / TRANSACTION / originalReference` (+ provider, product, `WEB`) to utility-aggregator. **The payment
   is NEVER re-posted; only the enquiry repeats.** `UtilityPaymentVerdict.of` reads the OUTER code:
   - `000` → `COMPLETED` `000`, receipt into `upstreamReference` (+ audit, confirmation email)
   - `025` → `ERROR` `025` — never recorded, nothing debited
   - `096` → the aggregator's stored "unknown": attempts raised so exactly one enquiry remains
   - any other code → `COMPLETED` with that code and description (a decline)
   - `009`, blank, no answer, or the call threw → still held
   Every outcome is ONE guarded UPDATE repeating `HELD_UTILITY_PAYMENT`; audit and email follow only when it lands.
4. At the cap the payment is logged once at ERROR and left for back office on **Unconfirmed Payments**.

**Configuration:**
```yaml
app:
  job:
    schedule:
      utility-outcome-check: 60000

service-config:
  utility-outcome-enquiry-enabled: true
  utility-outcome-enquiry-grace-minutes: 10      # the aggregator may still be saving its row
  utility-outcome-enquiry-interval-minutes: 5
  utility-outcome-enquiry-max-attempts: 432      # 432 x 5 min ~ 36 h: ZIMRA resolves just after midnight
```






### 7. Bulk Debit Reversals Processor — ⛔ DISABLED, DOES NOT RUN

**Method:** `processPendingBulkDebitReversals()`
**Schedule:** **NONE — the `@Scheduled` annotation is commented out.** The method is never invoked.

> ```java
> //	@Scheduled(fixedDelayString = "${app.job.schedule.bulk-debit-reversals:900000}", ...)
> 	public void processPendingBulkDebitReversals() { … }
> ```

**Why it is off — and must stay off.** Reversing a bulk debit unwinds the debit for the **whole basket**,
including every child that settled successfully. There is no per-entry refund from a basket debit. So
bulk reversal is disabled end-to-end and consistently:

- `processFailedTransactions` creates `BULK_DEBIT_REVERSAL` entries **already `ABORTED`**
- `processPendingReversals` `ABORT`s any it encounters
- this job — which would have posted the actual bulk credit — is unscheduled

A child that fails after the basket debit strands its funds in the relevant suspense until **back office
moves them by hand** (ZIPIT logs a loud error naming child, batch, amount and source). It never reaches
this job, because nothing ever leaves a `BULK_DEBIT_REVERSAL` in `INITIATED` for it to find.

**The per-entry refund is not this job.** `BulkEntryRefund` (ships OFF) hands one entry's share back with a
payout of that entry's amount, run by **Pending Reversals**. It never sends `INTERNAL_BULK_CREDIT`, and it
leaves this job exactly as it is: unscheduled.

**What it WOULD do if re-enabled** (kept for reference — do not turn it on without redesigning the
per-entry refund path):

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

**Configuration:** `app.job.schedule.bulk-debit-reversals` (900000) — **inert while the annotation is
commented out.**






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
Sends SWIFT notification messages for RTGS transactions. **This IS the RTGS credit leg** — the bank leg
of an RTGS transfer is only the debit; the beneficiary bank is credited by this per-transaction Trustlink
notification.

**Cluster guard:** the whole run is wrapped in a Hazelcast `FencedLock` (`swift-message-poller`).
Notification status has no intermediate in-flight value, so there is no per-row atomic claim to lean on —
without the lock two members could both submit the same MT message. A node that misses the lock skips the
cycle.

**Holiday gate:** the MON-FRI cron already suppresses weekends; inside the lock the run also asks
trustlink-integration for the business-day status (`BackOfficeStpHolidayService`, cached per calendar
day) and returns without processing on a public holiday. Entries stay `PENDING` and go out on the next
business-day run — the same queue point weekends have always used. **Fail-open:** an unreadable status
logs a warning and proceeds, because trustlink runs the same gate at the terminal hop and failing closed
would stop RTGS on a network blip. Holidays are maintained on Back Office → RTGS Holidays.

**Process:**
1. Query RTGS transactions pending SWIFT notification (capped at `tranPollerLimit`)
2. For each transaction:
   - **STP manual-review gate:** for a non-back-office participant not already reviewed, if
     `backOfficeRtgsService.requiresManualReview(...)` → set `NotificationStatus.PENDING_REVIEW` with a
     reason code (`PARTICIPANT_FLAGGED` when the participant is not STP-enabled, otherwise
     `AMOUNT_THRESHOLD`), email `service-config.rtgs-review-notification-recipients`, and **do NOT
     dispatch.** It waits for a human. A transaction sitting in `PENDING_REVIEW` is not stuck — it is
     held.
   - Otherwise build the SWIFT message with sender/receiver detail
   - Send via `TrustlinkClient`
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
**Schedule:** `0 */5 7-17 * * MON-FRI` (every **5 minutes**, Mon–Fri 07:00–17:59 Africa/Harare)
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
**Schedule:** `fixedDelay` 300000 ms (every 5 min), `initialDelay` 5000 ms — but it only PAYS inside
the **payout window: weekdays `window-start`–`window-end` (default 08:00–17:00), never on an RTGS
holiday** (business answer to Q5, 2026-09-16). Outside the window a tick returns without claiming
anything, so an invoice approved at 17:05 pays first thing the next business morning.
**Override:** `app.job.schedule.invoice-disbursement-delay` (milliseconds),
`app.job.invoice-disbursement.window-start` / `window-end` (`HH:mm`)
**Holiday gate:** `BusinessDayGate` — the one fail-open, asked-fresh business-day check shared with
the swift push and the reports; a trustlink blip never holds payouts.

**Purpose:**
Drives BankersRealm disbursement for BO-approved invoices. The BO confirm click only marks
`BANK_APPROVED` — this job moves the money, so a BR outage never blocks or hangs back-office
approvals.

⚠️ **The old key `app.job.schedule.invoice-disbursement` is DEAD and must be removed from config
server.** Until UAT round 1 this job ran a banking-hours cron (`0 */5 8-17 ? * MON-FRI`) on that
key. Credit answered I7 "anytime upon approval" and the bank integration is always available, so
the job moved to the money-path paved shape (`fixedDelayString`, like `processPendingBulkDebitBatches`)
under a **new** key. The rename is not cosmetic: `fixedDelayString` resolves to a long, so an
environment that still carries the cron STRING on the old key would be fine — but pointing the new
annotation at the old key would make the context fail to refresh and **the app would not start**.

⚠️ **Consequence to configure for:** the attempt cap is unchanged
(`serviceConfig.invoiceDisbursementMaxAttempts`, default 5), so five attempts five minutes apart
still burn in ~25 minutes inside the window. The terminal-failure email goes to
`serviceConfig.invoiceReviewNotificationRecipients`; where that is unset the failure is silent by
email and visible only on the invoices attention chip and the back-office dashboard card. Configure
the recipients per environment.

**Payout inputs (D4, 2026-09-16):** the request carries `upfrontChargePercent` (the ONE flat percent
BR deducts at sanction — the invoice's quoted discount + fee over its amount, 2 dp) and `expectedNet`;
bankers-realm-integration transfers the per-application `NetDisbursementAmount` BR returns (v3; the
account-level `AvailableBalance` only for a v2 row) and refuses the transfer when it differs from
`expectedNet` by more than 0.01. On success `disbursedAmount` is that net (the gross is only the
fallback for an integration that returned none) and `bankApprovedLimit` / `bankChargeAmount` /
`bankAvailableBalance` are stored for the details pages and the register. A row with no
`loanAccount` (raised before the facility account was captured) takes the supplier's CURRENT
`bankFacilityAccount`, else parks with "Facility account not set" — nothing is ever sent without one.

### 10a. Invoice Disbursement Register

**Class:** `InvoiceDisbursementReportProcessor.java`
**Method:** `sendDailyRegister()`
**Schedule:** cron `0 0 7 * * MON-FRI` (07:00 Mon–Fri), Hazelcast `FencedLock`
`invoice-disbursement-register` so one node sends
**Override:** `app.job.schedule.invoice-disbursement-register`
**Recipients:** System Settings `INVOICE_DISBURSEMENT_REGISTER_RECIPIENTS` / `_CC_RECIPIENTS`
(fallback `service-config.invoice-disbursement-register-recipients` / `-cc-recipients`)

Emails a CSV of every payout made in the window [00:00 of the first covered day, 00:00 today):
date, supplier, invoice number, amount applied, charge deducted, amount paid, currency, status (Q4).
Monday's run covers Friday–Sunday. Not suppressed on holidays — a holiday run reports the day before
it and the next run the holiday itself, so no day is lost. An empty window still sends ("no payouts
were made on …") so silence never looks like a quiet day. Its own class, not `ReportsProcessor`
(which is `@Profile prod`).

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
5. Resume ids returned by BR persist after EVERY attempt (`bankApplicationId` =
   applicationId, `loanAccount`, `disbursementStage` = APPLIED|SANCTIONED) — a retry resumes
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

### Attachment Session Cleanup

**Class:** `AttachmentSessionCleanupJob.java`
**Method:** `purgeExpiredSessions()`
**Schedule:** `app.job.schedule.attachment-session-cleanup`
**Default:** `0 0 * * * *` (hourly, on the hour)

**Purpose:**
Reclaims disk from abandoned document uploads. An upload session holds a temp directory of files that
were never attached to anything.

**Process:**
1. Find `AttachmentUploadSession`s still `OPEN` past their `expiresAt`
2. Delete the session's temp directory recursively
3. Mark the session `EXPIRED`

Failures are logged per session and never stop the sweep.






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

**QUARANTINE — a poison record must not jam the queue.** If the bulk save fails, the job retries the
records **individually** to find out what is actually wrong:

- **Nothing replayed** → the database is still unwell. The records go **back** on the fallback file for
  the next run.
- **Some replayed, some refused** → the database is healthy and the fault is in *those records*. They are
  **QUARANTINED**, not retried. Retrying a record the DB will never accept would jam the replay of every
  good record behind it — the trail would keep the poison and lose everything else.

**Alerting:** the job logs an ERROR when the fallback file passes 10 MB — audit records are not
reaching the database.

### Audit Partition Management

**Method:** `ensurePartitions()`
**Schedule:** `app.job.schedule.audit-partition-management`
**Default:** `0 0 1 1 * *` (01:00 on the 1st of the month)
**Also runs on startup** (`@EventListener(ApplicationReadyEvent.class)`) — an instance that boots into a
month with no partition must not wait until the 1st to find out.

**Purpose:**
Keeps `audit_logs`' monthly partitions ahead of the calendar. **A row whose `created` falls outside
every partition is REJECTED** — the day the partitions run out, the audit trail silently stops
recording. The job keeps a two-month runway and logs an ERROR (with the exact SQL) if it cannot.

**Requires** DDL rights on `audit_logs` for the app's DB user. If ops policy denies that, ship the
`CREATE TABLE … PARTITION OF` statements as scheduled deploy SQL instead.

⚠️ **The job DELETES NOTHING.** Retention is **6 months** (`service-config.audit-retention-months`), and
partitions past that window are **named at WARN and left alone** — a human archives and drops them.
Dropping a partition destroys a month of audit history irreversibly; a scheduled job must not do that on
its own authority.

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
Gives the RTGS team multiple intra-day snapshots so they can track float positions in advance of the 12:10 PM cut-off. Each run is **cumulative** — it reports every RTGS transaction processed since the previous business day's 12:10 PM cut-off, up to the current snapshot time.

**Holiday gate:** the MON-FRI crons suppress weekends; a check against the trustlink business-day status (`BackOfficeStpHolidayService.getBusinessDayStatus()`) adds the holidays they cannot see — on an RTGS holiday no report is sent (ops read a report landing on a holiday as "STP is running"). **Fail-open**: if trustlink cannot be reached the report still goes out, mirroring the swift-push gate in `TransactionProcessor`.

**Process:**
1. Skip the run entirely if today is not an RTGS business day (fail-open on a status-read failure)
2. Calculate time range for this run (start is always the **previous business day's** 12:10 PM — weekends AND holidays are skipped, because RTGS transactions still process internally on a holiday while the holiday's own report runs are suppressed; holiday lookup fail-opens to weekday-only rollback):
   - 08:00 run: previous business day 12:10 PM → today 08:00 AM
   - 10:00 run: previous business day 12:10 PM → today 10:00 AM
   - 12:15 run: previous business day 12:10 PM → today 12:10 PM (full picture post cut-off)
3. Query RTGS transactions in time range
4. Group by currency (USD, ZWG)
5. Generate CSV report for each currency
6. Email reports to rtgs@innbucks.co.zw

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




### 2b. Monthly Payroll Report

**Method:** `monthlyPayrollReportExtract()`
**Schedule:** Cron `0 0 7 1 * *` (7:00 AM on the 1st of each month)

**Purpose:**
The same payroll extract over the **previous calendar month**, for month-end reconciliation.

**Recipients:** the payroll lists above (`payroll-report-recipients` / `payroll-report-cc-recipients`).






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
| **Pending Batch Transactions** | 3s | 4.5s | Process approved batches (atomic claim per row) |
| **Beneficiary Verification** | 2s | 2s | Verify account details |
| **Batch Reporter** | 3s | 4.5s | Update batch status |
| **Pending Bulk Debit** | 4.5s | 6s | One debit per basket, into the batch type's suspense |
| **Failed Transactions (SAF)** | 30s | 30s | Create reversal entries |
| **Pending Reversals** | 70s | 45s | Post individual debit reversals: a `BANK_TO_WALLET`'s to the bank, a `WALLET_TO_BANK`'s to the wallet platform (ships OFF) |
| **ZIPIT Reconciliation** | 60s | 30s | ENQUIRY sends left `PROCESSING`; park after 1440 attempts |
| **Held Wallet Outcome** | 60s | 40s | ⛔ **Ships OFF** (`wallet-outcome-enquiry-enabled`). ENQUIRY wallet lines held on `009` by consent id; settle paid/declined; stop after 45 attempts (~45 min) |
| **~~Bulk Debit Reversals~~** | ⛔ **DISABLED — `@Scheduled` commented out; never runs** | — | Bulk reversals are disabled everywhere; manual intervention |
| **SWIFT Messages** | 5min (9-11 AM) + 12:10 PM | N/A | RTGS credit leg via Trustlink (12:10 PM is the cut-off); STP review gate |
| **Standing Orders** | Every 5min, Mon–Fri 07:00–17:59 | N/A | Execute due monthly standing orders |
| **Token Cleanup** | Every 20min | N/A | Delete expired tokens |
| **Attachment Session Cleanup** | Hourly | N/A | Purge expired upload sessions + their temp files |
| **Audit Fallback Retry** | Every 5min | N/A | Replay audit records that missed the database (quarantines poison records) |
| **Audit Partition Management** | 01:00 1st of month **+ on startup** | N/A | Keep audit_logs partitions two months ahead (deletes nothing) |
| **RTGS Reports** | 08:00, 10:00, 12:15 PM weekdays (skipped on RTGS holidays, fail-open) | N/A | Cumulative intra-day RTGS reports since the previous business day's cut-off |
| **Payroll Report** | 6:00 AM daily | N/A | Daily payroll report |
| **Monthly Payroll Report** | 7:00 AM 1st of month | N/A | Previous month's payroll extract |
| **Transactions Extract** | 6:30 AM daily | N/A | Daily reconciliation |
| **Usage Report** | 6:45 AM Monday | N/A | Weekly usage report |
| **Transaction Summary** | 5:00 AM 1st of month | N/A | Monthly transaction summary |

Reporting jobs are `@Profile({"prod"})` — they do not run anywhere else.






## Performance Considerations

### Concurrency — a bounded pool, NOT parallelStream

```java
var futures = transactions.stream()
        .map(t -> CompletableFuture.runAsync(() -> { /* … */ }, batchExecutor))
        .toList();
CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
```

`batchExecutor` is a fixed pool of `service-config.batch-processor-threads` (default **10**) daemon
threads named `batch-processor-N` — so a stuck upstream call is visible by name in a thread dump.

**There is no `parallelStream()` anywhere in `src/main`, and none should be added.** `parallelStream`
runs on the ForkJoin **common** pool, sized by CPU count. These tasks are I/O-bound calls to a bank, not
CPU work: CPU-count parallelism is the wrong number, and the common pool is shared with the rest of the
JVM, so a slow bank would starve unrelated work. The named, bounded pool also caps how many DB
connections the pollers can hold at once.

**Watch:** thread-pool saturation (tasks queueing), DB connection pool usage, upstream latency.






### Database Impact

**High-Frequency Jobs:**
- Pending batch transactions (every 3s)
- Beneficiary verification (every 2s)
- Batch reporter (every 3s)

**Mitigation:**
- Limit query results (`tranPollerLimit`, default **200**)
- Use indexed queries
- Proper connection pooling; the bounded batch pool caps concurrent connections held by the jobs






### Error Isolation

**Per-Transaction Error Handling:**
```java
CompletableFuture.runAsync(() -> {
    try {
        processTransaction(transaction);
    } catch (Exception e) {
        transaction.setStatus(ERROR);
        log.error("Error processing transaction", e);
    } finally {
        // only for rows WE claimed and did NOT dispatch — never clobber a row another node owns
        if (claimed && !processed) transactionService.updateTransactionAsync(transaction);
    }
}, batchExecutor);
```

**Benefit:**
- One failed transaction doesn't stop others
- Every row we own gets resolved, even on error — and rows we don't own are left untouched






## Known Issues & TODOs

### Pending TODOs

All in `TransactionProcessor.java` (line numbers deliberately omitted — they go stale; grep the text).

**1. Stale Batches Cleanup**
```java
//todo add job for stale batches
//batches without transactions - mark as invalid
//batch with all transactions cancelled or rejected - mark as completed
//batches not actioned in 2 weeks will be expired
```

**2. Stale Transactions Cleanup**
```java
//todo add job for stale transactions
//transactions not actioned in 2 weeks will be expired
```

**3. Batch Report Generation** (in `processBatchReporter`)
```java
//todo generate report and send to initiator
```

**4. Debit and Credit Reversal** (in `processFailedTransactions`) — this is why
`reverse-credit-response-codes` is configured but does nothing
```java
//todo impl debit and credit reversal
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

**Document Version:** 1.1
**Last Updated:** July 2026
**Related Documents:**
- [Transaction Flow](../flows/transaction-flow.md)
- [Batch Payment Flow](../flows/batch-payment-flow.md)
- [Integrations](integrations.md)
