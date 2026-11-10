---
name: add-feature-recipes
description: Step-by-step recipes for adding a new transaction type, approval action, scheduled job, API endpoint, or service request type to online-banking — which enum to extend, which switch statements must be wired, and which docs to update. Use when adding any of those five things.
---

# Adding a new … (recipes)

> These are the mechanical step lists. The **Definition-of-Done checklists** for auditing and UI
> compliance live in the root `CLAUDE.md` and always apply — read them there, not here.

## Adding a New Transaction Type
1. Add enum value to `ExtendedType` in `domain/enums/ExtendedType.java` (current: `RTGS, ZIPIT, INTERNAL, OWN_ACCOUNT, WALLET_TO_BANK, BANK_TO_WALLET, PAYMENT, TELEGRAPHIC`). **No deploy SQL** — `EnumCheckConstraintReconciler` rebuilds the column's CHECK on boot (see Database Conventions).
2. Add processing logic in `TransactionServiceImpl.processTransaction()`
3. Add Feign client method if new external service needed
4. Add scheduled job if batch processing required
5. Create view templates in `templates/client/transactions/`
6. Add controller endpoints (view + API)
7. **Audit it** — the new type moves money; its initiation, cancellation and outcome must be recorded (see Auditing Any New Feature)
8. **UI compliance check** — verify against Frontend Conventions (paved path)

## Adding a New Approval Action
0. **Map it in `audit/ApprovalAuditActions.java`** (resource type + approved/verified/rejected audit actions), or its approvals are NEVER recorded — a silent hole in the audit trail. `ApprovalAuditActionsTest` fails the build if you forget. The rest of its lifecycle (initiated / cancelled / completed / failed) is the service's own job — see Auditing Any New Feature.
1. Add enum value to `Action` in `domain/enums/Action.java` (current: `AUTH, TRANSACTION, BATCH_PAYMENT, SERVICE_REQUEST, ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT, ADD_BENEFICIARY, STANDING_ORDER, SERVICE_REQUEST_BATCH, STP_MESSAGE_RESUBMIT, INVOICE_DISCOUNTING, INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION, STP_MESSAGE_REPAIR, STP_MESSAGE_REPROCESS, CLIENT_ONBOARDING, CLIENT_MAINTENANCE, ZIMRA_REGISTRATION, BANK_TAX_PAYMENT`)
2. Create entity class with approval-required fields
3. Build a `QueuedAction` and call `AuthorizationService.initiateAction(...)` (amount-aware overload if the action carries a value) — see Approval Workflow Integration. Then wire EVERY engine site in `AuthorizationServiceImpl` that applies — a miss fails silently, never at compile time:
   - `initiateActionInternal`'s hardcoded action list — GATES whether the initiator permission check runs at all (list it, or the URL matchers are the only gate)
   - `isClientApprover` — runs BEFORE the OTP is minted; an action decided by anyone other than a client APPROVE holder needs a case here or it dies at "request code"
   - `authorizeAction`'s action switch — its `default` arm is FORBIDDEN
   - `isAmountLessAction` — or a TIERED participant refuses with "tier could not be determined"
   - `hasBackOfficeInitiatePermission` / `hasBackOfficeApprovePermission` / `isBackOfficeApprovedAction` — back-office-decided actions only. ⚠️ A resource that already rides an existing action (a Transaction under `TRANSACTION`) but must answer to DIFFERENT back-office permissions needs its OWN action value — the permission switch is keyed on `Action` alone. `BANK_TAX_PAYMENT` is the worked example: same Transaction hooks, own action, chosen inside the service
   - `isSelfServiceAction` — ONLY for an action its own initiator confirms (forced SIMPLE, initiator-only); nothing else belongs there
   - `TokenServiceImpl`'s OTP switch — or a 2FA participant gets a token that is never delivered
4. Add callback method for approval completion
5. Create approval view in appropriate role folder
6. **UI compliance check** — verify against Frontend Conventions (paved path)

## Adding a New Scheduled Job
1. Create method in `jobs/TransactionProcessor.java` or new job class
2. Add `@Scheduled` annotation with cron expression
3. Prefer `fixedDelayString = "${app.job.schedule.<name>:<ms>}"` for money-path pollers (config-server tunable); use a cron only for windowed/report jobs. **Guard any job that mutates shared rows** with a Hazelcast `FencedLock` or an atomic status claim — the app runs multi-node, and an unguarded poller will double-debit.
4. Document in `docs/guides/scheduled-jobs.md`

## Adding a New API Endpoint
1. Create DTO in `domain/dto/` for request/response
2. Add service method with business logic
3. Create API controller in `controller/api/{role}/`
4. Add security configuration in `SecurityConfig.java` if needed
5. **Audit it if it changes state** — see Auditing Any New Feature (a read-only endpoint needs no record; anything that writes does)
6. Document in `docs/guides/api-endpoints.md`

## Adding a New Service Request Type
1. Add enum value to `RequestType` in `domain/enums/RequestType.java`
2. Add type-specific validation in `ServiceRequestServiceImpl.initiate()` if needed
3. Update email templates in `ServiceUtils.java` if type-specific content required
4. Update UI form in `templates/client/service-requests.html` if additional fields needed
5. Configure notification recipients in config server
6. **Audit it** — see Auditing Any New Feature
7. Document in `docs/flows/service-request-flow.md`
