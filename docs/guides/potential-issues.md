# Potential Issues & Technical Debt

**Last Updated:** January 2026

This document tracks known issues, technical debt, code smells, and areas requiring improvement in the InnBucks Online Banking codebase. It serves as a central reference for future development work and code reviews.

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

See `Documentation/SECURITY_ANALYSIS.md` for comprehensive security assessment. Key critical issues summarized here:

### 1. Clear Text Token Logging (CRITICAL)

**Location:** `TokenServiceImpl.java:77-83`

**Issue:**
```java
if (serviceConfig.isLogClearToken()) {
    log.info("...token [{}]...", clearToken);  // LOGS PLAIN TEXT 2FA TOKEN!
    authToken.setClearToken(clearToken);  // STORES IN DATABASE!
}
```

**Impact:**
- 2FA tokens logged in plain text
- Tokens stored in database clearToken column
- Complete security bypass if logs/database compromised

**Priority:** CRITICAL
**Action Required:**
1. IMMEDIATELY set `logClearToken: false` in all environments
2. Remove `clearToken` field from `AuthToken.java`
3. Remove all `setClearToken()` calls
4. Purge existing logs containing tokens

**Effort:** 2 hours
**Dependencies:** None






### 2. Hardcoded API Secrets (CRITICAL)

**Location:** `ServiceConfig.java:32`

**Issue:**
```java
private String ipInfoToken = "6175a4681ff06a";  // HARDCODED!
```

**Impact:**
- API credentials in source code
- Credentials in version control history
- Cannot rotate without code deployment
- Security risk if repository compromised

**Priority:** CRITICAL
**Action Required:**
1. Rotate the exposed token via ipinfo.io dashboard
2. Move to environment variable: `${IP_INFO_TOKEN}`
3. Update Spring Cloud Config
4. Scan git history and revoke old tokens

**Effort:** 1 hour
**Dependencies:** DevOps for environment variable setup






### 3. CSRF Partially Disabled (HIGH)

**Location:** `SecurityConfig.java:51`

**Issue:**
```java
.csrf(csrf -> csrf.ignoringRequestMatchers("/api/session/keep-alive"))
```

**Impact:**
- Session hijacking risk
- CSRF attacks on keep-alive endpoint
- Violates defense-in-depth principle

**Priority:** HIGH
**Action Required:**
1. Re-enable CSRF for keep-alive endpoint
2. Update frontend JavaScript to include CSRF tokens
3. Test keep-alive functionality

**Effort:** 4 hours
**Dependencies:** Frontend team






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

### 1. Username Enumeration Vulnerability

**Location:** `CredentialServiceImpl.java:117-129`

**Issue:**
```java
public void incrementLoginAttempts(String username) {
    Credential credential = repository.findFirstByUsername(username);

    if (!Objects.isNull(credential)) {
        // Only increment if username exists
        credential.setLoginAttempts(credential.getLoginAttempts() + 1);
        // ...
    }
    // Returns immediately if username doesn't exist (timing attack!)
}
```

**Impact:**
- Timing attack can determine valid usernames
- Database query only for valid usernames
- Different response time for valid vs invalid usernames

**Priority:** HIGH (Security)
**Action Required:**
- Add constant-time delay for non-existent usernames
- Perform dummy BCrypt operation for timing consistency

**Effort:** 3 hours
**Dependencies:** None

See `Documentation/SECURITY_ANALYSIS.md` for details.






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

### 1. Rate Limiting

**Current State:** No rate limiting implemented

**Impact:**
- Vulnerable to brute force attacks
- No IP-based throttling
- No API rate limiting

**Priority:** HIGH (Security)
**Recommendation:**
- Implement IP-based rate limiting for login
- Rate limit token generation
- Rate limit password reset

**Effort:** 16 hours
**Dependencies:** Redis or in-memory cache

See `Documentation/SECURITY_ANALYSIS.md` for implementation details.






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






### 2. Unbounded Query Results

**Location:** Multiple repositories

**Issue:**
Repository methods without pagination:
```java
List<Transaction> findByClientId(String clientId);
```

**Impact:**
- Could return thousands of records
- Memory issues for large datasets
- Slow page load

**Priority:** MEDIUM
**Recommendation:**
- Add pagination: `Page<Transaction> findByClientId(String clientId, Pageable pageable)`
- Add limits to queries: `@Query(...) List<Transaction> findTop100...`

**Effort:** 12 hours
**Dependencies:** Frontend pagination support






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
1. Clear text token logging
2. Hardcoded API secrets

**HIGH (Next Sprint):**
3. CSRF partially disabled
4. Username enumeration vulnerability
5. Batch report generation
6. Debit and credit reversal
7. Rate limiting implementation

**MEDIUM (Next Quarter):**
8. Stale batch/transaction cleanup jobs
9. Hardcoded email recipients
10. God class refactoring
11. N+1 query problems
12. CAPTCHA implementation
13. Unbounded queries

**LOW (Backlog):**
14. Code style inconsistencies
15. Optional anti-pattern
16. Documentation gaps






### Estimated Total Effort

| Priority | Issues | Estimated Hours |
|----------|--------|-----------------|
| CRITICAL | 2 | 3 |
| HIGH | 5 | 59 |
| MEDIUM | 8 | 152 |
| LOW | 6 | 31 |
| **TOTAL** | **21** | **245 hours** (~6 weeks for 1 developer)






## Remediation Roadmap

### Phase 1: Critical Security (Week 1)
- [ ] Disable clear token logging
- [ ] Rotate and externalize API secrets
- [ ] Fix CSRF protection

### Phase 2: High Priority (Weeks 2-3)
- [ ] Implement rate limiting
- [ ] Fix username enumeration
- [ ] Add batch report generation
- [ ] Complete reversal logic

### Phase 3: Code Quality (Weeks 4-5)
- [ ] Cleanup jobs for stale data
- [ ] Externalize email recipients
- [ ] Fix N+1 queries
- [ ] Add pagination

### Phase 4: Enhancements (Week 6)
- [ ] Add CAPTCHA
- [ ] Session notifications
- [ ] Improve logging
- [ ] Add unit tests

---

**Document Version:** 1.0
**Last Updated:** January 2026
**Maintained By:** Development Team

**Related Documents:**
- [Security Analysis](security-analysis.md)
- [Authentication Flow](../flows/authentication-flow.md)
- [Scheduled Jobs](scheduled-jobs.md)
