# Transaction Flow

**Last Updated:** January 2026

This document explains the complete lifecycle of transactions in the InnBucks Online Banking system, from initiation through approval, processing, and completion.

## Table of Contents

- [Overview](#overview)
- [Transaction Types and Categories](#transaction-types-and-categories)
- [Transaction Status Lifecycle](#transaction-status-lifecycle)
- [Transaction Entity Model](#transaction-entity-model)
- [Transaction Initiation Flow](#transaction-initiation-flow)
- [Transaction Approval Processing](#transaction-approval-processing)
- [Transaction Processing (Execution)](#transaction-processing-execution)
- [Store-and-Forward (SAF) Reversal Mechanism](#store-and-forward-saf-reversal-mechanism)
- [Batch Transaction Processing](#batch-transaction-processing)
- [Transaction Cancellation](#transaction-cancellation)
- [Notification Handling](#notification-handling)
- [Response Codes](#response-codes)
- [Transaction Query Methods](#transaction-query-methods)
- [Configuration Properties](#configuration-properties)
- [Known Issues and Quirks](#known-issues-and-quirks)
- [Summary](#summary)
- [Related Documentation](#related-documentation)





## Overview

The Online Banking system handles various types of financial transactions with a multi-stage approval workflow. All transactions go through several status transitions from initiation to completion, with built-in safeguards for approval requirements, validation, and error handling.

**Key Features:**
- Multi-type transaction support (RTGS, Internal, Wallet transfers)
- Multi-level approval workflow integration
- Store-and-Forward (SAF) reversal mechanism
- Dual-leg transaction processing (debit/credit separation)
- Bulk and individual debit modes
- Automatic notification on completion





## Transaction Types and Categories

### Transaction Types (TranType)

Currently, the system supports one main transaction type:
- **TRANSFER** - All money movement operations

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/TranType.java:4`





### Extended Types (ExtendedType)

Extended types provide sub-classification for transfers:

| Type | Description | Processing Method |
|------|-------------|------------------|
| **RTGS** | Real-Time Gross Settlement transfers to other banks | Single upstream transaction to BankersRealm |
| **INTERNAL** | Internal transfers within InnBucks accounts | Direct account-to-account transfer |
| **OWN_ACCOUNT** | Transfers between user's own accounts | Simplified validation, same owner |
| **BANK_TO_WALLET** | Bank account to mobile wallet transfers | Dual-leg: bank debit + wallet credit |
| **WALLET_TO_BANK** | Mobile wallet to bank account transfers | Dual-leg: wallet debit + bank credit |
| **PAYMENT** | Utility / bill payments (`TranType.UTILITY`) | Amount bounded $0.50–$500 (ZIMRA exempt); routed to the utility/wallet client |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/ExtendedType.java`





### Debit Modes

Transactions can be processed in two debit modes:

| Mode | Description | Use Case |
|------|-------------|----------|
| **INDIVIDUAL** | Each transaction debits separately | Single transfers, real-time processing |
| **BULK** | Multiple transactions share one bulk debit | Batch payments, bulk disbursements |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/DebitMode.java:3-6`





## Transaction Status Lifecycle

Transactions progress through various statuses during their lifecycle:

### Status Progression Diagram

```
INITIATED → PENDING → PARTIALLY_APPROVED → AUTH_APPROVED → BULK_DEBIT_APPROVED → COMPLETED
                ↓                              ↓                    ↓               ↓
            CANCELLED                      REJECTED          BULK_DEBIT_FAILED   ERROR
                                                                    ↓
                                                                 ERROR
```





### Status Definitions

| Status | Description | Next Possible Statuses |
|--------|-------------|----------------------|
| **INITIATED** | Transaction created, pending approval | PENDING, AUTH_APPROVED, CANCELLED, REJECTED |
| **PENDING** | Awaiting approval action | PARTIALLY_APPROVED, AUTH_APPROVED, CANCELLED, REJECTED |
| **PARTIALLY_APPROVED** | Some approvers approved, more needed | AUTH_APPROVED, REJECTED |
| **AUTH_APPROVED** | Fully approved, ready for processing | PENDING_BULK_DEBIT, COMPLETED, ERROR |
| **PENDING_BULK_DEBIT** | Waiting for bulk debit to complete | BULK_DEBIT_APPROVED, BULK_DEBIT_FAILED |
| **BULK_DEBIT_APPROVED** | Bulk debit successful, individual processing starts | COMPLETED, ERROR |
| **BULK_DEBIT_FAILED** | Bulk debit failed | Terminal status |
| **COMPLETED** | Transaction fully processed | Terminal status |
| **REJECTED** | Approver(s) rejected the transaction | Terminal status |
| **CANCELLED** | Initiator cancelled before approval | Terminal status |
| **ERROR** | Unexpected error during processing | Terminal status |
| **PENDING_VERIFICATION** | Batch entry awaiting beneficiary verification | INITIATED |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/TranStatus.java:3-24`





## Transaction Entity Model

The Transaction entity stores all transaction details and processing state:

### Core Fields

```java
// Transaction identification
private String id;
private TranType type;                    // TRANSFER
private ExtendedType extendedType;        // RTGS, INTERNAL, etc.
private String reference;                 // System-generated reference
private String upstreamReference;         // External system reference

// Amount and currency
private BigDecimal amount;
private Currency currency;                // USD, ZWL, ZAR

// Source details
private String clientId;
private String sourceAccount;
private String sourceAccountName;
private String sourceMsisdn;              // For wallet transactions

// Beneficiary details
private String beneficiaryAccount;
private String beneficiaryName;
private String beneficiaryMsisdn;         // For wallet transactions
private String beneficiaryBankName;       // For RTGS
private String beneficiaryBankId;
private String beneficiaryBankSwiftCode;  // For RTGS

// Processing details
private TranStatus status;
private String responseCode;              // "000" = success
private String responseDescription;
private LocalDateTime processed;
private String narration;

// Dual-leg transaction tracking
private String debitReference;
private String debitResponseCode;
private String debitResponseDescription;
private boolean debitReversed;

private String creditReference;
private String creditResponseCode;
private String creditResponseDescription;
private boolean creditReversed;
```

### Approval Tracking

```java
// Approval workflow
private String initiatedBy;               // User ID who created
private String initiatorName;             // Full name for display
private List<String> approvedBy;          // List of approver names
private List<String> rejectedBy;          // List of rejecter names
private String rejectedReason;            // Reason for rejection
```

### Batch and Special Features

```java
// Batch processing
private String batchId;                   // Links to Batch entity
private DebitMode debitMode;              // BULK or INDIVIDUAL

// IMTT (Intermediated Money Transfer Tax) waiver
private boolean imttWaived;               // Tax exemption flag
private String imttWaiverReason;          // e.g., "Salaries Payment"

// Statement customization
private boolean beneficiaryDetailsOnStatement;  // Show recipient on statement

// Notification
private NotificationStatus notificationStatus;  // PENDING, SENT, NOT_REQUIRED
private String notificationReference;
private String notificationResponseDescription;

// Store-and-Forward reversals
private List<SafTransaction> safTransactions;   // Linked reversal attempts
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Transaction.java:56-114`





## Transaction Initiation Flow

### Step 1: User Initiates Transaction

Users can initiate transactions through various UI endpoints:

- **Internal Transfer:** `/transfer/internal`
- **RTGS Transfer:** `/transfer/rtgs`
- **Own Account Transfer:** `/transfer/own`
- **ZIPIT Transfer:** `/transfer/zipit`
- **Telegraphic Transfer:** `/transfer/telegraphic`

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/view/client/ClientTransferController.java:32-62`

Each endpoint requires the permission: `ROLE_CLIENT_INITIATE_TRANSACTION`





### Step 2: Transaction Creation

The `TransactionService.initiate()` method handles transaction creation:

```java
public ActionResponseDto initiate(Transaction transaction) {
    // 1. Validate client exists
    var participantOptional = participantService.get(transaction.getClientId());
    if (participantOptional.isEmpty()) {
        return error("Failed to locate linked client");
    }

    // 2. Validate source account (for client users)
    if (WebUtil.hasPermission(ROLE_CLIENT)) {
        var accountOptional = accountService.getClientAccount(
            WebUtil.getParticipantId(),
            transaction.getSourceAccountId()
        );

        if (accountOptional.isEmpty()) {
            return error("Failed to locate linked account");
        }

        // 3. Check if account is read-only
        if (account.isReadOnlyAccount()) {
            return error("Account is read-only and cannot be used for transactions");
        }
    }

    // 4. Validate transaction details (currently a TODO)
    validateTransaction(transaction);

    // 5. Set initial status
    transaction.setStatus(TranStatus.INITIATED);
    transaction.setResponseDescription("Request initiated and now pending authorization");

    // 6. Persist transaction
    transaction = post(transaction);

    // 7. Create QueuedAction for approval workflow
    var queuedAction = QueuedAction.builder()
        .action(Action.TRANSACTION)
        .status(ActionStatus.PENDING)
        .createdBy(WebUtil.getUserId())
        .resourceId(transaction.getId())
        .clientId(WebUtil.getParticipantId())
        .build();

    // 8. Initiate approval process
    var actionResponse = authorizationService.initiateAction(queuedAction);

    if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {
        // 9a. If SIMPLE auth, auto-approve
        if (AuthType.SIMPLE == participant.getAuthType()) {
            return authorizationService.initiateActionApproval(queuedAction);
        }
        // 9b. Otherwise, notify approvers
        else {
            var approvers = userService.getClientUsersByPermission(
                participant.getId(),
                SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION
            );

            // Send email notification to approvers
            notificationService.sendEmail(approverEmails, subject, content, true);

            return success("Transaction initiated and pending authorization");
        }
    }
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:179-302`

**Known Issue:** Transaction validation is incomplete (TODO at line 437).





### Step 3: Approval Workflow Integration

After initiation, transactions enter the approval workflow based on the participant's `AuthType`:

| Auth Type | Approval Requirement | Auto-Processing |
|-----------|---------------------|-----------------|
| **SIMPLE** | None - auto-approved | Yes |
| **BASIC** | One approver required | No |
| **EXTENDED** | Two approvers required | No |

The approval process is handled by the `AuthorizationService` (see APPROVAL_WORKFLOW.md for details).





## Transaction Approval Processing

### Initiating Approval

When an approver wants to approve a transaction:

```java
public ActionResponseDto initiateApproval(String transactionId) {
    // 1. Retrieve transaction
    var tranOptional = get(transactionId);

    // 2. Validate transaction status
    if (INITIATED != transaction.getStatus()
        && PENDING != transaction.getStatus()
        && PARTIALLY_APPROVED != transaction.getStatus()) {
        throw new ValidationException("Transaction no longer eligible for approval");
    }

    // 3. Find linked QueuedAction
    var queuedActionOptional = actionService.getActionByResource(
        transaction.getId(),
        WebUtil.getParticipantId()
    );

    // 4. Initiate approval with 2FA
    return authorizationService.initiateActionApproval(queuedAction);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:306-340`





### Processing Approval Response

After the approver provides their 2FA token:

```java
public Transaction processApproval(ActionApprovalRequest request) {
    // 1. Retrieve QueuedAction and Transaction
    var queuedAction = actionService.get(request.getActionId());
    var transaction = repository.findFirstByIdAndClientId(
        queuedAction.getResourceId(),
        queuedAction.getClientId()
    );

    // 2. Authorize the action
    var authResponse = authorizationService.authorizeAction(request, queuedAction);

    // 3. Handle response based on outcome
    if (authResponse.getResponseCode().equals("00")) {
        // APPROVED - Process transaction
        transaction.getApprovedBy().add(WebUtil.getUserFullName());
        put(transaction);
        return processApprovedTransaction(transaction);

    } else if (authResponse.getResponseCode().equals("01")) {
        // PARTIALLY APPROVED - Record approval, wait for more
        transaction.getApprovedBy().add(WebUtil.getUserFullName());
        transaction.setResponseDescription("Partially approved, pending final authorization");
        put(transaction);
        return transaction;

    } else if (authResponse.getResponseCode().equals("02")) {
        // REJECTED - Mark as rejected
        transaction.getRejectedBy().add(WebUtil.getUserFullName());
        transaction.setStatus(REJECTED);
        transaction.setRejectedReason(request.getMessage());
        transaction.setProcessed(LocalDateTime.now());
        put(transaction);

        // Notify initiator of rejection
        notificationService.sendEmail(initiatorEmail, subject, content, true);
        return transaction;
    }
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:343-434`





## Transaction Processing (Execution)

Once approved, transactions are processed to execute the actual money movement.

### Processing Approved Transactions

```java
public Transaction processApprovedTransaction(Transaction transaction) {
    try {
        // 1. Build transaction request DTO
        var tranRequest = TransactionDto.builder()
            .currency(transaction.getCurrency())
            .amount(TransactionUtil.getAmountInMinorCurrency(transaction.getAmount()))
            .sourceAccount(transaction.getSourceAccount())
            .destinationAccount(transaction.getBeneficiaryAccount())
            .messageType(MessageType.REQUEST)
            .reference(getReference(transaction))
            .narration(transaction.getNarration())
            .transactionType(TransactionTypeDto.TRANSFER)
            .extendedType(ExtendedTypeDto.valueOf(transaction.getExtendedType()))
            .additionalData(new HashMap<>())
            .build();

        // 2. Handle IMTT waiver if applicable
        if (transaction.isImttWaived()) {
            tranRequest.getAdditionalData().put(IMTT_WAIVED, "TRUE");
            tranRequest.getAdditionalData().put(IMTT_WAIVER_REASON, waiver);
        }

        // 3. Add beneficiary details to narration if requested
        if (transaction.isBeneficiaryDetailsOnStatement()) {
            tranRequest.setNarration(narration + " - " + beneficiaryName);
        }

        // 4. Process request through appropriate client
        var tranResponse = processRequest(tranRequest, Optional.of(transaction));

        // 5. Update transaction with results
        transaction.setStatus(TranStatus.COMPLETED);
        transaction.setReference(tranRequest.getReference());
        transaction.setUpstreamReference(tranResponse.getUpstreamReference());
        transaction.setResponseCode(tranResponse.getResponseCode());
        transaction.setResponseDescription(tranResponse.getResponseDescription());
        transaction.setProcessed(LocalDateTime.now());
        put(transaction);

        // 6. Handle notifications
        if (isSuccessful(tranResponse)) {
            if (RTGS == transaction.getExtendedType()) {
                transaction.setNotificationStatus(NotificationStatus.PENDING);
            }

            // Send confirmation email with PDF attachment
            var attachmentData = fileExportService.generateTransactionConfirmation(id);
            notificationService.sendEmail(userEmail, subject, content, attachmentData, fileName);
        }

    } catch (Exception e) {
        transaction.setStatus(TranStatus.ERROR);
        transaction.setResponseCode("96");
        transaction.setResponseDescription("Unexpected error occurred");
    }

    return transaction;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:835-908`





### Request Routing Logic

The `processRequest()` method routes transactions to the appropriate external system:

```java
public TransactionDto processRequest(TransactionDto request, Optional<Transaction> persistedTran) {
    request.setChannel(Channel.WEB);

    switch (request.getTransactionType()) {
        case TRANSFER -> {
            if (ExtendedType.RTGS == request.getExtendedType()) {
                // RTGS: Debit wallet, move to RTGS suspense account
                if (isWalletTransaction(sourceAccount, currency)) {
                    request.setTransactionType(TransactionTypeDto.PAYMENT);
                    request.setDestinationAccount(walletToRtgsSuspense);
                    return walletClient.postTransaction(request);
                }
            }

            else if (ExtendedType.INTERNAL == request.getExtendedType()) {
                // Internal transfer from wallet
                if (isWalletTransaction(sourceAccount, currency)) {
                    request.setTransactionType(TransactionTypeDto.PAYMENT);
                    return walletClient.postTransaction(request);
                }

                // Bulk debit mode - use bulk disbursement
                if (DebitMode.BULK == debitMode && hasBatchId) {
                    request.setExtendedType(ExtendedTypeDto.BULK_DISBURSEMENT);
                    return bankClient.postTransaction(request);
                }
            }

            else if (ExtendedType.BANK_TO_WALLET == request.getExtendedType()) {
                return processBankToWallet(request, persistedTran);
            }

            else if (ExtendedType.WALLET_TO_BANK == request.getExtendedType()) {
                return processWalletToBank(request, persistedTran);
            }
        }
    }

    // Default: Send to bank client
    return bankClient.postTransaction(request);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:651-701`





### Dual-Leg Transaction Processing

Some transaction types require two separate operations (debit and credit):

#### Bank-to-Wallet Transfer

```java
private TransactionDto processBankToWallet(TransactionDto dto, Optional<Transaction> persistedTran) {
    var transaction = persistedTran.get();

    try {
        // LEG 1: Debit the bank account
        if (DebitMode.BULK == transaction.getDebitMode()) {
            // Bulk debit already processed - skip
            transaction.setDebitResponseCode("000");
        } else {
            // Individual debit
            var debitRequest = SerializationUtils.clone(dto);
            debitRequest.setDestinationAccount(null);
            var debitResponse = bankClient.postTransaction(debitRequest);

            transaction.setDebitResponseCode(debitResponse.getResponseCode());
            transaction.setDebitReference(debitResponse.getUpstreamReference());

            if (!isSuccessful(debitResponse)) {
                return debitResponse;  // Stop here if debit failed
            }
        }

        // LEG 2: Credit the wallet
        var creditRequest = SerializationUtils.clone(dto);
        creditRequest.setTransactionType(TransactionTypeDto.DEPOSIT);
        creditRequest.setSourceAccount(bankToWalletSuspense);
        var creditResponse = walletClient.postTransaction(creditRequest);

        transaction.setCreditResponseCode(creditResponse.getResponseCode());
        transaction.setCreditReference(creditResponse.getUpstreamReference());
        return creditResponse;

    } finally {
        put(transaction);  // Always save transaction state
    }
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:703-763`

**Known Issue:** Credit failure should trigger a reversal (TODO at line 809).





#### Wallet-to-Bank Transfer

```java
private TransactionDto processWalletToBank(TransactionDto dto, Optional<Transaction> persistedTran) {
    var transaction = persistedTran.get();

    try {
        // LEG 1: Debit the wallet
        var debitRequest = SerializationUtils.clone(dto);
        debitRequest.setTransactionType(TransactionTypeDto.PAYMENT);
        debitRequest.setDestinationAccount(walletToBankSuspense);
        var debitResponse = walletClient.postTransaction(debitRequest);

        transaction.setDebitResponseCode(debitResponse.getResponseCode());
        transaction.setDebitReference(debitResponse.getUpstreamReference());

        if (!isSuccessful(debitResponse)) {
            return debitResponse;  // Stop if debit failed
        }

        // LEG 2: Credit the bank account
        var creditRequest = SerializationUtils.clone(dto);
        creditRequest.setSourceAccount(null);
        var creditResponse = bankClient.postTransaction(creditRequest);

        transaction.setCreditResponseCode(creditResponse.getResponseCode());
        transaction.setCreditReference(creditResponse.getUpstreamReference());
        return creditResponse;

    } finally {
        put(transaction);  // Always save transaction state
    }
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:765-820`





## Store-and-Forward (SAF) Reversal Mechanism

When a transaction leg fails, the system creates a SAF transaction to reverse the successful leg.

### SAF Transaction Types

| Type | Description | Created When |
|------|-------------|--------------|
| **DEBIT_REVERSAL** | Reverses a successful debit | Credit leg failed after debit succeeded |
| **CREDIT_REVERSAL** | Reverses a successful credit | Not commonly used |
| **BULK_DEBIT_REVERSAL** | Reverses a bulk debit | Batch processing failed after bulk debit |
| **BULK_CREDIT_REVERSAL** | Reverses bulk credits | Not commonly used |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/SafType.java:3-8`

### SAF Entity Model

```java
public class SafTransaction extends AbstractEntity {
    private SafType type;              // Type of reversal
    private TranStatus status;         // PENDING, COMPLETED, ERROR
    private int attempts;              // Number of retry attempts
    private String responseCode;
    private String responseDescription;
    private String upstreamReference;
    private LocalDateTime lastAttempt;
    private Transaction transaction;   // Link to original transaction
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/SafTransaction.java:43-57`

### SAF Processing

SAF transactions are processed by scheduled jobs (see SCHEDULED_JOBS.md):
- **Failed Transactions Processor** - Runs every 30 seconds, creates SAF reversals for failed dual-leg transactions
- **Reversals Processor** - Runs every 70 seconds, attempts to process pending SAF reversals





## Batch Transaction Processing

Transactions can be part of a batch payment (see BATCH_PAYMENT_FLOW.md for details).

### Creating Batch Transactions

```java
public void postBatchTransactions(Batch batch, String sourceAccountType, BatchService batchService) {
    if (BatchType.INTERNAL_TRANSFER == batch.getType()) {
        var batchEntries = batch.getInternalTransferEntries();
        var partitionList = ListUtils.partition(batchEntries, partitionSize);

        // Process in parallel partitions
        partitionList.parallelStream().forEach(partition ->
            partition.parallelStream()
                .filter(TransferCsvLive::isValidRequest)
                .forEach(batchEntry -> {
                    var transaction = Transaction.builder()
                        .batchId(batch.getId())
                        .debitMode(batch.getDebitMode())
                        .clientId(batch.getClientId())
                        .currency(batch.getCurrency())
                        .status(TranStatus.INITIATED)
                        .type(TranType.TRANSFER)
                        .extendedType(INTERNAL)
                        .build();

                    BeanUtils.copyProperties(batchEntry, transaction);
                    this.post(transaction);
                })
        );
    }
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:503-569`

**Quirk:** Uses parallel streams for performance, which can make debugging difficult if errors occur.





### Batch Status Synchronization

When a batch status changes, all linked transactions update. Each query filters by specific status to preserve entries that are already in a terminal state (rejected, cancelled, error).

```java
public void syncBatchApproval(Batch batch) {
    if (AUTH_APPROVED == batch.getStatus() || PENDING_BULK_DEBIT == batch.getStatus()) {
        // Updates only INITIATED transactions
        repository.approveBatchTransactions(batch.getId(), batch.getApprovedBy(), batch.getStatus());
    }
    else if (BULK_DEBIT_APPROVED == batch.getStatus()) {
        // Updates only PENDING_BULK_DEBIT transactions
        repository.approveBulkDebitBatchTransactions(batch.getId(), batch.getStatus(), batch.getDebitReference());
    }
    else if (REJECTED == batch.getStatus()) {
        // Updates only INITIATED or PENDING_VERIFICATION transactions
        repository.rejectBatchTransactions(batch.getId(), batch.getRejectedBy(), batch.getRejectedReason());
    }
    else if (BULK_DEBIT_FAILED == batch.getStatus() || ERROR == batch.getStatus()) {
        // Updates only PENDING_BULK_DEBIT transactions
        repository.failBulkDebitBatchTransactions(batch.getId(), "001", "Bulk Debit Failed");
    }
}
```

**Query Status Filters:**
| Method | Filters For | Preserves |
|--------|-------------|-----------|
| `approveBatchTransactions` | `INITIATED` | Rejected/cancelled/error entries |
| `approveBulkDebitBatchTransactions` | `PENDING_BULK_DEBIT` | Rejected/cancelled/error entries |
| `rejectBatchTransactions` | `INITIATED` or `PENDING_VERIFICATION` | Cancelled/error entries |
| `failBulkDebitBatchTransactions` | `PENDING_BULK_DEBIT` | Rejected/cancelled/error entries |

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:155-171`

**Known Issue:** Processed date/time not set when batch fails (TODO at lines 162, 165).





## Transaction Cancellation

Users can cancel transactions before they are processed:

```java
public Transaction cancelTransaction(String transactionId) {
    var transaction = repository.findFirstByIdAndClientId(
        transactionId,
        WebUtil.getParticipantId()
    );

    // Validate status is eligible for cancellation
    if (INITIATED != transaction.getStatus() && PENDING != transaction.getStatus()) {
        throw new ValidationException("Transaction no longer eligible for cancellation");
    }

    transaction.setResponseCode("02");
    transaction.setStatus(TranStatus.CANCELLED);
    transaction.setProcessed(LocalDateTime.now());
    transaction.setResponseDescription("Request cancelled by initiator");

    return put(transaction);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:120-146`

Only transactions in **INITIATED** or **PENDING** status can be cancelled.





## Notification Handling

Successful transactions trigger email notifications with PDF confirmations.

### Notification Types

1. **Approval Required** - Sent to approvers when transaction is initiated
   - Subject: "Transaction Approval Needed for Your Online Banking"
   - Sent when AuthType is BASIC or EXTENDED

2. **Transaction Completed** - Sent to initiator when transaction succeeds
   - Subject: "Online Banking Payment Confirmation - Reference: {ref}"
   - Includes PDF payment confirmation attachment
   - Only sent for non-batch transactions

3. **Transaction Rejected** - Sent to initiator when approver rejects
   - Subject: "Your Transaction Has Been Rejected on Online Banking"
   - Only sent for non-batch transactions

**Locations:**
- Approval notification: `TransactionServiceImpl.java:276-285`
- Completion notification: `TransactionServiceImpl.java:886-893`
- Rejection notification: `TransactionServiceImpl.java:420-426`

### RTGS SWIFT Messages

RTGS transactions require SWIFT message notifications to the beneficiary bank:

```java
if (RTGS == transaction.getExtendedType() && rtgsNotificationsEnabled) {
    transaction.setNotificationStatus(NotificationStatus.PENDING);
}
```

These are processed by the SWIFT message scheduled job (see SCHEDULED_JOBS.md).

**Location:** `TransactionServiceImpl.java:878-880`





## Response Codes

The system uses ISO 8583-style response codes:

| Code | Meaning | Description |
|------|---------|-------------|
| **000** | Success | Transaction approved and completed successfully |
| **00** | Success | Action approved (approval workflow) |
| **01** | Partial | Partially approved, more approvers needed |
| **02** | Rejected | Transaction rejected by approver or cancelled |
| **003** | Pending | Transaction initiated, pending authorization |
| **004** | Invalid | Invalid transaction or request |
| **06** | Not Found | Resource not found (account, transaction, etc.) |
| **96** | System Error | Unexpected system error occurred |

**Quirk:** Inconsistent use of "000" vs "00" for success codes throughout the codebase.





## Transaction Query Methods

The service provides various methods to retrieve transactions:

### By Status and Date Range

```java
// Get processed transactions in a date range
List<Transaction> getProcessedTransactions(LocalDateTime start, LocalDateTime end);

// Get transactions by type, extended type, and date
List<Transaction> getTransactions(
    TranType type,
    ExtendedType extendedType,
    LocalDateTime start,
    LocalDateTime end
);

// Get payroll transactions (IMTT waived with reason "Salaries Payment")
List<Transaction> getPayrollTransactions(LocalDateTime start, LocalDateTime end);
```

### By Batch

```java
// Get all transactions in a batch
List<Transaction> getClientBatchTransactions(String clientId, String batchId);

// Get only failed transactions in a batch
List<Transaction> getClientFailedBatchTransactions(String clientId, String batchId);

// Get batch transaction summary (counts, amounts)
BatchTransactionSummary getBatchTransactionSummary(String clientId, String batchId);
```

### For Background Jobs

```java
// Get transactions pending batch processing
List<Transaction> getPendingBatchTransactions(
    int limit,
    List<TranStatus> statuses,
    List<ExtendedType> types
);

// Get RTGS transactions pending SWIFT notification
List<Transaction> getPendingSwiftTransactions(int limit);

// Get failed transactions for reversal processing
List<Transaction> getFailedTransactions(LocalDateTime createdAfter);
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java:441-577`





## Configuration Properties

Transaction processing uses several configuration properties:

```properties
# Partition size for parallel processing
service.partition-size=100

# RTGS notifications
service.rtgs-notifications-enabled=true

# Suspense accounts for cross-system transfers
service.bank-to-wallet-suspense=<account>
service.wallet-to-bank-suspense=<account>
service.wallet-to-rtgs-suspense=<account>

# External system participant ID
service.bank-to-wallet-participant-id=<participant-id>
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`





## Known Issues and Quirks

### Critical Issues

1. **Incomplete Transaction Validation**
   - Location: `TransactionServiceImpl.java:437`
   - Issue: `validateTransaction()` method is empty (TODO)
   - Impact: No validation of transaction limits, thresholds, or business rules
   - Risk: HIGH - Could allow invalid transactions to be processed

2. **Missing Reversal Logic**
   - Location: `TransactionServiceImpl.java:809`
   - Issue: Credit failure in dual-leg transactions should trigger debit reversal (TODO)
   - Impact: Failed credit legs leave the system in inconsistent state
   - Risk: HIGH - Financial discrepancies

3. **Batch Processing Date Not Set**
   - Location: `TransactionServiceImpl.java:162, 165`
   - Issue: Processed date/time not set when batch fails
   - Impact: Cannot track when batch failures occurred
   - Risk: MEDIUM - Audit trail incomplete





### Quirks and Workarounds

1. **Parallel Stream Usage**
   - Used for batch transaction creation for performance
   - Makes debugging difficult when errors occur
   - No transaction isolation between parallel operations
   - Location: `TransactionServiceImpl.java:512, 539`

2. **Response Code Inconsistency**
   - Some methods use "000" for success, others use "00"
   - Can cause confusion when checking success conditions
   - Use `TransactionUtil.isSuccessful()` helper instead of direct checks

3. **Read-Only Accounts**
   - Accounts can be marked read-only to prevent transactions
   - This check only happens during initiation, not during approval
   - Location: `TransactionServiceImpl.java:211-218`

4. **IMTT Waiver for Payroll**
   - Payroll transactions identified by reason "Salaries Payment"
   - Hardcoded string comparison, not configurable
   - Location: `TransactionServiceImpl.java:451-453`

5. **Beneficiary Details on Statement**
   - When enabled, appends beneficiary name to narration
   - Concatenation format: `"{narration} - {beneficiaryName}"`
   - Could cause narration field length overflow
   - Location: `TransactionServiceImpl.java:862`

6. **Transaction Reference Generation**
   - References only generated at completion, not initiation
   - Makes it difficult to track pending transactions
   - Location: Multiple - search for `getReference(transaction)`









## Summary

The transaction flow is the core of the Online Banking system, handling money movement with:
- ✅ Multi-stage approval workflow integration
- ✅ Support for various transfer types (RTGS, Internal, Wallet)
- ✅ Dual-leg transaction processing for cross-system transfers
- ✅ Store-and-Forward reversal mechanism
- ✅ Bulk and individual debit modes
- ✅ Comprehensive status tracking

However, several critical issues need addressing:
- ⚠️ Transaction validation is incomplete
- ⚠️ Reversal logic for dual-leg failures is missing
- ⚠️ Batch failure tracking needs improvement

The system handles thousands of transactions daily but would benefit from completing the TODO items and addressing the identified quirks.




## Related Documentation

- **[Approval Workflow](approval-workflow.md)** - Multi-level approval system details
- **[Batch Payment Flow](batch-payment-flow.md)** - Batch transaction processing
- **[Authentication Flow](authentication-flow.md)** - User authentication and 2FA
- **[Scheduled Jobs](../guides/scheduled-jobs.md)** - Background transaction processing jobs
- **[Security Analysis](../guides/security-analysis.md)** - Security assessment and vulnerabilities
- **[Potential Issues](../guides/potential-issues.md)** - Known issues and workarounds
