# Approval Workflow

**Last Updated:** July 2026

This document explains the multi-level approval system in the InnBucks Online Banking system, including the QueuedAction mechanism, authorization types, and the complete approval lifecycle.

## Table of Contents

- [Overview](#overview)
- [Authorization Types (AuthType)](#authorization-types-authtype)
- [Approvable Actions](#approvable-actions)
- [QueuedAction Entity Model](#queuedaction-entity-model)
- [QueuedActionEvent Entity Model](#queuedactionevent-entity-model)
- [Action Statuses](#action-statuses)
- [Approval Workflow - Step by Step](#approval-workflow---step-by-step)
- [Gate Ordering — a Load-Bearing Invariant](#gate-ordering--a-load-bearing-invariant)
- [Department Segregation](#department-segregation)
- [Auditing Approvals](#auditing-approvals)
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

**Self-service actions (forced SIMPLE):** `Action.ZIMRA_REGISTRATION` (a corporate nominating its own ZIMRA TIN
and tax accounts) is decided by its initiator whatever the participant's AuthType. `initiateActionInternal`
forces `AuthType.SIMPLE` on the queued action BEFORE the TIERED block (2FA still follows the participant),
`isClientApprover` is INITIATE-based for it, and both `initiateActionApproval` and `authorizeAction` refuse
anyone but the initiator — a colleague with the same permission, the company's approvers and the back office
included. Membership is the one `isSelfServiceAction` list in `AuthorizationServiceImpl`.
- 2FA optional (can be disabled for this auth type)

**The bank's own registration.** The same action serves the back office registering the BANK's ZIMRA tax
accounts: the registrant is then the back-office participant, the capture authority is
`ZIMRA_TAX_PAY_INITIATE` (both `hasBackOfficeInitiatePermission` and `hasBackOfficeApprovePermission` map
`ZIMRA_REGISTRATION` to it, because the capturer confirms their own capture), and the initiator-only rule
holds exactly as for a client: a second finance officer, the tax approver and an admin who did not capture
it are all refused. A back-office holder cannot reach a CLIENT's registration: the service scopes every
lookup to the session participant. Department segregation applies and always passes (initiator = confirmer).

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

The `Action` enum has **nine** values:

| Action | Description | Who Can Initiate | Who Can Approve |
|--------|-------------|-----------------|----------------|
| **AUTH** | Authentication approval (e.g. login from a new device) | Any user | Same user (self-service) |
| **TRANSACTION** | Single transaction (client or back office) | Client: `ROLE_CLIENT_INITIATE_TRANSACTION` · Back office: **`TRANSFER_INITIATE`** | Client: `ROLE_CLIENT_APPROVE_TRANSACTION` · Back office: **`TRANSFER_APPROVE`** |
| **BATCH_PAYMENT** | Batch payment (many transactions) | Client: `ROLE_CLIENT_INITIATE_TRANSACTION` · Back office: **`BATCH_INITIATE`** | Client: `ROLE_CLIENT_APPROVE_TRANSACTION` · Back office: **`BATCH_APPROVE`** |
| **SERVICE_REQUEST** | Client service request | `ROLE_CLIENT_INITIATE_TRANSACTION` | `ROLE_CLIENT_APPROVE_TRANSACTION` |
| **SERVICE_REQUEST_BATCH** | CSV batch of service requests — one upload, one approval | `ROLE_CLIENT_INITIATE_TRANSACTION` | `ROLE_CLIENT_APPROVE_TRANSACTION` |
| **ADD_BENEFICIARY** | Adding a saved beneficiary | Client | `ROLE_CLIENT_APPROVE_TRANSACTION` |
| **STANDING_ORDER** | Recurring payment setup | Client | `ROLE_CLIENT_APPROVE_TRANSACTION` |
| **ADD_CLIENT_ACCOUNT** | Linking an account to online banking | Back office | **`CORPORATE_ACCOUNTS_MANAGE`** or **`ROLE_ADMIN`** |
| **REMOVE_CLIENT_ACCOUNT** | Unlinking an account | Back office | **`CORPORATE_ACCOUNTS_MANAGE`** or **`ROLE_ADMIN`** |
| **BANK_TAX_PAYMENT** | The bank paying its OWN ZIMRA domestic tax from the back office. A `Transaction` on the standard path; the value is chosen inside `TransactionServiceImpl.initiate` from what the row is, never by a caller | Back office: **`ZIMRA_TAX_PAY_INITIATE`** | Back office: **`ZIMRA_TAX_PAY_APPROVE`** (never a client approver, never `TRANSFER_APPROVE`; maker ≠ checker; department segregation applies) |

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/enums/Action.java`

> ⚠️ **The `ROLE_BACK_OFFICE_TELLER` / `ROLE_BACK_OFFICE_OPERATIONS_*` stream model is GONE.** Back-office
> authority is now by **granular permission** — any holder of the action's approve permission may decide,
> still subject to maker ≠ checker and 2FA. Team scoping is handled separately, by
> [Department Segregation](#department-segregation).

**Note:** AUTH actions are self-approvals — they bypass the authType capture and always run through
`processSimpleApproval`.

**Adding a new approvable Action?** Two wirings are mandatory or it silently half-works:
1. **`audit/ApprovalAuditActions.java`** — map the resource type + approved/verified/rejected audit
   actions, or its approvals are **never recorded**. `ApprovalAuditActionsTest` fails the build if you
   forget.
2. **`TokenServiceImpl`'s switch** — or the **2FA OTP is never delivered** and the action can't be approved
   at all.
Also wire it into `AuthorizationServiceImpl.authorizeAction()`'s permission switch, or it falls to the
`default ->` arm and is refused as unauthorized.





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
    private String groupId;             // Initiator's DEPARTMENT — stamped at initiation
    private boolean systemInitiated;    // Set in-process by trusted schedulers only

    // Resource link
    private String resourceId;          // ID of Transaction, Batch, etc.
    private boolean isResourceEntry;    // @Transient flag for batch-entry decisions

    // Approval configuration — SNAPSHOTTED at creation
    private AuthType authType;             // Authorization type to use
    private boolean twoFactorAuthEnabled;  // Whether 2FA is required
    private Integer requiredTier;                     // TIERED: the authority level the AMOUNT routed to
    private Map<Integer, Integer> tierQuorumSnapshot; // TIERED: level → required approvals, at creation

    // Approval history
    private List<QueuedActionEvent> actionEvents;  // Approval attempts
    private Long version;                          // Optimistic lock
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedAction.java`

### Field Explanations

- **resourceId** - Links to the resource being approved (`Transaction.id`, `Batch.id`, …)
- **authType** / **twoFactorAuthEnabled** - Captured at creation so a later change to the participant's
  config cannot alter an in-flight approval
- **requiredTier** *(TIERED)* - The authority level the action's **amount + currency** routed to. Computed
  once, at initiation
- **tierQuorumSnapshot** *(TIERED)* - **Point-in-time policy binding.** Completion reads the quorum from
  this snapshot, **never live tier config**, so a later back-office edit to the levels cannot move — or
  **auto-complete** — an action already in flight
- **groupId** - The initiator's department, stamped centrally at initiation (every queued action is
  persisted through one path). Department segregation matches an approver against it without re-loading
  the initiator
- **systemInitiated** - Skips the initiate-permission check for scheduled/system callers (standing-order
  per-execution emission runs on a job thread with **no SecurityContext**, so the check could never pass).
  Set **only in-process by trusted schedulers — never bound from a request body**
- **actionEvents** - Approval/rejection attempts; the audit trail at action level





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

There are **two overloads**. Amount-bearing actions (Transaction, Batch, CashInstruction, Standing Order)
MUST use the **amount-aware** one — it is what lets TIERED route the action to an authority level. Pass the
no-arg overload from an amount-bearing caller and **every action is dead on submit at a TIERED client**.

```java
public ActionResponseDto initiateAction(QueuedAction actionRequest, BigDecimal amount, Currency currency);
public ActionResponseDto initiateAction(QueuedAction actionRequest);   // amount-less actions only
```

```java
private ActionResponseDto initiateActionInternal(QueuedAction actionRequest,
                                                 BigDecimal amount, Currency currency) {

    // 1. Initiate permission — client OR back office (TRANSFER_INITIATE / BATCH_INITIATE).
    //    Skipped for systemInitiated actions: a scheduler thread has no SecurityContext.
    if (!actionRequest.isSystemInitiated() && (TRANSACTION | BATCH_PAYMENT | SERVICE_REQUEST
                                               | SERVICE_REQUEST_BATCH)) {
        if (!isClientInitiator && !isBackOfficeInitiator) {
            return error(FORBIDDEN, "User unauthorized for requested action");
        }
    }

    // 2. Pending-action limit — THROWS ValidationException (does NOT return an error response)
    validateQueuedAction(actionRequest);

    var participant = participantService.get(actionRequest.getClientId());

    if (Action.AUTH != actionRequest.getAction()) {
        // 3. SNAPSHOT the auth config, so a later change to the participant cannot alter an
        //    in-flight approval.
        actionRequest.setAuthType(participant.getAuthType());
        actionRequest.setTwoFactorAuthEnabled(participant.isTwoFactorAuthEnabled());

        // 4. TIERED AUTHORITY ROUTING
        if (AuthType.TIERED == actionRequest.getAuthType()) {
            var tiers = approvalTierService.getTiers(actionRequest.getClientId());

            if (amount != null && currency != null) {
                try {
                    actionRequest.setRequiredTier(
                            approvalTierService.determineRequiredTier(tiers, amount, currency));
                } catch (ValidationException e) {
                    // ⛔ Tier-routing failures MUST surface as a FAILURE RESPONSE, never a throw.
                    // A checked exception escaping here COMMITS under jakarta @Transactional, and the
                    // caller's already-saved resource would be stranded as an UNAPPROVABLE ORPHAN with
                    // no queued action. Callers handle a non-"00" by erroring/cancelling their resource.
                    return error(INVALID_REQUEST, e.getMessage());
                }
            } else if (isAmountLessAction(actionRequest.getAction())) {
                actionRequest.setRequiredTier(1);      // add beneficiary, add/remove account
            } else {
                return error(INVALID_REQUEST, "Approval tier could not be determined for this action");
            }

            // 5. QUORUM SNAPSHOT — capture the required-approval counts NOW. Completion reads the
            //    quorum from this snapshot, NEVER live tier config, so a back-office edit to the
            //    levels can't move (or AUTO-COMPLETE) an action already in flight.
            actionRequest.setTierQuorumSnapshot(
                    approvalTierService.captureQuorumSnapshot(tiers, actionRequest.getRequiredTier()));
        }
    }

    // 6. Stamp the initiator's DEPARTMENT — centrally, because every queued action, whatever its
    //    builder, is persisted through this one path.
    actionRequest.setGroupId(WebUtil.getGroupId());

    actionRequest = actionService.post(actionRequest);
    return success("Request initiated and now pending authorization");   // "00"
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/AuthorizationServiceImpl.java`
(`initiateActionInternal`)

**Pending Action Limit:** a user may hold at most `service-config.max-user-pending-actions` (default **5**)
pending actions *of the same action type*. Exceeding it **throws a `ValidationException`** — it does not
return an error response, unlike every other refusal in this method.

**`initiateAction` does NOT notify approvers.** Every resource notifies its own (see
[Integration](#integration-with-transactions-and-batches)).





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

    // 3. DEPARTMENT SEGREGATION — a back office approver may only act on work initiated in their
    //    own department. Layered after the permission and maker-checker checks.
    if (segregationError != null) return segregationError;

    // 4. For EXTENDED **and TIERED**: has this user already made a decision?
    //    Only a COMPLETED event counts as a prior decision — an interrupted attempt (a bad 2FA
    //    token) is NOT a decision and must not lock the user out of retrying.
    if (AuthType.EXTENDED == queuedAction.getAuthType()
            || AuthType.TIERED == queuedAction.getAuthType()) {
        // TIERED extends the rule ACROSS ALL LEVELS: a Director who approved at Level 1 cannot
        // also stand in as a Level 2 approver.
        Optional<QueuedActionEvent> prior = queuedAction.findCompletedDecisionBy(WebUtil.getUserId());
        if (prior.isPresent()) {
            return error(FORBIDDEN, "The user has already " + prior.get().getStatus() + " this request");
        }
    }

    // 5. TIERED eligibility — the user's authority level must be AT OR ABOVE the action's required
    //    level (a senior approver's signature covers any lower level's requirement). Back-office
    //    approved actions (account add/remove) are exempt: BO staff hold no client authority level.
    if (TIERED && !isBackOfficeApprovedAction(action) && !isEligibleApprover(...)) {
        return error(FORBIDDEN, "This request needs approvers with a higher approval level");
    }

    // 6. Generate + send the 2FA token
    var authToken = tokenService.generateAndSaveToken(queuedAction, deliveryChannel, 0);
    return success(...).withActionId(...).withReference(authToken.getReference());
}
```

**Location:** `AuthorizationServiceImpl.initiateActionApproval`

**Key Validations:**
- Approver must hold the approve permission (client or back-office granular)
- Initiator cannot approve (BASIC, EXTENDED, TIERED)
- **Department segregation** (back office, when enabled)
- **User cannot decide twice — EXTENDED *and* TIERED.** Only **COMPLETED** events count as a prior
  decision; an interrupted attempt is not a decision
- **TIERED**: authority level must be at or above the required level
- 2FA token generated and sent





### Step 3: Submitting Approval/Rejection

After the approver receives and enters the 2FA token:

```java
public ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction) {

    // 0. Serialize concurrent approvals of the SAME action. lockForApproval takes a pessimistic row
    //    lock AND REFRESHES from committed state (a plain locking query returns the already-managed
    //    stale instance when the caller pre-loaded the action). The second of two racing approvers
    //    therefore waits, then decides on what the first committed — no double-advance.
    queuedAction = actionService.lockForApproval(queuedAction.getId()).orElse(queuedAction);

    // 1. Still approvable? (PENDING or PARTIALLY_APPROVED — terminal states never are)
    if (!isApprovableStatus(queuedAction.getStatus())) {
        return error(INVALID_REQUEST, "Operation not allowed, requested is already: " + status);
    }

    // 2. ⛔ ENTRY-LEVEL DECISIONS ARE REJECTION-ONLY — FOR EVERY AUTH TYPE.
    //    A resource-entry approval deliberately persists no event (entries must not mutate parent
    //    action state) — but the approve branch below would still flip the PARENT action APPROVED and
    //    dispatch that ONE child, ORPHANING THE REST and leaving the batch permanently unapprovable.
    //    Refused centrally, up front, before any state mutation.
    if (resourceEntry && ApprovalStatus.APPROVED == request.getStatus()) {
        return error(INVALID_REQUEST, "Individual entries can only be rejected, not approved — "
                                    + "approve the whole batch");
    }

    // 3. Approve permission for this action type
    switch (queuedAction.getAction()) {
        case AUTH -> { /* every user may process their own auth action */ }
        case TRANSACTION, BATCH_PAYMENT, SERVICE_REQUEST, SERVICE_REQUEST_BATCH,
             ADD_BENEFICIARY, STANDING_ORDER -> {
            if (!isClientApprover && !isBackOfficeApprover) return error(FORBIDDEN, ...);
        }
        case ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT -> {
            if (!hasPermission(CORPORATE_ACCOUNTS_MANAGE) && !hasPermission(ROLE_ADMIN))
                return error(FORBIDDEN, ...);
        }
        default -> { return error(FORBIDDEN, ...); }   // an unmapped Action is REFUSED, not allowed
    }

    // 4. Already decided? Re-checked here for EVERY auth type as a RACE SAFETY NET (initiateActionApproval
    //    already checked, for EXTENDED/TIERED). Only COMPLETED events count.
    if (findUserPriorEvent(queuedAction).isPresent()) return error(INVALID_REQUEST, ...);

    // 5. Department segregation — re-checked, and deliberately BEFORE any event is persisted.
    if (segregationError != null) return segregationError;

    // 6. TIERED — re-check level eligibility at SUBMIT time: membership may have changed since the
    //    token was issued, and a stale token alone does not justify approval.
    //    (Entry decisions are refused outright under TIERED — even rejections.)

    // ────────────────────────────────────────────────────────────────────────────────────────────
    // 7. ⛔ MAKER-CHECKER AND 2FA RUN **BEFORE** THE EVENT IS PERSISTED. See "Gate Ordering" below.
    // ────────────────────────────────────────────────────────────────────────────────────────────
    if (makerCheckerEnforced && isInitiatorActing(queuedAction)) {
        return error(FORBIDDEN, SAME_INITIATOR_AND_APPROVER_ERROR);
    }
    if (ApprovalStatus.APPROVED == request.getStatus() && queuedAction.isTwoFactorAuthEnabled()) {
        tokenService.verifyAndValidateActionToken(request);
    }

    // 8. NOW persist the event (skipped entirely for resource entries — they never mutate the parent)
    QueuedActionEvent event = buildApprovalEvent(request, queuedAction);
    if (!queuedAction.isResourceEntry()) {
        actionService.persistEvent(event);           // persist FIRST, so it is managed before the
        queuedAction.getActionEvents().add(event);   // parent merge — else the merge persists a COPY
        queuedAction = actionService.put(queuedAction);
    }

    if (Action.AUTH == queuedAction.getAction()) {
        return processSimpleApproval(request, queuedAction, event);
    }

    // 9. Dispatch on the QueuedAction's SNAPSHOTTED authType — NOT the live participant's.
    //    In-flight actions must complete under the rules that applied when they were initiated,
    //    even if back office has since changed the participant's auth configuration.
    return switch (queuedAction.getAuthType()) {
        case SIMPLE   -> processSimpleApproval(request, queuedAction, event);
        case BASIC    -> processBasicApproval(request, queuedAction, event);
        case EXTENDED -> processExtendedApproval(request, queuedAction, event);
        case TIERED   -> processTieredApproval(request, queuedAction, event);
        default       -> error(FORBIDDEN, "Unsupported authorization type");
    };
}
```

**Location:** `AuthorizationServiceImpl.authorizeAction`





### Step 4a: Processing SIMPLE Approval

By the time any `processXxxApproval` runs, **every gate has already passed** — maker-checker, 2FA, level
eligibility and department segregation were all enforced in `authorizeAction` **before the event was
persisted**. These methods therefore only perform the state transition.

```java
private ActionResponseDto processSimpleApproval(
    ActionApprovalRequest request,
    QueuedAction queuedAction,
    QueuedActionEvent event
) {
    if (APPROVED == request.getStatus()) {
        // 2FA was verified BEFORE this event was persisted (authorizeAction's pre-persist gate).
        queuedAction.setStatus(ActionStatus.APPROVED);
        event.setResponseDescription("Request was approved");
        response.setResponseCode("00");

    } else {  // REJECTED
        // Resource-entry rejections do NOT touch the parent action's state
        if (!queuedAction.isResourceEntry()) {
            queuedAction.setStatus(ActionStatus.REJECTED);
        }
        event.setResponseDescription("Request was rejected");
        response.setResponseCode("02");
    }

    event.setState(ApprovalState.COMPLETED);
    actionService.put(queuedAction);
    return response;
}
```

**Location:** `AuthorizationServiceImpl.processSimpleApproval`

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
    // Initiator refusal + 2FA were enforced by authorizeAction's PRE-PERSIST gate; a single approver
    // beyond that is identical to SIMPLE completion.
    return processSimpleApproval(request, queuedAction, event);
}
```

**Location:** `AuthorizationServiceImpl.processBasicApproval`

**Key Difference from SIMPLE:** maker-checker separation (initiator ≠ approver) — but that is enforced
**upstream in `authorizeAction`**, not here. `processBasicApproval` is now *literally* a delegation to
`processSimpleApproval`.





### Step 4c: Processing EXTENDED Approval

```java
private ActionResponseDto processExtendedApproval(
    ActionApprovalRequest request,
    QueuedAction queuedAction,
    QueuedActionEvent event
) {
    // Initiator refusal + 2FA were enforced by authorizeAction's PRE-PERSIST gate; by here the event
    // is legitimate and only the approve/reject state transition remains.

    if (APPROVED == request.getStatus()) {

        // Is there a prior approval by a DIFFERENT user? It only counts if it COMPLETED the full gate
        // sequence — a persisted-but-unverified event (state null/FAILED) must NEVER satisfy the
        // second approver. The same invariant TIERED's quorum enforces via countCompletedApprovals().
        var hasOtherApproval = queuedAction.getActionEvents()
            .stream()
            .anyMatch(e ->
                !e.getCreatedBy().equals(currentUserId) &&
                APPROVED == e.getStatus() &&
                ApprovalState.COMPLETED == e.getState()     // ← load-bearing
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

**Location:** `AuthorizationServiceImpl.processExtendedApproval`

**Response Codes:**
- "00" = Fully approved (second approval)
- "01" = Partially approved (first approval, need one more)
- "02" = Rejected

**Key Logic:** checks whether another user has already **COMPLETED** an approval. If yes, fully approve;
if no, partially approve.




### Step 4d: Processing TIERED Approval

TIERED is an **authority-threshold** model: **ONE qualifying pool, ONE quorum**. There are no per-level
committees and no sequential/parallel modes.

```java
private ActionResponseDto processTieredApproval(...) {
    // Initiator refusal, authority-level eligibility and 2FA were ALL enforced by authorizeAction
    // BEFORE the event was persisted. ⛔ Do NOT add gates that can fail below this point: the event
    // is already flushed, and a refused-but-persisted APPROVED event would POISON THE QUORUM.

    if (APPROVED == request.getStatus()) {
        // Mark COMPLETED *before* counting, so the quorum holds ONE invariant: only COMPLETED
        // approval events count. A stored APPROVED event that never finished the gate sequence
        // (state null/FAILED) must never satisfy the quorum.
        event.setState(ApprovalState.COMPLETED);

        long approvals = queuedAction.countCompletedApprovals();
        int  required  = requiredApprovalsFor(queuedAction);   // ← from the SNAPSHOT

        queuedAction.setStatus(approvals >= required ? APPROVED : PARTIALLY_APPROVED);
        response.setResponseCode(approvals >= required ? "00" : "01");

    } else {
        queuedAction.setStatus(ActionStatus.REJECTED);         // rejection is terminal
        response.setResponseCode("02");
    }
    ...
}
```

Counting *completed approval events* is counting *qualified, distinct approvers* — because one-vote-per-user
and level eligibility are both enforced **before** the event persists.

#### The quorum comes from the SNAPSHOT

```java
private int requiredApprovalsFor(QueuedAction queuedAction) {
    Integer level = queuedAction.getRequiredTier();
    if (level == null) {
        // FAIL LOUD + roll back: a TIERED action with no required level cannot decide its quorum,
        // and the approval event is already persisted by this point.
        throw new IllegalStateException("TIERED action has no required authority level — refusing");
    }
    var snapshot = queuedAction.getTierQuorumSnapshot();
    if (snapshot != null && snapshot.get(level) != null) {
        return snapshot.get(level);           // point-in-time policy binding
    }
    // Defensive fallback to live config (new actions always carry a snapshot)
    return approvalTierService.getRequiredApprovals(queuedAction.getClientId(), level);
}
```

> ⛔ **`getRequiredApprovals` FAILS CLOSED — it throws rather than defaulting to 0.** Defaulting to 0 would
> auto-satisfy the quorum check (`approvals >= 0`) and **complete an approval with ZERO votes** whenever the
> tier row is missing.

#### Routing — `determineRequiredTier`

Returns the **first (lowest) level whose per-currency max covers the amount**. Rules:

- Amount-less actions (add beneficiary, add/remove account) route to **level 1**.
- Batches route by the **basket total**; standing-order setup by the per-run amount; each execution by its
  own amount.
- **An amount above the TOP level's ceiling is REJECTED at initiation** — the top level is an **absolute
  ceiling, not a fallback**. Widening it is an admin action, not a runtime decision.
- No tiers configured, or the currency not covered → also refused at initiation.
- **Maximum 5 levels**, sequential from 1, limits strictly ascending per currency, one level per user, and
  each level's quorum must be satisfiable by the pool of users at that level **or higher**.

Eligibility is **at-or-above**: anyone at the required level or higher may supply one of the approvals — a
director can sign anything a supervisor can.

**Location:** `AuthorizationServiceImpl.processTieredApproval`, `requiredApprovalsFor` ·
`ApprovalTierServiceImpl.determineRequiredTier`, `getRequiredApprovals`, `captureQuorumSnapshot`




## Gate Ordering — a Load-Bearing Invariant

> ⛔ **Maker-checker AND 2FA verification run BEFORE the approval event is persisted.** Do not "tidy" a
> gate back down into the `processXxxApproval` methods.

**Why.** The approval event is persisted with `status = APPROVED` *ahead of* the dispatch. Under **jakarta
`@Transactional`**, a **checked** `ValidationException` — exactly what a bad 2FA token throws — **COMMITS
rather than rolls back**. So a gate that fails *after* the event has flushed leaves behind an **`APPROVED` /
`state = null` POISON EVENT**:

- it **shows as approved**, yet
- it **never completes**, and
- because only `COMPLETED` events count toward the quorum, the request can **never reach its required
  approvals** — it stays `PARTIALLY_APPROVED` **forever**.

Worse, treating such an event as a prior decision would **permanently lock that user out of retrying**.
Hence the companion rule:

> **Only `COMPLETED` events count as a prior decision.** An interrupted attempt — a bad 2FA token, a
> half-finished approval — **is not a decision**. Let the user try again.

Both rules run through one entity-level helper (`findCompletedDecisionBy` / `countCompletedApprovals`), so
the engine, the tier UI context and the per-member badge cannot drift apart.

Previously only TIERED gated pre-persist; EXTENDED/BASIC/SIMPLE verified *inside* their process methods,
after persistence, and so could leave poison events behind.

**Corollary — entry-level decisions are REJECTION-ONLY, for every auth type.** A resource-entry approval
deliberately persists no event (entries must not mutate parent action state), but the approve branch would
still flip the **parent** action APPROVED and dispatch that one child — **orphaning the rest** and leaving
the batch permanently unapprovable. Refused centrally in `authorizeAction`, before any state mutation.
(TIERED refuses entry **rejection** too: its completion is event-count-based, so an entry decision could
never reach the quorum and the statuses it computed would corrupt the batch-level approval.)




## Department Segregation

When `service-config.department-segregation-enabled` is on (**default: true**), a **back-office** approver
may only act on work **initiated within their own department**.

An approval is **blocked** iff **all** of:

1. segregation is enabled, **and**
2. the caller is approving via a **back-office approve permission** (`hasBackOfficeApprovePermission` only
   matches `TRANSACTION` / `BATCH_PAYMENT` — client approvals and non-maker-checker actions are never
   department-scoped), **and**
3. **both** the initiator and the approver carry a department, **and**
4. those departments **differ**.

**The both-must-have-a-department rule is the break-glass.** Admin and system support carry no department
and so approve across all of them; and a gradual rollout, where some users are not yet assigned, still
works. The kill-switch covers the emergency where cross-team approval is needed without unassigning
everyone.

The gate runs at **BOTH** `initiateActionApproval` **and** `authorizeAction` — and in `authorizeAction` it
sits **deliberately BEFORE any event is persisted**, for exactly the reason in
[Gate Ordering](#gate-ordering--a-load-bearing-invariant): a refused-but-flushed event would poison the
quorum.

No initiator re-load is needed — the action's `groupId` was stamped with the initiator's department at
initiation.

**Approver notification agrees with the gate:** back-office-initiated work notifies only approvers in the
initiator's department when segregation is on. Otherwise every approve-permission holder is emailed about
work they cannot approve.

**Location:** `AuthorizationServiceImpl.validateDepartmentSegregation`




## Auditing Approvals

> **Approvals are audited CENTRALLY, in `ApprovalDelegator` — never by the service.**

The delegator records the decision **before** the hook runs. This is deliberate: `authorizeAction` has
already **committed** the approver's decision in its own transaction — it *happened*, whatever the hook does
next. The hook is the downstream consequence (dispatch the money, notify, write the status); it can be slow,
and it records its own outcome. Auditing *after* it would stamp the approval with a **later timestamp than
the failure it caused**, so the trail would read *"the transfer failed, then someone approved it"*.

A refused attempt — too late, forbidden, unusable state — is recorded as **DENIED**, named by what the
approver was *trying* to do (so a refused rejection does not read as a refused approval).

> ⚠️ **A new approvable `Action` with no `ApprovalAuditActions` mapping is SILENTLY UNAUDITED.** The
> delegator logs an error and moves on. `ApprovalAuditActionsTest` fails the build to stop this reaching
> production — but a mapping alone only buys a green build: the rest of the lifecycle (initiated /
> cancelled / completed / failed) is still the service's own job.

**NEVER publish an approve/verify/reject event from a service** — it would be double-recorded.

**Location:** `service/impl/ApprovalDelegator.java` · `audit/ApprovalAuditActions.java`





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

// AMOUNT-AWARE overload — the amount + currency are what let TIERED route the action to an
// authority level. The no-arg overload here would leave every transaction DEAD ON SUBMIT at a
// TIERED client.
var actionResponse = authorizationService.initiateAction(
        queuedAction, transaction.getAmount(), transaction.getCurrency());

if (!"00".equals(actionResponse.getResponseCode())) {
    transaction.setStatus(TranStatus.ERROR);   // don't strand an orphan resource
    put(transaction);
    return actionResponse;
}

if (AuthType.SIMPLE == participant.getAuthType()) {
    return authorizationService.initiateActionApproval(queuedAction);   // direct processing
}

// Otherwise park PENDING_AUTHORIZATION ("003") and notify approvers — initiateAction does NOT
// notify; every resource notifies its own approvers.
notificationService.sendEmail(approverEmails, subject, content, true);
return success("Transaction initiated and pending authorization");
```

**Location:** See [Transaction Flow](transaction-flow.md) for complete integration details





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

// TIERED routes off the BASKET TOTAL, never per-entry amounts — a batch of small payments that add
// up to a large sum must reach the authority level the SUM demands.
BigDecimal batchTotal = sumBatchEntryAmounts(batch);
authorizationService.initiateAction(queuedAction, batchTotal, batch.getCurrency());

// A batch has NO SIMPLE auto-process branch: it always lands as a pending action, so the approver
// notification is unconditional once initiation succeeds.
notifyApprovers(batch, batchTotal, queuedAction.getId());
```

**Location:** See [Batch Payment Flow](batch-payment-flow.md) for complete integration details





## Approval Permissions

Different actions require different permissions:

> ⚠️ **The `ROLE_BACK_OFFICE_*` stream model is GONE.** Back-office authority is by **granular
> permission** — any holder of the action's approve permission may decide, subject to maker ≠ checker,
> 2FA, and [department segregation](#department-segregation).

### Transaction Approval

```java
// Can initiate
ROLE_CLIENT_INITIATE_TRANSACTION      // client
TRANSFER_INITIATE                     // back office

// Can approve
ROLE_CLIENT_APPROVE_TRANSACTION       // client
TRANSFER_APPROVE                      // back office
```

### Batch Approval

```java
// Can initiate
ROLE_CLIENT_INITIATE_TRANSACTION      // client
BATCH_INITIATE                        // back office

// Can approve
ROLE_CLIENT_APPROVE_TRANSACTION       // client
BATCH_APPROVE                         // back office
```

**Location:** `AuthorizationServiceImpl.hasBackOfficeInitiatePermission`, `hasBackOfficeApprovePermission`





### Account Management Approval

```java
// Can approve ADD_CLIENT_ACCOUNT or REMOVE_CLIENT_ACCOUNT
CORPORATE_ACCOUNTS_MANAGE
ROLE_ADMIN
```

Back-office staff hold **no client authority level**, so under TIERED these two actions are **exempt from
level-membership eligibility** — gating them would make them permanently unapprovable. They are amount-less,
always route to level 1, and their approvals count toward that quorum like any other.

**Location:** `AuthorizationServiceImpl.authorizeAction` (permission switch), `isBackOfficeApprovedAction`





## Configuration Properties

All keys sit under the **`service-config`** prefix (`@ConfigurationProperties("service-config")`).

```properties
# Maximum pending actions per user, per action type. Exceeding it THROWS a ValidationException
# (it does NOT return an error response, unlike every other refusal in initiateAction).
service-config.max-user-pending-actions=5

# Maximum 2FA token resend attempts
service-config.max-token-resend-attempts=5

# Back-office department segregation
service-config.department-segregation-enabled=true
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`





## Known Issues and Quirks

### Issues

1. **Missing Notification to Stakeholders**
   - Issue: a TODO in `authorizeAction` notes that notifications should be sent for all approval cases
   - Impact: stakeholders may not be notified of every approval state change
   - Risk: LOW - functional but incomplete

2. **Resource Entry Decisions Are Special**
   - Batch-entry decisions are **rejection-only for every auth type**, persist **no** QueuedActionEvent,
     and never mutate the parent action's state
   - Impact: there is no audit trail at *QueuedAction* level for a batch-entry rejection — it is tracked
     at Transaction level (and the delegator does audit it, naming the child transaction)
   - TIERED refuses entry decisions **entirely**, including rejection

3. **Approval State vs Status**
   - `QueuedActionEvent` carries both `status` (APPROVED/REJECTED — the user's **choice**) and `state`
     (COMPLETED/FAILED — the system's **validation result**)
   - An event can be `status=APPROVED` with `state=null` — a **poison event** from an interrupted attempt.
     This is precisely why **only COMPLETED events count**, for both the quorum and the "already decided"
     check. See [Gate Ordering](#gate-ordering--a-load-bearing-invariant)





### Quirks and Workarounds

1. **AUTH Action Special Handling**
   - AUTH actions bypass the authType capture and always run `processSimpleApproval`
   - Reason: auth actions are self-approvals — they need no participant-level config, and maker-checker
     is deliberately not enforced (there is no second party)

2. **Same User Can't Decide Twice — checked TWICE, for EVERY auth type**
   - `initiateActionApproval` checks it for **EXTENDED and TIERED** (TIERED across **all** levels — a
     Director who approved at Level 1 cannot also stand in as a Level 2 approver)
   - `authorizeAction` **re-checks it for EVERY auth type**, as a **race safety net**
   - Only **COMPLETED** events count as a prior decision

3. **2FA Can Be Disabled**
   - `twoFactorAuthEnabled` defaults to true but can be turned off per participant
   - Risk: if disabled, approval security rests only on the login session

4. **Initiator Check Timing**
   - Checked at both `initiateActionApproval` and `authorizeAction` — double-validation, and the
     `authorizeAction` check must run **before the event is persisted**

5. **Pending Action Limit Per User**
   - Default **5**, per action type — and it **THROWS a `ValidationException`**, it does not return an
     error response
   - Purpose: prevents abuse and caps the pending work queue

6. **AuthType Captured at Creation, and DISPATCHED ON**
   - The participant's authType / 2FA settings are snapshotted onto the QueuedAction
   - `authorizeAction` dispatches on **the action's snapshotted `authType`**, **not** the live
     participant's — so an in-flight action completes under the rules that applied when it was initiated,
     even if back office has since changed the participant's configuration

7. **Two response-code FAMILIES — not an inconsistency**
   - **Two-char** (`00`, `01`, `02`, `03`, `04`, `06`, `96`) = **approval-workflow** outcomes, on
     `ActionResponseDto`. The frontend branches on these
   - **Three-char** (`000`, `003`, `004`, `006`) = **core-banking transaction** codes
     (`TransactionUtil.isSuccessful` checks `"000"`)
   - `resendActionToken` returns **`"00"`** (`ResponseCodes.SUCCESS`), like every other approval-workflow
     response — **not `"000"`**
   - See [Response Codes](transaction-flow.md#response-codes) in the transaction flow for the full tables









## Summary

The approval workflow system provides:
- ✅ Four authorization types (SIMPLE, BASIC, EXTENDED, TIERED)
- ✅ Maker-checker separation of duties, enforced **before** any event is persisted
- ✅ Integrated 2FA token verification
- ✅ Nine approvable actions, all routed through `ApprovalDelegator` and audited centrally
- ✅ Granular permission-based back-office approvals + department segregation
- ✅ Amount-routed authority levels (TIERED) with point-in-time quorum snapshots
- ✅ Pessimistic locking so two racing approvers cannot double-advance an action

Load-bearing invariants — do not "tidy" these away:
- 🔑 **Maker-checker and 2FA run BEFORE the event is persisted.** A checked `ValidationException` COMMITS
  under jakarta `@Transactional`; a gate failing after the flush leaves an **APPROVED / state=null poison
  event** that never completes yet blocks the quorum forever.
- 🔑 **Only COMPLETED events count** — for the quorum, and as a prior decision. An interrupted attempt is
  not a decision.
- 🔑 **Entry-level decisions are rejection-only, for every auth type**, or one child dispatches and the
  rest are orphaned.
- 🔑 **Dispatch on the snapshotted authType**, never the live participant.
- 🔑 **Tier failures return a FAILURE RESPONSE, never a throw** — a throw commits and strands the caller's
  resource with no queued action.
- 🔑 **`getRequiredApprovals` fails closed** — defaulting to 0 would approve with zero votes.

Outstanding gaps:
- ⚠️ Stakeholder notifications on approval state changes are incomplete (TODO)
- ⚠️ A batch-entry rejection leaves no QueuedActionEvent (tracked at Transaction level instead)




## Related Documentation

- **[Transaction Flow](transaction-flow.md)** - How transactions integrate with approval workflow
- **[Batch Payment Flow](batch-payment-flow.md)** - How batch payments integrate with approval workflow
- **[Authentication Flow](authentication-flow.md)** - 2FA token generation and verification
- **[Data Model](../guides/data-model.md)** - QueuedAction and QueuedActionEvent entities
- **[Security Analysis](../guides/security-analysis.md)** - Security assessment of approval system
- **[Potential Issues](../guides/potential-issues.md)** - Known approval workflow issues
