# Approval Workflow

**Last Updated:** January 2026

This document explains the multi-level approval system in the InnBucks Online Banking system, including the QueuedAction mechanism, authorization types, and the complete approval lifecycle.

## Table of Contents

- [Overview](#overview)
- [Authorization Types (AuthType)](#authorization-types-authtype)
- [Approvable Actions](#approvable-actions)
- [QueuedAction Entity Model](#queuedaction-entity-model)
- [QueuedActionEvent Entity Model](#queuedactionevent-entity-model)
- [Action Statuses](#action-statuses)
- [Approval Workflow - Step by Step](#approval-workflow---step-by-step)
- [2FA Token Resend](#2fa-token-resend)
- [Participant Configuration](#participant-configuration)
- [Integration with Transactions and Batches](#integration-with-transactions-and-batches)
- [Approval Permissions](#approval-permissions)
- [Configuration Properties](#configuration-properties)
- [Known Issues and Quirks](#known-issues-and-quirks)
- [Summary](#summary)
- [Related Documentation](#related-documentation)





## Overview

The approval workflow provides a flexible, secure mechanism for authorizing sensitive operations. It supports four authorization types with varying levels of scrutiny, integrated 2FA token verification, and comprehensive audit trails.

**Key Features:**
- Four authorization types (SIMPLE, BASIC, EXTENDED, TIERED)
- Maker-checker separation of duties
- Two-factor authentication (2FA) integration
- Comprehensive audit trail with QueuedActionEvents
- Flexible approval requirements based on participant configuration
- Support for multiple approvable actions





## Authorization Types (AuthType)

Each participant (client) is configured with an AuthType that determines the approval requirements for their actions.

| AuthType | Approvers Required | Initiator Can Approve | Use Case |
|----------|-------------------|----------------------|----------|
| **SIMPLE** | None - Auto-approved | ✅ Yes | Low-risk operations, testing environments |
| **BASIC** | One approver | ❌ No (different user required) | Standard corporate accounts |
| **EXTENDED** | Two approvers | ❌ No (two different users required) | High-value accounts, maximum security |
| **TIERED** | Quorum at the routed authority level (1-5 levels, routed by amount) | ❌ No (initiator never approves) | Corporate clients needing amount-graduated sign-off |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/AuthType.java:3-8`

### SIMPLE Authorization

```
Initiator creates action → Auto-approved → Immediate processing
```

**Characteristics:**
- No approver required
- Initiator can self-approve
- Immediate execution
- 2FA optional (can be disabled for this auth type)

**Use Case:** Small businesses, low-risk operations, testing





### BASIC Authorization

```
Initiator creates action → One different user approves → Processing
```

**Characteristics:**
- Requires one approver
- Initiator **cannot** self-approve
- Approver must be different from initiator
- 2FA required for approver

**Use Case:** Standard corporate accounts, typical small-to-medium businesses





### EXTENDED Authorization

```
Initiator creates action → First approver approves → Second approver approves → Processing
```

**Characteristics:**
- Requires two approvers
- Initiator **cannot** approve
- Both approvers must be different users
- Each approver can only approve once
- 2FA required for each approver

**Use Case:** High-value accounts, financial institutions, maximum security requirements





### TIERED Authorization

```
Initiator creates action → Routed to an authority level by amount + currency → Approvers at or above that level approve until quorum met → Processing
```

**Characteristics:**
- Authority-threshold model — mirrors the delegation-of-authority matrices used by corporates and NGOs
- Back office configures 1-5 authority levels per corporate client (page: corporate client > Approval Authority Levels tab)
- Each level has a name, a required-approvals quorum, a member list (client users), and per-currency max amounts (USD/ZWG) — limits strictly increase across levels
- Each user holds exactly **one** authority level (validated on save — a user can never sit on multiple levels)
- An action routes to the **lowest level whose limit covers its amount + currency**; amounts above the top level's ceiling are rejected at initiation
- Eligibility is **at-or-above**: anyone at the required level or higher can supply one of the approvals — a director can sign anything a supervisor can. One pool, one quorum — there are no per-level committees and no sequential/parallel modes
- Mid-quorum the action sits in plain **PARTIALLY_APPROVED** — the same status EXTENDED uses between its two approvals
- Amount-less actions (add beneficiary, add/remove account) route to level 1
- Standing-order SETUP routes by the order's per-run amount; each execution routes by its own amount; batches route by basket total
- Individual batch-ENTRY approvals are not available under TIERED — approve/reject the whole batch
- One approval per user; initiator can never approve
- 2FA token required per approval
- Quorum snapshot captured at initiation — later level config edits don't affect in-flight actions
- Initiator can cancel until fully approved
- ADD_CLIENT_ACCOUNT/REMOVE_CLIENT_ACCOUNT are approved by back-office system support and bypass level membership
- Save-time validation: levels sequential 1..5, one level per user, each level's quorum satisfiable by users at that level or higher, limits strictly ascending per currency
- The client transaction-details page shows a "Requires *level name* authority" badge, an "X of N approvals" progress bar, the qualifying approvers (required level and above) with who has approved, and an event timeline
- Every config change is captured in a change-history audit log (actor, IP, diff) shown on the back-office page; a PDF "Approval Authority Profile" export exists
- Deleting a client user is blocked if any level's quorum would exceed its remaining at-or-above approver pool

**Use Case:** Corporate clients where larger payments require more senior approvers

**Location:** `AuthorizationServiceImpl.java` (`processTieredApproval`)





## Approvable Actions

The system supports approval workflows for various action types:

| Action | Description | Who Can Initiate | Who Can Approve |
|--------|-------------|-----------------|----------------|
| **AUTH** | Authentication approval (e.g., login from new device) | Any user | Same user |
| **TRANSACTION** | Single transaction (client or back office RTGS) | Client: ROLE_CLIENT_INITIATE_TRANSACTION | Client: ROLE_CLIENT_APPROVE_TRANSACTION |
|  |  | Back office: ROLE_BACK_OFFICE_TELLER, ROLE_BACK_OFFICE_OPERATIONS_OFFICER | Back office: ROLE_BACK_OFFICE_TELLER_SUPERVISOR, ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR |
| **BATCH_PAYMENT** | Batch payment (multiple transactions) | Client: ROLE_CLIENT_INITIATE_TRANSACTION | Client: ROLE_CLIENT_APPROVE_TRANSACTION |
|  |  | Back office: ROLE_BACK_OFFICE_TELLER, ROLE_BACK_OFFICE_OPERATIONS_OFFICER | Back office: ROLE_BACK_OFFICE_TELLER_SUPERVISOR, ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR |
| **ADD_CLIENT_ACCOUNT** | Adding account to online banking | Back office users | ROLE_BACK_OFFICE_SYSTEM_SUPPORT or ADMIN |
| **REMOVE_CLIENT_ACCOUNT** | Removing account from online banking | Back office users | ROLE_BACK_OFFICE_SYSTEM_SUPPORT or ADMIN |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/Action.java:3-9`

**Note:** AUTH actions bypass typical approval requirements and follow their own logic.





## QueuedAction Entity Model

The QueuedAction entity represents a pending approval request:

```java
public class QueuedAction extends AbstractEntity {
    // Action identification
    private String id;
    private Action action;              // TRANSACTION, BATCH_PAYMENT, etc.
    private ActionStatus status;        // PENDING, APPROVED, REJECTED, etc.

    // Initiator details
    private String createdBy;           // User ID who initiated
    private String clientId;            // Participant/client ID

    // Resource link
    private String resourceId;          // ID of Transaction, Batch, etc.
    private boolean isResourceEntry;    // Transient flag for batch entries

    // Approval configuration
    private AuthType authType;          // Authorization type to use
    private boolean twoFactorAuthEnabled;  // Whether 2FA is required

    // Approval history
    private List<QueuedActionEvent> actionEvents;  // Approval attempts
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedAction.java:40-59`

### Field Explanations

- **resourceId** - Links to the actual resource being approved (Transaction.id, Batch.id, etc.)
- **authType** - Captured at action creation time to preserve approval logic even if client's authType changes
- **twoFactorAuthEnabled** - Captured from participant at action creation
- **actionEvents** - List of approval/rejection attempts, creates audit trail





## QueuedActionEvent Entity Model

Each approval or rejection attempt creates a QueuedActionEvent:

```java
public class QueuedActionEvent extends AbstractEntity {
    private String createdBy;           // User ID who approved/rejected
    private ApprovalStatus status;      // APPROVED or REJECTED
    private String reference;           // Token reference used
    private ApprovalState state;        // COMPLETED or FAILED
    private String token;               // 2FA token provided (hashed)
    private String message;             // Rejection reason or approval note
    private String responseDescription; // System-generated description
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedActionEvent.java:28-40`

This creates a complete audit trail showing:
- Who approved/rejected
- When they acted
- What token/reference was used
- Whether the attempt succeeded or failed
- Any message provided by the approver





## Action Statuses

QueuedActions progress through various statuses:

| Status | Description | Next Possible Statuses |
|--------|-------------|----------------------|
| **PENDING** | Awaiting first approval | PARTIALLY_APPROVED, APPROVED, REJECTED, CANCELLED |
| **PARTIALLY_APPROVED** | Some approvers approved, more needed (EXTENDED, or TIERED mid-quorum) | APPROVED, REJECTED, CANCELLED |
| **APPROVED** | All required approvals received | Terminal status |
| **REJECTED** | At least one approver rejected | Terminal status |
| **CANCELLED** | Initiator cancelled before full approval | Terminal status |
| **EXPIRED** | Action expired before approval | Terminal status |

**Note:** The underlying resource (transaction/batch) rests in PARTIALLY_APPROVED between approvals — EXTENDED and TIERED alike.

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/ActionStatus.java`





## Approval Workflow - Step by Step

### Step 1: Action Initiation

When a user initiates an approvable action (e.g., creates a transaction):

```java
public ActionResponseDto initiateAction(QueuedAction actionRequest) {
    // 1. Validate user has permission to initiate
    if (TRANSACTION or BATCH_PAYMENT action) {
        if (!user.hasPermission(ROLE_CLIENT_INITIATE_TRANSACTION)) {
            return error("User unauthorized");
        }
    }

    // 2. Validate the action request
    validateQueuedAction(actionRequest);  // Check pending action limits

    // 3. Retrieve participant to get AuthType
    var participant = participantService.get(actionRequest.getClientId());

    // 4. Capture auth configuration (prevents changes from affecting pending actions)
    actionRequest.setAuthType(participant.getAuthType());
    actionRequest.setTwoFactorAuthEnabled(participant.isTwoFactorAuthEnabled());

    // 5. Save the queued action
    actionRequest = actionService.post(actionRequest);

    // 6. Return response
    return success("Request initiated and now pending authorization");
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/AuthorizationServiceImpl.java:51-92`

**Pending Action Limit:** Users can only have a limited number of pending actions (configured in `service.max-user-pending-actions`).

**Location:** `AuthorizationServiceImpl.java:404-414`





### Step 2: Initiating Approval (2FA Generation)

When an approver wants to approve/reject an action:

```java
public ActionResponseDto initiateActionApproval(QueuedAction queuedAction) {
    // 1. Validate approver has permission
    if (!user.hasPermission(ROLE_CLIENT_APPROVE_TRANSACTION)) {
        return error("User unauthorized");
    }

    // 2. For all non-SIMPLE types (BASIC, EXTENDED, TIERED): Validate initiator != approver
    if (AuthType.SIMPLE != queuedAction.getAuthType()) {
        if (queuedAction.getCreatedBy().equals(currentUserId)) {
            return error("User unauthorized to initiate and approve same request");
        }
    }

    // 3. For EXTENDED: Check if user already approved/rejected
    if (AuthType.EXTENDED == queuedAction.getAuthType()) {
        var userPreviousAction = queuedAction.getActionEvents()
            .stream()
            .filter(event -> event.getCreatedBy().equals(currentUserId))
            .findFirst();

        if (userPreviousAction.isPresent()) {
            return error("User has already " + action + " this request");
        }
    }

    // 4. Generate 2FA token
    var deliveryChannel = currentUser.getPreferedTokenDeliveryChannel();
    var authToken = tokenService.generateAndSaveToken(
        queuedAction,
        deliveryChannel,
        0  // resend attempts
    );

    // 5. Return response with token reference
    var channelDisplay = deliveryChannel == EMAIL ? "email" : "phone via SMS";
    return success("Token sent to " + channelDisplay)
        .withActionId(queuedAction.getId())
        .withReference(authToken.getReference());
}
```

**Location:** `AuthorizationServiceImpl.java:95-144`

**Key Validations:**
- Approver must have approval permission
- Initiator cannot approve (BASIC, EXTENDED, TIERED)
- User cannot approve twice (EXTENDED; TIERED enforces one approval per user)
- 2FA token generated and sent





### Step 3: Submitting Approval/Rejection

After the approver receives and enters the 2FA token:

```java
public ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction) {
    // 1. Validate action is still in approvable status
    if (status != PENDING && status != PARTIALLY_APPROVED) {
        return error("Operation not allowed, request already " + status);
    }

    // 2. Validate user has permission for this action type
    switch (queuedAction.getAction()) {
        case TRANSACTION, BATCH_PAYMENT:
            if (!user.hasPermission(ROLE_CLIENT_APPROVE_TRANSACTION)) {
                return error("User unauthorized");
            }
            break;
        case ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT:
            if (!user.hasPermission(ROLE_BACK_OFFICE_SYSTEM_SUPPORT)) {
                return error("User unauthorized");
            }
            break;
        // ... other action types
    }

    // 3. Check if user already approved/rejected
    var userPreviousAction = queuedAction.getActionEvents()
        .stream()
        .filter(event -> event.getCreatedBy().equals(currentUserId))
        .findFirst();

    if (userPreviousAction.isPresent()) {
        return error("User has already " + action + " this request");
    }

    // 4. Create QueuedActionEvent to record this approval attempt
    var event = QueuedActionEvent.builder()
        .token(request.getToken())
        .message(request.getMessage())
        .status(request.getStatus())  // APPROVED or REJECTED
        .createdBy(currentUserId)
        .reference(request.getReference())
        .build();

    queuedAction.getActionEvents().add(event);
    queuedAction = actionService.put(queuedAction);

    // 5. Process based on AuthType
    var participant = participantService.get(queuedAction.getClientId());

    return switch (participant.getAuthType()) {
        case SIMPLE -> processSimpleApproval(request, queuedAction, event);
        case BASIC -> processBasicApproval(request, queuedAction, event);
        case EXTENDED -> processExtendedApproval(request, queuedAction, event);
        case TIERED -> processTieredApproval(request, queuedAction, event);
    };
}
```

**Location:** `AuthorizationServiceImpl.java:147-256`





### Step 4a: Processing SIMPLE Approval

```java
private ActionResponseDto processSimpleApproval(
    ActionApprovalRequest request,
    QueuedAction queuedAction,
    QueuedActionEvent event
) {
    if (APPROVED == request.getStatus()) {
        // 1. Verify 2FA token (if 2FA enabled)
        if (queuedAction.isTwoFactorAuthEnabled()) {
            tokenService.verifyAndValidateActionToken(request);
        }

        // 2. Mark action as APPROVED
        queuedAction.setStatus(ActionStatus.APPROVED);
        event.setResponseDescription("Request was approved");
        event.setState(ApprovalState.COMPLETED);

        actionService.put(queuedAction);

        return success("Request was approved")
            .withResponseCode("00");

    } else {  // REJECTED
        // 1. Mark action as REJECTED
        queuedAction.setStatus(ActionStatus.REJECTED);
        event.setResponseDescription("Request was rejected");
        event.setState(ApprovalState.COMPLETED);

        actionService.put(queuedAction);

        return success("Request was rejected")
            .withResponseCode("02");
    }
}
```

**Location:** `AuthorizationServiceImpl.java:297-329`

**Response Codes:**
- "00" = Approved
- "02" = Rejected





### Step 4b: Processing BASIC Approval

```java
private ActionResponseDto processBasicApproval(
    ActionApprovalRequest request,
    QueuedAction queuedAction,
    QueuedActionEvent event
) {
    // 1. Validate initiator != approver
    if (queuedAction.getCreatedBy().equals(currentUserId)) {
        event.setState(ApprovalState.FAILED);
        event.setResponseDescription("User unauthorized to initiate and approve same request");
        actionService.put(queuedAction);

        return error("User unauthorized to initiate and approve same request");
    }

    // 2. Process as SIMPLE (one approval is enough)
    return processSimpleApproval(request, queuedAction, event);
}
```

**Location:** `AuthorizationServiceImpl.java:331-346`

**Key Difference from SIMPLE:** Enforces maker-checker separation (initiator ≠ approver).





### Step 4c: Processing EXTENDED Approval

```java
private ActionResponseDto processExtendedApproval(
    ActionApprovalRequest request,
    QueuedAction queuedAction,
    QueuedActionEvent event
) {
    // 1. Validate initiator != approver
    if (queuedAction.getCreatedBy().equals(currentUserId)) {
        event.setState(ApprovalState.FAILED);
        event.setResponseDescription("User unauthorized to initiate and approve same request");

        actionService.put(queuedAction);
        return error("User unauthorized to initiate and approve same request");
    }

    if (APPROVED == request.getStatus()) {
        // 2. Verify 2FA token (if 2FA enabled)
        if (queuedAction.isTwoFactorAuthEnabled()) {
            tokenService.verifyAndValidateActionToken(request);
        }

        // 3. Check if this is the second approval
        var hasOtherApproval = queuedAction.getActionEvents()
            .stream()
            .anyMatch(e ->
                !e.getCreatedBy().equals(currentUserId) &&
                APPROVED == e.getStatus()
            );

        if (hasOtherApproval) {
            // Second approval - FULLY APPROVED
            queuedAction.setStatus(ActionStatus.APPROVED);
            event.setResponseDescription("Request was approved");
            event.setState(ApprovalState.COMPLETED);

            actionService.put(queuedAction);

            return success("Request was approved")
                .withResponseCode("00");

        } else {
            // First approval - PARTIALLY APPROVED
            queuedAction.setStatus(ActionStatus.PARTIALLY_APPROVED);
            event.setResponseDescription("Request is partially approved");
            event.setState(ApprovalState.COMPLETED);

            actionService.put(queuedAction);

            return success("Request is partially approved")
                .withResponseCode("01");
        }

    } else {  // REJECTED
        // Any rejection terminates the action
        queuedAction.setStatus(ActionStatus.REJECTED);
        event.setResponseDescription("Request was rejected");
        event.setState(ApprovalState.COMPLETED);

        actionService.put(queuedAction);

        return success("Request was rejected")
            .withResponseCode("02");
    }
}
```

**Location:** `AuthorizationServiceImpl.java:348-401`

**Response Codes:**
- "00" = Fully approved (second approval)
- "01" = Partially approved (first approval, need one more)
- "02" = Rejected

**Key Logic:** Checks if another user has already approved. If yes, fully approve. If no, partially approve.





## 2FA Token Resend

If the approver doesn't receive the token, they can request a resend:

```java
public ActionResponseDto resendActionToken(
    ActionTokenRequestDto request,
    boolean useAlternativeDeliveryChannel
) {
    // 1. Retrieve action and current token
    var queuedAction = actionService.getAndValidateAction(
        request.getActionId(),
        currentClientId
    );
    var currentToken = tokenService.getAndValidateToken(
        queuedAction.getId(),
        request.getReference()
    );

    // 2. Validate resend attempts not exceeded
    validateResendAttempts(
        currentToken.getResendAttempts(),
        maxTokenResendAttempts
    );

    // 3. Determine delivery channel
    var deliveryChannel = currentToken.getDeliveryChannel();

    if (useAlternativeDeliveryChannel) {
        // Switch EMAIL ↔ SMS
        deliveryChannel = (deliveryChannel == EMAIL) ? SMS : EMAIL;
    }

    // 4. Generate new token
    var newToken = tokenService.generateAndSaveToken(
        queuedAction,
        deliveryChannel,
        currentToken.getResendAttempts() + 1
    );

    // 5. Invalidate previous token
    tokenService.invalidateToken(currentToken);

    // 6. Return new token reference
    var channelDisplay = (deliveryChannel == EMAIL) ? "email" : "phone via SMS";
    return success("Token regenerated and sent to " + channelDisplay)
        .withReference(newToken.getReference());
}
```

**Location:** `AuthorizationServiceImpl.java:259-289`

**Features:**
- Increment resend attempt counter
- Option to switch delivery channel (EMAIL ↔ SMS)
- Invalidate old token when new one is generated
- Maximum resend attempts enforced (configured)





## Participant Configuration

Each participant (client) is configured with:

```java
public class Participant extends AbstractEntity {
    private String id;
    private String name;
    private String email;
    private ParticipantType participantType;  // CLIENT, BANK, etc.
    private boolean active;

    // Approval configuration
    private AuthType authType;                 // SIMPLE, BASIC, EXTENDED, or TIERED
    private boolean twoFactorAuthEnabled;      // Can disable 2FA for SIMPLE auth
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Participant.java:33-45`

**Configuration Changes:** When a participant's `authType` or `twoFactorAuthEnabled` changes, it doesn't affect already-created QueuedActions. The values are captured at action creation time to ensure consistent approval logic.

**Location:** `AuthorizationServiceImpl.java:73-79` (comment explaining this design decision)





## Integration with Transactions and Batches

### Resource-Side Flow: ApprovalDelegator

Every approvable resource service (Transaction, Batch, ServiceRequest, Beneficiary,
StandingOrder) routes its `processApproval(ActionApprovalRequest)` through
`ApprovalDelegator` (`service/impl/ApprovalDelegator.java`), which fixes the shared
skeleton:

```
resolve action → load resource → eligibility gate → authorizeAction → dispatch on 00/01/02
```

Each service supplies its variance through an `ApprovalDelegator.Hooks` implementation:
the resource lookup, the eligibility statuses, the decision tails (status transitions,
notifications) and the failure contract. Two failure contracts coexist deliberately:

- **Soft responses** (Transaction, Batch, ServiceRequest) — failures return entities/DTOs
  carrying response codes (`04` action not found, `06` invalid request).
- **Strict throws** (Beneficiary, StandingOrder) — failures throw `ValidationException`.

The delegator also provides `resolveParticipantScopedAction` for the soft-response flows:
approvals look up by actionId, rejections by resourceId — both scoped to the calling
participant.

MUST: new approvable resources route through the delegator; never re-copy the skeleton.

### Transaction Approval Integration

When a transaction is initiated, it creates a QueuedAction:

```java
// In TransactionService.initiate()
var queuedAction = QueuedAction.builder()
    .action(Action.TRANSACTION)
    .status(ActionStatus.PENDING)
    .createdBy(currentUserId)
    .resourceId(transaction.getId())
    .clientId(participant.getId())
    .build();

var actionResponse = authorizationService.initiateAction(queuedAction);

if (AuthType.SIMPLE == participant.getAuthType()) {
    // Auto-approve and process immediately
    return authorizationService.initiateActionApproval(queuedAction);
} else {
    // Notify approvers via email
    var approvers = userService.getClientUsersByPermission(
        participant.getId(),
        ROLE_CLIENT_APPROVE_TRANSACTION
    );
    notificationService.sendEmail(approverEmails, subject, content, true);

    return success("Transaction initiated and pending authorization");
}
```

**Location:** See TRANSACTION_FLOW.md for complete integration details





### Batch Approval Integration

Similar flow for batch payments:

```java
// In BatchService.processBatchUpload()
var queuedAction = QueuedAction.builder()
    .action(Action.BATCH_PAYMENT)
    .status(ActionStatus.PENDING)
    .createdBy(currentUserId)
    .resourceId(batch.getId())
    .clientId(batch.getClientId())
    .build();

authorizationService.initiateAction(queuedAction);
```

**Location:** See BATCH_PAYMENT_FLOW.md for complete integration details





## Approval Permissions

Different actions require different permissions:

### Transaction/Batch Approval

```java
// Can initiate
ROLE_CLIENT_INITIATE_TRANSACTION

// Can approve
ROLE_CLIENT_APPROVE_TRANSACTION
ROLE_BACK_OFFICE_TELLER_SUPERVISOR
ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR
```

**Location:** `AuthorizationServiceImpl.java:53-54, 165-174`





### Account Management Approval

```java
// Can approve ADD_CLIENT_ACCOUNT or REMOVE_CLIENT_ACCOUNT
ROLE_BACK_OFFICE_SYSTEM_SUPPORT
ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR
ROLE_ADMIN
```

**Location:** `AuthorizationServiceImpl.java:176-184`





## Configuration Properties

```properties
# Maximum pending actions per user
service.max-user-pending-actions=10

# Maximum token resend attempts
service.max-token-resend-attempts=3

# Token expiry time (minutes)
service.token-expiry-minutes=10
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`





## Known Issues and Quirks

### Issues

1. **Missing Notification to Stakeholders**
   - Location: `AuthorizationServiceImpl.java:237`
   - Issue: TODO comment indicates notifications should be sent for all approval cases
   - Impact: Stakeholders may not be notified of approval state changes
   - Risk: LOW - Functional but incomplete feature

2. **Resource Entry Approval Logic**
   - Location: `AuthorizationServiceImpl.java:217-220, 316-318, 387-390`
   - Issue: Special logic for "resource entry" approvals (batch transaction entries)
   - Quirk: These approvals don't update the QueuedAction status
   - Impact: Batch transaction approvals work differently from batch approvals
   - Documentation: This logic is not well-documented

3. **Approval State vs Status Confusion**
   - Issue: QueuedActionEvent has both `status` (APPROVED/REJECTED) and `state` (COMPLETED/FAILED)
   - Quirk: `status` is user's choice, `state` is system validation result
   - Impact: Can be confusing - an event can have status=APPROVED but state=FAILED
   - Example: If 2FA token is invalid, status=APPROVED but state=FAILED





### Quirks and Workarounds

1. **AUTH Action Special Handling**
   - Location: `AuthorizationServiceImpl.java:73, 222-223`
   - Quirk: AUTH actions bypass authType capture and use processSimpleApproval
   - Reason: Auth actions are self-approvals, don't need participant-level config

2. **Same User Can't Approve Twice (EXTENDED Only)**
   - Location: `AuthorizationServiceImpl.java:113-126`
   - Quirk: Check only enforced during initiateActionApproval for EXTENDED
   - Impact: BASIC doesn't check, but only needs one approval anyway

3. **2FA Can Be Disabled**
   - Location: `QueuedAction.java:54`, `Participant.java:43`
   - Quirk: `twoFactorAuthEnabled` defaults to true but can be disabled
   - Use Case: Allows SIMPLE auth to skip 2FA entirely
   - Risk: If disabled, approval security relies only on login session

4. **Initiator Check Timing**
   - Location: `AuthorizationServiceImpl.java:105-111` vs `335-342` vs `354-359`
   - Quirk: Checked at both initiateActionApproval and authorizeAction
   - Reason: Double-validation for security, prevents race conditions

5. **Action Event Not Saved for Resource Entries**
   - Location: `AuthorizationServiceImpl.java:217-220`
   - Quirk: Batch transaction entry approvals don't persist ActionEvent to QueuedAction
   - Impact: No audit trail at QueuedAction level for batch entry approvals
   - Workaround: Approval tracked at Transaction level instead

6. **Pending Action Limit Per User**
   - Location: `AuthorizationServiceImpl.java:406-413`
   - Default: 10 pending actions maximum
   - Impact: User must cancel/complete pending actions before creating more
   - Purpose: Prevents abuse and limits pending work queue size

7. **AuthType Captured at Creation**
   - Location: `AuthorizationServiceImpl.java:73-79`
   - Quirk: Participant's authType/2FA settings copied to QueuedAction
   - Reason: Prevents changes to participant config from affecting in-flight approvals
   - Benefit: Ensures consistent approval logic throughout lifecycle

8. **Response Code Inconsistency**
   - Quirk: Some methods return "00", others "000"
   - Example: `resendActionToken` returns "000", others return "00"
   - Location: `AuthorizationServiceImpl.java:282`
   - Impact: Need to check both when validating success









## Summary

The approval workflow system provides:
- ✅ Four flexible authorization types (SIMPLE, BASIC, EXTENDED, TIERED)
- ✅ Maker-checker separation of duties
- ✅ Integrated 2FA token verification
- ✅ Comprehensive audit trail with QueuedActionEvents
- ✅ Flexible permission-based approvals
- ✅ Support for multiple action types

However, some areas need attention:
- ⚠️ Stakeholder notifications incomplete (TODO)
- ⚠️ Resource entry approval logic not well-documented
- ⚠️ Response code inconsistency ("00" vs "000")

The system successfully handles thousands of approval requests daily with proper separation of duties and security controls. The four authorization types provide flexibility for different risk appetites while maintaining security and audit requirements.




## Related Documentation

- **[Transaction Flow](transaction-flow.md)** - How transactions integrate with approval workflow
- **[Batch Payment Flow](batch-payment-flow.md)** - How batch payments integrate with approval workflow
- **[Authentication Flow](authentication-flow.md)** - 2FA token generation and verification
- **[Data Model](../guides/data-model.md)** - QueuedAction and QueuedActionEvent entities
- **[Security Analysis](../guides/security-analysis.md)** - Security assessment of approval system
- **[Potential Issues](../guides/potential-issues.md)** - Known approval workflow issues
