# Service Request Flow

**Last Updated:** July 2026

This document explains how service requests work in the InnBucks Online Banking system, covering the complete flow from initiation through approval and notification.

## Table of Contents

- [Overview](#overview)
- [Request Types](#request-types)
- [Entity Model](#entity-model)
- [Initiation Flow](#initiation-flow)
- [Approval Flow](#approval-flow)
- [Rejection Flow](#rejection-flow)
- [Cancellation Flow](#cancellation-flow)
- [Service Request Batches (Batch Cash Requests)](#service-request-batches-batch-cash-requests)
- [Audit Trail](#audit-trail)
- [Email Notifications](#email-notifications)
- [Configuration](#configuration)
- [API Endpoints](#api-endpoints)
- [Web UI Routes](#web-ui-routes)
- [Related Documentation](#related-documentation)





## Overview

The Service Request feature provides a generic mechanism for clients to submit requests that require approval before processing. Unlike transactions which involve financial transfers, service requests are used for operational instructions that need to be communicated to internal teams (e.g., cash management, business banking).

**Primary Use Case: Cash Instructions**
- Clients with an eligible source account can submit cash instructions: read-only custodial accounts
  always qualify; full-access USD (FCA) **bank** accounts qualify when `ClientFeature.USD_CASH_REQUESTS`
  is on for the client (wallets are excluded from the widening; ships dark; per-type + per-client
  toggle — switching it off restores custodial-only)
- Instructions are approved through the standard maker-checker workflow
- Upon approval, notifications are sent to configured team mailboxes

**Key Benefits:**
- Leverages existing approval workflow infrastructure
- Configurable notification recipients
- Extensible for future request types
- Full audit trail of approvals/rejections





## Request Types

The system supports the following request types:

| Type | Description | Account Requirement |
|------|-------------|---------------------|
| **CASH_INSTRUCTION** | Cash handling instructions | Read-only custodial account, or full-access USD bank account (not a wallet) when `USD_CASH_REQUESTS` is enabled |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/RequestType.java`

**Future Extensibility:**
New request types can be added to the `RequestType` enum. Each type can have specific validation rules in `ServiceRequestServiceImpl.initiate()`.





## Entity Model

The ServiceRequest entity stores request information:

```java
public class ServiceRequest extends AbstractEntity {
    // Request identification
    private String id;
    private String clientId;
    private String reference;           // Auto-generated 8-char reference
    private String batchId;             // NULL for a standalone request; set on a child of a
                                        // Batch Cash Requests upload (see Service Request Batches)

    // Request details
    private RequestType type;           // CASH_INSTRUCTION, etc.
    private TranStatus status;          // PENDING, PARTIALLY_APPROVED, COMPLETED, etc.
    private String sourceAccount;       // Account number
    private String feeAccount;          // Account for fee deductions
    private String narration;           // Brief summary for easy reference
    private BigDecimal amount;          // Amount for the instruction (required, > 0)
    private Currency currency;          // Currency from source account (auto-populated)
    private String details;             // Delivery instructions / request details

    // Initiator details
    private String initiatedBy;         // User ID
    private String initiatorName;       // Full name

    // Approval tracking
    private List<String> approvedBy;    // List of approver names
    private List<String> rejectedBy;    // List of rejecter names
    private String rejectedReason;

    // Notification
    private List<String> notificationEmails;  // Additional CC recipients

    // Response
    private String responseCode;
    private String responseDescription;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/ServiceRequest.java`





## Initiation Flow

### Step 1: User Submits Request

Users navigate to `/service-requests` and submit a request with:

- **Request Type** - e.g., CASH_INSTRUCTION
- **Source Account** - Eligible account (read-only custodial, or full-access USD bank account when `USD_CASH_REQUESTS` is on; wallets excluded)
- **Fee Account** - Account for fee deductions
- **Amount** - The amount for the instruction (required, must be greater than 0)
- **Narration** - Brief summary for easy reference (e.g., "USD 50,000 cash delivery to Branch X")
- **Instructions** - Delivery/handling instructions (maps to `details` field)
- **Notification Recipients** - Additional email addresses to CC

**Note:** Currency is automatically derived from the source account - users don't select it.

**Location:** `src/main/resources/templates/client/service-requests.html`



### Step 2: Validation

The service validates the request:

```java
public ActionResponseDto initiate(ServiceRequest serviceRequest) {
    // 1. Validate client exists
    var participant = participantService.get(serviceRequest.getClientId());

    // 2. Validate source account exists and belongs to client
    var account = accountService.getClientAccount(clientId, sourceAccount);

    // 3. For CASH_INSTRUCTION: Validate account eligibility — read-only custodial always qualifies;
    //    full-access USD (FCA) BANK accounts only while ClientFeature.USD_CASH_REQUESTS is on for
    //    the client (wallets are excluded from the widening)
    if (RequestType.CASH_INSTRUCTION == serviceRequest.getType()
        && !accountService.isCashRequestEligible(sourceAccount)) {
        return error("Cash instructions are not available for the selected account");
    }

    // 4. Validate fee account belongs to the client

    // 5. Validate amount is present and greater than 0
    if (serviceRequest.getAmount() == null
        || serviceRequest.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
        return error("Amount must be greater than 0");
    }

    // ... continue processing
}
```

**Location:** `ServiceRequestServiceImpl.initiate()`



### Step 3: Request Creation

The request is saved with initial details:

```java
serviceRequest.setReference(TransactionUtil.getStan());
serviceRequest.setSourceAccount(sourceAccount.getAccountNumber());
serviceRequest.setFeeAccount(feeAccount.getAccountNumber());
serviceRequest.setCurrency(sourceAccount.getCurrency());
serviceRequest.setStatus(TranStatus.INITIATED);
serviceRequest.setInitiatedBy(WebUtil.getUserId());
serviceRequest.setInitiatorName(WebUtil.getUserFullName());
serviceRequest.setClientId(participant.getId());

serviceRequest = this.post(serviceRequest);
```

**Location:** `ServiceRequestServiceImpl.initiate()`



### Step 4: QueuedAction Creation

A QueuedAction is created for the approval workflow. It uses the **amount-aware `initiateAction(...)`
overload** — a service request carries a value, so the required TIERED tier must be derived from it. Pass
the amount and currency, or the action is queued as amount-less (tier 1) and a tier-1 approver could
authorise an arbitrarily large cash instruction:

```java
var queuedAction = QueuedAction.builder()
    .resourceId(serviceRequest.getId())
    .status(ActionStatus.PENDING)
    .createdBy(WebUtil.getUserId())
    .action(Action.SERVICE_REQUEST)
    .clientId(serviceRequest.getClientId())
    .build();

var actionResponse = authorizationService.initiateAction(
        queuedAction, serviceRequest.getAmount(), serviceRequest.getCurrency());

if (!"00".equalsIgnoreCase(actionResponse.getResponseCode())) {
    serviceRequest.setStatus(TranStatus.ERROR);   // could not be queued — no approver will ever see it
    // ... echo the response code/description onto the request and return
}

auditEventPublisher.publishSuccess(AuditAction.SERVICE_REQUEST_INITIATED, AUDIT_RESOURCE_TYPE,
        serviceRequest.getId(), serviceRequestDetails(serviceRequest));
```

**Location:** `ServiceRequestServiceImpl.initiate()`



### Step 5: Approver Notification

Email notification is sent to users with approval permission:

```java
var approvers = userService.getClientUsersByPermission(
    participant.getId(),
    SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION
);

if (!approvers.isEmpty()) {
    var approverEmails = approvers.stream().map(User::getEmail).toArray(String[]::new);
    var notificationContent = getServiceRequestApprovalRequiredEmailNotification(
        serviceRequest, participant.getName());
    var subject = String.format("Service Request Approval Needed | %s [%s]",
        WebUtil.getParticipantName(), serviceRequest.getReference());
    notificationService.sendEmail(approverEmails, subject, notificationContent, true);
}
```

**Location:** `ServiceRequestServiceImpl.initiate()`





## Approval Flow

Service requests follow the same approval workflow as transactions, supporting SIMPLE, BASIC, EXTENDED, and TIERED authentication types. For TIERED, the request's amount and currency are passed to `initiateAction(...)` so the required approval tier is derived from the amount.

### Step 1: Initiate Approval (2FA)

Approver clicks "Approve" on the request detail page:

```
POST /api/client/service-request/initiate/approval
```

This triggers 2FA token generation and delivery:

```java
public ActionResponseDto initiateApproval(String requestId) {
    // 1. Validate request exists and belongs to client
    var serviceRequest = repository.findFirstByIdAndClientId(requestId, clientId);

    // 2. Validate status is eligible for approval
    if (TranStatus.INITIATED != serviceRequest.getStatus()
        && TranStatus.PARTIALLY_APPROVED != serviceRequest.getStatus()) {
        throw new ValidationException("Request no longer eligible for approval");
    }

    // 3. Get linked QueuedAction
    var queuedAction = actionService.getActionByResource(serviceRequest.getId(), clientId);

    // 4. Initiate approval (sends 2FA token)
    return authorizationService.initiateActionApproval(queuedAction);
}
```

**Location:** `ServiceRequestServiceImpl.initiateApproval()`



### Step 2: Token Entry and Approval

Approver enters 2FA token and submits:

```
POST /api/client/service-request/approve
```

**`processApproval` owns no flow of its own — it delegates to `ApprovalDelegator`.** The delegator holds the
order of the approval flow (resolve action → load resource → check eligibility → authorize the token →
dispatch on the response code); the service supplies only the *variance points*, as an
`ApprovalDelegator.Hooks` implementation:

```java
@Override
public ServiceRequest processApproval(ActionApprovalRequest request) {
    return approvalDelegator.process(request, new ApprovalFlowHooks());
}

private final class ApprovalFlowHooks implements ApprovalDelegator.Hooks<ServiceRequest, ServiceRequest> {

    @Override public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
        return approvalDelegator.resolveParticipantScopedAction(request);
    }

    @Override public boolean isEligible(ServiceRequest serviceRequest) {
        return serviceRequest.getStatus() == TranStatus.INITIATED
                || serviceRequest.getStatus() == TranStatus.PARTIALLY_APPROVED;
    }

    @Override public ServiceRequest approved(ServiceRequest serviceRequest, ActionApprovalRequest request,
                                             ActionResponseDto authResponse) {
        serviceRequest.setApprovedBy(WebUtil.prependCurrentUser(serviceRequest.getApprovedBy()));
        put(serviceRequest);
        return processApprovedRequest(serviceRequest);        // → COMPLETED + notifications
    }

    @Override public ServiceRequest partiallyApproved(ServiceRequest serviceRequest,
                                                      ActionResponseDto authResponse) {
        serviceRequest.setApprovedBy(WebUtil.prependCurrentUser(serviceRequest.getApprovedBy()));
        serviceRequest.setStatus(TranStatus.PARTIALLY_APPROVED);   // EXTENDED — second approver still needed
        put(serviceRequest);
        return serviceRequest;
    }

    // ... rejected(...), notEligible(...), resourceNotFound(...), actionNotFound(...), unhandled(...)
}
```

> ⚠️ **Approvals and rejections are audited CENTRALLY, in `ApprovalDelegator`.** The service must **NEVER**
> publish an approve / verify / reject audit event of its own — it would be recorded twice. The mapping from
> `Action.SERVICE_REQUEST` to its `SERVICE_REQUEST_APPROVED` / `_VERIFIED` / `_REJECTED` audit actions lives
> in `audit/ApprovalAuditActions.java`, and `ApprovalAuditActionsTest` fails the build if a new approvable
> `Action` arrives without one. The rest of the lifecycle (initiated, cancelled) IS the service's own job —
> it publishes those directly.

**Location:** `ServiceRequestServiceImpl.processApproval()` + its inner `ApprovalFlowHooks`



### Step 3: Final Processing

Upon full approval, the request is completed and notifications are sent:

```java
private ServiceRequest processApprovedRequest(ServiceRequest serviceRequest) {
    serviceRequest.setStatus(TranStatus.COMPLETED);
    serviceRequest.setResponseCode(ResponseCodes.SUCCESS);
    serviceRequest.setResponseDescription("Request has been approved and submitted for processing");
    put(serviceRequest);

    sendApprovalNotifications(serviceRequest);

    return serviceRequest;
}
```

**Location:** `ServiceRequestServiceImpl.processApprovedRequest()`





## Rejection Flow

Approvers can reject requests with a reason:

```
POST /api/client/service-request/reject
```

The delegator routes a rejection to the hooks' `rejected(...)`:

```java
@Override
public ServiceRequest rejected(ServiceRequest serviceRequest, ActionApprovalRequest request,
                               ActionResponseDto authResponse) {
    serviceRequest.setRejectedBy(WebUtil.prependCurrentUser(serviceRequest.getRejectedBy()));
    serviceRequest.setStatus(TranStatus.REJECTED);
    serviceRequest.setRejectedReason(request.getMessage());
    put(serviceRequest);

    // Notify the initiator — EXCEPT for a batch-entry rejection, where the batch-level outcome
    // notifies them once instead of one email per rejected instruction.
    if (!isBatchEntry(request)) {
        var notificationContent = getServiceRequestRejectedEmailNotification(serviceRequest);
        notificationService.sendEmail(new String[]{initiator.getEmail()}, subject, notificationContent, true);
    }

    return unhandled(authResponse);   // rejection echoes the auth response on a synthetic entity
}
```

The `REJECTED` audit record is published by `ApprovalDelegator`, not here.

**Rejecting one instruction inside a batch:** the request carries both `requestId` (the parent batch) and
`requestEntryId` (the child instruction). The queued action resolves to the parent's
`SERVICE_REQUEST_BATCH` action, but the resource acted on is the single child.

**Location:** `ServiceRequestServiceImpl.ApprovalFlowHooks.rejected()`





## Cancellation Flow

Initiators can cancel their own pending requests:

```
POST /api/client/service-request/cancel
```

```java
public ServiceRequest cancelRequest(String requestId) {
    var serviceRequest = getAndValidateServiceRequest(clientId, requestId);

    // Validate status is eligible for cancellation
    if (TranStatus.INITIATED != serviceRequest.getStatus()
        && TranStatus.PARTIALLY_APPROVED != serviceRequest.getStatus()) {
        throw new ValidationException("Request no longer eligible for cancellation");
    }

    serviceRequest.setStatus(TranStatus.CANCELLED);

    // Invalidate the queued action too, or a stale approval could still fire on it
    actionService.getActionByResource(requestId, WebUtil.getParticipantId())
            .ifPresent(action -> {
                action.setStatus(ActionStatus.CANCELLED);
                actionService.put(action);
            });

    auditEventPublisher.publishSuccess(AuditAction.SERVICE_REQUEST_CANCELLED, AUDIT_RESOURCE_TYPE,
            serviceRequest.getId(), serviceRequestDetails(serviceRequest));

    return put(serviceRequest);
}
```

**Eligible Statuses:** INITIATED, PARTIALLY_APPROVED

**Location:** `ServiceRequestServiceImpl.cancelRequest()`





## Service Request Batches (Batch Cash Requests)

A client with dozens of cash instructions should not approve them one at a time. **Batch Cash Requests**
wraps many `CASH_INSTRUCTION` children under one `ServiceRequestBatch` parent, governed by a **single**
`QueuedAction(Action.SERVICE_REQUEST_BATCH)` — so the whole basket takes **one approval** and produces **one
consolidated email + combined PDF** to the Cash Management team.

**Deliberately simpler than batch payments:** a cash instruction has no core-banking debit, so there is no
bulk-debit, no async dispatch and no scheduled job. On full approval every child flips to `COMPLETED`
synchronously, in one statement.

### The shape

```
CSV upload  ──▶  ServiceRequestBatch (parent, status=INITIATED)
                       │
                       ├── ServiceRequest (batchId = parent.id)   ─┐
                       ├── ServiceRequest (batchId = parent.id)    │  children — NO per-child
                       └── ServiceRequest (batchId = parent.id)   ─┘  QueuedAction
                       │
                       └── ONE QueuedAction(Action.SERVICE_REQUEST_BATCH)
                              tier derived from the BASKET TOTAL
```

### Upload

`POST /api/client/service-request-batch/` (multipart: CSV + reference + source account + fee account +
optional notification emails) → `ServiceRequestBatchServiceImpl.processBatchUpload(...)`.

1. File must be a **CSV**, non-empty, **≤ 5MB**.
2. Source account must belong to the client and be **cash-request eligible** (read-only custodial, or
   full-access USD bank account when `USD_CASH_REQUESTS` is on; wallets excluded) — the same rule a
   standalone cash instruction obeys.
3. Fee account must belong to the client.
4. Parse the CSV; keep only rows carrying the required fields. **If every row is invalid the upload is
   refused** — without that guard a file of all-bad rows would create an empty batch that looked successful.
5. Persist the parent, then the children with `batchId` set. Children get no `QueuedAction` of their own.
6. Queue **one** action for the parent.

> ⚠️ **The TIERED tier comes from the BASKET TOTAL, not the per-entry amounts** — a basket routes to the
> aggregate tier, mirroring batch payments. Ten $5,000 instructions are a $50,000 approval, and must not be
> waved through by whoever can approve $5,000.

```java
BigDecimal basketTotal = sumEntryAmounts(validEntries);
var actionResponse = authorizationService.initiateAction(queuedAction, basketTotal, batch.getCurrency());
```

### Approval / rejection / cancellation

Same `ApprovalDelegator` + `Hooks` shape as a standalone request, acting on the parent:

| Outcome | What happens to the parent | What happens to the children |
|---|---|---|
| **Approved** (full) | `COMPLETED` | Every child flipped to `COMPLETED` in one bulk statement (`approveByBatchId`), then ONE consolidated email + combined PDF |
| **Partially approved** | `PARTIALLY_APPROVED` (EXTENDED — second approver still needed) | Untouched |
| **Rejected** | `REJECTED` + reason | Every child bulk-rejected (`rejectByBatchId`); initiator notified **once** |
| **Cancelled** by initiator | `CANCELLED` | Children bulk-cancelled; the queued action is invalidated so a stale approval cannot fire |

A **single instruction inside a batch** can also be rejected on its own — see [Rejection Flow](#rejection-flow).

### Where children live

Children carry `batchId`; the standalone list deliberately filters **`batchId IS NULL`**, so a batch's
instructions never double-appear in the standalone Service Requests list. They are read through the batch:
`GET /api/client/service-request-batch/{batchId}/instructions`.

### Endpoints & views

| Endpoint | Purpose |
|---|---|
| `POST /api/client/service-request-batch/` | CSV upload |
| `POST …/initiate/approval` · `…/approve` · `…/reject` · `…/cancel` | Approval lifecycle (2FA, same as standalone) |
| `POST …/resendToken` · `…/resendToken/alternateChannel` | OTP resend |
| `GET …/paginated` | Batch list (server-side) |
| `GET …/{batchId}/instructions` | The children of one batch |
| `GET …/{batchId}/report/summary` · `…/report/detailed` | PDF exports |

**Views:** `GET /service-request-batches` (list) and `GET /service-request-batches/{batchId}` (detail).

**Location:** `ServiceRequestBatchServiceImpl`, `ClientServiceRequestBatchApiController`,
`ClientServiceRequestBatchController`, `domain/model/ServiceRequestBatch.java`.




## Audit Trail

Service requests move money instructions, so their lifecycle is recorded. Everything is published through
`AuditEventPublisher` — never `AuditLog` / `AuditLogRepository` directly.

| Audit action | Published by | When |
|---|---|---|
| `SERVICE_REQUEST_INITIATED` | `ServiceRequestServiceImpl.initiate()` | The request was queued for approval |
| `SERVICE_REQUEST_CANCELLED` | `ServiceRequestServiceImpl.cancelRequest()` | Initiator cancelled before approval |
| `SERVICE_REQUEST_APPROVED` | **`ApprovalDelegator`** (centrally) | Final approval |
| `SERVICE_REQUEST_VERIFIED` | **`ApprovalDelegator`** (centrally) | First of two approvers, under EXTENDED |
| `SERVICE_REQUEST_REJECTED` | **`ApprovalDelegator`** (centrally) | Approver rejected |

The three approval outcomes are mapped from `Action.SERVICE_REQUEST` **and** `Action.SERVICE_REQUEST_BATCH`
in `audit/ApprovalAuditActions.java` (both resolve to the same three audit actions, with resource types
`ServiceRequest` and `ServiceRequestBatch` respectively). **A service must never publish an approve / verify
/ reject event itself** — the delegator already did, and it would be recorded twice.

The `details` payload names the request in the terms a reader would recognise it by: reference, type, amount,
currency, source account, narration, and `batchId` (null for a standalone request).

⚠️ **Known gap:** `AuditAction.SERVICE_REQUEST_BATCH_UPLOADED` is declared on the enum but **nothing publishes
it** — a batch upload currently leaves no "uploaded" record of its own (only the approval outcome is audited).




## Email Notifications

### Approval Required Notification

Sent to approvers when a request is initiated:

**Subject:** `Service Request Approval Needed | {ClientName} [{Reference}]`

**Content:**
- Reference
- Request Type
- Amount (formatted with currency, e.g., "USD 50,000.00")
- Narration
- Account
- Instructions
- Initiated By

**Location:** `ServiceUtils.getServiceRequestApprovalRequiredEmailNotification(...)`



### Approved Notification

Sent when request is fully approved:

**Recipients:**
1. Configured team mailboxes (`serviceRequestNotificationRecipients`)
2. CC recipients from configuration (`serviceRequestNotificationCcRecipients`)
3. Additional CC from request (`notificationEmails`)
4. Initiator

**Subject:** `Service Request Approved | {ClientName} [{Reference}]`

**Content:**
- Reference
- Request Type
- Amount (formatted with currency)
- Narration
- Account
- Fee Account
- Instructions
- Initiated By
- Approved By

**Attachments:**
- PDF confirmation with full request details including amount

**Location:** `ServiceUtils.getServiceRequestApprovedEmailNotification(...)` and
`ServiceRequestServiceImpl.sendApprovalNotifications()`



### Rejected Notification

Sent to initiator when request is rejected:

**Subject:** `Your Service Request Has Been Rejected on Online Banking | {ClientName} [{RandomCode}]`

**Content:**
- Reference
- Rejected By
- Reason for Rejection

**Location:** `ServiceUtils.getServiceRequestRejectedEmailNotification(...)`





## Configuration

Add the following to your config server configuration:

```yaml
service-config:
  # Primary notification recipients (e.g., cash management team, business bank)
  serviceRequestNotificationRecipients:
    - cashmanagement@innbucks.co.zw
    - businessbank@innbucks.co.zw

  # Default CC recipients
  serviceRequestNotificationCcRecipients:
    - operations@innbucks.co.zw
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`

**Note:** Additional CC recipients can be specified per-request via the `notificationEmails` field.





## API Endpoints

All endpoints are under `/api/client/service-request/`

### Initiate Request

```
POST /api/client/service-request/initiate
```

**Request Body:**
```json
{
  "type": "CASH_INSTRUCTION",
  "sourceAccount": "account-id",
  "feeAccount": "fee-account-id",
  "amount": "50000.00",
  "narration": "USD 50,000 cash delivery to Branch X",
  "details": "Deliver cash to Branch X by 2pm. Contact John Doe on arrival.",
  "notificationEmails": ["manager@company.com"]
}
```

**Validation:**
- `amount` is required and must be greater than 0
- `sourceAccount` must be cash-request eligible for CASH_INSTRUCTION type (read-only custodial, or full-access USD bank account when `USD_CASH_REQUESTS` is on; wallets excluded)
- Currency is automatically set from the source account

**Response:**
```json
{
  "responseCode": "00",
  "resourceId": "request-id",
  "responseDescription": "Service request has been submitted and is pending approval"
}
```



### Initiate Approval

```
POST /api/client/service-request/initiate/approval
```

**Request Body:**
```json
{
  "requestId": "request-id"
}
```

**Response:**
```json
{
  "responseCode": "00",
  "resourceId": "action-id",
  "tokenReference": "ref-abc-123",
  "deliveryChannel": "email"
}
```



### Approve Request

```
POST /api/client/service-request/approve
```

**Request Body:**
```json
{
  "resourceId": "request-id",
  "actionId": "action-id",
  "token": "123456"
}
```

**Response:**
```json
{
  "id": "request-id",
  "status": "COMPLETED",
  "responseCode": "00",
  "responseDescription": "Service request has been approved and processed successfully"
}
```



### Reject Request

```
POST /api/client/service-request/reject
```

**Request Body:**
```json
{
  "requestId": "request-id",
  "message": "Insufficient documentation provided"
}
```



### Cancel Request

```
POST /api/client/service-request/cancel
```

**Request Body:**
```json
{
  "requestId": "request-id"
}
```



### List Requests (server-side paginated)

```
GET /api/client/service-request/paginated?draw=&start=&length=&search=
```

**Response:** `DataTableDto<ServiceRequestDto>` — feeds the DataTables list directly.

⚠️ **Excludes batch children.** The query filters `batchId IS NULL`, so instructions belonging to a Batch
Cash Requests upload do not appear in the standalone list — they are listed under their batch instead.



### Download Confirmation (PDF)

```
GET /api/client/service-request/{requestId}/report
```

**Response:** `application/pdf` — the confirmation for a single request.



### Resend Token

```
POST /api/client/service-request/resendToken
POST /api/client/service-request/resendToken/alternateChannel
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/api/client/ClientServiceRequestApiController.java`





## Web UI Routes

### Service Requests List

```
GET /service-requests
```

**Template:** `client/service-requests.html`

**Shows:** List of all service requests with initiation form



### Service Request Details

```
GET /service-requests/{requestId}
```

**Template:** `client/service-request-detail.html`

**Shows:** Request details, approval status, approve/reject/cancel actions

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/view/client/ClientServiceRequestController.java`





## Related Documentation

- **[Approval Workflow](approval-workflow.md)** - Multi-level approval system details
- **[Transaction Flow](transaction-flow.md)** - Similar approval pattern for transactions
- **[API Endpoints](../guides/api-endpoints.md)** - Complete API reference
- **[Configuration](../guides/configuration.md)** - System configuration options
