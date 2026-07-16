# Potential Issues & Technical Debt

**Last Updated:** July 2026

This document tracks known issues, technical debt, code smells, and areas requiring improvement in the InnBucks Online Banking codebase. It serves as a central reference for future development work and code reviews.

> **Re-verified against `develop`, July 2026.** Every finding below was checked against source. Items that
> the code has since fixed are marked **RESOLVED** with the proof, so nobody spends a sprint fixing a
> non-problem. What is still marked **OPEN** was confirmed open in the current tree.

## Table of Contents

- [Critical Security Issues](#critical-security-issues)
- [Incomplete Features (TODOs in Code)](#incomplete-features-todos-in-code)
- [Hardcoded Values](#hardcoded-values)
- [Code Quality Issues](#code-quality-issues)
- [Potential Bugs](#potential-bugs)
- [Missing Features](#missing-features)
- [Performance Issues](#performance-issues)
- [Testing Gaps](#testing-gaps)
- [Configuration Issues](#configuration-issues)
- [Documentation Gaps](#documentation-gaps)
- [Technical Debt Summary](#technical-debt-summary)
- [Remediation Roadmap](#remediation-roadmap)






## Critical Security Issues

See `docs/guides/security-analysis.md` for the comprehensive security assessment.

### 1. No Rate Limiting on Authentication

**Status:** **OPEN** — the single largest security gap in the service.

**Priority:** CRITICAL

**Location:** Every authentication and token endpoint

**Issue:**
There is no HTTP-level throttling anywhere in the service. A search of `src/main/java` and `pom.xml`
finds **zero** occurrences of Bucket4j, `RateLimiter`, or any rate-limit filter. Unthrottled endpoints
include:
- `/auth/login`
- `/api/auth/change-password`
- `/api/multi-factor-auth/resendToken`
- `/api/client/transaction/resendToken`, `/api/client/batch/resendToken`

Account lockout (3 failed attempts) and the per-token attempt cap (5 attempts, 5 resends) blunt the
naive attack, but nothing limits *request velocity* — an attacker can spray credentials across many
usernames as fast as the network allows, and nothing slows enumeration or resource exhaustion.

**Impact:**
- Credential stuffing at scale
- 2FA token brute forcing (6-digit = 1M combinations)
- Resource exhaustion (DoS) — BCrypt at strength 12 makes each login expensive for *us*

**Remediation:**
Implement rate limiting with Bucket4j (backed by the existing Hazelcast cluster, so limits hold across
nodes). See `docs/plans/add-rate-limiting.md`.

**Effort:** 8 hours




### 2. Password Reset Tokens Stored Unhashed

**Status:** **OPEN**

**Priority:** CRITICAL

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/PasswordResetToken.java`

**Issue:**
Unlike 2FA tokens (BCrypt hashed), password reset tokens are stored in plaintext:
```java
private String        userId;
private String        token;          // plaintext
private LocalDateTime expiryDate;
```
The entity also carries a **database index on `token`** (`password_reset_token_index`) — the price of
hashing is that the lookup must change from "find by token" to "find by user, then BCrypt-compare",
so this is not a one-line fix.

**Impact:**
- Database breach = every live reset token is immediately usable
- Complete account takeover with no brute-forcing

**Remediation:**
1. Store `bCryptPasswordEncoder.encode(token)`
2. Change the lookup to key on `userId` (from the reset link) and BCrypt-compare the submitted token
3. Drop the now-useless index on `token`

**Effort:** 4 hours




### 3. Missing Session Cookie Security Attributes

**Status:** **OPEN — but confirm before acting**

**Priority:** HIGH

**Location:** Not present in `src/main/resources/application.yaml`

**Issue:**
No `server.servlet.session.cookie` block exists in the repo's `application.yaml` — so `HttpOnly`,
`Secure` and `SameSite` are not set *here*. **This service takes its configuration from the config
server**, which can supply these keys per environment. Check the deployed profile before assuming the
cookies are unhardened in production; if config-server sets them, this issue is closed and only the
local default is loose.

**Remediation (wherever the properties are owned):**
```yaml
server:
  servlet:
    session:
      cookie:
        http-only: true
        secure: true
        same-site: strict
```

**Effort:** 30 minutes (plus confirming the config-server profile)




### 4. Missing HTTP Security Headers

**Status:** **OPEN**

**Priority:** HIGH

**Location:** `SecurityConfig.filterChain()` — the `.headers(...)` block

**Issue:**
Only `X-Frame-Options` is configured:
```java
.headers(headers -> headers
        .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
);
```
Missing: `Content-Security-Policy`, `Strict-Transport-Security`, `X-Content-Type-Options`,
`Referrer-Policy`.

**Impact:**
- No CSP means an injected script has nothing standing in its way
- No HSTS enforcement at the application layer
- MIME-sniffing and referrer leakage

**Effort:** 2 hours




### 5. Missing Input Validation on DTOs and Batch Upload Parameters

**Status:** **OPEN**

**Priority:** MEDIUM

**Issue:**
- `TransactionDto` carries **zero** bean-validation annotations — no `@NotNull` on amount, no `@Size`
  on narration, no `@Pattern` on the beneficiary account. Controllers annotate it `@Valid`, so the
  annotation is doing nothing; the validation is *believed* to be there but is not.
- `ClientBatchApiController.uploadBatch(...)` takes `batchReference`, `batchImttWaiverReason`,
  `batchSourceAccountId` and `addBeneficiaryDetailsOnStatement` as bare unbounded `String`
  `@RequestParam`s with no `@Size`, `@NotBlank` or `@Pattern`.
- `RtgsCsvLine` / `TransferCsvLine` do a blank check only.

**Impact:**
- Oversized or malformed values reach the service layer and the database
- Business-logic bypasses through values nobody thought to bound

**Effort:** 8 hours




### 6. Same Initiator and Approver Under SIMPLE Auth

**Status:** **OPEN** (a deliberate product decision, recorded here so it is not mistaken for an oversight)

**Priority:** HIGH

**Location:** `AuthorizationServiceImpl` — the maker-checker gate:
```java
if (AuthType.SIMPLE != queuedAction.getAuthType() && isInitiatorActing(queuedAction)) {
    return ActionResponseDto.builder()
            .responseCode(ResponseCodes.FORBIDDEN)
            .responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
            .build();
}
```
Under `SIMPLE`, the same user may initiate **and** approve. That is the point of SIMPLE (a sole trader
has nobody else), but it means one compromised SIMPLE account can move money end-to-end with no second
pair of eyes.

**Remediation options:** an amount ceiling above which SIMPLE forces a second approver; mandatory 2FA
on SIMPLE regardless of user setting; a notification to the account owner on every same-user approval.

**Effort:** 8 hours (product decision required first)




### 7. ~~Clear Text Token Logging~~ (PARTIALLY RESOLVED — the token IS still logged, deliberately)

**Status:** **MITIGATED, NOT REMOVED** — read this before quoting it as fixed.

The clear 2FA token is **still written to the log**, on purpose, so that QA and Playwright runs can
complete a 2FA flow without a real inbox:
```java
boolean isProdProfile = Arrays.asList(environment.getActiveProfiles()).contains("prod");
if (serviceConfig.isLogClearToken() && !isProdProfile) {
    log.info("[QA] Token generated: ... clearToken [{}]", ..., clearToken);
}
```

**What is actually true:**
- Double-gated: it fires only when `logClearToken = true` **AND** the `prod` profile is NOT active, so
  it cannot fire in production.
- `logClearToken` defaults to `false`.
- The `clearToken` **column** was removed from `AuthToken` — the token is not persisted.

**What is NOT true:** earlier revisions of this document claimed the token value had been "removed from
logs" and the level dropped to DEBUG. Neither is the case — it logs at INFO, with the token, whenever
both gates open. That is an accepted dev-only trade-off, not a fix. Keep `logClearToken` OFF outside dev.




### 8. ~~Spring Boot Actuator Endpoints Exposed~~ (RESOLVED)

**Status:** **RESOLVED**

**Proof:**
- `/actuator/**` is **not** in the `permitAll()` matcher. `SecurityConfig` carries an explicit comment
  saying so: *"NOTE: /actuator/** is deliberately NOT permitAll — if the actuator starter is ever added,
  env/heapdump/loggers must not be world-readable."* Any `/actuator` path would fall through to
  `.anyRequest().authenticated()`.
- The actuator **starter is not a dependency at all** — zero occurrences of `actuator` in `pom.xml`.
  There is no actuator surface to expose. (Which also means there is no `/actuator/health` probe; do
  not link one.)




### 9. ~~Feign Client FULL Logging~~ (RESOLVED)

**Status:** **RESOLVED**

**Proof:** `FeignClientConfig` returns `Logger.Level.BASIC`:
```java
@Bean
Logger.Level feignLoggerLevel() {
    // BASIC (method, status, timing) not FULL — FULL logs request/response BODIES, i.e. banking PII
    return Logger.Level.BASIC;
}
```
No request or response body — and therefore no customer PII or transaction detail — reaches the Feign
log at any log level.




### 10. ~~Hardcoded API Secrets~~ (RESOLVED - January 2026)

**Status:** **RESOLVED**

**Resolution:**
- Removed `ipInfoToken` field entirely from `ServiceConfig.java`
- Removed dead code: `LocationService.java`, `LocationServiceImpl.java`, `LocationClient.java`, `LocationDto.java`
- The ipinfo.io integration was not being used anywhere in the application






### 11. ~~CSRF Partially Disabled~~ (RESOLVED - January 2026)

**Status:** **RESOLVED**

**Resolution:**
- Removed CSRF exemption from `SecurityConfig.java`
- Updated `session.js` to use existing `initializeCsrf()` utility
- Added smart error handling for CSRF failures (403 triggers page reload)
- All AJAX requests now include CSRF tokens automatically






## Incomplete Features (TODOs in Code)

### 1. Stale Batch Cleanup Job

**Location:** `TransactionProcessor.java:473`

**TODO Comment:**
```java
//todo add job for stale batches
//batches without transactions - mark as invalid
//batch with all transactions cancelled or rejected - mark as completed
//batches not actioned in 2 weeks will be expired
```

**Impact:**
- Database accumulates stale batches
- No automatic cleanup of expired batches
- Manual intervention required

**Priority:** MEDIUM
**Action Required:**
- Create new scheduled job: `processStaleBatches()`
- Logic:
  - Find batches with no transactions → mark INVALID
  - Find batches with all cancelled/rejected → mark COMPLETED
  - Find batches >14 days old with status PENDING → mark EXPIRED

**Effort:** 6 hours
**Dependencies:** Business requirements for expiry policy






### 2. Stale Transactions Cleanup Job

**Location:** `TransactionProcessor.java:478`

**TODO Comment:**
```java
//todo add job for stale transactions
//transactions not actioned in 2 weeks will be expired
```

**Impact:**
- Database accumulates pending transactions
- Users may forget about old pending transactions
- No automatic expiry

**Priority:** MEDIUM
**Action Required:**
- Create new scheduled job: `processStaleTransactions()`
- Logic:
  - Find transactions >14 days old with status PENDING
  - Mark as EXPIRED
  - Notify initiator

**Effort:** 4 hours
**Dependencies:** Business requirements for notification






### 3. Batch Report Generation

**Location:** `TransactionProcessor.java:343`

**TODO Comment:**
```java
//todo generate report and send to initiator
```

**Context:**
When batch processing completes, system should generate and email report to initiator.

**Impact:**
- Users don't receive batch completion reports
- Must manually check batch status
- Poor user experience

**Priority:** HIGH (User-facing feature)
**Action Required:**
- Use `FileExportService` to generate PDF/CSV report
- Include: batch summary, successful/failed counts, transaction details
- Email to batch initiator

**Effort:** 8 hours
**Dependencies:** Report template design






### 4. Debit and Credit Reversal

**Location:** `TransactionProcessor.java:518`

**TODO Comment:**
```java
//todo impl debit and credit reversal
```

**Current State:**
Only debit reversal implemented for specific response codes.

**Impact:**
- Incomplete reversal logic
- Some failed transactions not fully reversed
- Potential financial discrepancies

**Priority:** HIGH
**Action Required:**
- Implement logic for `reverseCreditResponseCodes`
- Create both debit and credit reversal SAF transactions
- Test reversal flow end-to-end

**Effort:** 12 hours
**Dependencies:** Business logic clarification for which codes need both






### 5. Transaction Processed Date

**Location:** `TransactionServiceImpl.java:304, 307`

**TODO Comments:**
```java
//todo set processed date and time here  (Line 304)
//todo set processed date and time here  (Line 307)
```

**Context:**
In `syncBatchApproval()` method when batch fails.

**Impact:**
- Processed timestamp not set for failed batches
- Reporting may be inaccurate
- Cannot determine when batch failed

**Priority:** LOW
**Action Required:**
```java
batch.setProcessed(LocalDateTime.now());
```

**Effort:** 30 minutes
**Dependencies:** None






## Hardcoded Values

### 1. ~~Email Recipients in ReportsProcessor~~ (RESOLVED)

**Status:** **RESOLVED**

**Proof:** `ReportsProcessor` reads every recipient list from `serviceConfig`, so recipients are changed
in the config server without a deployment. No `@innbucks.co.zw` literal remains in the class:
```java
notificationService.sendEmail(serviceConfig.getPayrollReportRecipients().toArray(new String[0]), ...);
notificationService.sendEmail(serviceConfig.getRtgsReportRecipients().toArray(new String[0]), ...);
notificationService.sendEmail(serviceConfig.getTransactionsReportRecipients().toArray(new String[0]), ...);
```
(also `getPrivateBankingActivityReportRecipients()` and `getTransactionSummaryReportRecipients()`).






### 2. Hardcoded Suspense Accounts

**Location:** `ServiceConfig.java:55-56`

**Issue:**
```java
private String walletToRtgsSuspense   = "2002256793030";
private String bankToWalletSuspense   = "2005888155805";
```
(An earlier revision of this doc also listed a `walletToBankSuspense` field — it does not exist. These
two are the only suspense defaults.)

**Impact:**
- Suspense accounts hardcoded as defaults
- If Spring Cloud Config fails, uses these values
- Accounts may change

**Priority:** LOW (Mitigated by config server)
**Action Required:**
- Ensure these are overridden by config server
- Add validation on startup
- Log warning if using default values

**Effort:** 2 hours
**Dependencies:** None






### 3. Account Type Hardcoded in Usage Report

**Location:** `ReportsProcessor.java:339`

**Issue:**
```java
var accountType = "MPA";  // Hardcoded!
var transactions = transactionService.getOnlineBankingActivity(accountType);
```

**Impact:**
- Only generates report for "MPA" accounts
- Cannot generate for other account types without code change

**Priority:** LOW
**Action Required:**
- Make configurable or create separate jobs for each account type
- Or make more generic to handle all account types

**Effort:** 2 hours
**Dependencies:** Business requirements






## Code Quality Issues

### 1. ~~Parallel Stream Usage Without Backpressure~~ (RESOLVED)

**Status:** **RESOLVED**

**Proof:** There is **no `parallelStream` left anywhere in `src/main/java`**. `TransactionProcessor` now
dispatches each row through `CompletableFuture.runAsync(...)` onto a **bounded** pool sized from config:
```java
batchExecutor = Executors.newFixedThreadPool(serviceConfig.getBatchProcessorThreads(), ...);
```
Parallelism is capped, so the DB connection pool can no longer be saturated by the common ForkJoin pool.
Rows are additionally claimed atomically (`AUTH_APPROVED → PROCESSING` in one statement) before any
dispatch work, so two nodes polling the same batch cannot double-debit.






### 2. Exception Swallowing in Jobs

**Location:** `TransactionProcessor.java` (multiple locations)

**Issue:**
```java
var futures = transactions.stream().map(transaction -> CompletableFuture.runAsync(() -> {
    try {
        processTransaction(transaction);
    } catch (Exception e) {
        transaction.setStatus(ERROR);
        log.error("Error processing transaction", e);
        // Exception caught but not re-thrown
    } finally {
        updateTransactionAsync(transaction);
    }
}, batchExecutor));
```

**Impact:**
- Errors don't stop job execution (intended)
- No alerting on errors
- Errors may go unnoticed

**Priority:** LOW
**Recommendation:**
- Add error count threshold
- Alert if error rate > X%
- Consider dead letter queue for failed transactions

**Effort:** 8 hours
**Dependencies:** Monitoring infrastructure






### 3. Inconsistent Null Checks

**Location:** Throughout codebase

**Examples:**
```java
// Sometimes uses Objects.isNull()
if (Objects.isNull(credential)) { ... }

// Sometimes uses == null
if (credential == null) { ... }

// Sometimes uses Objects.nonNull()
if (Objects.nonNull(credential)) { ... }

// Sometimes uses != null
if (credential != null) { ... }
```

**Impact:**
- Code readability
- Inconsistent style

**Priority:** LOW
**Recommendation:**
- Standardize on one approach (prefer `Objects.isNull()` / `Objects.nonNull()`)
- Add to coding standards
- Use checkstyle or spotbugs

**Effort:** 4 hours (manual refactoring)
**Dependencies:** None






### 4. Optional Anti-Pattern

**Location:** Multiple service methods

**Issue:**
```java
Optional<User> optionalUser = userService.getUserByEmail(email);

if (optionalUser.isEmpty()) {
    // Handle empty case
    return response;
}

User user = optionalUser.get();  // Using get() after isEmpty() check
```

**Better Pattern:**
```java
return userService.getUserByEmail(email)
    .map(user -> processUser(user))
    .orElse(defaultResponse);
```

**Impact:**
- Misses the point of Optional
- More verbose code

**Priority:** LOW
**Recommendation:**
- Use functional Optional methods: `map()`, `flatMap()`, `orElseThrow()`
- Add to coding standards

**Effort:** 8 hours (refactoring across codebase)
**Dependencies:** None






### 5. Transaction Service God Class

**Location:** `TransactionServiceImpl.java`

**Issue:**
- Single class handles: initiation, approval, processing, cancellation, reporting, account lookup, etc.
- 1000+ lines of code
- Multiple responsibilities

**Impact:**
- Hard to maintain
- Difficult to test
- Violates Single Responsibility Principle

**Priority:** MEDIUM
**Recommendation:**
- Split into:
  - `TransactionInitiationService`
  - `TransactionProcessingService`
  - `TransactionApprovalService`
  - `TransactionReportingService`

**Effort:** 40 hours (major refactoring)
**Dependencies:** Extensive testing required






## Potential Bugs

### 1. ~~Username Enumeration Vulnerability~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Resolution:**
- Added `BCryptPasswordEncoder` injection to `UserService.java`
- Added pre-computed BCrypt hash constant with strength 12
- When user doesn't exist in `loadUserByUsername()`, perform dummy BCrypt comparison before throwing exception
- BCrypt at strength 12 takes ~400ms, masking the timing difference between existing and non-existing users
- Added security logging for account lockout events

See `docs/guides/security-analysis.md` for implementation details.






### 2. Race Condition in Token Verification

**Location:** `TokenServiceImpl.java:142-158`

**Issue:**
```java
public void verifyAndValidateActionToken(ActionApprovalRequest request) {
    var actionAuthToken = getAndValidateToken(...);

    incrementAttempts(actionAuthToken);  // Increment first
    validateToken(actionAuthToken, ...);  // Then validate

    boolean tokenMatches = bCryptPasswordEncoder.matches(...);

    if (tokenMatches) {
        invalidateToken(actionAuthToken);  // Async delete
    }
}
```

**Potential Issue:**
- Attempts incremented even if token already expired
- Async invalidation may not complete before next request
- Multiple concurrent verifications possible

**Priority:** LOW
**Impact:** Minimal - max attempts limit still enforced

**Recommendation:**
- Validate expiry BEFORE incrementing attempts
- Make invalidation synchronous
- Add optimistic locking

**Effort:** 4 hours
**Dependencies:** None






### 3. Potential NPE in WebUtil

**Location:** `WebUtil.java:206-212`

**Issue:**
```java
public static String getUserId() {
    if (Objects.isNull(getCurrentUser())) {
        return "";  // Returns empty string
    }
    return getCurrentUser().getId();  // Calls getCurrentUser() again!
}
```

**Issue:**
- `getCurrentUser()` called twice
- Could be null on second call if security context changes
- Unlikely but theoretically possible

**Priority:** LOW
**Recommendation:**
```java
public static String getUserId() {
    AuthenticatedUser user = getCurrentUser();
    return user != null ? user.getId() : "";
}
```

**Effort:** 1 hour
**Dependencies:** None






## Missing Features

> Rate limiting, HTTP security headers and DTO validation are all still missing — they are documented
> once, as OPEN issues #1, #4 and #5 under [Critical Security Issues](#critical-security-issues), rather
> than repeated here.

### 1. ~~JavaScript XSS Sanitization~~ (RESOLVED)

**Status:** **RESOLVED**

**Proof:** `helper.js` ships an `escapeHtml(text)` helper, and every interpolation of user-entered data
into an HTML string passes through it (see `transactions.js`, which escapes the beneficiary name and
narration before rendering). Toast rendering uses `textContent`, not `innerHTML`. Escaping user data
before `.html()` is now a documented rule of the frontend paved path in `CLAUDE.md`.






### 2. CAPTCHA

**Current State:** No CAPTCHA implementation

**Impact:**
- Vulnerable to automated attacks
- Bot protection missing

**Priority:** MEDIUM (Security)
**Recommendation:**
- Add reCAPTCHA to:
  - Login form (after 3 failures)
  - Password reset form
  - Token verification (after 2 failures)

**Effort:** 12 hours
**Dependencies:** Google reCAPTCHA account






### 3. Session Hijacking Notifications

**Current State:** Sessions can be terminated without user notification

**Impact:**
- Users unaware of potential account compromise
- No security alerts

**Priority:** MEDIUM
**Recommendation:**
- Email notification when session terminated by new login
- Display last login info on dashboard
- Show active sessions in user settings

**Note:** the *audit* side of this is already done — a concurrent-login eviction is recorded as its own
`CONCURRENT_SESSION_TERMINATED` action (`SecurityConfig.recordConcurrentSessionTermination`), so an
investigator can see it. What is missing is telling the **user**.

**Effort:** 8 hours
**Dependencies:** None

See [Security Analysis](security-analysis.md) for the assessment.






### 4. ~~Audit Trail~~ (RESOLVED — shipped)

**Status:** **RESOLVED**

**Proof:** The centralised audit trail is live. `AuditLog` (append-only, monthly-partitioned) plus the
`audit/` package (`AuditEventPublisher`, `AuditEventListener`, `AuditSanitizer`, `ApprovalAuditActions`,
`AuditPartitionCatalog`) record user, action, timestamp, IP, session, device and result. Back office
searches it at `/admin/audit` (gated on `AUDIT_VIEW`; export needs `AUDIT_EXPORT`) and watches its health
at `/admin/audit/dashboard`. See [Audit Trail](audit-trail.md).




### 5. ~~Change Password for Logged-in Users~~ (RESOLVED — shipped)

**Status:** **RESOLVED**

**Proof:** `templates/user/user-profile.html` carries a `#changePasswordForm` — users change their own
password in-app from the profile page, with the requirements shown before they start typing. The
"Functionality currently not available" placeholder is gone. (The `docs/plans/change-password.md` this
section used to link to no longer exists — the plan was consumed by the implementation.)




### 6. Login History & Active Sessions

**Current State:**
- Sessions tracked in-memory (SessionRegistry)
- No persistent login history
- Users cannot see or manage their sessions

**Impact:**
- Users cannot detect unauthorized access
- No transparency about login activity
- Cannot terminate compromised sessions

**Recommendation:**
- Store login history (IP, device, timestamp, result)
- Show users their recent login activity
- Allow users to view/terminate active sessions

**Priority:** MEDIUM
**Effort:** 16 hours
**Dependencies:** None

**Detailed Plan:** See `docs/plans/add-login-history.md`



### 7. Password Expiry Policy

**Current State:**
- Passwords never expire
- No tracking of password age
- No forced password rotation

**Impact:**
- Long-term compromised passwords remain valid
- No compliance with security policies requiring rotation

**Recommendation:**
- Add `passwordChangedAt` to Credential entity
- Configurable expiry period (e.g., 90 days)
- Warn users before expiry, force change on expiry

**Priority:** LOW
**Effort:** 6 hours
**Dependencies:** Change Password feature



### 8. Two-Factor Authentication Enhancements

**Current State:**
- OTP via email/SMS only
- No authenticator app support
- No recovery codes

**Impact:**
- Limited 2FA options
- Users dependent on email/SMS availability
- No backup if phone lost

**Recommendation:**
- TOTP support (Google Authenticator, Authy)
- Recovery codes for 2FA backup
- "Remember this device" option (30 days)

**Priority:** LOW
**Effort:** 20 hours
**Dependencies:** None






## Performance Issues

### 1. ~~N+1 Query Problem in ReportsProcessor~~ (RESOLVED)

**Status:** **RESOLVED**

**Proof:** `ReportsProcessor` no longer references `ParticipantService` at all — the per-row
`participantService.get(tran.getClientId())` lookup inside the report loop is gone; the participant name
comes off the projected row (`tran.getName()`). No query-per-transaction remains in report generation.






### 2. ~~Unbounded Query Results~~ ✅ RESOLVED

**Location:** Multiple repositories

**Status:** ✅ Resolved January 2026

**Original Issue:**
Repository methods without pagination could return unbounded results.

**Resolution:**
Server-side pagination has been implemented for the main listing endpoints:
- `GET /api/client/transaction/paginated` - Transactions list
- `GET /api/client/batch/paginated` - Batch payments list
- `GET /api/back-office/client/{type}/paginated` - Corporate clients list

**Implementation:**
- DataTables server-side processing format (see `initServerSideDataTable()` in `helper.js`)
- Search support with 400ms debounce
- Maximum 100 records per page
- Results sorted by `updated` DESC

**Note:** Legacy `/all` endpoints retained for backward compatibility






### 3. Excessive Logging in Production

**Location:** Throughout codebase

**Issue:**
Too much INFO level logging:
```java
log.info("{} ({}) successfully logged in from {} with IP: {}", ...);
```

**Impact:**
- Large log files
- Sensitive data in logs
- Performance overhead

**Priority:** MEDIUM
**Recommendation:**
- Use DEBUG for verbose logs
- Configure logback to limit INFO in production
- Implement log sampling

**Effort:** 6 hours
**Dependencies:** None






## Testing Gaps

### 1. Unit Test Coverage (LARGELY ADDRESSED — keep raising the floor)

**Current State:**
- A JUnit 5 / AssertJ / Mockito suite now covers services, repositories (H2), controllers (MockMvc
  standalone) and jobs — well over a thousand tests.
- JaCoCo enforces coverage floors on `mvn verify`; the build fails below them.

**Remaining gap:** the floors are still below the aspirational targets (70% on `service/impl/`, 50% on
`controller/`). Raise the floors in `pom.xml` as coverage grows — never lower them.

**Priority:** LOW (ongoing)
**Dependencies:** None






### 2. No Performance Tests

**Current State:**
- No load testing
- No performance benchmarks

**Recommendation:**
- JMeter or Gatling tests for:
  - Login flow
  - Transaction initiation
  - Batch processing
  - Report generation

**Priority:** MEDIUM
**Effort:** 16 hours
**Dependencies:** Test data generation






### 3. Security Testing Missing

**Current State:**
- No automated security testing
- Manual pen testing only

**Recommendation:**
- OWASP ZAP automation
- Dependency vulnerability scanning
- Regular security audits

**Priority:** HIGH
**Effort:** 12 hours (setup)
**Dependencies:** CI/CD pipeline integration






## Configuration Issues

### 1. Missing Environment-Specific Configs

**Issue:**
Some settings not externalized:
- Email recipients
- Report schedules
- Feature flags

**Recommendation:**
- Comprehensive Spring profiles: dev, staging, prod
- Environment-specific property files
- Feature toggle framework

**Priority:** LOW
**Effort:** 8 hours
**Dependencies:** None






### 2. No Secrets Management

**Issue:**
Secrets in configuration files:
- Database passwords
- API keys
- Encryption keys

**Recommendation:**
- HashiCorp Vault integration
- AWS Secrets Manager
- Kubernetes Secrets

**Priority:** HIGH (Production requirement)
**Effort:** 16 hours
**Dependencies:** Infrastructure team






## Documentation Gaps

### 1. Missing API Documentation

**Current State:**
- No Swagger/OpenAPI specification
- API documentation in code comments only

**Recommendation:**
- Add Springdoc OpenAPI dependency
- Annotate controllers with @Operation
- Generate interactive API docs

**Priority:** MEDIUM
**Effort:** 12 hours
**Dependencies:** None






### 2. Database Schema Documentation

**Current State:**
- Entity relationships in code
- No ER diagrams
- No data dictionary

**Recommendation:**
- Generate ER diagrams from entities
- Document table purposes
- Add column descriptions

**Priority:** LOW
**Effort:** 8 hours
**Dependencies:** None






## Technical Debt Summary

### Still Open, By Priority

**CRITICAL:**
1. No rate limiting anywhere in the service — 8h
2. Password reset tokens stored unhashed (and indexed) — 4h

**HIGH:**
3. Session cookie attributes not set in this repo — **confirm the config-server profile first** — 0.5h
4. Missing HTTP security headers (CSP, HSTS, X-Content-Type-Options, Referrer-Policy) — 2h
5. Same initiator and approver permitted under SIMPLE auth — 8h
6. Batch report generation (TODO in `TransactionProcessor`) — 8h
7. Debit and credit reversal (TODO in `TransactionProcessor`) — 12h
8. No automated security testing (OWASP ZAP, dependency scanning) — 12h
9. No secrets management (Vault / Secrets Manager) — 16h

**MEDIUM:**
10. Missing DTO validation + unvalidated batch-upload request parameters — 8h
11. Stale batch cleanup job — 6h
12. Stale transaction cleanup job — 4h
13. `TransactionServiceImpl` god class — 40h
14. CAPTCHA after failed attempts — 12h
15. Session termination notifications to the user — 8h
16. Login history & active sessions (see `docs/plans/add-login-history.md`) — 16h
17. Excessive INFO logging in production — 6h
18. No performance / load tests — 16h
19. No Swagger / OpenAPI specification — 12h

**LOW:**
20. Transaction processed date not set on batch failure — 0.5h
21. Hardcoded suspense-account defaults — 2h
22. Hardcoded `"MPA"` account type in the usage report — 2h
23. No error-rate alerting from jobs — 8h
24. Inconsistent null-check style — 4h
25. Optional anti-pattern — 8h
26. Race condition in token verification — 4h
27. Potential NPE in `WebUtil.getUserId()` — 1h
28. Password expiry policy — 6h
29. 2FA enhancements (TOTP, recovery codes) — 20h
30. Missing environment-specific configs — 8h
31. Database schema documentation / ER diagrams — 8h

### Resolved Since the Last Review

Feign FULL logging (now BASIC) · actuator exposure (no starter, not permitAll) · hardcoded report email
recipients (now `serviceConfig`) · audit trail (shipped) · in-app change password (shipped) · JavaScript
XSS (`escapeHtml`) · parallel-stream backpressure (bounded executor) · N+1 in report generation ·
unbounded queries (server-side pagination) · CSRF · username enumeration · hardcoded API secrets ·
BCrypt strength · session fixation · X-Forwarded-For trust. Clear-token logging is **mitigated, not
removed** — see issue #7.






### Estimated Total Effort

| Priority | Issues | Estimated Hours |
|----------|--------|-----------------|
| CRITICAL | 2 | 12 |
| HIGH | 7 | 59 |
| MEDIUM | 10 | 128 |
| LOW | 12 | 72 |
| **TOTAL** | **31** | **271 hours** (~7 weeks for 1 developer) |






## Remediation Roadmap

### Phase 1: Security Foundations (COMPLETE)
- [x] Disable clear-token logging by default; double-gate it behind a non-prod profile
- [x] Remove hardcoded API secrets (dead code)
- [x] Fix CSRF protection on all endpoints
- [x] Fix username enumeration timing attack
- [x] Session fixation protection (`newSession()`)
- [x] Fix X-Forwarded-For header validation
- [x] BCrypt strength 12
- [x] Feign logging pinned to BASIC
- [x] Keep actuator off the classpath and out of `permitAll()`

### Phase 2: Open Critical Security (DO NEXT)
- [ ] Implement rate limiting (see `docs/plans/add-rate-limiting.md`)
- [ ] Hash password reset tokens (and drop the index on `token`)
- [ ] Confirm session cookie attributes in the config-server profile; set them if absent

### Phase 3: High Priority
- [ ] Add HTTP security headers (CSP, HSTS, X-Content-Type-Options, Referrer-Policy)
- [ ] Decide and enforce the SIMPLE same-user-approval policy (ceiling / forced 2FA / owner notice)
- [ ] Add batch report generation
- [ ] Complete debit + credit reversal logic
- [ ] Stand up automated security scanning in CI

### Phase 4: Medium Priority
- [ ] Add bean validation to `TransactionDto`, `BatchDto` and the batch-upload request parameters
- [ ] Cleanup jobs for stale batches and transactions
- [ ] CAPTCHA after failed attempts
- [ ] Session termination notifications to the user
- [ ] Login history & active-session management

### Phase 5: Code Quality & Enhancements
- [ ] Refactor the `TransactionServiceImpl` god class
- [ ] Trim INFO logging in production
- [ ] Password expiry policy
- [ ] 2FA enhancements (TOTP support, recovery codes)
- [ ] Swagger / OpenAPI documentation

---

**Last Updated:** July 2026
**Maintained By:** Development Team

**Related Documents:**
- [Security Analysis](security-analysis.md)
- [UI Issues](ui-issues.md)
- [Audit Trail](audit-trail.md)
- [Authentication Flow](../flows/authentication-flow.md)
- [Scheduled Jobs](scheduled-jobs.md)

**Feature Planning Documents:**
- [Rate Limiting](../plans/add-rate-limiting.md) - Planning stage
- [Login History](../plans/add-login-history.md) - Planning stage
- [Feature Ideas Catalog](../plans/feature-ideas.md) - Priority matrix for all features
