# Transaction Flow

**Last Updated:** July 2026

This document explains the complete lifecycle of transactions in the InnBucks Online Banking system, from initiation through approval, processing, and completion.

## Table of Contents

- [Overview](#overview)
- [Transaction Types and Categories](#transaction-types-and-categories)
- [Transaction Status Lifecycle](#transaction-status-lifecycle)
- [Transaction Entity Model](#transaction-entity-model)
- [Transaction Initiation Flow](#transaction-initiation-flow)
- [Transaction Approval Processing](#transaction-approval-processing)
- [Transaction Processing (Execution)](#transaction-processing-execution)
- [Outgoing Reference Rule](#outgoing-reference-rule)
- [ZIPIT Settlement and Reconciliation](#zipit-settlement-and-reconciliation)
- [Telegraphic Transfer (International Wire)](#telegraphic-transfer-international-wire)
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
- Multi-type transaction support (RTGS, ZIPIT, Telegraphic, Internal, Wallet transfers, Utility payments)
- Multi-level approval workflow integration (SIMPLE / BASIC / EXTENDED / TIERED)
- Store-and-Forward (SAF) reversal mechanism
- Dual-leg transaction processing (debit/credit separation)
- Bulk and individual debit modes
- Asynchronous ZIPIT settlement with an ENQUIRY-based reconciliation poller
- Automatic notification on completion





## Transaction Types and Categories

### Transaction Types (TranType)

| Type | Description |
|------|-------------|
| **TRANSFER** | All money movement between accounts (internal, RTGS, ZIPIT, telegraphic, wallet legs) |
| **UTILITY** | Bill / airtime / ZIMRA payments — routed to the utility aggregator, never to core banking |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/TranType.java`





### Extended Types (ExtendedType)

Extended types provide sub-classification for transfers:

| Type | Description | Processing Method |
|------|-------------|------------------|
| **RTGS** | Real-Time Gross Settlement transfers to other banks | Bank debit via BankersRealm; the credit to the other bank is a per-entry Trustlink SWIFT notification |
| **ZIPIT** | ZimSwitch instant interbank sends | Single `TRANSFER + ZIPIT` request to **zimswitch-integration**, which orchestrates BOTH legs and owns all reversals. Never routed to `bankClient` |
| **TELEGRAPHIC** | International SWIFT wire | **Never reaches core banking.** Approval opens a back-office review; International Banking executes the wire by hand |
| **INTERNAL** | Internal transfers within InnBucks accounts | Direct account-to-account transfer |
| **OWN_ACCOUNT** | Transfers between user's own accounts | Simplified validation, same owner |
| **BANK_TO_WALLET** | Bank account to mobile wallet transfers | Dual-leg: bank debit + wallet credit |
| **WALLET_TO_BANK** | Mobile wallet to bank account transfers | Dual-leg: wallet debit + bank credit |
| **PAYMENT** | Utility / bill payments (`TranType.UTILITY`) | Amount bounded $0.50–$500 (ZIMRA exempt); routed to the utility aggregator client |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/ExtendedType.java`

**Every** transfer and payment type is gated by a client feature matrix cell, resolved in `featureGate()` and checked server-side at initiation — the UI hiding the option is not the control. ZIPIT and TELEGRAPHIC ship dark (seeded OFF); the everyday rails seed ON and act as kill switches. A `PAYMENT` splits by **provider** (mobile network → `AIRTIME`, otherwise ZIMRA) and then by **product** (`DOMESTIC_TAX` → `ZIMRA_DOMESTIC_TAX`, else `ZIMRA_CUSTOMS_DUTY`); wallet-resolved transfers answer to `WALLET_TRANSFER`. ZIPIT additionally accepts **bank-account sources only**.





### Debit Modes

Transactions can be processed in two debit modes:

| Mode | Description | Use Case |
|------|-------------|----------|
| **INDIVIDUAL** | Each transaction debits separately | Single transfers, real-time processing |
| **BULK** | Multiple transactions share one bulk debit | Batch payments, bulk disbursements |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/DebitMode.java:3-6`





## Transaction Status Lifecycle

Transactions progress through various statuses during their lifecycle:

> ⚠️ **COMPLETED means FINISHED, not PAID.** `processApprovedTransaction` sets COMPLETED on every
> non-ZIPIT dispatch that did not throw — **including one the bank DECLINED**. What separates a payment
> that moved money from one that did not is the **response code** (`"000"` = the money moved; anything
> else on a COMPLETED row is a decline). This is why the audit trail, the UI badge and the recon extract
> all read the code, never the status alone. Read the status alone and a declined payment looks like a
> successful one.

### Status Progression Diagram

```
Single transfer
  INITIATED → PARTIALLY_APPROVED* → AUTH_APPROVED → PROCESSING → COMPLETED (code "000" = paid)
                                                              ↘ COMPLETED (non-"000" = declined)
                                                              ↘ ERROR

Telegraphic transfer (never reaches core banking)
  INITIATED → … → AUTH_APPROVED (code "003") → [back-office review queue] → wire sent by hand

ZIPIT (asynchronous settlement)
  INITIATED → … → AUTH_APPROVED → PROCESSING → COMPLETED   (enquiry/response "000")
                                            ↘ ERROR        (definitive failure, incl. declines)
                                            ↘ PROCESSING   (ambiguous — reconciliation poller settles)

Bulk / batch child
  INITIATED → AUTH_APPROVED → PENDING_BULK_DEBIT → BULK_DEBIT_APPROVED → PROCESSING → COMPLETED
                                     ↓
                          (basket debit failed)
                                     ↓
                          COMPLETED with code "001"        ← NOT "BULK_DEBIT_FAILED"

Batch (parent only)
  PENDING_BULK_DEBIT → PROCESSING_BULK_DEBIT → BULK_DEBIT_APPROVED
                                             ↘ BULK_DEBIT_FAILED

Standing order:  SCHEDULED (awaiting next run) → INITIATED per occurrence
Terminal:        COMPLETED, REJECTED, CANCELLED, EXPIRED, ERROR, ABORTED
```

`*` PARTIALLY_APPROVED is where an EXTENDED or mid-quorum TIERED transaction rests between approvals.

> ⚠️ **A TRANSACTION never reaches `BULK_DEBIT_FAILED` or `PROCESSING_BULK_DEBIT`** — those are **batch
> (parent) statuses**. When a basket's bulk debit fails, the children are set **COMPLETED with response
> code `"001"`** ("Bulk Debit Failed") by `failBulkDebitBatchTransactions`, *not* ERROR. On the batch's
> `ERROR` branch the children take the same COMPLETED path with code `"006"`
> (`TRAN_PROCESSING_ERROR`). Both are "finished, unpaid" — again, the code carries the truth.





### Status Definitions

| Status | Applies to | Description | Next Possible Statuses |
|--------|-----------|-------------|----------------------|
| **PENDING** | Transaction | Draft, not yet initiated (the state the mapper stamps on a not-yet-submitted transaction) | INITIATED, CANCELLED |
| **INITIATED** | Both | Created and queued for approval | PARTIALLY_APPROVED, AUTH_APPROVED, PENDING_BULK_DEBIT, CANCELLED, REJECTED |
| **PARTIALLY_APPROVED** | Both | Quorum part-filled (EXTENDED first approval, TIERED mid-quorum). Still approvable **and still cancellable** | AUTH_APPROVED, REJECTED, CANCELLED |
| **AUTH_APPROVED** | Both | Fully approved, ready for dispatch. Terminal resting state for a TELEGRAPHIC transfer awaiting back office | PROCESSING, PENDING_BULK_DEBIT |
| **PROCESSING** | Transaction | Atomically **claimed** for dispatch (only one cluster node wins the row); also where an ambiguous ZIPIT parks awaiting reconciliation | COMPLETED, ERROR |
| **PENDING_BULK_DEBIT** | Both | Awaiting the basket debit | BULK_DEBIT_APPROVED, COMPLETED ("001"), PROCESSING_BULK_DEBIT *(batch)* |
| **PROCESSING_BULK_DEBIT** | **Batch only** | A node has atomically claimed the batch for bulk debit | BULK_DEBIT_APPROVED, BULK_DEBIT_FAILED, ERROR |
| **BULK_DEBIT_APPROVED** | Both | Basket debited; children now dispatch individually | PROCESSING, COMPLETED, ERROR |
| **BULK_DEBIT_FAILED** | **Batch only** | The basket debit failed. Children go **COMPLETED / "001"**, never here | Terminal |
| **COMPLETED** | Both | **Finished — not necessarily paid.** Response code `"000"` = the money moved; any other code is a decline | Terminal |
| **REJECTED** | Both | Approver(s) rejected | Terminal |
| **CANCELLED** | Both | Initiator withdrew before full approval | Terminal |
| **ERROR** | Both | Definitive processing failure (incl. a ZIPIT decline) | Terminal |
| **ABORTED** | SAF | Reversal abandoned — manual intervention required (all bulk-debit reversals land here) | Terminal |
| **EXPIRED** | Both | Never actioned within its window | Terminal |
| **APPROVED** | — | Legacy value; the live flows use AUTH_APPROVED | — |
| **SCHEDULED** | Standing order | Awaiting its next run; emits an INITIATED transaction per occurrence | INITIATED |
| **SUBMITTED** | Batch | CSV accepted, children not yet created | PENDING_VERIFICATION, INITIATED |
| **PENDING_VERIFICATION** | Both | Awaiting beneficiary and/or source-account verification | INITIATED, COMPLETED (failed verification) |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/TranStatus.java`

When a value is added here, `TranStatusTest`'s terminal/intermediate partitioning fails on purpose — it forces the author to decide which bucket the new state belongs to.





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

    // 4. Feature gates (ZIPIT / TELEGRAPHIC rollout flags + ZIPIT bank-source-only rule)
    validateZipitSource(transaction, accountType);
    validateTelegraphicTransferEnabled(transaction);

    // 5. Validate transaction details — fully implemented (see below)
    validateTransaction(transaction);

    // 6. Persist transaction (stamping the initiator's department as groupId)
    transaction = post(transaction);

    // 7. Create QueuedAction for approval workflow
    var queuedAction = QueuedAction.builder()
        .action(Action.TRANSACTION)
        .status(ActionStatus.PENDING)
        .createdBy(WebUtil.getUserId())
        .resourceId(transaction.getId())
        .clientId(WebUtil.getParticipantId())
        .build();

    // 8. Initiate approval — AMOUNT-AWARE overload. The amount + currency are what let a
    //    TIERED participant route the action to the right authority level; passing the
    //    no-arg overload would leave every transaction unroutable (and dead on submit).
    var actionResponse = authorizationService.initiateAction(
            queuedAction, transaction.getAmount(), transaction.getCurrency());

    if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {

        transaction.setStatus(TranStatus.INITIATED);

        // Audited here — BEFORE the SIMPLE-auth path dives straight into approval + dispatch,
        // or a same-breath auto-approval is recorded as approved and completed with no record
        // of anyone ever having asked for it.
        auditEventPublisher.publishSuccess(AuditAction.TRANSACTION_INITIATED, ...);

        // 9a. SIMPLE auth — approve and process immediately
        if (AuthType.SIMPLE == participant.getAuthType()) {
            return authorizationService.initiateActionApproval(queuedAction);
        }

        // 9b. Otherwise park it pending authorization ("003") and notify approvers.
        //     Back-office-initiated work scopes the recipients to the initiator's department
        //     when segregation is on, so notify and approve agree.
        transaction.setResponseCode(ResponseCodes.TRAN_PENDING_AUTHORIZATION);   // "003"
        put(transaction);
        notificationService.sendEmail(approverEmails, subject, content, true);
        return success("...pending authorization from another user.");
    }

    // Initiation refused (e.g. TIERED could not route the amount) — the resource must not be
    // left as an orphan with no queued action.
    transaction.setStatus(TranStatus.ERROR);
    put(transaction);
    return actionResponse;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java` (`initiate`)

### Transaction Validation

`validateTransaction()` is **fully implemented** and enforces:

- **Amount** — must be greater than zero.
- **Utility PAYMENT band** — `$0.50`–`$500.00`, **ZIMRA-exempt** (ZIMRA tax payments are unbounded).
- **Source account branch** — validated against the known branch codes.
- **Telegraphic transfer** — the full structured ruleset (`validateTelegraphicTransfer`): beneficiary
  name / account / bank; **SWIFT code regex** (8 or 11 chars); **IBAN mod-97 checksum** when the account
  is IBAN-shaped (plain account numbers pass through untouched); the full structured address (country,
  town, street, building name, suburb); purpose of payment; charge type; a supported destination
  currency; a recognised purpose code; a distinct intermediary bank when one is declared; and **at least
  one supporting document**. Payment-basis rules are covered in the
  [Telegraphic Transfer](#telegraphic-transfer-international-wire) section.

`validateBeneficiaryBank()` runs straight after it, for **RTGS and ZIPIT only**:

- **Receiving bank** — `beneficiaryBankId` must be the **BIN of a bank on the list for that rail**
  (`AuthProfileService.getBanksByTranType`): the RTGS list for an RTGS, the ZIPIT list for a ZIPIT. A
  missing BIN, an unknown one, or a bank that only takes the other rail is refused before anything is
  saved. The transfer screens only offer listed banks, so this is the belt for a request that did not
  come from them. `TransactionMapper` still only **enriches** (it copies the SWIFT code across when the
  BIN matches); it used to be the only place the bank was looked at, and a BIN that matched nothing went
  through — the customer was debited, and an RTGS notification left with no SWIFT code on it.





### Step 3: Approval Workflow Integration

After initiation, transactions enter the approval workflow based on the participant's `AuthType`:

| Auth Type | Approval Requirement | Auto-Processing |
|-----------|---------------------|-----------------|
| **SIMPLE** | None - auto-approved | Yes |
| **BASIC** | One approver required | No |
| **EXTENDED** | Two approvers required | No |
| **TIERED** | Quorum at the authority level the **amount** routes to (1-5 levels) | No |

The approval process is handled by the `AuthorizationService` (see [Approval Workflow](approval-workflow.md)
for details). TIERED is why `initiate()` calls the amount-aware `initiateAction(...)` overload — the
required level is derived from the amount + currency at initiation.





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

After the approver provides their 2FA token, `processApproval` **delegates to `ApprovalDelegator`** —
the shared approval skeleton every approvable resource routes through. The service supplies only its
variance, through `Hooks`:

```java
// NOT_SUPPORTED — deliberately runs with NO wrapping transaction. authorizeAction commits and
// releases the QueuedAction row lock in milliseconds instead of holding it across the core-banking
// HTTP call, and the approved() hook's PROCESSING claim commits BEFORE the external dispatch.
// The cost: the approval event and the resource update are no longer one atomic unit — a crash
// between them PARKS the row for back-office reconciliation. That is the intended trade: better a
// parked row than a rolled-back record of money that actually moved.
@Override
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public Transaction processApproval(ActionApprovalRequest request) {
    return approvalDelegator.process(request, new ApprovalFlowHooks());
}

private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<Transaction, Transaction> {

    // A batch-ENTRY decision carries the parent batch id (resourceId) AND the child transaction
    // id (resourceEntryId); the action itself resolves to the parent batch.
    public Optional<Transaction> loadResource(QueuedAction action, ActionApprovalRequest request) { ... }

    // Eligible resting states — INITIATED or PARTIALLY_APPROVED. (NOT "PENDING": a PENDING
    // transaction is an un-submitted draft, not something awaiting a decision.)
    public boolean isEligible(Transaction transaction) {
        return transaction.getStatus() == TranStatus.INITIATED
                || transaction.getStatus() == TranStatus.PARTIALLY_APPROVED;
    }

    public Transaction approved(...)          { /* record approver → processApprovedTransaction */ }
    public Transaction partiallyApproved(...) { /* record approver → status PARTIALLY_APPROVED */ }
    public Transaction rejected(...)          { /* status REJECTED + notify the initiator */ }
}
```

The delegator fixes the ORDER — `resolve action → load resource → eligibility gate → authorizeAction →
dispatch on 00 / 01 / 02` — and **audits the approval decision centrally**, before the hook runs. A
service must NEVER publish its own approve/verify/reject event; it would be double-recorded.

**Location:** `service/impl/TransactionServiceImpl.java` (`processApproval`, `ApprovalFlowHooks`) ·
`service/impl/ApprovalDelegator.java`





## Transaction Processing (Execution)

Once approved, transactions are processed to execute the actual money movement.

### Processing Approved Transactions

```java
@Transactional(propagation = Propagation.NOT_SUPPORTED)   // don't hold a DB connection across the Feign call
public Transaction processApprovedTransaction(Transaction transaction) {

    // 0. TELEGRAPHIC SHORT-CIRCUITS. It NEVER reaches core banking — the wire is executed by hand by
    //    International Banking after their own review. Client approval hands the request to the
    //    back-office review queue and stops. The AUTH_APPROVED write and the review-open must be ONE
    //    transaction (this path has no wrapping one): a crash between them would leave a wire the
    //    client believes is submitted that never reached the IB queue, with nothing to reconcile it.
    if (TELEGRAPHIC == transaction.getExtendedType()) {
        transaction.setStatus(AUTH_APPROVED);
        transaction.setResponseCode(ResponseCodes.TRAN_PENDING_BACK_OFFICE_PROCESSING);   // "003"
        transactionTemplate.executeWithoutResult(status -> {
            put(transaction);
            reviewService.openReview(ReviewResourceType.TELEGRAPHIC_TRANSFER, ...);
        });
        notifyBackOfficeOfTelegraphicTransfer(...);   // after the commit — a mail outage must not roll it back
        return transaction;
    }

    // 1. Resolve the outgoing reference ONCE, up front — getReference() mints a FRESH STAN on every
    //    call. See the OUTGOING REFERENCE RULE below: only an INTERNAL bulk child may reuse the
    //    basket's debit reference; everything outbound mints its own.
    final String outgoingReference = (BULK && batchId != null && INTERNAL == extendedType)
            ? transaction.getDebitReference()
            : getReference(transaction);

    // 2. CLAIM the row as PROCESSING — and this put() COMMITS BEFORE the dispatch. The row is visibly
    //    in-flight, the approval/cancellation eligibility gates shut, and a crash mid-call parks the
    //    row in PROCESSING for back office rather than erasing all evidence of a transfer that may
    //    have happened.
    transaction.setStatus(TranStatus.PROCESSING);
    final Transaction tran = put(transaction);

    try {
        var tranRequest = TransactionDto.builder()...build();   // + IMTT waiver, beneficiary-on-statement,
                                                               //   UTILITY fields, ZIPIT sender/bank fields
        var tranResponse = processRequest(tranRequest, Optional.of(tran));

        // 3. ZIPIT is settled asynchronously by zimswitch-integration, so its RESPONSE CODE — not a
        //    blanket COMPLETED — decides the status. Every other type keeps COMPLETED (which, again,
        //    means FINISHED: a decline lands COMPLETED with a non-"000" code).
        tran.setStatus(ZIPIT == tran.getExtendedType()
                ? resolveZipitStatus(tranResponse.getResponseCode())
                : TranStatus.COMPLETED);
        tran.setResponseCode(tranResponse.getResponseCode());
        tran.setUpstreamReference(tranResponse.getUpstreamReference());

        if (isSuccessful(tranResponse)) {                       // i.e. code == "000"
            tran.setNotificationStatus(RTGS == tran.getExtendedType() && rtgsNotificationsEnabled
                    ? NotificationStatus.PENDING              // → Trustlink SWIFT notification job
                    : NotificationStatus.NOT_REQUIRED);
            sendTransactionConfirmation(tran);                 // customer receipt + PDF
        }

    } catch (Exception e) {
        // A ZIPIT read timeout MAY have reached the switch (money may have moved) → park PROCESSING
        // for the reconciliation poller. A connection never established → definitively failed.
        if (ZIPIT == tran.getExtendedType() && mayHaveReachedZimSwitch(e)) {
            tran.setStatus(TranStatus.PROCESSING);
        } else if (awaitingAnswer && SingleLegOutcome.appliesTo(tran) && mayHaveLeft(e)) {
            // An internal, own-account or RTGS transfer the upstream was handed and never answered: HELD
            // (PROCESSING + "009") for back office — see "Held single-request transfers". A held utility
            // payment takes the same shape, by its own rule.
            tran.setStatus(TranStatus.PROCESSING);
            tran.setResponseCode("009");
        } else {
            tran.setStatus(TranStatus.ERROR);
            tran.setResponseCode(ResponseCodes.TRAN_PROCESSING_ERROR);   // "006" — NOT "96", NOT "096"
        }
    } finally {
        tran.setProcessed(LocalDateTime.now());
        put(tran);
        recordTransactionOutcome(tran);   // the ONE place a dispatch's outcome is audited
    }

    return tran;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`processApprovedTransaction`)

`recordTransactionOutcome` decides SUCCESS vs FAILURE on the **response code**, not the status — a
COMPLETED row with a declined code is audited as `TRANSACTION_FAILED`. PROCESSING is deliberately not
recorded as an outcome; a parked ZIPIT gets its record later, from the reconciliation path.

A payment that fails AFTER it has taken money — the first leg of a bank-to-wallet or wallet-to-bank
transfer, a batch entry's share of its basket's debit — gets further records against the same payment
saying what becomes of that money: `TRANSACTION_REFUND_QUEUED`, then `_COMPLETED` or `_FAILED`, or
`TRANSACTION_REFUND_NOT_AUTOMATIC` when nothing gives it back without a person. They are built by
`audit/RefundAudit` and published where the decision is made — see
[audit-trail.md](../guides/audit-trail.md#refund-records).





### Request Routing Logic

The `processRequest()` method routes transactions to the appropriate external system:

```java
public TransactionDto processRequest(TransactionDto request, Optional<Transaction> persistedTran) {
    request.setChannel(Channel.WEB);

    switch (request.getTransactionType()) {
        case TRANSFER -> {
            if (ExtendedTypeDto.RTGS == request.getExtendedType()) {
                // Wallet source: debit wallet into the wallet-to-RTGS suspense
                if (isWalletTransaction(sourceAccount, currency)) {
                    request.setTransactionType(TransactionTypeDto.PAYMENT);
                    request.setDestinationAccount(walletToRtgsSuspense);
                    return walletClient.postTransaction(request);
                }

                // A BULK RTGS child SKIPS THE BANK DEBIT ENTIRELY. The basket total was already
                // debited into the RTGS suspense, so posting the child to bankers-realm would debit
                // the customer a SECOND time. RTGS's bank leg IS only the debit — the credit to the
                // other bank is a per-child Trustlink NOTIFICATION (processPendingSwiftMessages).
                // So report success and let the child fall through to that notification.
                if (BULK && hasBatchId) {
                    persistedTran.setDebitResponseCode("000");
                    TransactionUtil.setResponse(request, "000", "Bulk debit approved");
                    return request;                       // ← no upstream call at all
                }

            } else if (ExtendedTypeDto.INTERNAL == request.getExtendedType()) {
                if (isWalletTransaction(sourceAccount, currency)) {
                    request.setTransactionType(TransactionTypeDto.PAYMENT);
                    return walletClient.postTransaction(request);
                }
                // Bulk child: paid out of the bulk disbursement pool the basket debit funded
                if (BULK && hasBatchId) {
                    request.setExtendedType(ExtendedTypeDto.BULK_DISBURSEMENT);
                    return bankClient.postTransaction(request);
                }

            } else if (ExtendedTypeDto.ZIPIT == request.getExtendedType()) {
                // ALWAYS zimswitch, NEVER bankClient. zimswitch-integration orchestrates BOTH legs
                // and owns all reversals — online-banking stays thin, exactly like RTGS.
                return zimSwitchClient.postTransaction(request);

            } else if (ExtendedTypeDto.BANK_TO_WALLET == request.getExtendedType()) {
                return processBankToWallet(request, persistedTran);

            } else if (ExtendedTypeDto.WALLET_TO_BANK == request.getExtendedType()) {
                return processWalletToBank(request, persistedTran);
            }
        }
        case UTILITY -> {
            return utilityAggregatorClient.postTransaction(request);
        }
    }

    // Default: core banking
    return bankClient.postTransaction(request);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`processRequest`)

| Route | Client |
|-------|--------|
| `TRANSFER` + `ZIPIT` (any source) | `zimSwitchClient` — **never** `bankClient` |
| `TRANSFER` + `RTGS`, BULK child | **no upstream call** — already funded; credit is a Trustlink notification |
| `TRANSFER` + `INTERNAL`, BULK child | `bankClient` as `BULK_DISBURSEMENT` |
| Any wallet-sourced transfer | `walletClient` (Veengu) |
| `UTILITY` | `utilityAggregatorClient` |
| Everything else | `bankClient` (BankersRealm) |

> **`postZipitBulkDebit` deliberately bypasses `processRequest`.** The basket debit for a ZIPIT batch is a
> *bank-side* movement (customer → ZimSwitch suspense GL) and must reach **bankers-realm**. `processRequest`
> routes every ZIPIT to zimswitch — correct for a child send, wrong for the basket debit — so the bulk-debit
> job calls `postZipitBulkDebit`, which posts straight to `bankClient`.




## Outgoing Reference Rule

> ⛔ **A basket's children may share the ONE bulk-debit reference ONLY for INTERNAL.** Anything sent
> upstream to **another bank** — **RTGS and ZIPIT** — MUST carry its **own** reference.

Every downstream keys its duplicate detection off the reference *we* send. So a shared reference on an
outbound basket makes the second and every later child look like a **retry of the first** — and **only
ONE beneficiary in the whole basket is ever paid**. The rest are silently deduplicated away.

This is enforced in `processApprovedTransaction`, where the outgoing reference is resolved **once**, up
front (`getReference()` mints a fresh STAN on every call, so it must not be re-derived later):

```java
final String outgoingReference =
        (DebitMode.BULK == transaction.getDebitMode() && transaction.getBatchId() != null
                && ExtendedType.INTERNAL == transaction.getExtendedType())
                ? transaction.getDebitReference()      // INTERNAL only — the movement stays in-house
                : getReference(transaction);           // RTGS / ZIPIT / everything else — mint our own
```

The basket and its children are never disconnected despite the distinct references: the basket debit is
carried on each child as `debitReference` (and, on a ZIPIT send, as `additionalUpstreamReference`), and
recon's daily extract emits **both**.

Persisting the reference **before** the dispatch also matters for ZIPIT: the reconciliation poller
enquires zimswitch by this exact value, so a send that times out — the very case the poller exists for —
must not be left with a null reference that could never be settled.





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

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`processBankToWallet`)

A failed credit leg here is picked up by the SAF mechanism: the failed-transactions job creates a
`DEBIT_REVERSAL` for an INDIVIDUAL bank-to-wallet transfer whose credit response code is in
`reverseDebitOnlyResponseCodes`.





#### Wallet-to-Bank Transfer

```java
private TransactionDto processWalletToBank(TransactionDto dto, Optional<Transaction> persistedTran) {
    var transaction = persistedTran.get();

    try {
        // LEG 1: Debit the wallet — a WITHDRAWAL booked against the wallet-to-bank participant.
        // (There is NO "wallet-to-bank suspense" account: the participant id is what routes it.)
        var debitRequest = SerializationUtils.clone(dto);
        debitRequest.setTransactionType(TransactionTypeDto.WITHDRAWAL);
        debitRequest.setParticipantId(serviceConfig.getWalletToBankParticipantId());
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
        if (!isSuccessful(creditResponse)) {
            // refundsWalletDebit: switched on, not a bulk line, and the bank's answer is a listed one
            if (refundsWalletDebit(transaction, creditResponse.getResponseCode())) {
                queueWalletDebitRefund(transaction);      // DEBIT_REVERSAL, PENDING
            } else {
                // ERROR + audit record: OWED if the bank's answer is a listed one, otherwise "check the bank's records"
                walletRefundAfterARefusal(transaction, creditResponse.getResponseCode());
            }
        }
        return creditResponse;

    } finally {
        put(transaction);  // Always save transaction state
    }
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`processWalletToBank`)

**The wallet debit's give-back.** A wallet-to-bank whose wallet was debited and whose bank credit did not
happen used to end there — failed, the wallet still debited, the refund back office's to make by hand, and
after an outright refusal by the bank nothing even said one was owed. It now queues a `DEBIT_REVERSAL` that
`processPendingReversals` posts to the **wallet platform**, in all three places that outcome is established:

| Where the failed credit is established | Refunded automatically when |
|---|---|
| Dispatch (`processWalletToBank`): the bank answers the credit with a refusal | the bank's answer is listed in `reverse-wallet-debit-response-codes` |
| The credit resumed after a confirmed wallet debit (`creditHeldWalletToBank`): the bank refuses it | the bank's answer is listed |
| Back office's "the bank account was not credited" on a claimed credit (`settleClaimedBankCredit`) | always — an officer attested it, there is no bank answer to weigh |

All three are decided in ONE place, `refundsWalletDebit`, and all three need
`service-config.wallet-debit-reversal-enabled`, which **ships OFF**: the wallet platform has to accept a
`REVERSAL` of the withdrawal first (see [integrations.md](../guides/integrations.md)). Off, nothing is
refunded: each case is logged at ERROR and put on the payment's audit trail — as OWED where the credit is known
not to have happened (the bank's answer is a listed one, or back office established it), and as something to
CHECK after any other answer (`walletRefundAfterARefusal`). A reply with no response code to the resumed credit
is no answer at all: the line stays claimed for back office (until 2026-12-01 it was read as a refusal, and
with the switch on it refunded the wallet).

- ⚠️ **List only answers that mean "definitely not credited".** An unlisted answer refunds nothing, on
  purpose: after an ambiguous one (`096`, a `009` of the bank's own) the credit may still have landed, and a
  refund on top of it pays the customer twice. The list ships empty.
- ⛔ **A bulk line is never refunded automatically** — its reference is the whole basket's, so a reversal by
  reference cannot name one line. It stays back office's, as a bulk bank debit does.
- The dispatch case queues its row **as the refusal is known**, not through `getFailedTransactions`: that
  sweep looks back two hours from when a transfer was *captured*, and one approved later than that is never
  found. The other two write the row in the **same transaction** as the outcome, as
  `settleHeldBankToWallet` does.
- **The bank-to-wallet mirror does the same.** When the wallet platform declines the credit of a transfer
  debited on its own, `giveBackDeclinedBankToWallet` queues the bank debit's `DEBIT_REVERSAL` at the dispatch,
  on the sweep's own rule (`reverse-debit-only-response-codes`, never a bulk line) and before the answer is
  saved, so the sweep cannot write a second row. It used to be left to the sweep alone, which is how a
  transfer approved more than two hours after capture was debited, declined and never refunded. An answer
  that is not listed queues nothing and logs at ERROR that the wallet platform's records must be checked —
  not that a refund is owed: after an unlisted answer the credit may still land. `009` is never a refusal,
  whatever the list says — the line is held; the dispatch, `processFailedTransactions` and (for a payment
  that ends up paid) `processPendingReversals` each refuse it on their own. Transfers the sweep missed before
  this are listed by `docs/db/declined-bank-to-wallet-without-reversal.sql`.
- The transfer still ends `COMPLETED` with the failing code. The refund is a separate movement; when the wallet
  platform approves it the transaction is marked `debitReversed`.

#### A second leg that was never sent — the first leg is given back

The first leg answered `000` (or the basket's debit paid for the entry) and the second leg was then never
handed to its upstream: the request provably never left this service (`WalletLegOutcome.mayHaveLeft` false —
`UnknownHostException`, which is also how "no instance" surfaces, `ConnectException`, `NoRouteToHostException`),
or something of our own failed between the two legs (saving the debit, building the credit request). The
transfer ends `COMPLETED` `006`, as it always did — but it used to end there with the money gone: no reversal
row (the failed-transactions job cannot act on a credit code that is NULL), and one log line that did not
name the transfer. `processBankToWallet` / `processWalletToBank` now track `moneyTaken` and `creditHandedOver`,
and their outer catch gives the first leg back when the first is true and the second is not:

- `giveBackUnsentBankToWallet` — the bank debit's `DEBIT_REVERSAL` for a transfer debited on its own; the
  entry's own refund for a batch entry while `bulk-entry-refund-enabled` is on; otherwise an ERROR and an
  audit record naming the entry as owed — or, while `NeverLeftProof` does not hold, as something to check.
- `giveBackUnsentWalletToBank` — the wallet debit's reversal by `refundsWalletDebit` with no bank answer to
  judge (so: `wallet-debit-reversal-enabled` on, never a batch line); otherwise `walletRefundIsBackOffices`
  (owed) — or, while `NeverLeftProof` does not hold, a record that says to check the bank's records.

No answer list is read, because no answer exists: that the leg was never sent is the proof. Kill switch
`service-config.unsent-second-leg-give-back-enabled` (ships **ON**); off, nothing is queued and the refund owed
is logged.

⚠️ **The proof holds only while a request is sent once** (`config/NeverLeftProof`, `givesUnsentSecondLegBack`).
`mayHaveLeft` reads the LAST failure; with a retry underneath, an attempt that reached the upstream and timed
out, followed by one that could not connect, looks exactly the same. `NeverLeftProof` checks at start-up that
nothing gives a POST to a money rail a second attempt (load-balancer `retry-on-all-operations`, a Feign
`retryer` in the settings or as either client's bean, another Feign HTTP client on the classpath) and fails
closed: if anything does, or cannot be read, nothing is given back and the log says why.

⚠️ This is the opposite case to a hold. A second leg that **was** sent and not answered may have been carried
out, so it is held (below) and nothing is given back until someone settles it. **A reply with no response code
is that case too** (`answered`): an empty body, or any body without a code — `TransactionDto` ignores unknown
fields, so a gateway's own error page parses into one. It applies to all four wallet-crossing calls and to the
single request of an internal, own-account or RTGS transfer. It used to end such a transfer with no code at
all, and — on a wallet-to-bank's bank credit, where "no code" is also how back office's own verdict is passed to
`refundsWalletDebit` — give the wallet debit back although the bank may have credited the account.

#### Held wallet legs — an unknown outcome is neither paid nor failed

When the wallet leg answers "still being processed" (`009`) or our call times out after the request may have
left, the transfer is **held**: status `PROCESSING`, response code `009`, type `BANK_TO_WALLET` or
`WALLET_TO_BANK` — the ONE predicate `WalletLegOutcome.isHeld` (JPQL twin `TransactionRepository.HELD_WALLET_LINE`).
Nothing reads a held line as failed: the refund job, the batch settle sweep, the Failed Payments file and a
standing-order retry all skip it, and it keeps its batch open. It is in one of four states, and leaves each
through `settleHeldWalletLeg`'s guarded UPDATEs (never `put()`):

| State (`HeldWalletState`) | Open question | PAID | DECLINED |
|---|---|---|---|
| `BANK_DEBIT_UNCONFIRMED` (bank-to-wallet, debit code `009` — our own mark, the wallet credit NOT sent) | did the bank debit land? | record the debit (`000`) and send the wallet credit ONCE. Its answer ends the line as a dispatch's would: `000` → `COMPLETED 000`; a refusal → `COMPLETED` with the wallet's code, plus the bank debit's reversal row when that code is in `reverse-debit-only-response-codes`; `009`, no code or no answer → still held, now in the next state | `COMPLETED 006`, nothing moved, nothing refunded |
| `WALLET_CREDIT_UNCONFIRMED` (bank-to-wallet) | did the wallet credit land? | `COMPLETED 000` | `COMPLETED 006` + the bank debit's reversal row in the same transaction (a bulk line's is `ABORTED`, refunded by hand) |
| `WALLET_DEBIT_UNCONFIRMED` (wallet-to-bank, credit code null) | did the wallet debit land? | claim the bank credit (credit code `009`), send it ONCE; its answer settles the line | `COMPLETED 006`, nothing moved |
| `BANK_CREDIT_UNCONFIRMED` (wallet-to-bank, credit code `009`) | did the bank credit land? | `COMPLETED 000` (the bank is not called) | `COMPLETED 006`, and the wallet debit's reversal row in the same transaction when the give-back is switched on; otherwise (and for a bulk line) the customer is owed a manual refund |

The verdict comes from the enquiry job (ships OFF; only lines carrying the wallet's consent id, and never a
state whose open question is the BANK's — the first and the last) or from back office on **Unconfirmed Payments** (`/back-office/transactions/wallet-outcomes`,
`WALLET_OUTCOME_PROCESS`), which settles every state and demands the officer's attestation — but not a line
the enquiry job is still checking (shown "Checking automatically"), and not one whose state moved after the
officer opened it. A wallet-to-bank whose bank credit timed out at dispatch, after the wallet was debited, is
held straight into `BANK_CREDIT_UNCONFIRMED`. A bank-to-wallet whose bank DEBIT timed out is held into
`BANK_DEBIT_UNCONFIRMED` — before, it ended `COMPLETED 006` and a debit the bank had taken was never given
back (the refund job needs debit code `000`); that is still what happens while
`unanswered-transfer-hold-enabled` is off. A held line appears
in the daily recon extract as `PROCESSING` on the day it was sent and again, with its final code, on the day it
is settled.

### Held utility payments

A utility payment (`TranType.UTILITY`, posted to utility-aggregator) answered `009` — the provider has not
confirmed it AFTER the customer was debited — or `096` (the aggregator does not know; stored as `009`), or whose
call timed out after it may have left (`mayHaveLeft`) is
**held**: `PROCESSING` + `009` (`UtilityPaymentOutcome.isHeld`, JPQL twin `HELD_UTILITY_PAYMENT`). A call that
provably never left is still an ordinary `ERROR` `006`. On the `009` reply the aggregator's reference is the
DEBIT's, so it goes to `debitReference`; `upstreamReference` is the provider's receipt and is written only by a
`000`. The customer is told the payment is being confirmed and not to pay again.

`reconcileHeldUtilityPayments` (ships ON) asks the aggregator — `ENQUIRY / TRANSACTION / originalReference`,
never a re-post — and `UtilityPaymentVerdict.of` maps the OUTER code:

| Enquiry answer | Outcome |
|---|---|
| `000` | `COMPLETED 000`, receipt written (never blanked), audited, confirmation email — as a first-time success |
| `009`, the retired `004`, no code, no answer, call threw | still held — ask again next interval |
| `025` | `ERROR 025` with the house failure wording — never recorded, nothing debited |
| `096` | the aggregator's stored "outcome unknown": the attempt count is raised so ONE enquiry remains; a second `096` reaches the cap |
| any other code | `COMPLETED` with that code and the aggregator's description (a decline) |

Past the cap (≈ 36 h) the payment is logged once at ERROR and waits on **Unconfirmed Payments**, state
`UTILITY_PAYMENT_UNCONFIRMED`: PAID → `COMPLETED 000`, DECLINED → `COMPLETED 006`; the aggregator is never
called. Back office cannot settle it while the enquiry is still checking it.

### Held single-request transfers

An internal, own-account or RTGS transfer is ONE request — to bankers-realm, or to the wallet platform when it
is paid from a wallet. When that request may have been carried out (`SingleLegOutcome.mayHaveExecuted`) and no
answer came back, the transfer is
**held**: `PROCESSING` + `009`, stamped `processed` (`SingleLegOutcome.isHeld`, JPQL twin `HELD_SINGLE_LEG`).
Before, it ended `ERROR 006` whatever the bank had done — which let a customer send it again, a re-uploaded
Failed Payments file pay a beneficiary twice, and a standing order retry a payment that had gone through.

Three things are deliberately NOT held: a request that provably never left (still `ERROR 006`); anything that
fails before the request is handed to the upstream (the dispatch tracks this in `awaitingAnswer`); and the bank
ANSWERING `009`, which ends the transfer `COMPLETED 009` as ever. A reply with nothing in it is no answer, and
is held.

"Provably never left" is wider here than `mayHaveLeft` makes it for the wallet, utility and ZIPIT holds, because
those have an enquiry to clear a transfer that was held for nothing and this has only a person.
`mayHaveExecuted` also rules out a connection that TIMED OUT being opened (a dead instance still in the
registry) and the load balancer's own `503` for a service with no instance to call — what a restart of
bankers-realm looks like from here. An error reply from the upstream itself, 5xx or 4xx, stays ambiguous: it
received the request.

Nothing asks the upstream afterwards — the bank is never enquired, and a re-send is a second payment — so there
is no job. The transfer waits on **Unconfirmed Payments**, state `BANK_TRANSFER_UNCONFIRMED` or
`WALLET_TRANSFER_UNCONFIRMED` (by where it was sent), and back office settles it with one guarded UPDATE
(`settleHeldSingleLeg`):

| Verdict | Outcome |
|---|---|
| PAID | `COMPLETED 000`, audited, confirmation email — as a first-time success. An RTGS gets `notificationStatus` `PENDING` (when RTGS notifications are on), so its Trustlink notice goes out with the next run |
| DECLINED | `COMPLETED 006` with the house failure wording — the request was never carried out, so nothing moved and nothing is refunded |

A held batch child keeps its batch open, is not in the Failed Payments file and is left alone by
`settleAnsweredProcessingChildren`. A BULK child settled DECLINED was still paid for by its basket's debit, so
the screen says its refund is owed by hand and the audit record carries `owedManualRefund`. A standing order
advances past a held occurrence without retrying it; if that occurrence is later settled DECLINED nothing pays
it again — the screen says so, the audit record carries `standingOrderId`, and an ERROR is logged.

**Still open** (none of them new): the wallet platform ANSWERING `009` to a wallet-to-wallet transfer or a
wallet-paid RTGS ends it `COMPLETED 009` — only silence is held on a single request; a basket's ONE bulk debit
whose reply is lost still ends the batch `BULK_DEBIT_FAILED`; and the bank is never enquired, so nothing here
settles by itself.

#### Two rules for every hand settle

1. **A verdict answers the question the officer was shown, and only that one.** `settle` reads the line again
   and applies a by-hand verdict only if the line is still in the state it was given for (`answeredFor`).
   Otherwise a "not debited" that arrives after a colleague or the enquiry confirmed that debit would be read
   as "not credited" for the second leg now in flight — and refund a debit whose credit is on its way.
2. **"It did not go through" waits.** A DECLINED verdict is refused until
   `service-config.held-decline-grace-seconds` (180) have passed since the line's `updated` stamp, which the
   dispatch writes when it holds a payment and every claim writes as it sends a second leg. A line is on the
   queue while that second leg is in the air, and an upstream we stopped waiting for may not have finished;
   absence then proves nothing. PAID is an observation and never waits.

⚠️ Every unanswered transfer is one row for a person to settle, so a spell of bank read timeouts can put many
on the queue. `service-config.unanswered-transfer-hold-enabled: false` is the kill switch: new unanswered
transfers then fail at once, as before; whatever is already held stays held, and stays settleable.





## ZIPIT Settlement and Reconciliation

ZIPIT is the only transfer type that settles **asynchronously**. zimswitch-integration orchestrates both
legs and owns all reversals, so online-banking's job is to map the outcome honestly — and, crucially, to
keep saying "I don't know" while it genuinely does not know.

### Mapping the send response — `resolveZipitStatus`

| Response code | Status | Why |
|---------------|--------|-----|
| `000` | **COMPLETED** | Both legs settled |
| `009` · `096` · `094` · *missing* | **PROCESSING** | **Genuinely ambiguous** — still processing / system error / duplicate reference / no code at all. Money may already have moved |
| **everything else** — incl. `006` and declines like `051` (insufficient funds) | **ERROR** | A **definitive** failure. zimswitch owns the reversal on `006`; on a pass-through decline no money moved |

Only ambiguity stays PROCESSING. Marking a definitive decline PROCESSING left it badge-less and
permanently "in flight" in the UI; marking an ambiguous outcome ERROR would declare a live transfer dead.

### Mapping a transport failure — `mayHaveReachedZimSwitch`

Feign wraps both "never connected" and "connected, then no reply" in the same `RetryableException`, but
they are **opposite outcomes for the customer**:

- **Read timeout** → the request MAY have arrived and zimswitch may have paid → **PROCESSING**, settle by ENQUIRY.
- **Connection never established** (`UnknownHostException`, `ConnectException`, `NoRouteToHostException` — no
  instance registered, unknown host, refused) → the request never left this service, nothing is in flight →
  **ERROR**.

Defaults to *ambiguous* for any cause it does not recognise: wrongly parking a dead transfer is
recoverable; wrongly declaring a live one failed is not.

### The reconciliation poller

`TransactionProcessor.reconcileProcessingZipitTransactions` (fixedDelay 60s, guarded by a cluster-wide
Hazelcast lock so only one node enquires per cycle) picks up PROCESSING ZIPIT rows older than the grace
window (`zipitReconciliationGraceMinutes`, default **2 min**), oldest first, and settles each via
`reconcileZipitTransaction`.

> **ENQUIRY is never a resend.** It is read-only and safe to repeat. **NEVER blind-retry a ZIPIT** — a
> resend duplicates, and comes back `094`.

| ENQUIRY result | Outcome |
|----------------|---------|
| `000` | COMPLETED — captures the switch RRN (the only handle treasury has on this leg, and a send that timed out never got one), audits the outcome, sends the customer receipt |
| `006` | ERROR — failed |
| `025` (`ResponseCodes.TRAN_ORIGINAL_NOT_FOUND`) | ERROR, code `025` — zimswitch has no record of the reference, so the send never reached it: **safe** to fail. Rows failed this way before the switch moved from `004` keep `004` and still read failed |
| `009` / `096` / any other code, `004` included | Still in flight. Stay PROCESSING, **count the attempt**, re-check next cycle |

⚠️ Deploy zimswitch-integration's `025` change first or together with this: against a zimswitch that still
answers `004`, a never-received send polls to the attempt cap and is parked instead of failing.

### The attempt cap — why it exists

Each unresolved enquiry bumps `reconciliationAttempts`, and the poller's query **filters on that count**:

- Past `zipitReconciliationEscalationHours` (default **24h**), back office gets a **throttled** loud log
  (every Nth enquiry, roughly hourly) — one stuck transfer must not bury the log for the two days it
  takes to reach the cap.
- At `zipitReconciliationMaxAttempts` (default **1440**, ≈48h), the row is **PARKED**: it logs once,
  loudly, and is **never polled again**. It **stays PROCESSING, because that is the truth** — only back
  office can settle it by hand against the switch.

Without the cap, a row zimswitch answers `009` for *forever* (e.g. a DEBIT_FAILED row) sits at the head
of the **oldest-first, page-limited** queue and eventually **starves newer sends** out of the poller
entirely.

**Location:** `TransactionServiceImpl` (`resolveZipitStatus`, `mayHaveReachedZimSwitch`,
`reconcileZipitTransaction`) · `jobs/TransactionProcessor` (`reconcileProcessingZipitTransactions`)




## Telegraphic Transfer (International Wire)

A telegraphic transfer is an outbound international SWIFT wire. **It never touches core banking from this
service.** Client approval does not move money — it hands the request to International Banking, who
execute the wire **by hand** after their own review.

On approval, `processApprovedTransaction` short-circuits before any dispatch and, **in ONE transaction**:

1. sets the transaction to **`AUTH_APPROVED`** with response code **`"003"`**
   (`TRAN_PENDING_BACK_OFFICE_PROCESSING` — same wire value as "pending authorization", named distinctly
   so the call site reads as *"approved, awaiting back office"*),
2. mints the reference, and
3. **opens a back-office review** (`ReviewResourceType.TELEGRAPHIC_TRANSFER`).

The atomicity is deliberate: the approval path runs with **no wrapping transaction**, so without an
explicit `TransactionTemplate` the status write and the review-open would commit separately — and a crash
between them would leave a wire the client believes is submitted that **never reached the International
Banking queue**, with nothing to reconcile it. (The "park the row" rationale used elsewhere does not apply
here: there is no external call whose outcome must survive a rollback.)

The back-office notification email is sent **after** the commit — a mail outage must never roll back a
queued review, and back office still sees the request in their list.

### Payment basis

The payment basis decides which trade references the customer must supply. International Banking reads
them against the invoice and the Bill of Entry at review, so a missing one sends the request back.

| Basis | Settles | Required references |
|-------|---------|---------------------|
| **ADVANCE_PAYMENT** | Goods **not yet delivered** | Payment type (full/part), invoice number, delivery period (> 0 days) |
| **CREDIT_TERMS** | Goods **already imported** | Invoice number, **Bill of Entry number** |

Immediately before the save, `applyPaymentBasis` **clears the references belonging to the basis the
customer did not choose**. The wizard hides those inputs, but a customer who fills one basis, switches,
and submits still carries the stale value in the payload — persisting it would show International Banking
a Bill of Entry on an advance payment.

**Location:** `TransactionServiceImpl` (`processApprovedTransaction`, `validateTelegraphicTransfer`,
`validatePaymentBasis`, `applyPaymentBasis`)




## Store-and-Forward (SAF) Reversal Mechanism

When a transaction leg fails, the system creates a SAF transaction to reverse the successful leg.

### SAF Transaction Types

| Type | Description | Created When |
|------|-------------|--------------|
| **DEBIT_REVERSAL** | Reverses a successful debit | Credit leg failed after debit succeeded (INDIVIDUAL mode). Written by the DISPATCH as the refusal arrives (`giveBackDeclinedBankToWallet` for a bank debit, `queueWalletDebitRefund` for a wallet debit), by the settle of a held line as DECLINED, and — as the net, for a payment captured in the last two hours — by `processFailedTransactions` |
| **CREDIT_REVERSAL** | Reverses a successful credit | Not commonly used |
| **BULK_DEBIT_REVERSAL** | *(disabled — see below)* | A bulk-debited child failed |
| **BULK_CREDIT_REVERSAL** | Reverses bulk credits | Not commonly used |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/SafType.java`

> ⛔ **Bulk debit reversals are DISABLED.** There is **no per-entry refund from a basket debit** — the
> basket was debited as one movement, so reversing it would unwind the *whole* basket, not the one child
> that failed. `processFailedTransactions` therefore creates the `BULK_DEBIT_REVERSAL` SAF **already in
> `ABORTED`** status ("Bulk debit reversals are disabled"), and `processPendingReversals` aborts any it
> encounters. A child that fails after its basket was debited **strands its funds in the relevant
> suspense** (bulk pool / RTGS suspense / ZimSwitch suspense) until back office moves them by hand. This
> is why a failed child must still appear in the recon extract — recon is who finds that money, and it
> cannot find what it is never shown.
>
> **The exception, when switched on:** `service-config.bulk-entry-refund-enabled` (ships OFF) hands ONE
> entry's share back out of the bulk disbursement pool — a payout of that entry's amount to the paying account,
> never a reversal of the basket's debit. Then a `BULK_DEBIT_REVERSAL` for an entry of an INTERNAL basket is
> written `PENDING` where the entry is known unpaid (by the dispatch or the settle — never by
> `processFailedTransactions`) and `processPendingReversals` sends it once. See
> [batch-payment-flow](batch-payment-flow.md#per-entry-refund-from-the-bulk-disbursement-pool-ships-off).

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
- **Reversals Processor** - Runs every 70 seconds, attempts to process pending SAF reversals. A reversal
  the bank approves also sets `debitReversed` on the original transaction, written by id
  (`TransactionRepository.markDebitReversed`) rather than by saving the job's copy of the transaction





## Batch Transaction Processing

Transactions can be part of a batch payment (see BATCH_PAYMENT_FLOW.md for details).

### Creating Batch Transactions

```java
public void postBatchTransactions(Batch batch, String sourceAccountType, BatchService batchService) {

    // Children start PENDING_VERIFICATION when the batch is multi-source (source account names must be
    // resolved) or PRE_APPROVAL (beneficiaries must be verified); otherwise straight to INITIATED.
    boolean needsVerification = batch.isMultiSourceAccount()
            || BatchEntryValidationMode.PRE_APPROVAL == batch.getEntryValidationMode();

    if (BatchType.INTERNAL_TRANSFER == batch.getType()) {
        var transactions = batch.getInternalTransferEntries().stream()
                .filter(TransferCsvLive::isValidRequest)          // invalid rows are dropped
                .map(batchEntry -> Transaction.builder()
                        .batchId(batch.getId())
                        .groupId(batch.getGroupId())
                        .debitMode(batch.getDebitMode())
                        .clientId(batch.getClientId())
                        .currency(batch.getCurrency())
                        .status(needsVerification ? PENDING_VERIFICATION : INITIATED)
                        .type(TranType.TRANSFER)
                        .extendedType(INTERNAL)
                        .build())
                .toList();

        saveBatchTransactions(transactions);   // partitioned saveAll → JDBC batching

    } else if (RTGS_TRANSFER == batch.getType() || ZIPIT_TRANSFER == batch.getType()) {
        // RTGS and ZIPIT batches share the same CSV shape and child structure — only the
        // extendedType differs, which is what routes the child to the right rails at dispatch.
        var childExtendedType = ZIPIT_TRANSFER == batch.getType() ? ZIPIT : RTGS;
        ...
    }

    batch.setStatus(needsVerification ? PENDING_VERIFICATION : INITIATED);
    batchService.put(batch);
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`postBatchTransactions`)

Children are built with a plain sequential stream and written with a partitioned `saveAll` (batch size
`partitionSize`, default **50**) for JDBC batching. **There are no parallel streams anywhere in the
service** — background work is dispatched instead on a *bounded* pool (`batch-processor-N`, size
`batchProcessorThreads`, default **10**) via `CompletableFuture.runAsync`, so concurrency is capped and
attributable rather than borrowed from the common ForkJoinPool.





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
    else if (BULK_DEBIT_FAILED == batch.getStatus()) {
        // Children are set COMPLETED with code "001" — NOT ERROR, and never BULK_DEBIT_FAILED
        // (that is a BATCH status). COMPLETED here means "finished, unpaid".
        repository.failBulkDebitBatchTransactions(batch.getId(), "001", "Bulk Debit Failed");
    }
    else if (ERROR == batch.getStatus()) {
        // Same COMPLETED path, but code "006" (TRAN_PROCESSING_ERROR). NEVER "096": that is
        // zimswitch's code for an outcome it does NOT yet know (money may have moved), and giving
        // one string two opposite meanings leaves recon unable to tell "we don't know" from "it
        // failed".
        repository.failBulkDebitBatchTransactions(batch.getId(), ResponseCodes.TRAN_PROCESSING_ERROR,
                "Unexpected error occurred processing bulk debit");
    }
    else if (REJECTED == batch.getStatus()) {
        // Updates only INITIATED or PENDING_VERIFICATION transactions
        repository.rejectBatchTransactions(batch.getId(), batch.getRejectedBy(), batch.getRejectedReason());
    }
}
```

**Query Status Filters:**
| Method | Filters For | Sets children to | Preserves |
|--------|-------------|------------------|-----------|
| `approveBatchTransactions` | `INITIATED` | AUTH_APPROVED / PENDING_BULK_DEBIT | Rejected/cancelled/error entries |
| `approveBulkDebitBatchTransactions` | `PENDING_BULK_DEBIT` | BULK_DEBIT_APPROVED (+ debitReference) | Rejected/cancelled/error entries |
| `rejectBatchTransactions` | `INITIATED` or `PENDING_VERIFICATION` | REJECTED | Cancelled/error entries |
| `failBulkDebitBatchTransactions` | `PENDING_BULK_DEBIT` | **COMPLETED** with `"001"` / `"006"` | Rejected/cancelled/error entries |
| `cancelBatchTransactions` | `INITIATED` or `PENDING_VERIFICATION` | CANCELLED | Rejected/error entries |

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`syncBatchApproval`) · `repository/TransactionRepository.java`

**Known gap:** the processed date/time is not set when a batch fails (TODOs in `syncBatchApproval`).





## Transaction Cancellation

Users can cancel transactions before they are processed:

```java
public Transaction cancelTransaction(String transactionId) {
    var transaction = repository.findFirstByIdAndClientId(
        transactionId,
        WebUtil.getParticipantId()
    );

    // Validate status is eligible for cancellation. PARTIALLY_APPROVED is cancellable — partial
    // approvals park the transaction there (TIERED / EXTENDED), and the initiator must still be able
    // to withdraw it mid-approval.
    if (INITIATED != transaction.getStatus() && PENDING != transaction.getStatus()
            && PARTIALLY_APPROVED != transaction.getStatus()) {
        throw new ValidationException("The transaction is no longer eligible for cancellation");
    }

    transaction.setResponseCode(ResponseCodes.REJECTED);   // "02"
    transaction.setStatus(TranStatus.CANCELLED);
    transaction.setProcessed(LocalDateTime.now());
    transaction.setReference(getReference(transaction));
    transaction.setResponseDescription("Request cancelled by initiator");

    // Invalidate the queued action so a stale approval can't resurrect it
    actionService.getActionByResource(transactionId, WebUtil.getParticipantId())
            .ifPresent(action -> { action.setStatus(ActionStatus.CANCELLED); actionService.put(action); });

    var cancelled = put(transaction);
    auditEventPublisher.publish(TRANSACTION_CANCELLED event);
    return cancelled;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TransactionServiceImpl.java`
(`cancelTransaction`)

Cancellable in **INITIATED**, **PENDING** (draft) or **PARTIALLY_APPROVED**. Cancelling also **cancels the
linked QueuedAction** — otherwise an approver holding a live 2FA token could still approve a cancelled
transaction.





## Notification Handling

Successful transactions trigger email notifications with PDF confirmations.

### Notification Types

1. **Approval Required** - Sent to approvers when transaction is initiated
   - Subject: "Transaction Approval Needed for Your Online Banking"
   - Sent for every non-SIMPLE AuthType (BASIC, EXTENDED, TIERED)
   - Back-office-initiated work is scoped to the initiator's department when department segregation is
     on — otherwise every approve-permission holder is notified of work they cannot approve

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

**TWO FAMILIES COEXIST and MUST NOT be mixed up.** This is not an inconsistency to be "tidied" — the
length tells you which system is speaking.

### Two-char — approval-workflow codes

Returned on `ActionResponseDto` / `BalanceInquiryResponse` and stamped on entities by approval outcomes.
The frontend branches on these (`helper.js` `isSuccessfulResponse` / `isResponseCode`).

| Code | Constant | Meaning |
|------|----------|---------|
| **00** | `SUCCESS` | Action approved |
| **01** | `PARTIALLY_APPROVED` | Partially approved, more approvers needed |
| **02** | `REJECTED` | Rejected by approver, or cancelled by the initiator |
| **03** | `FORBIDDEN` | User unauthorized for the requested action |
| **04** | `NOT_FOUND` | Resource not found |
| **06** | `INVALID_REQUEST` | Invalid request |
| **96** | `SYSTEM_ERROR` | **Approval-workflow failures ONLY** |

### Three-char — core-banking transaction codes

The core-banking convention (`TransactionUtil.isSuccessful` checks `"000"`).

| Code | Constant | Meaning |
|------|----------|---------|
| **000** | `TRAN_SUCCESS` | The money moved |
| **003** | `TRAN_PENDING_AUTHORIZATION` / `TRAN_PENDING_BACK_OFFICE_PROCESSING` | Submitted, not settled. Same wire value; the second name exists so back-office-processed flows (telegraphic transfer, invoice discounting) read as *"approved, awaiting back office"* at the call site |
| **004** | `TRAN_INVALID` | Invalid transaction |
| **006** | `TRAN_PROCESSING_ERROR` | The transaction **definitively failed** |

> ⚠️ **A failed TRANSACTION is `"006"` — NEVER `"96"` and NEVER `"096"`.**
> `"96"` is the *approval-workflow* system error, a different family. `"096"` is **zimswitch's code for an
> outcome it does not yet know** (money may have moved — `resolveZipitStatus` keeps polling on it). Using
> one string for both *"it failed"* and *"we don't know"* is how a stranded payment ends up looking
> settled, and it puts recon in front of a row they cannot interpret.

**Location:** `src/main/java/zw/co/innbucks/online/banking/util/ResponseCodes.java`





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

All keys sit under the **`service-config`** prefix (`@ConfigurationProperties("service-config")`).

```properties
# Chunk size for partitioned saveAll of batch children
service-config.partition-size=50

# Max rows a poller claims per run
service-config.tran-poller-limit=200

# Bounded pool for background batch work (batch-processor-N threads)
service-config.batch-processor-threads=10

# RTGS notifications (Trustlink SWIFT messages)
service-config.rtgs-notifications-enabled=true

# ZIPIT reconciliation
service-config.zipit-reconciliation-grace-minutes=2       # don't enquire before the send can land
service-config.zipit-reconciliation-escalation-hours=24   # after this, warn back office (throttled)
service-config.zipit-reconciliation-max-attempts=1440     # ≈48h — then PARK the row, never poll again

# Suspense accounts / participant ids for cross-system transfers
service-config.wallet-to-rtgs-suspense=<account>
service-config.bank-to-wallet-suspense=<account>
service-config.bank-to-wallet-participant-id=<participant-id>
service-config.wallet-to-bank-participant-id=<participant-id>
```

**Note:** there is **no `wallet-to-bank-suspense`** account. The wallet-to-bank debit is a `WITHDRAWAL`
routed by `wallet-to-bank-participant-id`, not a transfer into a suspense account.

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`





## Known Issues and Quirks

### Critical Issues

1. **No per-entry refund from a basket debit**
   - Bulk debit reversals are **disabled** (the SAF is created already `ABORTED`)
   - Impact: a child that fails after its basket was debited strands funds in suspense until back
     office moves them by hand
   - Risk: HIGH - requires manual intervention; recon must be shown failed children (which is why
     `getProcessedTransactions` includes ERROR as well as COMPLETED)

2. **Wallet-to-Bank Reversal ships OFF**
   - Location: `TransactionServiceImpl.refundsWalletDebit`, `TransactionProcessor.reverseWalletDebit`
   - A failed **credit** leg after a successful wallet debit now queues the wallet debit's reversal — but only
     once `wallet-debit-reversal-enabled` is on and the bank's "not credited" answers are listed
   - Impact while it is off, for an unlisted bank answer, and for every bulk line: the wallet stays debited
     and back office refunds by hand (logged at ERROR; the hand settle's audit record carries `owedManualRefund`,
     `refundQueued` when the reversal was queued instead, or `refundToCheckFirst` after an answer that does not
     show whether the bank credited the account)
   - Risk: HIGH until it is switched on - financial discrepancies

3. **Batch Processing Date Not Set**
   - Location: `TransactionServiceImpl.syncBatchApproval`
   - Issue: processed date/time not set when a batch fails
   - Impact: cannot track when batch failures occurred
   - Risk: MEDIUM - audit trail incomplete





### Quirks and Workarounds

1. **"COMPLETED" does not mean "paid"**
   - Every non-ZIPIT dispatch that does not throw lands COMPLETED — **including a bank decline**
   - Always read the **response code** (`"000"` = paid). Use `TransactionUtil.isSuccessful()`, never a
     bare status check
   - This is the single most dangerous misreading in the model

2. **Two response-code families**
   - Two-char = approval workflow; three-char = core banking. NOT an inconsistency to be tidied
   - See [Response Codes](#response-codes) — `"96"` ≠ `"006"` ≠ `"096"`

3. **Read-Only Accounts**
   - Accounts can be marked read-only to prevent transactions
   - Checked at **initiation only**, not again at approval

4. **IMTT Waiver for Payroll**
   - Payroll transactions identified by the reason string "Salaries Payment"
   - Hardcoded string comparison, not configurable

5. **Beneficiary Details on Statement**
   - When enabled, appends the beneficiary name to the narration: `"{narration} - {beneficiaryName}"`
   - Could overflow the narration field for long values

6. **`getReference()` mints a fresh STAN on every call**
   - So it must be resolved **once** and reused — see the [Outgoing Reference Rule](#outgoing-reference-rule).
     Re-deriving it after dispatch would send one reference and store another









## Summary

The transaction flow is the core of the Online Banking system, handling money movement with:
- ✅ Multi-stage approval workflow integration (SIMPLE / BASIC / EXTENDED / TIERED), via `ApprovalDelegator`
- ✅ Support for RTGS, ZIPIT, Telegraphic, Internal, Own-account, Wallet and Utility flows
- ✅ Full validation at initiation (amount, payment band, branch, SWIFT/IBAN for wires)
- ✅ Atomic row claiming (`PROCESSING`) so only one cluster node dispatches a payment
- ✅ Asynchronous ZIPIT settlement with an ENQUIRY reconciliation poller and an attempt cap
- ✅ Dual-leg processing for cross-system transfers, with SAF reversal for individual debits
- ✅ Bulk and individual debit modes

Load-bearing invariants — do not "tidy" these away:
- 🔑 **COMPLETED means finished, not paid.** The response code carries the truth.
- 🔑 **Outbound basket children each mint their own reference** (RTGS/ZIPIT), or only one beneficiary is paid.
- 🔑 **A failed transaction is `"006"`** — never `"96"` (approval family), never `"096"` (zimswitch's "unknown").
- 🔑 **ENQUIRY, never resend**, for a ZIPIT in flight.

Outstanding gaps:
- ⚠️ Wallet-to-bank credit failure does not yet trigger a debit reversal
- ⚠️ No per-entry refund from a basket debit (bulk reversals disabled; manual intervention) — except the INTERNAL-basket entry refund, which ships OFF
- ⚠️ Batch failure tracking does not set the processed timestamp




## Related Documentation

- **[Approval Workflow](approval-workflow.md)** - Multi-level approval system details
- **[Batch Payment Flow](batch-payment-flow.md)** - Batch transaction processing
- **[Authentication Flow](authentication-flow.md)** - User authentication and 2FA
- **[Scheduled Jobs](../guides/scheduled-jobs.md)** - Background transaction processing jobs
- **[Security Analysis](../guides/security-analysis.md)** - Security assessment and vulnerabilities
- **[Potential Issues](../guides/potential-issues.md)** - Known issues and workarounds
