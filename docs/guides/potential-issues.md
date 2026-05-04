# Potential Issues & Technical Debt

**Last Updated:** January 13, 2026 (Deep Security Review)

This document tracks known issues, technical debt, code smells, and areas requiring improvement in the InnBucks Online Banking codebase. It serves as a central reference for future development work and code reviews.

> **Note:** Items marked "NEW - January 2026" were identified in the deep security review on January 13, 2026.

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

See `docs/guides/security-analysis.md` for comprehensive security assessment.

> **Note:** Issues from early January 2026 have been resolved. New issues were identified in the January 13, 2026 deep security review.

### 1. ~~Clear Text Token Logging~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Resolution:**
- Changed `logClearToken` default to `false`
- Removed `clearToken` field from `AuthToken.java`
- Removed `setClearToken()` calls from `TokenServiceImpl.java`
- Added production profile check to block logging even if flag is enabled
- Changed log level to DEBUG and removed token values from logs




### NEW: Missing Session Cookie Security Attributes (NEW - January 2026)

**Status:** **OPEN**

**Priority:** CRITICAL

**Location:** Application configuration (missing from `application.yaml`)

**Issue:**
Session cookies lack explicit security attributes:
- `HttpOnly` flag not explicitly set
- `Secure` flag not explicitly set
- `SameSite` attribute not configured

**Impact:**
- Session hijacking via XSS attacks
- Cookie interception over HTTP
- CSRF attacks possible

**Remediation:**
```yaml
server:
  servlet:
    session:
      cookie:
        http-only: true
        secure: true
        same-site: strict
```

**Effort:** 30 minutes




### NEW: Password Reset Tokens Stored Unhashed (NEW - January 2026)

**Status:** **OPEN**

**Priority:** CRITICAL

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/PasswordResetToken.java:29`

**Issue:**
Unlike 2FA tokens which are BCrypt hashed, password reset tokens are stored in plaintext in the database.

**Impact:**
- Database breach = all active reset tokens compromised
- Complete user account takeover

**Remediation:**
1. Hash tokens with BCrypt before storage
2. Modify `UserService.sendPasswordResetNotification()` to store hashed token
3. Update validation to BCrypt-compare submitted token

**Effort:** 4 hours




### NEW: Spring Boot Actuator Endpoints Exposed (NEW - January 2026)

**Status:** **OPEN**

**Priority:** HIGH

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:40`

**Issue:**
All actuator endpoints permitted without authentication:
```java
.requestMatchers("/actuator/**").permitAll()
```

**Impact:**
- `/actuator/env` exposes database URLs, API keys
- `/actuator/beans` exposes full application structure
- Information disclosure enabling further attacks

**Remediation:**
```yaml
management:
  endpoints:
    web:
      exposure:
        exclude: '*'
```

**Effort:** 1 hour




### NEW: Feign Client FULL Logging (NEW - January 2026)

**Status:** **OPEN**

**Priority:** CRITICAL

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/FeignClientConfig.java:16-18`

**Issue:**
```java
@Bean
Logger.Level feignLoggerLevel() {
    return Logger.Level.FULL;
}
```

Logs complete request/response bodies including sensitive financial data.

**Impact:**
- Transaction data exposed in logs
- PCI-DSS compliance violation
- Credential exposure

**Remediation:**
Change to `Logger.Level.BASIC` in production.

**Effort:** 30 minutes




### NEW: No Rate Limiting on Authentication (NEW - January 2026)

**Status:** **OPEN**

**Priority:** HIGH

**Location:** Multiple authentication controllers

**Issue:**
No HTTP-level rate limiting on:
- `/auth/login`
- `/api/auth/change-password`
- `/api/multi-factor-auth/resendToken`
- Token resend endpoints

**Impact:**
- Brute force attacks at high velocity
- Credential stuffing
- 2FA token brute forcing

**Remediation:**
Implement rate limiting using Bucket4j or Spring Cloud Gateway.

**Effort:** 8 hours






### 2. ~~Hardcoded API Secrets~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Resolution:**
- Removed `ipInfoToken` field entirely from `ServiceConfig.java`
- Removed dead code: `LocationService.java`, `LocationServiceImpl.java`, `LocationClient.java`, `LocationDto.java`
- The ipinfo.io integration was not being used anywhere in the application






### 3. ~~CSRF Partially Disabled~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Resolution:**
- Removed CSRF exemption from `SecurityConfig.java`
- Updated `session.js` to use existing `initializeCsrf()` utility
- Added smart error handling for CSRF failures (403 triggers page reload)
- All AJAX requests now include CSRF tokens automatically






## Incomplete Features (TODOs in Code)

### 1. Stale Batch Cleanup Job

**Location:** `TransactionProcessor.java:264-270`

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

**Location:** `TransactionProcessor.java:269-270`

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

**Location:** `TransactionProcessor.java:181`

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

**Location:** `TransactionProcessor.java:304`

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

**Location:** `TransactionServiceImpl.java:162, 166`

**TODO Comments:**
```java
//todo set processed date and time here  (Line 162)
//todo set processed date and time here  (Line 166)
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

