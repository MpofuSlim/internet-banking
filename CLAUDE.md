# CLAUDE.md - InnBucks Online Banking

<system_context>
Enterprise Spring Boot 3.2.4 banking application providing online banking services for InnBucks corporate and individual clients. Features multi-factor authentication, multi-level approval workflows, batch payments, and integration with core banking systems.

**Java 17 | Spring Boot 3.2.4 | PostgreSQL | Hazelcast | Thymeleaf**
</system_context>

<file_map>
## FILE MAP

### Source Code Structure
```
src/main/java/zw/co/innbucks/online/banking/
├── config/                    # Spring configuration classes
│   ├── SecurityConfig.java    # Spring Security 6, session management, RBAC
│   ├── AppConfig.java         # Component scanning, Feign clients, async
│   ├── CacheConfig.java       # Hazelcast distributed caching
│   └── WebConfig.java         # MVC config, interceptors
├── controller/
│   ├── api/                   # REST API controllers
│   │   ├── admin/             # Admin user/role management APIs
│   │   ├── backoffice/        # Back office operations APIs
│   │   └── client/            # Client transaction/batch APIs
│   └── view/                  # Thymeleaf MVC controllers
│       ├── admin/             # Admin views (users, roles, audit)
│       ├── backoffice/        # Back office views
│       └── client/            # Client views (transactions, batches)
├── domain/
│   ├── model/                 # JPA entities (User, Transaction, Batch, etc.)
│   ├── dto/                   # Data transfer objects
│   ├── enums/                 # Status enums (TranStatus, AuthType, etc.)
│   ├── mapper/                # Entity-DTO mappers
│   └── exception/             # Custom exceptions
├── repository/                # Spring Data JPA repositories
├── service/                   # Business logic interfaces
│   └── impl/                  # Service implementations
├── security/
│   ├── handlers/              # Auth success/failure handlers
│   ├── interceptor/           # 2FA, terms acceptance, SessionValidity (live revocation), login redirect
│   └── listener/              # Authentication event listener
├── audit/                     # Audit trail: AuditEventPublisher (the ONLY write path), listener,
│                              #   ApprovalAuditActions, AuditSanitizer, partition catalog
├── jobs/                      # Scheduled job processors
└── util/                      # Utility classes (FileUtils, WebUtil, ResponseCodes)
```

### Configuration Files
- `src/main/resources/application.yaml` - Spring Cloud Config client setup
- `pom.xml` - Maven dependencies and build configuration

### Templates
- `src/main/resources/templates/` - Thymeleaf templates by role (client/, admin/, backoffice/). Each role
  folder is **FLAT** — `client/transfer.html`, `client/transaction-details.html`, … There is no
  per-feature subfolder; do not create one.

### Documentation
- `docs/guides/` - Architecture, security, integrations, configuration
- `docs/flows/` - Authentication, transaction, batch, approval workflows

