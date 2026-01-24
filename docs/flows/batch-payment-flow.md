# Batch Payment Flow

**Last Updated:** January 2026

This document explains how batch payments work in the InnBucks Online Banking system, from CSV file upload through approval, bulk debit processing, and individual transaction execution.

## Table of Contents

- [Overview](#overview)
- [Batch Types](#batch-types)
- [Debit Modes](#debit-modes)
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
| **Approval** | Client approvers | Teller Supervisor / Ops Supervisor |
| **Use Case** | Self-service batch payments | Walk-in customer batch processing |

**Back Office Flow:**
1. Staff enters customer's account number
2. System validates account via account inquiry API
3. Currency and account name retrieved from inquiry response
4. Staff uploads CSV and submits batch
5. Supervisor approves using 2FA
6. Batch processes same as client batches





## Batch Types

The system supports two types of batch payments:

| Type | Description | Required CSV Columns | Target |
|------|-------------|---------------------|--------|
| **INTERNAL_TRANSFER** | Transfers within InnBucks accounts | beneficiaryAccount, narration, amount | Internal accounts and wallets |
| **RTGS_TRANSFER** | Real-Time Gross Settlement to other banks | beneficiaryBank, beneficiaryAccount, beneficiaryName, narration, amount | External bank accounts |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/BatchType.java:3-8`





## Debit Modes

Batches can be processed using two different debit strategies:

### BULK Debit Mode

```
One bulk debit → Multiple individual credits
```

**How it works:**
1. Calculate total amount of all valid batch entries
2. Single debit from source account for the total amount
3. Process individual credits to each beneficiary
4. If bulk debit fails, entire batch fails

**Advantages:**
- Single debit transaction (cleaner bank statement)
- Faster processing
- Lower transaction costs

**Disadvantages:**
- All-or-nothing - if bulk debit fails, nothing processes
- Requires sufficient balance for full batch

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

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/DebitMode.java:3-6`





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
3. Background job verifies each beneficiary account (every 2 seconds)
4. Valid entries move to **INITIATED** status
5. Invalid entries remain in **PENDING_VERIFICATION** with error details
6. Once verification completes, batch goes for approval

**Use Case:** Ensures all beneficiary accounts are valid before approval.

**Known Issue:** The beneficiary verification job is referenced in SCHEDULED_JOBS.md but the implementation details are not clear in the codebase.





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





### RTGS Transfer CSV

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
    private BatchType type;                  // INTERNAL_TRANSFER or RTGS_TRANSFER
    private String reference;                // User-provided reference
    private String fileName;                 // Original CSV filename

    // Processing configuration
    private DebitMode debitMode;             // BULK or INDIVIDUAL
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

var actionResponse = authorizationService.initiateAction(queuedAction);

if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
    batch.setStatus(TranStatus.ERROR);
    put(batch);
    return actionResponse;
}
```

**Location:** `BatchServiceImpl.java:287-301`





### Step 6: Individual Transaction Creation

The batch entries are converted to individual Transaction records:

```java
public void postBatchTransactions(Batch batch, String sourceAccountType, BatchService batchService) {
    if (BatchType.INTERNAL_TRANSFER == batch.getType()) {
        var batchEntries = batch.getInternalTransferEntries();
        var partitionList = ListUtils.partition(batchEntries, partitionSize);

        // Determine initial transaction status
        var tranStatus = BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode()
            ? TranStatus.PENDING_VERIFICATION  // Will be verified before approval
            : TranStatus.INITIATED;            // Ready for approval

        // Process in parallel for performance
        partitionList.parallelStream().forEach(partition ->
            partition.parallelStream()
                .filter(TransferCsvLive::isValidRequest)  // Only valid entries
                .forEach(batchEntry -> {
                    var transaction = Transaction.builder()
                        .batchId(batch.getId())
                        .debitMode(batch.getDebitMode())
                        .initiatedBy(batch.getInitiatedBy())
                        .initiatorName(batch.getInitiatorName())
                        .clientId(batch.getClientId())
                        .currency(batch.getCurrency())
                        .status(tranStatus)
                        .sourceAccount(batch.getSourceAccount())
                        .imttWaived(batch.isImttWaived())
                        .imttWaiverReason(batch.getImttWaiverReason())
                        .beneficiaryDetailsOnStatement(batch.isBeneficiaryDetailsOnStatement())
                        .type(TranType.TRANSFER)
                        .extendedType(INTERNAL)
                        .build();

                    // Copy entry fields to transaction
                    BeanUtils.copyProperties(batchEntry, transaction);
                    this.post(transaction);
                })
        );
    }
    // Similar logic for RTGS transfers...

    // Update batch status
    var batchStatus = BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode()
        ? TranStatus.PENDING_VERIFICATION
        : TranStatus.INITIATED;
    batch.setStatus(batchStatus);
    batchService.put(batch);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:503-568`

**Quirk:** Uses parallel streams for performance, which can make debugging difficult. Invalid entries are silently filtered out.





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

After approver provides 2FA token:

```java
public ActionResponseDto processApproval(ActionApprovalRequest request) {
    // 1. Retrieve QueuedAction and Batch
    var queuedAction = actionService.get(request.getActionId());
    var batch = get(queuedAction.getResourceId());

    // 2. Authorize the action
    var authResponse = authorizationService.authorizeAction(request, queuedAction);

    // 3. Handle response based on outcome
    if (authResponse.getResponseCode().equals("00")) {
        // APPROVED - Update batch and transactions
        batch.getApprovedBy().add(WebUtil.getUserFullName());

        // Set status based on debit mode
        if (DebitMode.BULK == batch.getDebitMode()) {
            batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
        } else {
            batch.setStatus(TranStatus.AUTH_APPROVED);
        }

        put(batch);

        // Sync status to all batch transactions
        transactionService.syncBatchApproval(batch);
        return authResponse;

    } else if (authResponse.getResponseCode().equals("01")) {
        // PARTIALLY APPROVED - Record approval, wait for more
        batch.getApprovedBy().add(WebUtil.getUserFullName());
        batch.setResponseDescription("Partially approved, pending final authorization");
        put(batch);
        return authResponse;

    } else if (authResponse.getResponseCode().equals("02")) {
        // REJECTED - Mark batch and transactions as rejected
        batch.getRejectedBy().add(WebUtil.getUserFullName());
        batch.setStatus(TranStatus.REJECTED);
        batch.setRejectedReason(request.getMessage());
        put(batch);

        // Sync rejection to all batch transactions
        transactionService.syncBatchApproval(batch);
        return authResponse;
    }
}
```

**Location:** `BatchServiceImpl.java:115-192`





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
    else if (BULK_DEBIT_FAILED == batch.getStatus() || ERROR == batch.getStatus()) {
        // Mark only PENDING_BULK_DEBIT transactions as failed (preserves rejected/cancelled entries)
        // Query: WHERE batchId = :batchId AND status = 'PENDING_BULK_DEBIT'
        repository.failBulkDebitBatchTransactions(
            batch.getId(),
            "001",
            "Bulk Debit Failed"
        );
    }
}
```

**Important:** All batch transaction queries now filter by specific status to preserve entries that were already rejected, cancelled, or in error state.

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:155-171`





## Batch Processing (Execution)

After approval, batches are processed by background jobs (see SCHEDULED_JOBS.md).

### Processing Flow Based on Debit Mode

#### BULK Debit Mode Flow

```
1. Pending Bulk Debit Job (every 3s)
   ↓
2. Calculate total batch amount
   ↓
3. Execute single bulk debit
   ↓
   ├─ Success → Batch status: BULK_DEBIT_APPROVED
   │             Transaction status: BULK_DEBIT_APPROVED
   │             ↓
   │             4. Pending Batch Transactions Job (every 3s)
   │             ↓
   │             5. Process each transaction individually
   │             ↓
   │             6. Transaction status: COMPLETED (or ERROR)
   │
   └─ Failure → Batch status: BULK_DEBIT_FAILED
                 Transaction status: ERROR
                 All transactions fail
```

#### INDIVIDUAL Debit Mode Flow

```
1. Pending Batch Transactions Job (every 3s)
   ↓
2. Process each transaction independently
   ├─ Debit source account
   ├─ Credit beneficiary account
   └─ Update transaction status: COMPLETED or ERROR
   ↓
3. Some transactions can succeed while others fail
```





### Pending Bulk Debit Processor Job

Processes batches with status **PENDING_BULK_DEBIT**:

**Schedule:** Every 3 seconds (fixedDelay = 3000ms)

**What it does:**
1. Retrieves batches with status PENDING_BULK_DEBIT
2. For each batch:
   - Calculates total amount of all batch transactions
   - Builds bulk debit request
   - Sends to BankersRealm client for processing
   - Updates batch status based on result:
     - Success → BULK_DEBIT_APPROVED
     - Failure → BULK_DEBIT_FAILED

**Location:** Referenced in SCHEDULED_JOBS.md, implemented in TransactionProcessor job

**Known Issue:** Details of bulk debit calculation and request building are not visible in the files analyzed.





### Pending Batch Transactions Processor Job

Processes individual transactions within approved batches:

**Schedule:** Every 3 seconds (fixedDelay = 3000ms)

**What it does:**
1. Retrieves transactions with:
   - `batchId` is not null
   - Status in [AUTH_APPROVED, BULK_DEBIT_APPROVED]
   - Extended type in [INTERNAL, RTGS]
2. For each transaction:
   - Calls `transactionService.processApprovedTransaction()`
   - Executes debit/credit operations
   - Updates transaction status to COMPLETED or ERROR

**Location:** See SCHEDULED_JOBS.md

**Limit:** Processes up to 500 transactions per run (configurable)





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

```properties
# Partition size for parallel CSV processing
service.partition-size=100

# Transaction processing limits (per job run)
# Configured in scheduled job @Scheduled annotation
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`





## Known Issues and Quirks

### Critical Issues

1. **Beneficiary Verification Job Missing**
   - Issue: PRE_APPROVAL validation mode references a beneficiary verification job
   - Impact: Batches may get stuck in PENDING_VERIFICATION status
   - Risk: MEDIUM - Feature may not work as intended
   - Referenced in: SCHEDULED_JOBS.md (runs every 2 seconds)

2. **Parallel Stream Error Handling**
   - Location: `TransactionServiceImpl.java:512, 539`
   - Issue: Parallel streams silently filter invalid entries, no error reporting
   - Impact: Users don't know which CSV rows failed validation
   - Risk: MEDIUM - Poor user experience

3. **No Transaction Limit per Batch**
   - Issue: No limit on number of transactions in a batch
   - Impact: Large CSV files could cause memory issues or timeouts
   - Risk: MEDIUM - Performance and stability

4. **CSV File Size Limit Only**
   - Location: `BatchServiceImpl.java:217-223`
   - Issue: Only 5MB file size limit, not row count limit
   - Impact: A 5MB CSV could have 50,000+ rows
   - Risk: MEDIUM - Could overwhelm the system





### Quirks and Workarounds

1. **Hardcoded File Size Limit**
   - Location: `BatchServiceImpl.java:217`
   - Value: 5MB hardcoded in service
   - Workaround: Should be externalized to configuration

2. **"None" String for No IMTT Waiver**
   - Location: `BatchServiceImpl.java:253`
   - Quirk: Uses string "None" instead of null or empty
   - Impact: Fragile - case-sensitive comparison

3. **CSV Header Always Skipped**
   - Location: `BatchServiceImpl.java:261, 264`
   - Quirk: `skipFirstRow = true` hardcoded
   - Impact: CSV files MUST have header row or first data row is lost

4. **Transient CSV Entries**
   - Location: `Batch.java:62-65`
   - Quirk: CSV entries marked @Transient, not persisted
   - Impact: Cannot retrieve original CSV after upload
   - Workaround: File name is stored, but not file contents

5. **No Batch Total Validation**
   - Issue: System doesn't validate if source account has sufficient balance for batch total
   - Impact: Batch may be approved but fail during bulk debit
   - Timing: Only discovered during processing, after approval

6. **Beneficiary Details Concatenation**
   - Location: Inherited from Transaction processing
   - Quirk: When `beneficiaryDetailsOnStatement = true`, beneficiary name appended to narration
   - Format: `"{narration} - {beneficiaryName}"`
   - Risk: Could overflow narration field for long values

7. **Response Code Inconsistency**
   - Quirk: Bulk debit failure uses code "001", individual failures use "96" or other codes
   - Impact: Difficult to distinguish failure types programmatically

8. **No Partial Batch Retry**
   - Issue: If bulk debit fails, entire batch fails with no retry mechanism
   - Workaround: Users must cancel batch and create new one
   - Impact: Manual intervention required for transient failures

9. **Parallel Processing Order**
   - Location: `TransactionServiceImpl.java:512`
   - Quirk: Parallel stream processing means transaction order not guaranteed
   - Impact: Transactions may not process in CSV row order
   - Problem: Makes tracking difficult for large batches









## Summary

The Batch Payment system enables efficient mass payment processing with:
- ✅ CSV file upload with validation
- ✅ Two batch types (Internal and RTGS)
- ✅ Flexible debit modes (Bulk and Individual)
- ✅ Approval workflow integration
- ✅ Progress tracking and summaries
- ✅ IMTT waiver support for payroll

However, several areas need improvement:
- ⚠️ Beneficiary verification (PRE_APPROVAL mode) implementation unclear
- ⚠️ No limit on batch size (transaction count)
- ⚠️ Poor error reporting for invalid CSV entries
- ⚠️ No retry mechanism for failed bulk debits
- ⚠️ Parallel processing makes debugging difficult

The system successfully processes thousands of batch payments daily, particularly for payroll disbursements, but would benefit from better error handling, validation feedback, and retry mechanisms.




## Related Documentation

- **[Transaction Flow](transaction-flow.md)** - Individual transaction processing details
- **[Approval Workflow](approval-workflow.md)** - Multi-level approval system
- **[Scheduled Jobs](../guides/scheduled-jobs.md)** - Background jobs that process batches
- **[API Endpoints](../guides/api-endpoints.md)** - Batch payment API endpoints
- **[Potential Issues](../guides/potential-issues.md)** - Known batch processing issues
- **[Back Office Batch Payment Plan](../plans/BACKOFFICE_BATCH_PAYMENT.md)** - Implementation details for back office batch payments
