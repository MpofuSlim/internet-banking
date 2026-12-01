# Batch Payment Flow

**Last Updated:** July 2026

This document explains how batch payments work in the InnBucks Online Banking system, from CSV file upload through approval, bulk debit processing, and individual transaction execution.

## Table of Contents

- [Overview](#overview)
- [Batch Types](#batch-types)
- [Debit Modes](#debit-modes)
- [Bulk Debit by Batch Type](#bulk-debit-by-batch-type)
- [Multi-Source Batches](#multi-source-batches)
- [Entry Validation Modes](#entry-validation-modes)
- [CSV File Format](#csv-file-format)
- [Batch Entity Model](#batch-entity-model)
- [Batch Upload Flow](#batch-upload-flow)
- [Batch Approval Flow](#batch-approval-flow)
- [Batch Processing (Execution)](#batch-processing-execution)
- [Batch Cancellation](#batch-cancellation)
- [Batch Query Methods](#batch-query-methods)
- [Batch Transaction Summary](#batch-transaction-summary)
- [IMTT (Tax) Waiver for Payroll](#imtt-tax-waiver-for-payroll)
- [Configuration](#configuration)
- [Known Issues and Quirks](#known-issues-and-quirks)
- [Summary](#summary)
- [Related Documentation](#related-documentation)





## Overview

The Batch Payment feature allows clients to upload CSV files containing multiple payment instructions that are processed as a single batch. This is commonly used for:
- **Salary payments** - Monthly payroll disbursements
- **Supplier payments** - Paying multiple vendors
- **Bulk transfers** - Mass disbursements to beneficiaries

**Key Benefits:**
- Single approval for multiple transactions
- Optional bulk debit (one debit, multiple credits)
- Pre-approval beneficiary verification
- Automatic IMTT (tax) waiver for payroll
- Progress tracking and error reporting

### Client vs Back Office Batch Payments

| Aspect | Client Portal | Back Office |
|--------|---------------|-------------|
| **URL** | `/batch-payments` | `/back-office/batch-payments` |
| **API** | `/api/client/batch/` | `/api/back-office/batch` |
| **Account Source** | Registered accounts (by ID) | Any account (validated via inquiry) |
| **Currency** | From registered account | From account inquiry response |
| **Approval** | Client approvers (`ROLE_CLIENT_APPROVE_TRANSACTION`) | Any holder of **`BATCH_APPROVE`** (transfers: `TRANSFER_APPROVE`) |
| **Use Case** | Self-service batch payments | Walk-in customer batch processing |

**Back Office Flow:**
1. Staff enters customer's account number
2. System validates account via account inquiry API
3. Currency and account name retrieved from inquiry response
4. Staff uploads CSV (needs **`BATCH_INITIATE`**) and submits batch
5. An approver holding **`BATCH_APPROVE`** approves using 2FA
6. Batch processes same as client batches

> **Back-office authority is by GRANULAR PERMISSION, not by role stream.** The old
> `ROLE_BACK_OFFICE_TELLER` / `ROLE_BACK_OFFICE_OPERATIONS_*` model is **gone** — any holder of the
> action's approve permission may decide, still subject to maker ≠ checker and 2FA. Team scoping is
> instead handled by **department segregation**: when `serviceConfig.departmentSegregationEnabled`, a
> back-office approver may only act on work initiated in **their own department**. See
> [Approval Workflow](approval-workflow.md#department-segregation).





## Batch Types

The system supports three types of batch payments:

| Type | Description | Required CSV Columns | Target | Source |
|------|-------------|---------------------|--------|--------|
| **INTERNAL_TRANSFER** | Transfers within InnBucks accounts | beneficiaryAccount, narration, amount | Internal accounts and wallets | Bank or wallet |
| **RTGS_TRANSFER** | Real-Time Gross Settlement to other banks | beneficiaryBank, beneficiaryAccount, beneficiaryName, narration, amount | External bank accounts | **Bank accounts only** |
| **ZIPIT_TRANSFER** | ZimSwitch instant interbank sends | *(same shape as RTGS —* `RtgsCsvLine`*)* | External bank accounts | **Bank accounts only** |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/BatchType.java`

RTGS and ZIPIT batches **share the same CSV shape and child structure** — only the child's `extendedType`
differs, which is what routes it to the right rails at dispatch.

> **Interbank batches (RTGS, ZIPIT) are refused from a wallet source in BOTH debit modes**, not quietly
> forced to INDIVIDUAL. A wallet has no bulk path and no way to mark a child already-funded, so the basket
> debit *and* every child would each hit the wallet — charging the customer twice. (A single, non-batch
> RTGS from a wallet is unaffected: it still routes through the wallet-to-RTGS suspense.) Each batch rail is
> additionally gated by its client feature matrix cell — `ClientFeature.ZIPIT`, `RTGS` or
> `INTERNAL_TRANSFER` — so back office can withdraw one rail from a client without touching the others.





## Debit Modes

Batches can be processed using two different debit strategies:

### BULK Debit Mode

```
One bulk debit → Multiple individual credits
```

**How it works:**
1. Compute the **fundable sum** — the total of ONLY the children still in `PENDING_BULK_DEBIT`
2. Single debit from the source account **for that fundable sum**
3. Process individual credits to each beneficiary
4. If the bulk debit fails, no child is paid

> ⚠️ **BULK does NOT debit the total of all entries.** It debits `BatchTransactionSummary.bulkDebitAmount`
> — the sum of only the children still awaiting the debit. Entries **rejected or failed per-entry must not
> be charged**; debiting the original total would strand the surplus in the bulk suspense, and **bulk debit
> reversals are disabled**, so that money can only be recovered by hand.

**Advantages:**
- Single debit transaction (cleaner bank statement)
- Faster processing
- Lower transaction costs

**Disadvantages:**
- All-or-nothing - if the bulk debit fails, nothing is paid
- Requires sufficient balance for the whole fundable sum

### INDIVIDUAL Debit Mode

```
Separate debit for each beneficiary → Corresponding credit
```

**How it works:**
1. Process each transaction independently
2. Debit source account for each entry
3. Credit beneficiary immediately after each debit
4. Partial batch success possible

**Advantages:**
- Partial success - some transactions can succeed while others fail
- Better for large batches with varying validity

**Disadvantages:**
- Multiple debit entries on statement
- Slower processing
- Higher transaction costs

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/DebitMode.java`




## Bulk Debit by Batch Type

Bulk debit is available to **every** batch type. The basket debit must land in the **same suspense the
children are later paid out of**, and BankersRealm picks that suspense off the envelope — so the basket
carries the batch's **own transfer type**, not a generic bulk-debit one. How each child is then credited
*without* a second debit differs per type:

| Batch type | Basket debited as | Lands in | How the child is credited (no second debit) |
|-----------|-------------------|----------|---------------------------------------------|
| **INTERNAL** | `TRANSFER` + `INTERNAL_BULK_DEBIT` | Bulk disbursement pool | Child dispatched as `BULK_DISBURSEMENT`; BankersRealm pays it out of the pool |
| **RTGS** | `TRANSFER` + **`RTGS`** | **RTGS suspense** | Child **skips the bank debit entirely** — `processRequest` returns success with no upstream call. RTGS's bank leg IS only the debit; the credit is a per-child **Trustlink notification** (`processPendingSwiftMessages`) |
| **ZIPIT** | `TRANSFER` + **`ZIPIT`** | **ZimSwitch suspense** | Basket debited via **`postZipitBulkDebit`**, which deliberately bypasses `processRequest` (that routes all ZIPIT to zimswitch, but the basket debit is a bank-side movement). Child sent **`preApproved=true`** so zimswitch skips its own debit leg |

> An RTGS basket must **not** be debited as `INTERNAL_BULK_DEBIT` — that funds a pool the RTGS credits
> never draw from, so the money sits in the wrong place while every child looks funded.

### ⛔ The Reference Rule

> **A basket's children may share the ONE bulk-debit reference ONLY for INTERNAL.** Anything sent upstream
> to **another bank** — **RTGS and ZIPIT** — MUST each mint its **own** reference.

Downstreams dedup on the reference *we* send. A shared reference on an outbound basket makes every child
after the first look like a **retry of the first**, so **only ONE beneficiary in the whole basket ever gets
paid**. Enforced in `processApprovedTransaction`'s `outgoingReference`.

The basket stays linked to each child regardless — via `debitReference` on our row (and
`additionalUpstreamReference` on a ZIPIT send) — and recon's daily extract emits **both**.

### ⛔ No per-entry refund from a basket debit

Bulk debit reversals are **disabled**: `processFailedTransactions` creates the `BULK_DEBIT_REVERSAL` SAF
already in `ABORTED`, and reversing the basket debit would unwind the **whole** basket rather than the one
child that failed. A child failing **after** the basket debit **strands its funds in the relevant suspense**
until back office moves them by hand. ZIPIT logs a loud error naming the child, batch, amount and source.

That is the behaviour as shipped. The section below changes it for one kind of basket, when switched on.

### Per-entry refund from the bulk disbursement pool (ships OFF)

`service-config.bulk-entry-refund-enabled` — `util/BulkEntryRefund`. ONE entry's share is handed back **without
touching the basket's debit**: the refund is a payout like every other of that basket — `TRANSFER` +
`BULK_DISBURSEMENT`, the basket's debit reference, that entry's amount and no other — whose destination is the
account the basket was debited from. It is not a `REVERSAL` and not the `INTERNAL_BULK_CREDIT` of the
unscheduled job; it cannot move more than the amount it names.

It applies only where the basket's money IS in that pool: an `INTERNAL_TRANSFER` basket, debited `BULK` from
ONE **bank** account, and its entries that are internal transfers or bank-to-wallet credits
(`BulkEntryRefund.fundedFromTheBanksPool`). RTGS and ZIPIT baskets are held in other suspenses and are
unchanged.

| An entry is known NOT to have been paid when … | … and its `BULK_DEBIT_REVERSAL` row is written `PENDING` by |
|---|---|
| the bank answers its payout with a code in `bulk-entry-refund-response-codes` | `processApprovedTransaction`, before the entry's own outcome is saved |
| it fails the dispatcher's own check after the debit — a `POST_APPROVAL` / `NO_VALIDATION` basket whose beneficiary account is not found | `dispatchBatchTransaction` (never on an unexpected error: what was sent before it is not known) |
| it is a bank-to-wallet credit the wallet declines with a code in `reverse-debit-only-response-codes` | `processBankToWallet`, as the answer arrives and **before that answer is saved** |
| it was held and is settled DECLINED, by the wallet enquiry or on Unconfirmed Payments | the settle, in the same transaction as the outcome |

**Each of those is the only writer for its case.** `processFailedTransactions` does NOT queue a refund: it has no
claim, so two schedulers reading one declined entry would each write a row, and it only looks back two hours from
when a batch was **uploaded**, so it never finds an entry of a batch approved later than that. It finds a declined
credit by its saved answer, which is why the dispatch writes the row first — the job then never sees such an
entry without its row. If it does find one (the row could not be written), it writes the entry off `ABORTED`
with an ERROR, exactly as it does while the switch is off.

`processPendingReversals` → `refundBulkEntry` then sends it **ONCE**. Payouts of a basket share its reference,
so the bank cannot tell a repeat from a new payout, and a refund sent twice is paid twice:

- `000` → the row is `COMPLETED` and the entry is marked `debitReversed`.
- any other answer, an empty reply, or no answer at all → `ABORTED`, with what happened on the row and an
  ERROR for back office. **Never retried.** (A plain `DEBIT_REVERSAL` is retried; this is not one.) The row is
  marked as sent *before* the request goes, so a failure nobody foresaw leaves it `ABORTED` too, never `PENDING`.
- a request that provably never left (`SingleLegOutcome.mayHaveExecuted` is false) → stays `PENDING`, up to
  `max-reversal-attempts`.

Before it sends anything it refuses rather than guesses:

- **It reads the entry again.** The copy on the row is from when the page of rows was loaded. An entry that
  still reads `PROCESSING` has not had its outcome saved yet (the row is written a beat before it): the refund
  waits for the next run, a try each time, and ends `ABORTED` if the entry never settles.
- **One refund per entry, ever.** `saf_transactions`' unique constraint leads with `deleted`, which is NULL on
  live rows, so the database does not stop a second row. An entry with more than one `BULK_DEBIT_REVERSAL` row
  is refunded by none of them.
- `BulkEntryRefund.refusal`: the entry must be `COMPLETED` with a code other than `000`, not already handed
  back, carry ITS batch's debit reference, and the batch must have one paying bank account. An entry that
  ended `ERROR` is never refunded automatically — its record does not say whether it was paid.

**It posts to the pool's row at the bank, so it takes the dispatch run's lock** (`DISPATCH_LOCK`, the
`pending-batch-transactions-poller` FencedLock). Two postings on that row at once deadlock bankers-realm (see
Dispatch serialization). While a dispatch run holds the lock, on any node, the refund waits without spending a
try; while a refund holds it, no dispatch run starts.

**One refund the bank cannot be asked ends the run's refunds.** If the bank does not answer a refund, cannot be
reached, or a dispatch run holds the lock, no further refund is sent until the next run (the rows are left
untouched). An unanswered refund is ended for back office, so a bank that has stopped answering must not be
handed every queued refund in turn.

⚠️ **Prerequisite:** bankers-realm must accept a `BULK_DISBURSEMENT` whose destination is the paying account,
and should refuse to pay out of a basket more than that basket's debit put in — the guard that makes a
repeated or mistaken refund harmless. Switched off again later, rows already queued are `ABORTED`. Switching
it on is not retroactive: an entry that finished unpaid while it was off has no `PENDING` row and never gets
one (the bank-to-wallet sweep skips an entry that already has its `ABORTED` row), so it stays a manual refund.

**Two things read differently even while it is off**, both on Unconfirmed Payments and both because the old
wording was untrue for a batch entry: a held bank-to-wallet entry declined by hand now records
`owedManualRefund` in its audit detail (as a declined internal entry already did), and the confirm dialog says
the customer is owed a refund of that line, to be made by hand.




## Multi-Source Batches

A multi-source batch carries a **different source account per CSV row** instead of one account for the
whole file.

- **Forces `INDIVIDUAL` debit mode.** There is no single account to debit, so there is no basket — the
  debit mode is overridden at upload whatever was requested.
- **Children start `PENDING_VERIFICATION`** (whatever the entry-validation mode), because each row's source
  account name must be resolved by account inquiry before it can be dispatched.
- **CSV is bound by HEADER NAME, not column position** (`Util.readCsvByHeader`, internal transfers). The
  optional per-row GL branch columns can therefore be present, absent or reordered without shifting the
  account/amount columns — and a legacy 4-column file still parses, leaving the branch fields null for
  BankersRealm to auto-derive.
- **Unknown branch codes reject the whole upload**, with a row-identifying message — a mistyped branch fails
  fast at upload instead of bouncing off BankersRealm later as a failed entry.

**Location:** `BatchServiceImpl.processBatchUpload`, `BatchServiceImpl.validateMultiSourceInternalBranches`





## Entry Validation Modes

Batches support different validation strategies:

| Mode | Validation Timing | Workflow |
|------|------------------|----------|
| **PRE_APPROVAL** | Before approval | Upload → Validate entries → Approval → Processing |
| **POST_APPROVAL** | After approval | Upload → Approval → Validate entries → Processing |
| **NO_VALIDATION** | No validation | Upload → Approval → Processing |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/BatchEntryValidationMode.java:3-7`

### PRE_APPROVAL Validation

This mode validates beneficiary account details before the batch goes for approval.

**Workflow:**
1. CSV uploaded with status **SUBMITTED**
2. Individual transactions created with status **PENDING_VERIFICATION**
3. `TransactionProcessor.processPendingVerificationBatchTransactions` (fixedDelay **2s**) verifies each
   beneficiary account by account inquiry — and, for a **multi-source** batch, resolves each row's source
   account name
4. Valid entries move to **INITIATED**
5. Invalid entries are finished off as **COMPLETED with a failure code** (cross-currency, account not
   found, …) and carry the reason in `responseDescription` — they are never dispatched
6. `processBatchReporter` flips the batch to **INITIATED** once every entry is verified or failed (or
   straight to COMPLETED if none survived), and it then goes for approval

**Use Case:** Ensures all beneficiary accounts are valid before approval.





## CSV File Format

### Internal Transfer CSV

**Required columns (in order):**
1. `beneficiaryAccount` - Account number or mobile wallet number
2. `narration` - Transaction description/reference
3. `amount` - Transfer amount (decimal)

**Example:**
```csv
beneficiaryAccount,narration,amount
263773123456,Salary Payment - June 2024,1500.00
1234567890,Supplier Payment - Invoice #123,2750.50
+263771234567,Commission Payment,500.00
```

**Validation:**
- All three fields must be non-blank
- Amount must be a valid number
- No header validation (ignored if `skipFirstRow = true`)

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/dto/TransferCsvLive.java:10-25`





### RTGS / ZIPIT Transfer CSV

**ZIPIT batches use this same shape** (`RtgsCsvLine`) — only the child's `extendedType` differs.

**Required columns (in order):**
1. `beneficiaryBank` - Beneficiary bank name
2. `beneficiaryAccount` - Beneficiary account number
3. `beneficiaryName` - Beneficiary full name
4. `narration` - Transaction description/reference
5. `amount` - Transfer amount (decimal)

**Example:**
```csv
beneficiaryBank,beneficiaryAccount,beneficiaryName,narration,amount
Stanbic Bank,01234567890,John Doe,Salary Payment June,3000.00
CBZ Bank,98765432100,Jane Smith,Supplier Payment,1500.75
FBC Bank,11223344556,Bob Johnson,Refund Payment,250.00
```

**Validation:**
- All five fields must be non-blank
- Amount must be a valid number

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/dto/RtgsCsvLine.java:10-28`





## Batch Entity Model

The Batch entity stores batch-level information:

```java
public class Batch extends AbstractEntity {
    // Batch identification
    private String id;
    private BatchType type;                  // INTERNAL_TRANSFER, RTGS_TRANSFER or ZIPIT_TRANSFER
    private String reference;                // User-provided reference
    private String fileName;                 // Original CSV filename

    // Processing configuration
    private DebitMode debitMode;             // BULK or INDIVIDUAL
    private boolean multiSourceAccount;      // per-row source account; forces INDIVIDUAL
    private BatchEntryValidationMode entryValidationMode;  // PRE_APPROVAL, POST_APPROVAL, NO_VALIDATION

    // Source account
    private String clientId;
    private String sourceAccount;
    private Currency currency;

    // Initiator details
    private String initiatedBy;              // User ID
    private String initiatorName;            // Full name

    // Status and results
    private TranStatus status;               // Batch status
    private String responseCode;
    private String responseDescription;
    private String debitReference;           // Bulk debit reference (if BULK mode)
    private String upstreamReference;

    // Approval tracking
    private List<String> approvedBy;         // List of approver names
    private List<String> rejectedBy;         // List of rejecter names
    private String rejectedReason;

    // Special features
    private boolean imttWaived;              // Tax waiver flag
    private String imttWaiverReason;         // e.g., "Salaries Payment"
    private boolean beneficiaryDetailsOnStatement;  // Show recipient on statement

    // CSV entries (transient - not persisted)
    @Transient
    private List<TransferCsvLive> internalTransferEntries;
    @Transient
    private List<RtgsCsvLine> rtgsTransferEntries;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Batch.java:44-80`

**Important Note:** CSV entries are loaded from file during upload but not persisted in the Batch table. They are immediately converted to individual Transaction records.





## Batch Upload Flow

### Step 1: User Uploads CSV File

**Client Portal:** Users navigate to `/batch-payments` and upload a CSV file.

**Back Office:** Staff navigate to `/back-office/batch-payments`, validate the source account first, then upload the CSV file.

Upload parameters:

- **batchFile** - The CSV file (max 5MB)
- **batchReference** - User-provided reference/description
- **batchSourceAccountId** - Source account ID
- **batchType** - INTERNAL_TRANSFER or RTGS_TRANSFER
- **batchImttWaiverReason** - Waiver reason (e.g., "Salaries Payment") or "None"
- **debitMode** - BULK or INDIVIDUAL
- **batchEntryValidationMode** - PRE_APPROVAL, POST_APPROVAL, or NO_VALIDATION
- **addBeneficiaryDetailsOnStatement** - "true" or "false"

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/view/client/ClientBatchPaymentController.java:33-41`





### Step 2: File Validation

The service validates the uploaded file before processing:

```java
public ActionResponseDto processBatchUpload(MultipartFile batchFile, ..., Optional<Currency> currency) {
    // 1. Check file is not empty
    if (batchFile.isEmpty()) {
        return error("Failed to read file");
    }

    // 2. Validate file type is CSV
    if (!"text/csv".equals(batchFile.getContentType()) &&
        !batchFile.getOriginalFilename().endsWith(".csv")) {
        return error("Only CSV files are allowed");
    }

    // 3. Check file size (max 5MB)
    long maxFileSize = 5 * 1024 * 1024;
    if (batchFile.getSize() > maxFileSize) {
        return error("File size exceeds maximum limit (5MB)");
    }

    // 4. Role-based account validation
    if (WebUtil.hasPermission(String.valueOf(ROLE_CLIENT))) {
        // Client flow: validate by registered account ID
        var accountOptional = accountService.getClientAccount(clientId, sourceAccountId);
        if (accountOptional.isEmpty()) {
            return error("Failed to locate linked account");
        }
        sourceAccountNumber = account.getAccountNumber();
        batchCurrency = account.getCurrency();
    } else {
        // Back office flow: account validated via inquiry, currency passed directly
        if (currency.isEmpty()) {
            return error("Currency is required for back office batch upload");
        }
        sourceAccountNumber = sourceAccountId;  // This IS the account number
        batchCurrency = currency.get();
    }

    // ... continue processing
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/BatchServiceImpl.java:195-235`





### Step 3: CSV Parsing

The system parses the CSV file into entry objects:

```java
// For Internal Transfers
var internalEntries = Util.readCsv(
    TransferCsvLive.class,
    batchFile.getInputStream(),
    true  // skip first row (header)
);
batch.setInternalTransferEntries(internalEntries);

// For RTGS Transfers
var rtgsEntries = Util.readCsv(
    RtgsCsvLine.class,
    batchFile.getInputStream(),
    true  // skip first row (header)
);
batch.setRtgsTransferEntries(rtgsEntries);
```

**Error Handling:**
- IOException during reading → "Upload failed, please check the file content"
- Empty result (no valid entries) → "No batch transaction in uploaded file!"

**Location:** `BatchServiceImpl.java:258-282`





### Step 4: Batch Creation

The batch record is created with initial status:

```java
var batch = Batch.builder()
    .type(batchType)
    .debitMode(debitMode)
    .fileName(batchFile.getOriginalFilename())
    .entryValidationMode(batchEntryValidationMode)
    .reference(batchReference)
    .status(TranStatus.SUBMITTED)           // Initial status
    .initiatedBy(WebUtil.getUserId())
    .initiatorName(WebUtil.getUserFullName())
    .clientId(WebUtil.getParticipantId())
    .currency(account.getCurrency())
    .sourceAccount(account.getAccountNumber())
    .beneficiaryDetailsOnStatement(addDetails)
    .build();

// Handle IMTT waiver
if (!"None".equalsIgnoreCase(batchImttWaiverReason)) {
    batch.setImttWaived(true);
    batch.setImttWaiverReason(batchImttWaiverReason);
}

batch = this.post(batch);  // Save to database
```

**Location:** `BatchServiceImpl.java:238-284`





### Step 5: QueuedAction Creation

A QueuedAction is created for the approval workflow:

```java
var queuedAction = QueuedAction.builder()
    .resourceId(batch.getId())
    .status(ActionStatus.PENDING)
    .createdBy(WebUtil.getUserId())
    .action(Action.BATCH_PAYMENT)
    .clientId(batch.getClientId())
    .build();

// Sum the entries — TIERED routes off the BASKET TOTAL, never per-entry amounts. A batch of small
// payments that add up to a large sum must reach the authority level the SUM demands.
BigDecimal batchTotal = sumBatchEntryAmounts(batch);
var actionResponse = authorizationService.initiateAction(queuedAction, batchTotal, batch.getCurrency());

if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
    batch.setStatus(TranStatus.ERROR);
    put(batch);
    return actionResponse;
}

// Notify approvers. initiateAction does not notify — every resource notifies its own approvers.
// Unlike a single transfer there is NO SIMPLE auto-process branch here: a batch ALWAYS lands as a
// pending action, so the notification is unconditional once initiation succeeds.
notifyApprovers(batch, batchTotal, queuedAction.getId());
```

**Location:** `BatchServiceImpl.processBatchUpload`





### Step 6: Individual Transaction Creation

The batch entries are converted to individual Transaction records:

```java
public void postBatchTransactions(Batch batch, String sourceAccountType, BatchService batchService) {

    // Children need verification when the batch is MULTI-SOURCE (each row's source account name must
    // be resolved) or PRE_APPROVAL (beneficiaries must be verified) — otherwise straight to INITIATED.
    boolean needsVerification = batch.isMultiSourceAccount()
            || BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode();

    if (BatchType.INTERNAL_TRANSFER == batch.getType()) {
        var transactions = batch.getInternalTransferEntries().stream()
                .filter(TransferCsvLive::isValidRequest)     // invalid rows are dropped
                .map(batchEntry -> Transaction.builder()
                        .batchId(batch.getId())
                        .groupId(batch.getGroupId())         // initiator's department
                        .debitMode(batch.getDebitMode())
                        .initiatedBy(batch.getInitiatedBy())
                        .clientId(batch.getClientId())
                        .currency(batch.getCurrency())
                        .status(needsVerification ? PENDING_VERIFICATION : INITIATED)
                        .sourceAccount(batch.isMultiSourceAccount()
                                ? batchEntry.getSourceAccount()      // per-row source
                                : batch.getSourceAccount())
                        .imttWaived(batch.isImttWaived())
                        .type(TranType.TRANSFER)
                        .extendedType(INTERNAL)
                        .build())
                .toList();

        saveBatchTransactions(transactions);    // partitioned saveAll → JDBC batching

    } else if (RTGS_TRANSFER == batch.getType() || ZIPIT_TRANSFER == batch.getType()) {
        // Same CSV shape and child structure for both — only the extendedType differs, which is what
        // routes the child to the right rails at dispatch.
        var childExtendedType = ZIPIT_TRANSFER == batch.getType() ? ZIPIT : RTGS;
        ...
    }

    batch.setStatus(needsVerification ? PENDING_VERIFICATION : INITIATED);
    batchService.put(batch);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`postBatchTransactions`)

Children are built with a plain sequential stream and written with a partitioned `saveAll` (chunk size
`partitionSize`, default **50**) for JDBC batching. **There are no parallel streams anywhere in the
service** — background work is dispatched on a *bounded* pool (`batch-processor-N`, size
`batchProcessorThreads`, default **10**) via `CompletableFuture.runAsync`.

**Quirk:** invalid CSV rows are silently filtered out. Upload does check that **at least one** row is
valid (otherwise the batch would look successful but be empty), but the user is not told which individual
rows were dropped.





## Batch Approval Flow

### Step 1: Initiating Batch Approval

Approvers initiate approval (with 2FA):

```java
public ActionResponseDto initiateApproval(String batchId) {
    // 1. Retrieve batch
    var batchOptional = getClientBatch(clientId, batchId);

    // 2. Validate batch status
    if (INITIATED != batch.getStatus()
        && PENDING != batch.getStatus()
        && PARTIALLY_APPROVED != batch.getStatus()) {
        throw new ValidationException("Batch no longer eligible for approval");
    }

    // 3. Find linked QueuedAction
    var queuedAction = actionService.getActionByResource(
        batch.getId(),
        clientId
    );

    // 4. Initiate approval with 2FA
    return authorizationService.initiateActionApproval(queuedAction);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/BatchServiceImpl.java:62-95`





### Step 2: Processing Approval Response

After the approver provides their 2FA token, batch approval — like every other approvable resource —
**delegates to `ApprovalDelegator`**:

```java
@Override
public ActionResponseDto processApproval(ActionApprovalRequest request) {
    return approvalDelegator.process(request, new ApprovalFlowHooks());
}

private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<Batch, ActionResponseDto> {

    // Eligible resting states — INITIATED or PARTIALLY_APPROVED (the latter is where an EXTENDED
    // batch waits for its second approver, or a TIERED one mid-quorum).
    public boolean isEligible(Batch batch) {
        return batch.getStatus() == TranStatus.INITIATED
                || batch.getStatus() == TranStatus.PARTIALLY_APPROVED;
    }

    public ActionResponseDto approved(...) {
        // BULK → PENDING_BULK_DEBIT (the bulk-debit job takes it from here)
        // INDIVIDUAL → AUTH_APPROVED  (children dispatch directly)
        // then transactionService.syncBatchApproval(batch) pushes the status to the children
    }

    public ActionResponseDto partiallyApproved(...) { /* record approver, wait for quorum */ }
    public ActionResponseDto rejected(...)          { /* REJECTED + syncBatchApproval */ }
}
```

The delegator fixes the ORDER — `resolve action → load resource → eligibility gate → authorizeAction →
dispatch on 00 / 01 / 02` — and **audits the approval decision centrally**, before the hook runs. The
service must never publish its own approve/reject audit event.

**Location:** `BatchServiceImpl.processApproval` · `service/impl/ApprovalDelegator.java`





### Step 3: Batch Status Synchronization

When batch status changes, all linked transactions update:

```java
public void syncBatchApproval(Batch batch) {
    if (AUTH_APPROVED == batch.getStatus() || PENDING_BULK_DEBIT == batch.getStatus()) {
        // Approve all INITIATED transactions in batch
        // Query: WHERE batchId = :batchId AND status = 'INITIATED'
        repository.approveBatchTransactions(
            batch.getId(),
            batch.getApprovedBy(),
            batch.getStatus()
        );
    }
    else if (BULK_DEBIT_APPROVED == batch.getStatus()) {
        // Update PENDING_BULK_DEBIT transactions with bulk debit reference
        // Query: WHERE batchId = :batchId AND status = 'PENDING_BULK_DEBIT'
        repository.approveBulkDebitBatchTransactions(
            batch.getId(),
            batch.getStatus(),
            batch.getDebitReference()
        );
    }
    else if (REJECTED == batch.getStatus()) {
        // Reject all INITIATED or PENDING_VERIFICATION transactions in batch
        // Query: WHERE batchId = :batchId AND (status = 'INITIATED' OR status = 'PENDING_VERIFICATION')
        repository.rejectBatchTransactions(
            batch.getId(),
            batch.getRejectedBy(),
            batch.getRejectedReason()
        );
    }
    else if (BULK_DEBIT_FAILED == batch.getStatus()) {
        // Children are set COMPLETED with code "001" — NOT ERROR, and NEVER BULK_DEBIT_FAILED
        // (that is a BATCH status; a transaction never reaches it). COMPLETED here means
        // "finished, unpaid" — the response code is what carries the outcome.
        // Query: WHERE batchId = :batchId AND status = 'PENDING_BULK_DEBIT'
        repository.failBulkDebitBatchTransactions(batch.getId(), "001", "Bulk Debit Failed");
    }
    else if (ERROR == batch.getStatus()) {
        // Same COMPLETED path, code "006" (TRAN_PROCESSING_ERROR). NEVER "096": that is zimswitch's
        // code for an outcome it does NOT yet know (money may have moved), and stamping it on a child
        // we know definitively failed gives one string two opposite meanings — leaving recon unable to
        // tell "we don't know" from "it failed".
        repository.failBulkDebitBatchTransactions(batch.getId(), ResponseCodes.TRAN_PROCESSING_ERROR,
                "Unexpected error occurred processing bulk debit");
    }
}
```

**Important:** every batch-transaction update query filters by a specific source status, to preserve
entries already rejected, cancelled or in error.

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`syncBatchApproval`)





## Batch Processing (Execution)

After approval, batches are processed by background jobs (see SCHEDULED_JOBS.md).

### Processing Flow Based on Debit Mode

#### BULK Debit Mode Flow

```
1. Pending Bulk Debit Job (fixedDelay 4500ms)
   ↓
2. ATOMICALLY CLAIM the batch: PENDING_BULK_DEBIT → PROCESSING_BULK_DEBIT
   (only the node whose UPDATE matches the row wins; every other node sees 0 and skips,
    so the basket is debited EXACTLY ONCE across the cluster)
   ↓
3. HEAL children stranded in INITIATED → PENDING_BULK_DEBIT  ← BEFORE step 4, not after
   ↓
4. Compute the FUNDABLE sum (only children still PENDING_BULK_DEBIT)
   ↓
5. Execute a single bulk debit, typed per batch (INTERNAL_BULK_DEBIT / RTGS / ZIPIT)
   ↓
   ├─ Success → Batch: BULK_DEBIT_APPROVED   Children: BULK_DEBIT_APPROVED (+ debitReference)
   │             ↓
   │             6. Pending Batch Transactions Job (fixedDelay 3000ms)
   │             ↓
   │             7. Claim each child (→ PROCESSING) and dispatch it
   │             ↓
   │             8. Child: COMPLETED (code "000" = paid, other = declined) or ERROR
   │
   └─ Failure → Batch: BULK_DEBIT_FAILED
                 Children: COMPLETED with code "001"   ← NOT ERROR, NOT BULK_DEBIT_FAILED
```

The heal-before-fund ordering is load-bearing: a child stranded in INITIATED by a lost approval-time sync
must be pulled into PENDING_BULK_DEBIT **before** the fundable sum is computed, so it is **both funded and
later dispatched**. Healing it *after* the debit would disburse it **unfunded**. The heal is idempotent.

A crash after the claim parks the batch in `PROCESSING_BULK_DEBIT` for back-office reconciliation — there
is **no auto-retry**, deliberately.

#### INDIVIDUAL Debit Mode Flow

```
1. Pending Batch Transactions Job (fixedDelay 3000ms)
   ↓
2. Atomically claim each child (AUTH_APPROVED/BULK_DEBIT_APPROVED → PROCESSING)
   ↓
3. Process each independently
   ├─ Debit source account
   ├─ Credit beneficiary account
   └─ Child: COMPLETED or ERROR
   ↓
4. Some children can succeed while others fail
```





### Pending Bulk Debit Processor Job

Processes batches with status **PENDING_BULK_DEBIT**:

**Schedule:** `fixedDelay = 4500ms` (initialDelay 6000ms)

**What it does, per batch:**
1. **Atomically claims** the batch (`PENDING_BULK_DEBIT` → `PROCESSING_BULK_DEBIT`) — only one cluster
   node wins the row, so the basket is debited exactly once
2. **Heals children stranded in `INITIATED`** into `PENDING_BULK_DEBIT` (a lost approval-time async sync),
   **before** the amount is computed
3. Computes the **fundable sum** — `bulkDebitAmount`, the sum of only the `PENDING_BULK_DEBIT` children,
   **not** the original total
4. Builds a bulk-debit request **typed per batch** — `INTERNAL_BULK_DEBIT`, `RTGS` or `ZIPIT` — so the
   basket lands in the same suspense the children are paid out of
5. Posts it: `postZipitBulkDebit` for a ZIPIT basket (bypassing `processRequest`, which would route it to
   zimswitch), `processRequest` otherwise
6. Updates the batch — Success → `BULK_DEBIT_APPROVED`; Failure → `BULK_DEBIT_FAILED`; exception → `ERROR`
   — then records the settlement in the audit trail and calls `syncBatchApproval` to push the outcome to
   the children

**Location:** `jobs/TransactionProcessor.processPendingBulkDebitBatches`





### Pending Batch Transactions Processor Job

Processes individual transactions within approved batches:

**Schedule:** `fixedDelay = 3000ms` (initialDelay 4500ms)

**What it does:**
1. Takes a cluster-wide Hazelcast `FencedLock` (`pending-batch-transactions-poller`) — one node
   dispatches per cycle, or the same-account serialization below would not hold across nodes; a node
   that misses the lock skips the cycle. Then retrieves transactions with:
   - `batchId` is not null
   - Status in **[AUTH_APPROVED, BULK_DEBIT_APPROVED]**
   - Extended type in **[INTERNAL, BANK_TO_WALLET, WALLET_TO_BANK, RTGS, ZIPIT]**
2. **Groups by source account** — one worker per account, its entries dispatched **sequentially**;
   different accounts run in parallel on the bounded pool. Core banking locks the account row per
   debit (debit + balance check), so concurrent debits against the same account deadlock its DB under
   load (SQL Server 1205) and fail entries that would have succeeded seconds apart — the classic case
   is an INDIVIDUAL-debit batch, where every child debits the batch's one source account
3. For each transaction, in its account's queue:
   - **Atomically claims** it (`claimForProcessing`: AUTH_APPROVED/BULK_DEBIT_APPROVED → `PROCESSING`).
     A node that sees rowcount **0 skips** — so two cluster nodes can't both debit the same payment, and a
     payable row is never wrongly ERRORed by losing an optimistic-lock race mid-dispatch
   - Resolves the source account name if still missing (multi-source), validates the beneficiary account
     (internal/wallet) or the beneficiary **bank** against the matching eligibility list (**ZIPIT children
     validate against the ZIPIT-eligible bank list, RTGS against the RTGS list**).
     The beneficiary-account inquiry is **skipped for `PRE_APPROVAL` batches** — their entries were
     already verified (name resolved, msisdn swapped) by the verification poller, and re-asking
     doubles the core-banking traffic for the same answer
   - Calls `transactionService.processApprovedTransaction()`

**Limit:** `tranPollerLimit` — default **200** rows per run.

**Location:** `jobs/TransactionProcessor.processPendingBatchTransactions`





## Batch Cancellation

Users can cancel batches before processing:

```java
public Batch cancelBatch(String batchId) {
    var batch = getAndValidateClientBatch(clientId, batchId);

    // Validate status is eligible for cancellation
    if (INITIATED != batch.getStatus()
        && PENDING != batch.getStatus()
        && PARTIALLY_APPROVED != batch.getStatus()
        && PENDING_VERIFICATION != batch.getStatus()) {
        throw new ValidationException("Batch no longer eligible for cancellation");
    }

    // Cancel batch
    batch.setStatus(TranStatus.CANCELLED);

    // Cancel all linked transactions (INITIATED or PENDING_VERIFICATION)
    // Query: WHERE batchId = :batchId AND (status = 'INITIATED' OR status = 'PENDING_VERIFICATION')
    transactionService.cancelBatchTransactions(batchId);

    return put(batch);
}
```

**Location:** `BatchServiceImpl.java:99-112`

**Eligible Statuses:** INITIATED, PENDING, PARTIALLY_APPROVED, PENDING_VERIFICATION

**Note:** The cancel query only updates transactions in `INITIATED` or `PENDING_VERIFICATION` status, preserving any entries that were already rejected or in error state.





## Batch Query Methods

The service provides methods to retrieve batches:

```java
// Get all batches for a client
List<Batch> getClientBatches(String clientId);

// Get specific batch
Optional<Batch> getClientBatch(String clientId, String batchId);

// Get batches by status (for background jobs)
List<Batch> getBatchesByStatuses(List<TranStatus> statuses);

// Get batch transactions
List<Transaction> getClientBatchTransactions(String clientId, String batchId);

// Get batch summary (counts, totals)
BatchTransactionSummary getBatchTransactionSummary(String clientId, String batchId);
```

**Location:** `BatchServiceImpl.java:314-349`

### Batch Transaction Update Queries

The repository provides bulk update methods for batch transactions. Each query filters by specific status to preserve entries that are already in a terminal state (rejected, cancelled, error).

| Query Method | Status Filter | Purpose | Preserves |
|--------------|---------------|---------|-----------|
| `cancelBatchTransactions` | `INITIATED` OR `PENDING_VERIFICATION` | Cancel batch entries | Rejected/error entries |
| `approveBatchTransactions` | `INITIATED` | Approve batch → AUTH_APPROVED or PENDING_BULK_DEBIT | Rejected/cancelled/error entries |
| `approveBulkDebitBatchTransactions` | `PENDING_BULK_DEBIT` | Bulk debit success → BULK_DEBIT_APPROVED | Rejected/cancelled/error entries |
| `rejectBatchTransactions` | `INITIATED` OR `PENDING_VERIFICATION` | Reject batch entries | Cancelled/error entries |
| `failBulkDebitBatchTransactions` | `PENDING_BULK_DEBIT` | Bulk debit failure → COMPLETED with error | Rejected/cancelled/error entries |

**Location:** `TransactionRepository.java:107-147`





## Batch Transaction Summary

The system provides a summary view of batch processing results:

```java
public class BatchTransactionSummary {
    private int totalCount;          // Total transactions in batch
    private int successCount;        // Successfully completed
    private int failedCount;         // Failed transactions
    private int pendingCount;        // Still processing
    private BigDecimal totalAmount;  // Total amount of all transactions
    private BigDecimal successAmount;// Amount of successful transactions
    private BigDecimal failedAmount; // Amount of failed transactions
}
```

This summary is displayed on the batch details page (`/batch-payments/{batchId}`).

**Location:** `ClientBatchPaymentController.java:55-56`





## IMTT (Tax) Waiver for Payroll

The system supports waiving IMTT (Intermediated Money Transfer Tax) for specific batch types:

```java
// During batch upload
if (!"None".equalsIgnoreCase(batchImttWaiverReason)) {
    batch.setImttWaived(true);
    batch.setImttWaiverReason(batchImttWaiverReason);
}

// Propagated to each transaction
transaction.setImttWaived(batch.isImttWaived());
transaction.setImttWaiverReason(batch.getImttWaiverReason());

// During processing, added to transaction request
if (transaction.isImttWaived()) {
    tranRequest.getAdditionalData().put(IMTT_WAIVED, "TRUE");
    tranRequest.getAdditionalData().put(IMTT_WAIVER_REASON, transaction.getImttWaiverReason());
}
```

**Common Waiver Reasons:**
- "Salaries Payment" - Monthly payroll
- "Pension Payment" - Retirement disbursements
- Other government-approved exemptions

**Location:**
- Batch: `BatchServiceImpl.java:253-256`
- Transaction: `TransactionServiceImpl.java:524, 856-859`





## Configuration

Batch processing configuration:

All keys sit under the **`service-config`** prefix (`@ConfigurationProperties("service-config")`).

```properties
# Chunk size for the partitioned saveAll of batch children
service-config.partition-size=50

# Max rows a poller claims per run (batch transactions, verification, reversals)
service-config.tran-poller-limit=200

# Bounded worker pool for background batch work (batch-processor-N threads)
service-config.batch-processor-threads=10

# Back-office department segregation (approver must share the initiator's department)
service-config.department-segregation-enabled=true
```

Job schedules are overridable properties on the `@Scheduled` annotations:

| Job | Property | Default |
|-----|----------|---------|
| Pending batch transactions | `app.job.schedule.pending-batch-transactions` | 3000ms |
| Beneficiary / source verification | `app.job.schedule.pending-beneficicary-verification` | 2000ms |
| Batch reporter | `app.job.schedule.batch-reporter` | 3000ms |
| Pending bulk debit | `app.job.schedule.pending-bulk-debit-batches` | **4500ms** |

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`





## Known Issues and Quirks

### Critical Issues

1. **No per-entry refund from a basket debit** — unless `bulk-entry-refund-enabled` is on (ships OFF; INTERNAL baskets only)
   - Bulk debit reversals are **disabled** (the SAF is created already `ABORTED`)
   - Impact: a child that fails after the basket was debited strands its funds in the relevant suspense
     (bulk pool / RTGS suspense / ZimSwitch suspense) until back office moves them by hand
   - Risk: HIGH - manual intervention required; ZIPIT logs a loud error naming child/batch/amount/source

2. **Silent CSV row filtering**
   - Invalid rows are dropped without telling the user which ones
   - Upload does verify that **at least one** row is valid (otherwise the batch would look successful but
     be empty), and unknown per-row branch codes reject the whole upload with a row-identifying message
   - Risk: MEDIUM - poor user experience for the remaining cases

3. **No Transaction Limit per Batch**
   - Issue: no limit on the number of transactions in a batch
   - Impact: large CSV files could cause memory issues or timeouts
   - Risk: MEDIUM - performance and stability

4. **CSV File Size Limit Only**
   - Issue: 5MB file-size limit, but no row-count limit
   - Impact: a 5MB CSV could carry 50,000+ rows
   - Risk: MEDIUM - could overwhelm the system





### Quirks and Workarounds

1. **A failed bulk-debit child is COMPLETED, not ERROR**
   - Children take **COMPLETED with code `"001"`** (or `"006"` on the batch's ERROR branch)
   - **COMPLETED means FINISHED, not PAID.** The response code carries the outcome — reading the status
     alone makes an unpaid child look settled
   - `BULK_DEBIT_FAILED` and `PROCESSING_BULK_DEBIT` are **batch-only** statuses; a transaction never
     reaches them

2. **Hardcoded File Size Limit**
   - 5MB hardcoded in the service; should be externalized to configuration

3. **"None" String for No IMTT Waiver**
   - Uses the string `"None"` rather than null/empty; fragile case-sensitive comparison

4. **CSV Header Always Skipped (positional parsers)**
   - `skipFirstRow = true` is hardcoded for the positional readers, so a CSV **must** have a header row or
     its first data row is lost
   - Multi-source internal transfers are the exception — they bind **by header name**

5. **Transient CSV Entries**
   - CSV entries are `@Transient`, not persisted — the original file content cannot be retrieved after
     upload (only the file name is stored)

6. **No Batch Total Validation**
   - The source account's balance is not checked against the batch total at upload
   - Impact: a batch can be approved and only then fail at bulk debit

7. **Beneficiary Details Concatenation**
   - When `beneficiaryDetailsOnStatement = true` the beneficiary name is appended to the narration
     (`"{narration} - {beneficiaryName}"`), which could overflow the field for long values

8. **No Partial Batch Retry**
   - If the bulk debit fails, no child is paid and there is no retry mechanism
   - Workaround: cancel the batch and create a new one

9. **A crash after a claim parks the row**
   - Both the batch claim (`PROCESSING_BULK_DEBIT`) and the child claim (`PROCESSING`) leave the row
     parked for back-office reconciliation, with **no auto-retry** — deliberately. Better a parked row
     than a rolled-back record of money that may actually have moved









## Summary

The Batch Payment system enables efficient mass payment processing with:
- ✅ CSV file upload with validation
- ✅ **Three** batch types (Internal, RTGS, ZIPIT — the latter two bank-source only)
- ✅ Flexible debit modes (Bulk and Individual), plus multi-source batches (forced INDIVIDUAL)
- ✅ Approval workflow integration via `ApprovalDelegator`; TIERED routes off the **basket total**
- ✅ Cluster-safe atomic claiming of both the basket and each child — debited exactly once
- ✅ Progress tracking and summaries
- ✅ IMTT waiver support for payroll

Load-bearing invariants — do not "tidy" these away:
- 🔑 **BULK debits the FUNDABLE sum**, not the original total. Rejected/failed entries must not be charged.
- 🔑 **Outbound children (RTGS/ZIPIT) each mint their OWN reference**, or only one beneficiary is paid.
- 🔑 **Bulk-debit failure sets children COMPLETED / "001"**, not ERROR. COMPLETED means finished, not paid.
- 🔑 **Heal stranded children BEFORE computing the fundable sum**, or they are disbursed unfunded.
- 🔑 **No per-entry refund from a basket debit** — reversals are disabled; funds strand in suspense. The per-entry refund from the bulk pool (`BulkEntryRefund`) ships OFF and covers INTERNAL baskets only.

Outstanding gaps:
- ⚠️ No limit on batch size (row count)
- ⚠️ Users are not told which invalid CSV rows were dropped
- ⚠️ No retry mechanism for a failed bulk debit
- ⚠️ No balance check against the batch total before approval




## Related Documentation

- **[Transaction Flow](transaction-flow.md)** - Individual transaction processing details
- **[Approval Workflow](approval-workflow.md)** - Multi-level approval system
- **[Scheduled Jobs](../guides/scheduled-jobs.md)** - Background jobs that process batches
- **[API Endpoints](../guides/api-endpoints.md)** - Batch payment API endpoints
- **[Potential Issues](../guides/potential-issues.md)** - Known batch processing issues