### 1. Email Recipients in ReportsProcessor

**Location:** `ReportsProcessor.java` (multiple lines)

**Issue:**
```java
// Line 112
notificationService.sendEmail(
    new String[]{"bjerahuni@innbucks.co.zw"},
    new String[]{"perrence@innbucks.co.zw"},
    subject, emailText, exportData, attachmentName
);

// Line 174
new String[]{"reconciliations@innbucks.co.zw"}

// Line 227
new String[]{"rtgs@innbucks.co.zw"}

// Line 298-299
new String[]{"nmandingaisa@innbucks.co.zw", "tchikutirwe@innbucks.co.zw"}
```

**Impact:**
- Cannot change recipients without code deployment
- Different emails needed for dev/staging/prod
- Maintainability issue

**Priority:** MEDIUM
**Action Required:**
- Move to configuration:
```yaml
reporting:
  recipients:
    payroll: ["email1@innbucks.co.zw"]
    reconciliation: ["email2@innbucks.co.zw"]
    rtgs: ["email3@innbucks.co.zw"]
    usage: ["email4@innbucks.co.zw", "email5@innbucks.co.zw"]
    cc: ["perrence@innbucks.co.zw"]
```

**Effort:** 3 hours
**Dependencies:** None






### 2. Hardcoded Suspense Accounts

**Location:** `ServiceConfig.java:35-37`

**Issue:**
```java
private String walletToRtgsSuspense   = "2002256793030";
private String walletToBankSuspense   = "2003726356628";
private String bankToWalletSuspense   = "2005888155805";
```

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

**Location:** `ReportsProcessor.java:269`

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

### 1. Parallel Stream Usage Without Backpressure

**Location:** Multiple files in `jobs/` package

**Issue:**
```java
transactions.parallelStream().forEach(transaction -> {
    // Process transaction - may take significant time
});
```

**Files Affected:**
- `TransactionProcessor.java` (multiple methods)

**Impact:**
- Uncontrolled parallelism
- Potential thread pool exhaustion
- Database connection pool saturation
- Difficult to debug race conditions

**Priority:** MEDIUM
**Recommendation:**
- Monitor thread pool usage
- Consider using `CompletableFuture` with limited executor
- Add circuit breaker pattern for external calls

**Effort:** 16 hours (architectural change)
**Dependencies:** Performance testing






### 2. Exception Swallowing in Jobs

**Location:** `TransactionProcessor.java` (multiple locations)

