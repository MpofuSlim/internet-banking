# Service Request Flow

**Last Updated:** January 25, 2026

This document explains how service requests work in the InnBucks Online Banking system, covering the complete flow from initiation through approval and notification.

## Table of Contents

- [Overview](#overview)
- [Request Types](#request-types)
- [Entity Model](#entity-model)
- [Initiation Flow](#initiation-flow)
- [Approval Flow](#approval-flow)
- [Rejection Flow](#rejection-flow)
- [Cancellation Flow](#cancellation-flow)
- [Email Notifications](#email-notifications)
- [Configuration](#configuration)
- [API Endpoints](#api-endpoints)
- [Web UI Routes](#web-ui-routes)
- [Related Documentation](#related-documentation)





## Overview

The Service Request feature provides a generic mechanism for clients to submit requests that require approval before processing. Unlike transactions which involve financial transfers, service requests are used for operational instructions that need to be communicated to internal teams (e.g., cash management, business banking).

**Primary Use Case: Cash Instructions**
- Clients with read-only custodial accounts can submit cash instructions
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
| **CASH_INSTRUCTION** | Cash handling instructions for custodial accounts | Read-only accounts only |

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

    // Request details
    private RequestType type;           // CASH_INSTRUCTION, etc.
    private TranStatus status;          // PENDING, PARTIALLY_APPROVED, COMPLETED, etc.
    private String sourceAccount;       // Account number
    private String feeAccount;          // Account for fee deductions
    private String narration;           // Brief summary for easy reference
    private BigDecimal amount;          // Amount for the instruction (required, > 1)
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
- **Source Account** - Read-only custodial account
- **Fee Account** - Account for fee deductions
- **Amount** - The amount for the instruction (required, must be > 1)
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

    // 3. For CASH_INSTRUCTION: Validate account is read-only
    if (RequestType.CASH_INSTRUCTION == serviceRequest.getType()
        && !sourceAccount.isReadOnlyAccount()) {
        return error("Cash instructions can only be initiated for read-only custodial accounts");
    }

    // ... continue processing
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/ServiceRequestServiceImpl.java:63-103`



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

**Location:** `ServiceRequestServiceImpl.java:133-144`



### Step 4: QueuedAction Creation

A QueuedAction is created for the approval workflow:

```java
var queuedAction = QueuedAction.builder()
    .resourceId(serviceRequest.getId())
    .status(ActionStatus.PENDING)
    .createdBy(WebUtil.getUserId())
    .action(Action.SERVICE_REQUEST)
    .clientId(serviceRequest.getClientId())
    .build();

var actionResponse = authorizationService.initiateAction(queuedAction);
```

**Location:** `ServiceRequestServiceImpl.java:116-133`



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

**Location:** `ServiceRequestServiceImpl.java:135-146`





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

**Location:** `ServiceRequestServiceImpl.java:190-226`



### Step 2: Token Entry and Approval

Approver enters 2FA token and submits:

```
POST /api/client/service-request/approve
```

```java
public ServiceRequest processApproval(ActionApprovalRequest request) {
    // 1. Get QueuedAction and ServiceRequest
    var queuedAction = actionService.get(request.getActionId());
    var serviceRequest = get(queuedAction.getResourceId());

    // 2. Authorize the action (validates token)
    var authResponse = authorizationService.authorizeAction(request, queuedAction);

    // 3. Handle response
    if (authResponse.getResponseCode().equals("00")) {
        // FULLY APPROVED
        serviceRequest.getApprovedBy().add(WebUtil.getUserFullName());
        return processApprovedRequest(serviceRequest);

    } else if (authResponse.getResponseCode().equals("01")) {
        // PARTIALLY APPROVED (EXTENDED auth - needs second approver)
        serviceRequest.getApprovedBy().add(WebUtil.getUserFullName());
        serviceRequest.setStatus(TranStatus.PARTIALLY_APPROVED);
        put(serviceRequest);
        return serviceRequest;
    }
}
```

**Location:** `ServiceRequestServiceImpl.java:209-290`



### Step 3: Final Processing

Upon full approval, notifications are sent:

```java
private ServiceRequest processApprovedRequest(ServiceRequest serviceRequest) {
    serviceRequest.setStatus(TranStatus.COMPLETED);
    serviceRequest.setResponseCode("00");
    serviceRequest.setResponseDescription("Service request has been approved and processed successfully");
    put(serviceRequest);

    sendApprovalNotifications(serviceRequest);

    return serviceRequest;
}
```

**Location:** `ServiceRequestServiceImpl.java:312-323`





## Rejection Flow

Approvers can reject requests with a reason:

```
POST /api/client/service-request/reject
```

```java
// In processApproval() when authResponse.getResponseCode() == "02"
serviceRequest.getRejectedBy().add(WebUtil.getUserFullName());
serviceRequest.setStatus(TranStatus.REJECTED);
serviceRequest.setRejectedReason(request.getMessage());
put(serviceRequest);

// Notify initiator of rejection
var initiator = userService.get(serviceRequest.getInitiatedBy());
var notificationContent = getServiceRequestRejectedEmailNotification(serviceRequest);
notificationService.sendEmail(new String[]{initiator.getEmail()}, subject, notificationContent, true);
```

**Location:** `ServiceRequestServiceImpl.java:267-286`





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
    return put(serviceRequest);
}
```

**Eligible Statuses:** INITIATED, PARTIALLY_APPROVED

**Location:** `ServiceRequestServiceImpl.java:228-245`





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

**Location:** `src/main/java/zw/co/innbucks/online/banking/util/ServiceUtils.java:205-232`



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

**Location:** `ServiceUtils.java:234-268` and `ServiceRequestServiceImpl.java:325-365`



### Rejected Notification

Sent to initiator when request is rejected:

**Subject:** `Your Service Request Has Been Rejected on Online Banking | {ClientName} [{RandomCode}]`

**Content:**
- Reference
- Rejected By
- Reason for Rejection

**Location:** `ServiceUtils.java:182-203`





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
- `amount` is required and must be greater than 1
- `sourceAccount` must be a read-only custodial account for CASH_INSTRUCTION type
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



### Get All Requests

```
GET /api/client/service-request/all
```

**Response:** Array of ServiceRequestDto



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