### Feature Subsystems
Beyond core transactions/batches, these live under the same layered structure (entity in `domain/model`, logic in `service/impl`, endpoints in `controller/{api,view}/{role}`):
- **Tiered approval** - `ApprovalTier`, `ApprovalTierLimit`, `ApprovalTierAuditLog`; `ApprovalTierService` derives the required tier from an action amount (drives `AuthType.TIERED`).
- **Service-request batches** - `ServiceRequestBatch` + `ServiceRequestBatchService`; one CSV upload → one approval → consolidated email/PDF. Child `ServiceRequest`s carry `batchId`; standalone list filters `batchId IS NULL`. Uses `Action.SERVICE_REQUEST_BATCH`.
- **Invoice discounting (SAF)** - `SafTransaction` + `SafTransactionService`; granular `INVOICE_DISCOUNTING_*` permissions.
- **Back-office departments** - `AdminDepartmentApiController` + `Group`/`GroupService`; scopes approval + list visibility by team when `serviceConfig.departmentSegregationEnabled`.
- **Standing orders** - recurring payments; `StandingOrder` + `StandingOrderStatus` (its OWN enum), emitted per occurrence as a normal `INITIATED` transaction. ⚠️ Despite its name, **`TranStatus.SCHEDULED` is NOT used by standing orders** — it has zero references in `src/main`. Limits are `serviceConfig.standingOrder*` (max retries 2, auto-pause after 3 consecutive failures, execution-day cap 28), not hardcoded constants.
- **File exports** - `FileExportService` for PDF/CSV report downloads.
- **Multi-profile access** - `UserProfileAccess` + `UserProfileAccessService` + `ProfileSwitchService`; one login reaching several companies (topbar profile switcher + My Profiles). The home company stays on `users.participant_id`; extra companies are links carrying their **own client `Permission` set** (`Role` is back-office-only — never put roles on a link). A switch re-issues the `AuthenticatedUser` principal for the target company, so all downstream scoping/approval/mandate code is unchanged. Gated by `ClientFeature.MULTI_PROFILE_ACCESS` (per client TYPE, resolved on the user's **HOME** company — back-office and client gates alike), migrated off the old `MULTI_PROFILE_ACCESS_ENABLED` system flag. ⚠️ **Any read that answers "who can act at this participant" MUST union active profile access** (`UserRepository.findProfileMembers` / `searchProfileMembers` / `countProfileMembers` / `findProfileMember`, plus the two participant+permission approver queries). Miss the approver queries and linked approvers are never told there is anything to approve; miss the user LIST and they cannot be added to an approval tier, so at a `TIERED` client they are **notified and then refused**. A read that answers "whose record names this participant" (e.g. duplicate detection) must NOT union — `findAllByParticipantId` stays native-only. ⚠️ **Revocation must bite a LIVE session:** `SessionValidityInterceptor` re-validates EVERY authenticated request against the database (one indexed read; permissions/roles are EAGER so the mandate is free). A deactivated or deleted user's session **ends**; a changed mandate **re-issues the principal** so a revoked permission bites on the next request, not at next sign-in; withdrawn profile access **returns the session to the user's own profile**. Session auth builds the principal once at login and never looks again — without this, every revocation is a promise that only comes true when the person happens to log out. See [docs/flows/multi-profile-access-flow.md](docs/flows/multi-profile-access-flow.md).
- **Audit trail** - `AuditLog` (append-only, monthly-partitioned) + the `audit/` package. Publish through `AuditEventPublisher`; NEVER touch the entity or repository directly. Approvals are audited CENTRALLY in `ApprovalDelegator` — do not publish approve/reject from a service. Back office reads it at `/admin/audit`, gated on `AUDIT_VIEW` (export needs `AUDIT_EXPORT`). See [docs/guides/audit-trail.md](docs/guides/audit-trail.md).
- **Telegraphic transfer (SWIFT)** - `ExtendedType.TELEGRAPHIC` + `BackOfficeTelegraphicTransferService`; an international wire raised by the client, then processed BY HAND by International Banking — so it rests at `ResponseCodes.TRAN_PENDING_BACK_OFFICE_PROCESSING` ("003" = approved, awaiting back office), NOT "pending authorization". Carries exchange-control metadata off the paper form: `PaymentBasis` (`ADVANCE_PAYMENT` also needs a `PaymentType` `FULL`/`PART`; `CREDIT_TERMS` needs a Bill of Entry and no payment type), beneficiary building name, and a per-document `TelegraphicTransferDocumentType`. ⚠️ Document type is deliberately NOT `AttachmentCategory`: category keys the upload policy AND the back-office authorization gate (an `INVOICE` category resolves to `INVOICE_DISCOUNTING_VIEW`, which an IB officer does not hold), so the category stays `TELEGRAPHIC_TRANSFER_SUPPORTING`. Gated by `ClientFeature.TELEGRAPHIC_TRANSFER` (per client TYPE; ships **OFF/OFF**, its intended live state is corporate-only which ops sets on the Client Features screen), migrated off the old `TELEGRAPHIC_TRANSFER_ENABLED` system flag.
- **Client feature matrix** - `ClientFeature` + `ClientFeatureService` + admin **Client Features** screen (`/admin/client-features`), plus per-client exceptions on a client's Details tab. **THE canonical way to gate any client-facing feature, and the per-client-type KILL SWITCH** for a misbehaving one — per client TYPE (Corporate/Individual) with optional per-client overrides. Resolution: client override → type rule → OFF; reads live (no restart). Both halves of every gate read this one service: the nav hides what it says is off AND the service entry point refuses it (hiding is never security — every client user holds the same `ROLE_CLIENT` authorities). New client features hook in here, NEVER via a new `SystemSetting` flag. **Two seed conventions:** a genuinely NEW/dark-launched feature seeds **OFF** (ships dark, ops enables); a feature that is already LIVE and being brought under the matrix as a kill switch seeds **ON** (or it withdraws a live capability on deploy). Current features (15): batch payments, service requests, cash-request batches, telegraphic transfers (dark), ZIPIT (dark), RTGS, internal transfers, own-account transfers, wallet transfers, standing orders, airtime, ZIMRA customs duty (dark), ZIMRA domestic tax (dark), beneficiaries, multi-profile access (dark). ⚠️ **ZIMRA seeds dark on BOTH types** — the client flows are unreleased and the only thing keeping them out of reach otherwise is that no client has ZIMRA-registered tax accounts, which is an incidental gate a single back-office registration would remove; ops enables ZIMRA (and narrows domestic tax to corporates) at go-live. `featureGate()` in `TransactionServiceImpl` maps EVERY transfer/payment `ExtendedType` to its feature — a PAYMENT splits airtime vs ZIMRA by **provider**, ZIMRA splits domestic-vs-customs by **product**, and wallet-resolved transfers answer to `WALLET_TRANSFER` (no own view page). ⚠️ **Beneficiaries has TWO entry points**: the standalone page (`create` — refused when off) and mid-transfer "save beneficiary" (`createFromTransaction` — **silently skipped** when off so the transfer is never aborted). ⚠️ Multi-profile resolves on the user's **HOME** company type, not the active profile (or a corporate who switches into an individual profile loses the switcher). A feature-off view guard redirects home with a `flashError` toast (the layout bridges `flashError`/`flashSuccess` → `displayToaster`; a bare `error` flash is dropped). New enum value needs NO deploy SQL (`EnumCheckConstraintReconciler`) and NO `@ColumnDefault` change (the entity already has one).
- **System settings** - `SystemSettingService` holds the lone surviving runtime system flag `AUDIT_ENABLED` (the audit-pipeline kill switch — a system-wide switch, not per client type) plus config blobs (RTGS thresholds, branch codes); read via `isFeatureEnabled(...)`, toggled from admin System Settings with **no restart**. ⚠️ The client-facing feature flags (`ZIPIT_ENABLED`, `TELEGRAPHIC_TRANSFER_ENABLED`, `MULTI_PROFILE_ACCESS_ENABLED`) were **RETIRED onto the ClientFeature matrix** — a one-time boot migration (`ClientFeatureService.retireLegacyFeatureFlags`) deletes the old rows. Do NOT reintroduce a client feature as a system setting; a feature flag for a client-facing capability belongs on the matrix, and NEVER a `serviceConfig` value.
- **Document attachments** - `AttachmentService` + `AttachmentCategory`/`ScanStatus`; category is load-bearing twice (upload policy AND back-office authorization gate) — never reuse it as free-form metadata. See [docs/guides/document-attachments.md](docs/guides/document-attachments.md).
- **Back-office review** - `BackOfficeReviewService` + `ReviewEventType`/`ReviewResourceType`/`ReviewVisibility`; the hand-processing queue behind RTGS and telegraphic transfers.
- **Individual banking** - `ParticipantType` (`CORPORATE, INDIVIDUAL, BACK_OFFICE`) drives client nav and feature gating. ⚠️ In Thymeleaf **`th:if` outranks `th:with` (precedence 300 vs 800)** — both on one element makes the `th:with` vars read as null inside the condition, which has already taken the whole client side down for every participant type.
</file_map>

<paved_path>
## ARCHITECTURE (PAVED PATH)

### Layer Structure
1. **Controller** - Thin, routing only. Delegate all logic to services.
2. **Service** - Business logic. Transaction management here.
3. **Repository** - Data access via Spring Data JPA.
4. **Domain** - JPA entities with soft delete (`@Where(clause = "deleted is null")`).

### Controller Pattern
```java
// View controllers return Thymeleaf template names
@Controller
@RequestMapping("/client/transactions")
public class ClientTransactionController {
    @Autowired private TransactionService transactionService;

    @GetMapping
    public String list(Model model) {
        model.addAttribute("transactions", transactionService.getAll());
        return "client/transactions";  // templates/client/transactions.html — the client folder is FLAT
    }
}

// API controllers return ResponseEntity
@RestController
@RequestMapping("/api/client/transactions")
public class ClientTransactionApiController {
    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody TransactionDto dto) {
        return ResponseEntity.ok(transactionService.create(dto));
    }
}
```

### Service Pattern
```java
@Service
@Transactional
public class TransactionServiceImpl implements TransactionService {
    // Always use interface injection
    @Autowired private TransactionRepository transactionRepository;

    // Transactional by default, readOnly for queries
    @Transactional(readOnly = true)
    public List<Transaction> findByStatus(TranStatus status) {
        return transactionRepository.findByStatus(status);
    }
}
```

### Entity Pattern
```java
@Entity
@Table(name = "transactions")
@Where(clause = "deleted is null")  // Soft delete filter
public class Transaction extends BaseEntity {  // Extends for id, created, modified, deleted
    @Enumerated(EnumType.STRING)
    private TranStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "participant_id")
    private Participant participant;
}
```

### Approval Workflow Integration
When creating features requiring approval:
1. Persist the entity, then build a `QueuedAction` (action type from `Action` enum, `ActionStatus.PENDING`, `resourceId` = entity id, `clientId`, `createdBy`).
2. Call `AuthorizationService.initiateAction(...)` — it persists the action and notifies approvers.
3. Check `actionResponse.getResponseCode()` — `"00"` means the action was queued.
4. For `SIMPLE` auth, immediately drive `initiateActionApproval(queuedAction)` (direct processing). For all other auth types, leave the entity `PENDING_AUTHORIZATION` and let approvers act; approval calls back into the service.

```java
// In service method after persisting the entity
var queuedAction = QueuedAction.builder()
        .action(Action.TRANSACTION)          // pick the matching Action enum value
        .status(ActionStatus.PENDING)
        .resourceId(transaction.getId())
        .clientId(WebUtil.getParticipantId())
        .createdBy(WebUtil.getUserId())
        .build();

// Amount-aware overload — pass amount + currency for amount-bearing actions (Transaction, Batch,
// CashInstruction, Standing Order). The impl computes the required TIERED tier from the amount and
// sets it on the action; non-TIERED participants ignore it. Use the no-arg overload for amount-less
// actions (add beneficiary, add/remove account).
var actionResponse = authorizationService.initiateAction(
        queuedAction, transaction.getAmount(), transaction.getCurrency());

if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {
    transaction.setStatus(TranStatus.INITIATED);
    if (AuthType.SIMPLE == participant.getAuthType()) {
        return authorizationService.initiateActionApproval(queuedAction);  // direct processing
    }
    // else: mark PENDING_AUTHORIZATION and notify approvers (scoped by department when segregation is on)
}
```

### Frontend Conventions (Paved Path)

**Reference files:** Copy patterns from `transaction-details.html` / `transaction-details.js` for detail pages, `transactions.html` / `transactions.js` for list pages.

#### Visibility — ALWAYS use helpers, NEVER direct jQuery
```javascript
// CORRECT — use helper.js functions
toggleElementVisibility('elementId');           // hide (default)
toggleElementVisibility('elementId', true);     // show
toggleElementsVisibility(['id1', 'id2']);       // hide multiple
toggleElementsVisibility(['id1', 'id2'], true); // show multiple
isElementVisible('elementId');                  // returns boolean

// WRONG — NEVER use direct class manipulation for d-none
$('#element').addClass('d-none');
$('#element').removeClass('d-none');
```

#### Date Formatting — single standard
```javascript
// ALWAYS this format, everywhere
moment(data).format("DD MMM YYYY HH:mm")   // → "06 Feb 2026 14:30"

// NEVER these
moment(data).format("MMM DD, YYYY HH:mm")  // American format
moment(data).format("YYYY-MM-DD")           // ISO format in UI
```

#### Action Button Styles
```html
<!-- Approve/positive actions -->
<button class="btn btn-soft-success">Approve</button>

<!-- Reject/cancel/destructive actions -->
<button class="btn btn-soft-danger">Reject</button>

<!-- Warning/archive actions -->
<button class="btn btn-soft-warning">Archive</button>

<!-- NEVER solid or outline for action buttons -->
<!-- btn-success, btn-danger, btn-outline-warning are WRONG -->
```

#### Status Labels — always humanize enums
```javascript
// ALWAYS replaceAll underscores before rendering — replaceAll, NOT replace
// (replace swaps only the first underscore: "TIER_1_APPROVED" → "TIER 1_APPROVED")
var label = data.replaceAll('_', ' ');  // "TIER_1_APPROVED" → "TIER 1 APPROVED"

// NEVER render raw enum values in badges
```

#### After-Action Feedback — toast before navigate
```javascript
// CORRECT — user sees feedback before page changes
displayToaster('Request processed', 'Action completed', 'success');
reloadPage();  // helper with built-in delay

// For navigation away from current page
displayToaster('Request processed', 'Item archived', 'success');
setTimeout(function () {
    window.location.href = '/target-page';
}, 2000);

// WRONG — immediate navigation, user never sees toast
location.reload();
window.location.href = '/page';
```

#### AJAX Patterns
```javascript
// POST/PUT always specify content type
contentType: 'application/json; charset=utf-8',

// Error handling — always use helper
error: function (xhr) {
    const message = getSafeErrorMessage(xhr, 'Default error message');
    displayToaster('Request failed', message, 'error');
}

// Null checks — use codebase helpers
if (!isNullOrUndefined(response)) { ... }
if (isSuccessfulResponse(response)) { ... }
```

#### XSS-Safe Rendering — escape user data before .html()
```javascript
// ALWAYS escape user-entered data (beneficiary names, aliases, narrations) when
// building HTML strings — raw interpolation into .html() is a stored-XSS hole
$(nTd).html(`${escapeHtml(displayAccount)} - ${escapeHtml(name)}`);   // helper.js
return '<small>' + escapeHtml(row.beneficiaryAccount) + '</small>';

// Rendering plain text? Prefer .text() — no escaping needed
$(nTd).text(displayAccount);
```

#### Form Submit State — always disable both buttons
```javascript
disableFormSubmit(true, submitBtn);
disableFormSubmit(true, cancelBtn);
// ... ajax call ...
// In success/error/complete: re-enable both
disableFormSubmit(false, submitBtn);
disableFormSubmit(false, cancelBtn);
```

#### Mobile-First & Responsive (Paved Path)

The app is **mobile-first**: every screen MUST work at 375px (and landscape) with **no horizontal scroll** and comfortable (~44px) touch targets. A shared mobile layer — almost entirely in `static/css/custom.css`, breakpoint-scoped so **desktop is byte-for-byte unchanged** — already delivers this. Build ON it; do NOT reinvent responsiveness per page.

- **List tables → cards, automatically.** Any server-side list table built with `initServerSideDataTable()` (helper.js) reflows into stacked **label→value cards** below `md`: a `drawCallback` (`applyMobileCardLabels`) stamps each `<td>` with its column header as `data-label` and marks the table `.mobile-cards`; custom.css does the rest and re-applies on every page/search/sort. **NEVER hand-roll a responsive table or a sideways-scroll wrapper for a list** — just use `initServerSideDataTable` and give columns **humanised headers** (they become the card line labels — no abbreviations like "Source Acc").
- **OTP entry → shared fragment.** The six code boxes come from `fragments/otp-input.html` — include with `<div th:replace="~{fragments/otp-input :: otpRow}"></div>`. Standard ids `#otp-input` / `twoStepCodeInput1-6` / names `code1-6`; wire with helper.js `initializeOtpEvents(container, hiddenInput, helperTextId)` and keep your page's own hidden `authCodeInput`. **NEVER inline a new 6-box OTP row** — reuse the fragment.
- **Assets MUST use Thymeleaf `@{}`.** The app content-hash-versions `/**` with a **365-day** cache, so a plain `href`/`src` to any local `/css`, `/js`, `/vendor`, `/img`, `/svg` is **frozen for a year** after it changes. Always `th:href="@{/css/…}"` / `th:src="@{/js/…}"` — never a plain local URL. (External URLs like Google Fonts stay plain.)
- **Reuse the shared responsive rules** already in custom.css (don't duplicate): search boxes use `max-width` (never `min-width`); page banners shrink + vertically-centre the title on phones; the global toast pins on-screen and above modals (`z-index:1090`); modals are centred + capped + internally-scrollable below sm and in landscape; pagination wraps; `.account-actions`/`.confirm-actions` stretch to 44px targets.
- **Design lens = house style wins.** Use the `frontend-design` skill as the quality/legibility lens (hierarchy, spacing, alignment, tap targets, humanised labels, empty/error/loading states) — NOT a licence for a new aesthetic. Model from the closest canonical page.
- **Breakpoints:** phone rules `@media (max-width: 575.98px)`; card-view `max-width: 767.98px`; the modal rule adds `,(max-height: 600px)` to catch landscape. **Verify every UI change at 375px, 414px, and landscape.**
</paved_path>

<patterns>
## PATTERNS

### Authentication & 2FA
```java
// Get current authenticated user from security context
AuthenticatedUser user = (AuthenticatedUser) SecurityContextHolder
    .getContext().getAuthentication().getPrincipal();
String participantId = user.getParticipantId();

// Request 2FA token for sensitive operations
tokenService.generateAndSendToken(user.getId(), TokenDeliveryChannel.EMAIL);

// Validate 2FA token
boolean valid = tokenService.validateToken(user.getId(), tokenValue);
```

### Transaction Status Flow
`TranStatus` (`domain/enums/TranStatus.java`) — full set:
`ABORTED, ERROR, PENDING, EXPIRED, APPROVED, REJECTED, COMPLETED, CANCELLED, INITIATED,`
`PENDING_VERIFICATION, PENDING_BULK_DEBIT, PROCESSING_BULK_DEBIT, SCHEDULED, SUBMITTED, PROCESSING,`
`AUTH_APPROVED, BULK_DEBIT_FAILED, BULK_DEBIT_APPROVED, PARTIALLY_APPROVED`

```
Single transfer:  INITIATED → (approval) → AUTH_APPROVED → PROCESSING → COMPLETED
Bulk / batch:     INITIATED → AUTH_APPROVED → PENDING_BULK_DEBIT → PROCESSING_BULK_DEBIT (a node
                  atomically CLAIMS the batch — BatchService.claimForBulkDebit, so two nodes never
                  debit it twice) → BULK_DEBIT_APPROVED → COMPLETED
                                                              ↘ BULK_DEBIT_FAILED
Tiered / partial: ... → PARTIALLY_APPROVED → (remaining tiers approve) → AUTH_APPROVED → ...
Standing order:   tracked by its OWN StandingOrderStatus enum; each occurrence is emitted as a
                  normal INITIATED transaction. TranStatus.SCHEDULED is UNUSED (zero refs in src/main).
Terminal:         COMPLETED, REJECTED, CANCELLED, EXPIRED, ERROR, ABORTED

Rejection: Any non-terminal state → REJECTED
Error:     Any non-terminal state → ERROR
```
When adding a value, update `TranStatusTest`'s terminal/intermediate partitioning (it fails on purpose to force the decision).

### Batch Processing
```java
// CSV upload. Parsing lives in the SERVICE, via the core lib's Util.readCsv / Util.readCsvByHeader
// (header-mapped for multi-source). NEVER hand-roll CSV parsing — and note FileUtils is an EXPORT
// helper (PDF/CSV out), it does not parse.
@PostMapping("/upload")
public ResponseEntity<?> uploadBatch(@RequestParam("file") MultipartFile file,
                                     @RequestParam String batchReference) {
    return ResponseEntity.ok(batchService.processBatchUpload(file, batchReference, ...));
}
```

### Caching Pattern
```java
@Cacheable(value = "exchange-rates", key = "#currency")
public ExchangeRate getRate(String currency) {
    return authProfileService.getExchangeRate(currency);
}

// Cache TTLs live in src/main/resources/hazelcast.yaml — CacheConfig.java only LOADS that YAML
// and registers metrics; changing a TTL means editing the YAML, not the Java.
// - exchange-rates: 32 min · available-banks / statement-data / statement-references: 12 h
// - account-inquiry / utility-inquiry: 5 min · eligiblePermissions / account-branches / userCache: 1 h
// - audit-stats: 2 min
```

### Scheduled Jobs
```java
// Money-path jobs run on a property-overridable fixedDelay (NOT a business-hours cron) and are
// guarded — a Hazelcast FencedLock or an atomic status claim — so two nodes never process a row twice.
@Scheduled(fixedDelayString = "${app.job.schedule.pending-bulk-debit-batches:4500}",
        initialDelayString = "5000")
public void processPendingBulkDebitBatches() { ... }

// Cron form is for WINDOWED / report jobs only:
//   "0 */5 9-11 ? * MON-FRI" (SWIFT messages) · "0 0 8 * * MON-FRI" (daily reports)
```

### Error Handling
```java
// Global exception handling in GlobalControllerAdvice
@ControllerAdvice
public class GlobalControllerAdvice {
    @ExceptionHandler(EntityNotFoundException.class)
    public String handleNotFound(Model model) {
        return "error/404";
    }
}

// Service-level validation
if (transaction == null) {
    throw new EntityNotFoundException("Transaction not found");
}
```
</patterns>

<critical_notes>
## CRITICAL NOTES

### Security
- **2FA Required** - All sensitive operations require 2FA token validation
- **Session Limits** - Max 1 concurrent session per user (configurable via `serviceConfig.userMaxConcurrentSessions`)
- **Account Lockout** - 3 failed attempts = account locked (configurable via `console.auth.maxLoginAttempts` — NOT a `serviceConfig` key). The lock is **permanent**: there is no timed auto-unlock, only an admin `unlockCredential`.
- **BCrypt** - Password hashing with 12 rounds

### Transaction Rules
`AuthType` (`domain/enums/AuthType.java`): `SIMPLE, BASIC, EXTENDED, TIERED`.
- **SIMPLE** auth = direct processing, no approval
- **BASIC** auth = single approver (Maker-Checker)
- **EXTENDED** auth = dual approvers (Maker-Verifier-Approver)
- **TIERED** auth = amount-banded approval tiers — the required tier is derived from the action amount (see `ApprovalTierService`); callers pass amount + currency to `initiateAction(...)` so the tier is computed. Batch/basket actions determine the tier from the **basket total**, not per-entry amounts.
- **Bulk Debit** - Batch transactions debit from single source account. Available to **every** batch type (`INTERNAL_TRANSFER`, `RTGS_TRANSFER`, `ZIPIT_TRANSFER`); multi-source always forces `INDIVIDUAL` (no single account to debit). The basket is debited once, then each child is credited WITHOUT a second debit — how, depends on the type:
  - **INTERNAL** — child dispatched as `BULK_DISBURSEMENT`; bankers-realm pays it out of the bulk pool.
  - **RTGS** — basket debited as `TRANSFER+RTGS` (→ **RTGS suspense**, *not* `INTERNAL_BULK_DEBIT`, which funds a pool the credits never draw from). The child **skips the bank debit entirely** (`processRequest`) — RTGS's bank leg IS only the debit; the credit is a per-entry **Trustlink notification** (`processPendingSwiftMessages`).
  - **ZIPIT** — basket debited as `TRANSFER+ZIPIT` (→ ZimSwitch suspense) via `postZipitBulkDebit` (must bypass `processRequest`, which routes all ZIPIT to zimswitch); child sent `preApproved=true` so zimswitch skips its debit leg.
- ⚠️ **REFERENCE RULE — a basket's children may share the ONE bulk-debit reference ONLY for INTERNAL.** Anything sent upstream to **another bank** (RTGS, ZIPIT) MUST carry its **own** reference: downstreams dedup on the reference we send, so a shared one makes every child after the first look like a retry of the first and **only ONE beneficiary in the basket ever gets paid**. Enforced in `processApprovedTransaction`'s `outgoingReference`. The basket stays linked to each child via `debitReference` (and recon's daily extract emits both — see `ReconReportCsvHeader`).
- ⚠️ **No per-entry refund from a basket debit.** Bulk debit reversals are disabled (`processFailedTransactions` → `ABORTED`, manual intervention), and reversing the basket debit would unwind the *whole* basket. A child failing after the basket debit strands its funds in the relevant suspense until back office moves them by hand; ZIPIT logs a loud error naming child/batch/amount/source.

### Beneficiary Rules
- **`create()`** triggers immediate 2FA for SIMPLE auth (standalone creation from Beneficiaries page)
- **`createFromTransaction()`** NEVER triggers immediate 2FA (avoids conflict with transaction's own 2FA flow)
- **Immutable** - Beneficiaries cannot be edited after creation; archive and create new
- **Limit** - Configurable per client via `serviceConfig.maxBeneficiariesPerClient` (default: 30)

### Known Issues (see docs/guides/potential-issues.md)
- **Clear text token logging** - 2FA tokens logged if `serviceConfig.logClearToken = true`
- **Username enumeration** - Login error reveals if username exists
- **No rate limiting** - Endpoints lack request throttling

### External Service Dependencies
- **BankersRealm** - Core banking, RTGS transactions
- **Veengu** - Wallet-to-bank, bank-to-wallet operations
- **ZimSwitch (zimswitch-integration)** - ZIPIT instant interbank sends. Online-banking stays thin (like RTGS): `TransactionServiceImpl.processRequest` routes `ExtendedTypeDto.ZIPIT` to `ZimSwitchClient.postTransaction` (never `bankClient`); zimswitch-integration orchestrates BOTH legs and owns all reversals. ZIPIT responses are code-driven (`resolveZipitStatus`): `000`→COMPLETED; **only the genuinely AMBIGUOUS outcomes stay PROCESSING** (`009` still processing, `096` system error, `094` duplicate reference, or a missing code) for the poller to settle; **every other code is ERROR** — including `006` (definitive failure, zimswitch owns the reversal) and pass-through debit declines like `051`. ⚠️ Do NOT read this as "else stay PROCESSING": leaving a definitively-failed send in PROCESSING makes it permanently, badge-lessly "in flight" in the UI. Settled by the reconciliation poller (`TransactionProcessor.reconcileProcessingZipitTransactions` → ENQUIRY, never a resend — a resend duplicates to `094`).
  - ⚠️ **The poller gives up.** Each ENQUIRY bumps `Transaction.reconciliationAttempts` and the poller query filters on it. Past `zipitReconciliationEscalationHours` (24h) back office is warned by a loud, throttled log; at `zipitReconciliationMaxAttempts` (1440 ≈ 48h) the row is **parked** — one final once-only ERROR log, never polled again, status stays `PROCESSING` because that IS the truth (only back office can settle it against the switch). Without the cap, a row zimswitch answers `009` for forever (a `DEBIT_FAILED` row) sits at the head of the oldest-first, page-limited queue and starves newer sends.
  - 📏 **A failed TRANSACTION takes `006` (`TRAN_PROCESSING_ERROR`), NEVER two-char `96`** (`SYSTEM_ERROR` is approval-workflow only) and **NEVER `096`** — that is zimswitch's code for an outcome it does not yet know. One string meaning both "it failed" and "we don't know" is how a stranded payment ends up looking settled.
  - Gated by `ClientFeature.ZIPIT` (per client TYPE + per-client override, on the admin Client Features screen; ships OFF/OFF, no restart), migrated off the old `ZIPIT_ENABLED` system flag; bank-account sources only.
- **AuthProfileInterface** - Banks list (incl. ZIPIT eligibility via `BankTranType.ZIPIT`), exchange rates
- **Config Server** - Centralized configuration

### Database Conventions
- All entities use **UUID** primary keys
- **Soft delete** via `deleted` timestamp column
- **Audit columns** - `created` + **`updated`** (`@UpdateTimestamp`) on all entities, from `core`'s `AbstractEntity`. There is **no `modified` column** — do not write one into a query.
- **Indexes** required on: `participant_id`, `status`, `created`
- **Enum CHECK constraints SELF-HEAL — adding an enum value needs NO deploy SQL.** `EnumCheckConstraintReconciler` (a `CommandLineRunner` at `HIGHEST_PRECEDENCE`, so it runs before seeding) walks the JPA metamodel every boot and rebuilds the CHECK on every `@Enumerated(EnumType.STRING)` column from **the enum values ∪ the values already on disk** (`NOT VALID`, widen-only — so a renamed constant's historical literal is never rejected). Postgres only; no-ops on H2. ⚠️ This repo is therefore an **exception to the global "enum CHECK needs a one-time ALTER" rule** — do not hand-write that SQL here.
- ⚠️ **A new NOT NULL primitive/enum column still needs `@ColumnDefault`.** That trap is unrelated to the CHECK and is still live: ddl-auto emits `ALTER TABLE … ADD COLUMN … NOT NULL`, which PostgreSQL rejects on a table that already has rows, and the app will not boot.

### Template Conventions
- Layouts in `templates/layouts/`
- Fragments in `templates/fragments/`
- Role-specific views: `templates/{client|admin|backoffice}/`
</critical_notes>

<workflow>
## COMMON WORKFLOWS

### Adding a New Transaction Type
1. Add enum value to `ExtendedType` in `domain/enums/ExtendedType.java` (current: `RTGS, ZIPIT, INTERNAL, OWN_ACCOUNT, WALLET_TO_BANK, BANK_TO_WALLET, PAYMENT, TELEGRAPHIC`). **No deploy SQL** — `EnumCheckConstraintReconciler` rebuilds the column's CHECK on boot (see Database Conventions).
2. Add processing logic in `TransactionServiceImpl.processTransaction()`
3. Add Feign client method if new external service needed
4. Add scheduled job if batch processing required
5. Create view templates in `templates/client/transactions/`
6. Add controller endpoints (view + API)
7. **Audit it** — the new type moves money; its initiation, cancellation and outcome must be recorded (see Auditing Any New Feature)
8. **UI compliance check** — verify against Frontend Conventions (paved path)

### Adding a New Approval Action
0. **Map it in `audit/ApprovalAuditActions.java`** (resource type + approved/verified/rejected audit actions), or its approvals are NEVER recorded — a silent hole in the audit trail. `ApprovalAuditActionsTest` fails the build if you forget. The rest of its lifecycle (initiated / cancelled / completed / failed) is the service's own job — see Auditing Any New Feature.
1. Add enum value to `Action` in `domain/enums/Action.java` (current: `AUTH, TRANSACTION, BATCH_PAYMENT, SERVICE_REQUEST, ADD_CLIENT_ACCOUNT, REMOVE_CLIENT_ACCOUNT, ADD_BENEFICIARY, STANDING_ORDER, SERVICE_REQUEST_BATCH`)
2. Create entity class with approval-required fields
3. Build a `QueuedAction` and call `AuthorizationService.initiateAction(...)` (amount-aware overload if the action carries a value) — see Approval Workflow Integration. Wire the new `Action` into `AuthorizationServiceImpl.authorizeAction()` and `TokenServiceImpl` switch statements (both must handle every `Action`, or approval/2FA silently drops the new type).
4. Add callback method for approval completion
5. Create approval view in appropriate role folder
6. **UI compliance check** — verify against Frontend Conventions (paved path)

### Adding a New Scheduled Job
1. Create method in `jobs/TransactionProcessor.java` or new job class
2. Add `@Scheduled` annotation with cron expression
3. Prefer `fixedDelayString = "${app.job.schedule.<name>:<ms>}"` for money-path pollers (config-server tunable); use a cron only for windowed/report jobs. **Guard any job that mutates shared rows** with a Hazelcast `FencedLock` or an atomic status claim — the app runs multi-node, and an unguarded poller will double-debit.
4. Document in `docs/guides/scheduled-jobs.md`

### Adding a New API Endpoint
1. Create DTO in `domain/dto/` for request/response
2. Add service method with business logic
3. Create API controller in `controller/api/{role}/`
4. Add security configuration in `SecurityConfig.java` if needed
5. **Audit it if it changes state** — see Auditing Any New Feature (a read-only endpoint needs no record; anything that writes does)
6. Document in `docs/guides/api-endpoints.md`

### Adding a New Service Request Type
1. Add enum value to `RequestType` in `domain/enums/RequestType.java`
2. Add type-specific validation in `ServiceRequestServiceImpl.initiate()` if needed
3. Update email templates in `ServiceUtils.java` if type-specific content required
4. Update UI form in `templates/client/service-requests.html` if additional fields needed
5. Configure notification recipients in config server
6. **Audit it** — see Auditing Any New Feature
7. Document in `docs/flows/service-request-flow.md`

### Auditing Any New Feature (Checklist)

**This is part of the Definition of Done for every feature that changes state.** This is a bank: if a
feature can move money, change who can move money, or change what the system will do, it MUST leave a
record. An unaudited action is invisible to the people whose job is to answer *"who did this?"* — and
nobody notices it is missing until the day they need it and it is not there.

**The one rule:** publish through `AuditEventPublisher`. NEVER touch `AuditLog` or `AuditLogRepository`
directly — the publisher captures the user/IP/session on your thread, routes the write, swallows its own
failures (audit must never break a business flow) and honours the `AUDIT_ENABLED` kill switch.

| Step | What to do |
|------|-----------|
| **1. Name the actions** | Add values to `AuditAction` (`domain/enums/`). Each value carries its `AuditCategory` — they cannot drift apart. **No SQL needed:** the production table deliberately has no enum CHECK constraint. |
| **2. Approvals — map, don't publish** | If the feature is approvable, map its `Action` in `audit/ApprovalAuditActions.java` (resource type + approved/verified/rejected). Approvals are audited **ONCE, CENTRALLY, in `ApprovalDelegator`**. **NEVER publish an approve/verify/reject from a service** — you will double-record it. `ApprovalAuditActionsTest` fails the build if a new approvable `Action` has no mapping. |
| **3. Everything else — publish it yourself** | The service owns the rest of the lifecycle. For an amount-bearing resource that is normally: **initiated, cancelled, completed, failed**. Publish where the entity actually changes state, not in the controller. |
| **4. Pick the right method** | `publishSuccess(action, resourceType, resourceId, details)` · `publishFailure(action, reason, details)` · `publishDenied(action, reason, details)` (refused before it ran) · `publishChange(action, type, id, before, after)` (records the fields that changed). |
| **5. Say what happened** | Put the business context in `details` — amount, currency, accounts, reference, counts. A record that says only "a transaction was initiated" answers nothing. `AuditSanitizer` masks it: credentials (`password`, `token`, `otp`, …) are dropped entirely, identifiers (`account`, `pan`, `msisdn`, …) keep their last four characters. Never hand it a raw token anyway. |
| **6. Test it** | Assert the event is published — the service tests mock `AuditEventPublisher` and verify the action, result and key details. A feature whose audit record is untested is a feature whose audit record will silently disappear in a refactor. |

```java
// In the service, after the entity's state is persisted. resourceType comes from the service's own
// AUDIT_RESOURCE_TYPE constant, so every record about a Transaction says "Transaction".
auditEventPublisher.publishSuccess(AuditAction.TRANSACTION_INITIATED, AUDIT_RESOURCE_TYPE,
        transaction.getId(), transactionDetails(transaction));
```

**Two rules that are load-bearing — do not "tidy" them away:**

1. **Publish on the CALLER's thread, never inside the async listener.** The publisher copies the current
   user, IP, session and user-agent into the event at publish time. Those live in thread-locals that no
   longer exist on `ob-audit-*`. Anything not captured then is lost forever.
2. **Publish a FAILURE *before* the throw that rolls the transaction back.** A `SUCCESS` published inside
   a transaction waits for the commit (a change undone by a rollback must not be recorded as if it
   happened); a `FAILURE`/`DENIED` is written immediately, precisely because the rollback is coming. Get
   this backwards and the failures you most want to see are the ones that never get recorded.

Ops-facing consequences worth knowing: the trail's health (recording on/off, last record, fallback
backlog, partition runway) is on `/admin/audit/dashboard` — **every failure mode of an audit trail is
silent**, so that screen exists to make "the trail stopped" look different from "a quiet day".

Full guide, including how the fallback file and the monthly partitions work: [docs/guides/audit-trail.md](docs/guides/audit-trail.md).

### Adding Any Feature with UI (Checklist)
Every feature that touches templates or JS MUST pass this — it is **part of the Definition of Done**. A UI change is NOT "done" until it also passes on mobile; **mobile usability is a release gate, guard against regressions.**

| Check | Rule |
|-------|------|
| **Visibility** | All show/hide uses `toggleElementVisibility()` / `toggleElementsVisibility()` — zero direct `.addClass('d-none')` |
| **Dates** | All `moment().format()` calls use `"DD MMM YYYY HH:mm"` |
| **Buttons** | Action buttons use `btn-soft-*` family (`btn-soft-success`, `btn-soft-danger`, `btn-soft-warning`) |
| **Status labels** | All enum badge text calls `.replaceAll('_', ' ')` before rendering (`replaceAll`, not `replace` — handles multi-underscore enums) |
| **After-action** | All success paths call `displayToaster()` before `reloadPage()` or `setTimeout` redirect |
| **Error handling** | All AJAX errors use `getSafeErrorMessage(xhr, default)` + `displayToaster()` |
| **XSS escaping** | All user-entered data interpolated into HTML strings passes through `escapeHtml()` (helper.js) |
| **Form submit** | Both submit and cancel buttons disabled during AJAX via `disableFormSubmit()` |
| **Reference file** | New JS was modeled from an existing canonical file (e.g. `transaction-details.js`), not written from scratch |
| **Mobile — no scroll** | Zero horizontal scroll at **375px and landscape**; wide/list data uses the auto card-view (`initServerSideDataTable`), never a sideways-scroll table |
| **Mobile — tap targets** | Primary controls are ~44px on touch; multi-button rows wrap/stack (don't clip); columns humanised (card line labels read cleanly) |
| **Mobile — OTP** | Any 2FA code entry uses the shared `~{fragments/otp-input :: otpRow}` fragment, not an inline 6-box row |
| **Assets versioned** | Every local css/js/img/vendor reference uses Thymeleaf `@{}` (never plain `href`/`src`) so updates bust the 365-day cache |
| **Verified on device width** | Change eyeballed at **375px + landscape** with the `frontend-design` lens; house style preserved (no new aesthetic) |
</workflow>

## DOCUMENTATION

- **[CHANGELOG.md](CHANGELOG.md)** - Version history and release notes

### Changelog Writing Style
CHANGELOG.md is read by non-technical users (bank staff, support teams). Write entries that:
- **Focus on user impact** - "Your theme choice is remembered" not "Fixed localStorage persistence"
- **Use friendly language** - "Error messages now display clearly" not "Refactored error handler logic"
- **Avoid jargon** - No "dead code", "refactor", "localStorage", "DOM", "API endpoints"
- **Describe what users see** - "Password requirements now visible before typing" not "Added helper text div"
- **Group related changes** - Use sub-bullets for details under a main change

```markdown
# Good examples
- Dark mode now stays on when you navigate between pages
  - Your theme choice is remembered as you use the app
  - Error pages now also respect your dark mode preference

# Bad examples (too technical)
- Fixed localStorage.removeItem() call in scripts.html that was clearing theme
- Added data-hs-appearance preload links to error templates
```

Comprehensive documentation available in `docs/`:

- **[Architecture](docs/guides/architecture.md)** - System design, patterns, deployment
- **[Security](docs/guides/security.md)** - Auth, RBAC, 2FA implementation
- **[Data Model](docs/guides/data-model.md)** - Database schema and entities
- **[Integrations](docs/guides/integrations.md)** - External services (BankersRealm, Veengu)
- **[Configuration](docs/guides/configuration.md)** - Config-server keys and `serviceConfig` flags
- **[Caching](docs/guides/caching.md)** - Hazelcast caches and TTLs
- **[API Endpoints](docs/guides/api-endpoints.md)** - REST endpoint reference
- **[Scheduled Jobs](docs/guides/scheduled-jobs.md)** - Cron jobs and processing windows
- **[Potential Issues](docs/guides/potential-issues.md)** - Known issues and gotchas
- **[Role Access Matrix](docs/guides/role-access-matrix.md)** - Which permission reaches which screen
- **[Document Attachments](docs/guides/document-attachments.md)** - Upload sessions, categories, policies
- **[Authentication Flow](docs/flows/authentication-flow.md)** - Login, 2FA, session management
- **[Transaction Flow](docs/flows/transaction-flow.md)** - Transaction lifecycle
- **[Approval Workflow](docs/flows/approval-workflow.md)** - Multi-level approvals (SIMPLE/BASIC/EXTENDED/TIERED)
- **[Multi-Profile Access](docs/flows/multi-profile-access-flow.md)** - One login, several companies: switching, per-company mandates, approver-discovery union
- **[Batch Payment Flow](docs/flows/batch-payment-flow.md)** - CSV upload processing
- **[Standing Order Flow](docs/flows/standing-order-flow.md)** - Recurring payment scheduling
- **[Service Request Flow](docs/flows/service-request-flow.md)** - Client service requests

## TESTING

Every new feature MUST ship with tests. See the phased test plan under `docs/plans/` for the full strategy and aspirational targets (70% on `service/impl/`, 50% on `controller/`).

### Test stack

- **JUnit 5** runner, **AssertJ** assertions, **Mockito** (with `mockito-inline` for static mocking), **H2** for repository tests.
- **MockMvc** (standalone setup) for controller tests — avoids full Spring context boot.
- **@DataJpaTest** for repository tests — uses `src/test/resources/application.yaml` + `application-test.yaml` to disable config-server and eureka.
- **JaCoCo** enforces coverage floors on `mvn verify` (see `pom.xml` `<rules>`).

### Layout

```
src/test/java/zw/co/innbucks/online/banking/
├── support/
│   ├── TestFixtures.java         # builders for Transaction, Batch, Beneficiary, User, AuthenticatedUser
│   └── MockSecurityContext.java  # setCurrentUser / setDefaultUser / clear
├── util/                         # *UtilTest
├── domain/enums/                 # invariant tests (terminal vs intermediate partitioning)
├── service/impl/                 # @ExtendWith(MockitoExtension.class)
├── repository/                   # @DataJpaTest
├── controller/api/{client|backoffice|admin}/  # MockMvc standalone
├── controller/view/{client|admin|backoffice}/ # MockMvc standalone
└── jobs/                         # Mockito + ReflectionTestUtils for private methods
```

### Paved paths

**Service tests** — `@ExtendWith(MockitoExtension.class)` + `@Mock` dependencies + `new ServiceImpl(...)`. When the service uses `AbstractJpaCrudService.put()`, remember `repository.findById()` must return the entity first:
```java
when(repository.saveAndFlush(any(Entity.class))).thenAnswer(i -> {
    Entity e = i.getArgument(0);
    if (e.getId() == null) e.setId("generated-id");  // simulate UUIDGenerator
    return e;
});
when(repository.findById(anyString())).thenAnswer(i -> Optional.of(entity));
```

**Controller tests** — `MockMvcBuilders.standaloneSetup(controller).build()`. Validation 400s work out of the box (`@Valid` + bean-validation annotations on DTOs). For `ResourceNotFoundException` or other business exceptions, there is no global advice wired in standalone mode — assert on service invocation instead of HTTP status, or register the advice via `.setControllerAdvice(...)`.

**Repository tests** — `@DataJpaTest` + `@ActiveProfiles("test")`. No further properties needed — the test `application.yaml` disables cloud config. Use `TestEntityManager#persistFlushFind` for setup and clear between tests if needed.

**Auth context** — any code path that reads `WebUtil.getCurrentUser()` needs `MockSecurityContext.setDefaultUser()` in `@BeforeEach` and `MockSecurityContext.clear()` in `@AfterEach`. Override authorities per test for permission guards.

**Enum invariants** — when TranStatus gains a new value, the TRANSITION/TERMINAL partitioning test in `TranStatusTest` will fail on purpose, forcing the author to decide which bucket the new state belongs to.

### Coverage expectations

Floors are a **ratchet, not a target**: each sits a couple of points BELOW actual so an unrelated refactor
cannot redden the build, and is raised as coverage grows. **NEVER lower one.** Actuals below are LINE
coverage at the 1.2.0 release cut (2026-07-28).

| Area | Aspirational | Current floor (build fails below) |
|------|-------------|----------------------------------|
| Overall (`BUNDLE`) | — | **55%** (actual 57.4%) |
| `service/impl/` (PACKAGE) | 70% | **62%** (actual 65.1%) |
| `controller/api/client/` (PACKAGE) | 50% | **38%** (actual 40.5%) |
| `controller/api/admin/` (PACKAGE) | 50% | **60%** (actual 62.6% — **fell** from 65.0% in 1.2.0) |
| `controller/api/backoffice/` (PACKAGE) | 50% | **42%** (actual 43.2% — **fell** from 46.0%; ~1pt of headroom) |
| `security/interceptor/` (PACKAGE) | 100% | **95%** (actual 100%) |

⚠️ **The two back-office/admin controller packages went DOWN in 1.2.0** — individuals, profile access, client
features and telegraphic round-2 added controller surface faster than tests. Both still clear their floors, but
`controller/api/backoffice/` has roughly one point of headroom, so **the next untested endpoint there reddens
the build**. Add tests before raising either number; do not "fix" a failure by lowering the floor.

The `security/interceptor/` floor is deliberately high. The package is small and holds
`SessionValidityInterceptor` — the gate that makes deactivation and permission revocation bite on the NEXT
REQUEST instead of at next sign-in. It is the enforcement point for every revocation in the app, and it sat
at **0% coverage** until 2026-07-14. Its tests pin the graduated response (account invalid → END the
session; mandate changed → re-issue the principal, do NOT log them out; profile access withdrawn → return
them to their own profile) and that re-validation happens on **every** authenticated request — the moment
someone "optimises" that into a cache, a revocation goes back to being a promise.

Raise floors in `pom.xml` (never lower) as coverage grows. Each new test-covered controller package should gain its own rule.

### Commands

```bash
# Test only (no coverage check)
mvn test

# Test + coverage check (fails if below floor)
mvn verify

# Single test class
mvn test -Dtest=TransactionServiceImplTest

# Single nested test
mvn test -Dtest='TransactionServiceImplTest$Cancel#pendingTransactionCanBeCancelled'

# HTML coverage report
open target/site/jacoco/index.html
```

## QA COMMANDS

```bash
# Build without tests
mvn clean package -DskipTests

# Run tests
mvn test

# Run specific test class
mvn test -Dtest=TransactionServiceTest

# Start application (requires config-server)
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

### Manual QA / smoke testing (paved path)

When validating a change against the running app (feature sign-off, bug-fix confirmation, release smoke):

- **Drive every smoke/QA scenario through the UI** with the Playwright browser tools — real login, real clicks, real forms — not raw API/fetch calls. The point is to prove the user-facing flow, including the JS layer, templates, and server gate together. Reach for a direct API call only when a scenario genuinely can't be produced through the UI (e.g. forcing a negative-auth POST a hidden button won't emit), and say so.
- **Review the UI/UX of every touched page with the `frontend-design` skill** — as the quality/legibility lens (hierarchy, spacing, contrast, button legibility, humanised labels, dates `DD MMM YYYY HH:mm`, focus/aria, empty/error states), NOT a licence to introduce a new aesthetic. House style wins; model from the closest canonical page.
- The user starts the local stack (config-server / discovery / online-banking) from the IDE — do NOT drive `mvn spring-boot:run` in the background. App runs on `http://localhost:7095`; QA credentials live in `.claude/qa-credentials.md` (gitignored).
- OTP for 2FA users is emitted to `C:\var\log\apps\online-banking-human.log` as `[QA] Token generated … clearToken` when `serviceConfig.logClearToken=true` (dev only).