**Issue:**
```java
transactions.parallelStream().forEach(transaction -> {
    try {
        processTransaction(transaction);
    } catch (Exception e) {
        transaction.setStatus(ERROR);
        log.error("Error processing transaction", e);
        // Exception caught but not re-thrown
    } finally {
        updateTransactionAsync(transaction);
    }
});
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

**Location:** `WebUtil.java:157-163`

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

### 1. Rate Limiting (UPDATED - January 2026)

**Current State:** No HTTP-level rate limiting implemented

**Impact:**
- Vulnerable to brute force attacks at high velocity
- No IP-based throttling
- No API rate limiting
- Credential stuffing attacks possible
- 2FA token brute forcing (6-digit = 1M combinations)

**Priority:** CRITICAL (Security)
**Recommendation:**
- Implement IP-based rate limiting for login (max 10 attempts/minute)
- Rate limit token generation and verification
- Rate limit password reset
- Add exponential backoff for failed attempts
- Use Bucket4j or Spring Cloud Gateway

**Effort:** 8 hours
**Dependencies:** Redis or Hazelcast for distributed rate limiting




### NEW: HTTP Security Headers (NEW - January 2026)

**Current State:** Only X-Frame-Options configured

**Missing Headers:**
- Content-Security-Policy (CSP) - No XSS mitigation
- Strict-Transport-Security (HSTS) - No HTTPS enforcement
- X-Content-Type-Options - MIME sniffing attacks possible
- Referrer-Policy - Information leakage

**Priority:** HIGH (Security)
**Effort:** 2 hours
**Dependencies:** None




### NEW: Input Validation on DTOs (NEW - January 2026)

**Current State:** Many DTOs lack validation annotations

**Affected DTOs:**
- `TransactionDto.java` - No @NotBlank, @Size, @Pattern
- `BatchDto.java` - No validation
- `RtgsCsvLine.java` - Basic isBlank check only
- `TransferCsvLine.java` - Insufficient validation

**Priority:** MEDIUM (Security)
**Effort:** 8 hours
**Dependencies:** None




### NEW: JavaScript XSS Sanitization (NEW - January 2026)

**Current State:** Direct innerHTML and jQuery .html() usage

**Locations:**
- `helper.js:328-329` - innerHTML with unsanitized data
- `users.js:108` - jQuery .html() with user data
- `exchange-rates.js` - Multiple .html() usages

**Priority:** MEDIUM (Security)
**Effort:** 4 hours
**Dependencies:** DOMPurify library (optional)

See `docs/guides/security-analysis.md` for implementation details.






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

**Effort:** 8 hours
**Dependencies:** None

See `Documentation/SECURITY_ANALYSIS.md` for implementation details.






### 4. Audit Trail Enhancement

**Current State:**
- Basic logging of authentication events
- Transaction history stored
- No centralized audit log

**Recommendation:**
- Centralized audit table
- Include: user, action, timestamp, IP, device, result
- Searchable audit interface for admins

**Priority:** MEDIUM
**Effort:** 20 hours
**Dependencies:** None

**Detailed Plan:** See `docs/plans/add-audit-trail.md`



### 5. Change Password for Logged-in Users

**Current State:**
- Profile page shows "Functionality currently not available"
- Password reset via email works
- No in-app password change

**Impact:**
- Poor user experience
- Users must use password reset flow to change password
- Common banking feature missing

**Recommendation:**
- Add inline form on profile page
- Require current password verification
- Invalidate all sessions after change

**Priority:** MEDIUM
**Effort:** 8 hours
**Dependencies:** None

**Detailed Plan:** See `docs/plans/change-password.md`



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

### 1. N+1 Query Problem

**Location:** `ReportsProcessor.java:85-87, 199-201`

**Issue:**
```java
transactions.stream().forEach(tran -> {
    var participantName = participantService.get(tran.getClientId())  // N queries!
        .map(Participant::getName)
        .orElse("");
    // ...
});
```

**Impact:**
- One database query per transaction in loop
- Slow report generation for large datasets

**Priority:** MEDIUM
**Recommendation:**
- Fetch all participants before loop
- Join in query or use DTO projection

**Effort:** 4 hours
**Dependencies:** None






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
- DataTables server-side processing format
- Search support with 400ms debounce
- Maximum 100 records per page
- Results sorted by `updated` DESC

**Documentation:** `docs/SERVER_SIDE_PAGINATION_GUIDE.md`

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

### 1. Missing Unit Tests

**Current State:**
- Limited unit test coverage
- Focus on integration tests

**Recommendation:**
- Add unit tests for:
  - Service layer business logic
  - Security utilities
  - Validation logic
  - Mappers

**Priority:** MEDIUM
**Effort:** 40 hours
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

### By Priority

**CRITICAL (Action Required Immediately):**
1. ~~Clear text token logging~~ - **FIXED January 2026**
2. ~~Hardcoded API secrets~~ - **FIXED January 2026** (was dead code)
3. Missing session cookie security attributes (NEW - January 2026)
4. Password reset tokens stored unhashed (NEW - January 2026)
5. Feign client FULL logging exposes sensitive data (NEW - January 2026)

**HIGH (Next Sprint):**
6. ~~CSRF partially disabled~~ - **FIXED January 2026**
7. ~~Username enumeration vulnerability~~ - **FIXED January 2026**
8. Spring Boot actuator endpoints exposed (NEW - January 2026)
9. No rate limiting on authentication endpoints (NEW - January 2026)
10. Missing HTTP security headers - CSP, HSTS (NEW - January 2026)
11. Batch report generation
12. Debit and credit reversal

**MEDIUM (Next Quarter):**
13. XSS vulnerabilities in JavaScript code (NEW - January 2026)
14. Missing input validation on DTOs (NEW - January 2026)
15. Unvalidated batch upload parameters (NEW - January 2026)
16. Stale batch/transaction cleanup jobs
17. Hardcoded email recipients
18. God class refactoring
19. N+1 query problems
20. CAPTCHA implementation
21. Unbounded queries
22. Session termination notifications
23. Change password for logged-in users (see `docs/plans/change-password.md`)
24. Login history & active sessions (see `docs/plans/add-login-history.md`)
25. Audit trail enhancement (see `docs/plans/add-audit-trail.md`)

**LOW (Backlog):**
26. Code style inconsistencies
27. Optional anti-pattern
28. Documentation gaps
29. Password expiry policy
30. 2FA enhancements (TOTP, recovery codes)






### Estimated Total Effort

| Priority | Issues | Estimated Hours |
|----------|--------|-----------------|
| CRITICAL | 2 | 3 |
| HIGH | 5 | 59 |
| MEDIUM | 13 | 196 |
| LOW | 5 | 57 |
| **TOTAL** | **25** | **315 hours** (~8 weeks for 1 developer)






## Remediation Roadmap

### Phase 1: Critical Security (COMPLETED - Early January 2026)
- [x] Disable clear token logging
- [x] Rotate and externalize API secrets (removed dead code)
- [x] Fix CSRF protection
- [x] Fix username enumeration timing attack
- [x] Improve session fixation protection
- [x] Fix X-Forwarded-For header validation
- [x] Increase BCrypt strength to 12 rounds

### Phase 2: New Critical Issues (IMMEDIATE - January 2026)
- [ ] Configure session cookie security attributes
- [ ] Reduce Feign logging to BASIC
- [ ] Disable/secure actuator endpoints
- [ ] Hash password reset tokens

### Phase 3: High Priority (This Week)
- [ ] Add HTTP security headers (CSP, HSTS)
- [ ] Implement rate limiting on authentication endpoints
- [ ] Add batch report generation
- [ ] Complete reversal logic

### Phase 4: Medium Priority (This Month)
- [ ] Fix XSS vulnerabilities in JavaScript code
- [ ] Add input validation to DTOs
- [ ] Validate batch upload parameters
- [ ] Add CAPTCHA after failed attempts
- [ ] Implement session termination notifications
- [ ] **Change password for logged-in users** (see `docs/plans/change-password.md`)

### Phase 5: Code Quality (Next Quarter)
- [ ] Cleanup jobs for stale data
- [ ] Externalize email recipients
- [ ] Fix N+1 queries
- [x] ~~Add pagination~~ ✅ (Completed January 2026)
- [ ] Refactor god classes
- [ ] **Audit trail system** (see `docs/plans/add-audit-trail.md`)
- [ ] **Login history & session management** (see `docs/plans/add-login-history.md`)

### Phase 6: Enhancements (Backlog)
- [ ] Improve logging structure
- [ ] Add unit tests
- [ ] Code style standardization
- [ ] Password expiry policy
- [ ] 2FA enhancements (TOTP support, recovery codes)

---

**Document Version:** 1.4
**Last Updated:** January 21, 2026
**Maintained By:** Development Team

**Changelog:**
- v1.4 (January 21, 2026): Added new feature items (change password, login history, password expiry, 2FA enhancements), linked to detailed planning docs
- v1.3 (January 17, 2026): Marked pagination issue as resolved
- v1.2 (January 13, 2026): Added new security issues from deep review, updated roadmap
- v1.1 (January 2026): Marked security issues as fixed, updated roadmap

**Related Documents:**
- [Security Analysis](security-analysis.md)
- [Authentication Flow](../flows/authentication-flow.md)
- [Scheduled Jobs](scheduled-jobs.md)

**Feature Planning Documents:**
- [Change Password](../plans/change-password.md) - Ready for implementation
- [Audit Trail](../plans/add-audit-trail.md) - Comprehensive plan with 6 phases
- [Login History](../plans/add-login-history.md) - Planning stage
- [Rate Limiting](../plans/add-rate-limiting.md) - Planning stage
- [Feature Ideas Catalog](../plans/feature-ideas.md) - Priority matrix for all features
