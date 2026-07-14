# Security Analysis

**Last Updated:** July 2026

This document provides a comprehensive security analysis of the InnBucks Online Banking application based on code review and OWASP Top 10 assessment.

> **Every finding below was re-verified against `develop` in July 2026.** Findings the code has since
> fixed are marked **RESOLVED** with the proof. A known-issues document that lists fixed issues as open
> is worse than no document: it sends people to fix non-problems while the genuinely open ones drown in
> the noise.




## Executive Summary

The application demonstrates **good security fundamentals**: Spring Security 6, BCrypt at strength 12,
multi-factor authentication, granular permission-based authorization, CSRF on every endpoint, and an
append-only audit trail.

**Fixed since the last review (verified in source):**
- Feign client logging pinned to `BASIC` — request/response **bodies**, and therefore banking PII, never
  reach the log
- Actuator exposure closed off — `/actuator/**` is not in `permitAll()`, and the actuator starter is not
  a dependency at all
- The public, email-keyed password-reset entry point was **deleted** — resets are admin-initiated only
- XSS in JavaScript — `escapeHtml()` in `helper.js`, applied to all user data before rendering
- Hardcoded report recipients moved to config
- Earlier: CSRF, username-enumeration timing, session fixation (`newSession()`), X-Forwarded-For
  validation, BCrypt strength 12, hardcoded API secrets (dead code removed)

**Still open — this is the real list:**
1. **No rate limiting.** Zero. Not a filter, not a bucket, nothing (CRITICAL)
2. **Password reset tokens stored unhashed** — and indexed on the token column (CRITICAL)
3. **Missing HTTP security headers** — only `X-Frame-Options` is set (HIGH)
4. **Same initiator and approver permitted under SIMPLE auth** (HIGH)
5. **Missing bean validation** on `TransactionDto` and on batch-upload request parameters (MEDIUM)
6. **Session cookie attributes** not set in this repo's `application.yaml` — **confirm the config-server
   profile** before treating this as open (MEDIUM)
7. No session-termination notification to the user (MEDIUM)
8. Verbose logging of PII (MEDIUM)

**Overall Security Rating: B+**

**Risk Level: MEDIUM** — dominated by the absence of rate limiting.

> **Note:** infrastructure-level protections (edge rate limiting) are partially handled by CloudFlare and
> AWS WAF, but nothing in the application enforces them.











## Table of Contents

1. [Critical Security Concerns](#critical-security-concerns)
2. [High-Risk Security Issues](#high-risk-security-issues)
3. [Medium-Risk Security Issues](#medium-risk-security-issues)
4. [Low-Risk Security Issues](#low-risk-security-issues)
5. [Positive Security Implementations](#positive-security-implementations)
6. [Priority Recommendations](#priority-recommendations)
7. [OWASP Top 10 Assessment](#owasp-top-10-assessment)
8. [Detailed Findings](#detailed-findings)











## Critical Security Concerns

### 1. ~~Hardcoded Secrets in Code~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java:32`

**Resolution:**
- Removed the hardcoded `ipInfoToken` field entirely
- Removed dead code: `LocationService.java`, `LocationServiceImpl.java`, `LocationClient.java`, `LocationDto.java`
- The ipinfo.io integration was not being used anywhere in the application

**Verification:**
- Code review confirmed no references to LocationService or ipInfoToken remain
- Build compiles successfully without these dependencies











### 2. ~~Clear Text Token Logging~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/TokenServiceImpl.java:77-83`

**Resolution:**
1. Changed `logClearToken` default from `true` to `false` in `ServiceConfig.java`
2. Removed `clearToken` field from `AuthToken.java` entity
3. Removed `setClearToken()` call from `TokenServiceImpl.java`
4. Added production profile check - tokens only logged if `logClearToken=true` AND `prod` profile is NOT active
5. Changed log level from `info` to `debug` and removed actual token value from log message

**Current Implementation:**
```java
// ServiceConfig.java
private boolean logClearToken = false; // SECURITY: Never enable in production

// TokenServiceImpl.java
boolean isProdProfile = Arrays.asList(environment.getActiveProfiles()).contains("prod");
if (serviceConfig.isLogClearToken() && !isProdProfile) {
    log.debug("Queued Action Token generated: actionId [{}], action [{}], reference [{}], deliveryChannel [{}]",
            queuedAction.getId(), queuedAction.getAction().toString(),
            authToken.getReference(), deliveryChannel);
}
```

**Verification:**
- Database column `clearToken` should be removed via migration
- Production logs should not contain token values











### 3. ~~CSRF Protection Partially Disabled~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:51`

**Resolution:**
1. Removed CSRF exemption from `SecurityConfig.java` - now all endpoints require CSRF tokens
2. Updated `session.js` to use existing `initializeCsrf()` utility from `helper.js`
3. Added smart error handling for CSRF failures (403 triggers page reload to get fresh token)

**Current Implementation:**
```java
// SecurityConfig.java
.csrf(csrf -> {}) // CSRF protection enabled for all endpoints
```

```javascript
// session.js
$(document).ready(function () {
    initializeCsrf(); // Setup CSRF tokens for all AJAX requests
    // ...
});

// Error handling
error: function(xhr) {
    if (xhr.status === 401 || xhr.status === 0) {
        authEvents.autoLogout();
    } else if (xhr.status === 403) {
        console.warn('Session keep-alive failed with 403 - reloading page');
        location.reload();
    }
}
```

**Verification:**
- All AJAX requests now include CSRF tokens automatically via `$(document).ajaxSend()`
- Session keep-alive tested and working with CSRF protection











### 4. ~~Weak Password Reset Token Security~~ (NOT APPLICABLE)

**Status:** **DEAD CODE REMOVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/SecurityServiceImp.java`

**Resolution:**
The public password reset flow (`initiatePasswordReset(String email)`) was identified as dead code:
- No public endpoint existed for password reset initiation
- Password resets are only initiated by administrators via the back office
- Removed the unused `initiatePasswordReset(String email)` method from `SecurityService` and `SecurityServiceImp`
- Removed `password-reset.js` which was not being used

**Note:** The secure password reset flow (admin-initiated via `UserService.initiatePasswordReset(userId, clientId)`) remains in place with proper authentication and authorization controls.




### 5. Missing Session Cookie Security Attributes — CONFIRM BEFORE ACTING

**Status:** **OPEN, PENDING CONFIRMATION**

**Location:** Not present in `src/main/resources/application.yaml`

**Risk Level:** MEDIUM-HIGH (unknown until confirmed)

**Issue:**
There is no `server.servlet.session.cookie` block in this repo's `application.yaml`, so `HttpOnly`,
`Secure` and `SameSite` are not set **here**.

⚠️ **But this service takes its configuration from the config server.** The deployed profile may well set
these keys. **Check the config-server profile before raising this as a live finding** — and if it does
set them, close this issue and note it, rather than leaving a permanent question mark in the doc.

**Impact (if genuinely unset):**
- Session hijacking via XSS
- Cookie interception over plain HTTP
- Cross-site request forgery (mitigated independently by the CSRF tokens, which *are* enabled everywhere)

**Remediation — wherever the properties are owned:**
```yaml
server:
  servlet:
    session:
      cookie:
        http-only: true
        secure: true
        same-site: strict
        path: /
        max-age: 1800
```




### 6. Password Reset Tokens Stored Without Hashing

**Status:** **OPEN** (verified July 2026)

**Location:** `domain/model/PasswordResetToken.java`

**Risk Level:** CRITICAL

**Issue:**
```java
@Table(name = "password_reset_tokens",
        indexes = {
                @Index(name = "password_reset_token_index", columnList = "token"),   // indexed, in the clear
                @Index(name = "password_reset_user_id_index", columnList = "userId"),
        })
public class PasswordResetToken extends AbstractEntity {
    private String        userId;
    private String        token;        // plaintext
    private LocalDateTime expiryDate;
}
```

Unlike 2FA tokens (BCrypt hashed), password reset tokens are stored in plaintext — and the token column
is **indexed**, because the current lookup is "find by token". If the database is compromised, every
active reset token is immediately usable.

**Impact:**
- Database breach = immediate account takeover, no brute-forcing needed

**Remediation (note this is not a one-liner — the lookup has to change):**
1. Store `bCryptPasswordEncoder.encode(token)`
2. Carry the `userId` in the reset link, look the row up by `userId`, and BCrypt-compare the submitted
   token — a hashed value cannot be looked up by equality
3. Drop the now-useless `password_reset_token_index`




### 7. ~~Spring Boot Actuator Endpoints Exposed~~ (RESOLVED)

**Status:** **RESOLVED**

**Risk Level:** ~~HIGH~~ NONE — there is no actuator surface at all.

**Proof — two independent reasons this cannot be exploited:**

1. `/actuator/**` is **not** in the `permitAll()` matcher. `SecurityConfig` carries an explicit comment
   at the top of the authorization rules:
   ```java
   // NOTE: /actuator/** is deliberately NOT permitAll — if the actuator starter is ever
   // added, env/heapdump/loggers must not be world-readable. Permit only health/info
   // here (and authenticate the rest) if probes are needed later.
   .requestMatchers("/auth/**",  "/api/auth/**", "/css/**", "/js/**",
           "/img/**","/svg/**", "/vendor/**")
       .permitAll()
   ```
   Any `/actuator` path falls through to `.anyRequest().authenticated()`.

2. **The actuator starter is not a dependency** — zero occurrences of `actuator` in `pom.xml`. The
   endpoints do not exist to be reached.

**Consequence for ops:** there is no `/actuator/health` probe. Do not point a health check at one.




### 8. ~~Feign Client FULL Logging Exposes Sensitive Data~~ (RESOLVED)

**Status:** **RESOLVED**

**Risk Level:** ~~CRITICAL~~ NONE

**Proof:** `FeignClientConfig` returns `BASIC`, and says why:
```java
@Bean
Logger.Level feignLoggerLevel() {

    // BASIC (method, status, timing) not FULL — FULL logs request/response BODIES, i.e. banking PII,
    // whenever the Feign logger is at DEBUG. BASIC is the safe default for a financial service.
    return Logger.Level.BASIC;
}
```
`BASIC` logs only method, URL, status and timing. No request or response body — so no customer PII, no
account numbers, no transaction payloads, no upstream credentials — reaches the Feign log at any level.

> This finding was previously recorded **twice** in this document (here as Critical #8, and again as
> Medium #3). Both were the same bean, and both are fixed. The Medium duplicate has been folded into this
> entry.




### 9. No Rate Limiting on Authentication Endpoints

**Status:** **OPEN — the single largest gap in the service** (re-verified July 2026: a search of
`src/main/java` and `pom.xml` returns **zero** hits for Bucket4j, `RateLimiter`, or any throttling filter)

**Location:** Every authentication and token endpoint

**Risk Level:** CRITICAL

**Issue:**
No HTTP-level rate limiting on:
- `/auth/login` - Login endpoint
- `/api/auth/change-password` - Password reset
- `/api/multi-factor-auth/resendToken` - 2FA token resend
- `/api/client/batch/resendToken` - Batch approval token resend
- `/api/client/transaction/resendToken` - Transaction approval token resend

While account lockout exists (3 failed attempts), there's no request throttling.

**Attack Scenario:**
- Attacker sends 10,000 login requests/second
- Each gets immediate response without delay
- After 3 failures per username, attacker moves to next
- Credential stuffing attack at scale

**Impact:**
- Brute force attacks at high velocity
- Credential stuffing attacks
- 2FA token brute forcing (6-digit = 1M combinations)
- Resource exhaustion (DoS)

**Remediation:**
1. Implement rate limiting using Bucket4j or Spring Cloud Gateway:
```java
@RateLimiter(name = "loginRateLimiter")
public ResponseEntity<?> login(@RequestBody LoginRequest request) { ... }
```
2. Add exponential backoff for failed attempts
3. IP-based rate limiting (max 10 attempts/minute per IP)
4. Consider CAPTCHA after 3 failed attempts











## High-Risk Security Issues

### 1. ~~Account Lockout Bypass / Username Enumeration~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/CredentialServiceImpl.java:117-129`

**Resolution:**
Timing normalization implemented using BCrypt dummy comparison in `UserService.loadUserByUsername()`:
- When user doesn't exist, a dummy BCrypt comparison is performed before throwing exception
- This masks the timing difference between existing and non-existing users
- BCrypt at strength 12 takes ~400ms, making timing attacks impractical

**Note:** IP-based rate limiting is handled at the infrastructure level (CloudFlare + AWS WAF).

See Issue #5 in Critical Security Concerns section for implementation details.











### 2. ~~Session Fixation Risk~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:66`

**Resolution:**
Changed from `migrateSession()` to `newSession()` for maximum session fixation protection.

**Current Implementation:**
```java
// SecurityConfig.java
.sessionManagement(config -> config
    .invalidSessionUrl("/auth/login")
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().newSession() // SECURITY: Use newSession() to prevent session attribute poisoning
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    .expiredUrl("/auth/login?expired=session"))
```

**Verification:**
- On login, a completely new session is created
- Old session attributes are not carried over
- Session ID changes on authentication











### 3. Token Verification Rate Limiting (ASSESSED - Adequate Controls)

**Status:** **EXISTING CONTROLS ADEQUATE**

**Location:**
- `src/main/java/zw/co/innbucks/online/banking/service/impl/TokenServiceImpl.java`
- `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`

**Assessment (January 2026):**
The existing token verification controls were reviewed and found to provide adequate protection:

1. **Per-token attempt limit:** 5 attempts per token (configurable)
2. **Token resend limit:** 5 resends maximum per action
3. **Token expiration:** 10 minutes (login tokens: 15 minutes)
4. **BCrypt hashing:** Tokens stored as BCrypt hashes, not plain text

**Risk Analysis:**
- To brute-force a 6-digit OTP: 1,000,000 combinations
- With 5 attempts per token × 5 resends = 25 total attempts per action
- Success probability: 25/1,000,000 = 0.0025% (negligible)
- After failed attempts, user must restart the entire flow

**Additional Infrastructure Protection:**
- CloudFlare provides rate limiting at the edge
- AWS WAF can add additional request throttling
- Account lockout after 3 failed login attempts

**Recommendation:** No additional application-level rate limiting required. Monitor for abuse patterns.











### 4. Same Initiator and Approver in SIMPLE Auth

**Status:** **OPEN** (verified July 2026)

**Location:** `AuthorizationServiceImpl.java:193-198`

**Issue:**
```java
if (AuthType.SIMPLE != queuedAction.getAuthType() && isInitiatorActing(queuedAction)) {
    return ActionResponseDto.builder()
            .responseCode(ResponseCodes.FORBIDDEN)
            .responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
            .build();
}
```
The maker-checker gate is skipped for `SIMPLE`. That is intentional — a sole trader has no second
person — but it is worth being explicit that the protection does not exist there, rather than assuming
it does.

**Risk Level:** HIGH

**Description:**
For `AuthType.SIMPLE`, the same user can both initiate and approve their own transactions. While this may be intentional for single-user accounts, it significantly weakens the approval workflow and creates opportunities for fraud if an account is compromised.

**Impact:**
- Single compromised account can approve fraudulent transactions
- No segregation of duties for sensitive operations
- Insider fraud becomes easier
- Regulatory compliance issues (SOX, PCI-DSS require separation of duties)

**Remediation:**

1. **Add Explicit Configuration Flag:**
   ```java
   // ServiceConfig.java
   private boolean allowSameUserApprovalInSimpleAuth = false; // Default to false

   // AuthorizationServiceImpl.java
   if (queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
       if (AuthType.SIMPLE == queuedAction.getAuthType()) {
           if (!serviceConfig.isAllowSameUserApprovalInSimpleAuth()) {
               return ActionResponseDto.builder()
                   .responseCode("03")
                   .responseDescription("Same user approval not allowed. " +
                       "Please contact administrator to add additional approver.")
                   .build();
           }
           // Log high-risk event
           log.warn("SECURITY: Same user approval for SIMPLE auth - User: {}, " +
               "Action: {}, Amount: {}",
               WebUtil.getUserFullName(), queuedAction.getAction(),
               queuedAction.getResourceId());
       } else {
           return ActionResponseDto.builder()
               .responseCode("03")
               .responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
               .build();
       }
   }
   ```

2. **Mandatory 2FA for SIMPLE Auth:**
   ```java
   // Force 2FA for SIMPLE auth regardless of user settings
   if (AuthType.SIMPLE == actionRequest.getAuthType()) {
       actionRequest.setTwoFactorAuthEnabled(true);
       log.info("2FA automatically enabled for SIMPLE auth type");
   }
   ```

3. **Transaction Amount Limits:**
   ```java
   // For SIMPLE auth with same-user approval, enforce limits
   if (AuthType.SIMPLE == queuedAction.getAuthType() &&
       queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {

       BigDecimal transactionAmount = getTransactionAmount(queuedAction);
       BigDecimal dailyLimit = getDailyLimit(queuedAction.getClientId());

       if (transactionAmount.compareTo(dailyLimit) > 0) {
           return ActionResponseDto.builder()
               .responseCode("03")
               .responseDescription("Transaction amount exceeds daily limit for " +
                   "same-user approval. Additional approver required.")
               .build();
       }
   }
   ```

4. **Notification to Account Owner:**
   ```java
   // Send notification for all same-user approvals
   if (AuthType.SIMPLE == queuedAction.getAuthType() &&
       queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
       notificationService.sendSameUserApprovalNotification(queuedAction);
   }
   ```

**Verification:**
- Test same-user approval restrictions
- Verify 2FA enforcement for SIMPLE auth
- Confirm notifications are sent
- Review logs for same-user approval patterns











### 5. ~~Information Disclosure in Password Reset~~ (RESOLVED — the code no longer exists)

**Status:** **RESOLVED (dead code removed)**

**Risk Level:** ~~MEDIUM-HIGH~~ NONE

This finding described a timing side-channel in a **public, email-keyed** password-reset entry point:
`SecurityServiceImp.initiatePasswordReset(String email)`. That method has been **deleted**, along with
its unused `password-reset.js`. It is not reachable, because it is not there.

**Proof:** the only `initiatePasswordReset` left in the codebase is the **admin-initiated** one, keyed on
a user id and a client id, behind authentication and authorization:

```java
// UserService.java
public void initiatePasswordReset(String userId, String clientId) { ... }
```
reached only from `AdminUserApiController` (`POST /{userId}/initiatePasswordReset`) and
`BackOfficeClientUserApiController`. There is no anonymous "enter your email" flow to enumerate against.

> **Why this entry mattered:** this document previously carried both this finding (as an open HIGH) **and**
> Critical Concern #4, which correctly recorded the same method as dead code removed. The two contradicted
> each other. If you are triaging from this document, trust the code: the public flow is gone.











## Medium-Risk Security Issues

### 1. Verbose Error Logging

**Location:** Multiple files throughout the application

**Issue:**
```java
log.info("{} ({}) successfully logged in from {} with IP: {}",
    authenticatedUser.getFullName(), authenticatedUser.getParticipantName(),
    WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

log.warn("MFA is disabled for user {} ({}), skipping process for login from {} with IP: {}",
    userDetails.getFullName(), userDetails.getParticipantName(),
    WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());
```

**Risk Level:** MEDIUM

**Description:**
Application logs contain extensive sensitive information including:
- Full names and participant IDs
- IP addresses and geolocation data
- Device fingerprints and user agents
- Transaction references and amounts
- Action IDs and workflow states

**Impact:**
- Information leakage if logs are compromised
- Privacy violations (GDPR, data protection laws)
- Audit trail poisoning if logs are tampered with
- Insider threats from developers/ops with log access

**Remediation:**

1. **Implement Log Sanitization:**
   ```java
   @Component
   public class SecureLogger {
       private static final Logger log = LoggerFactory.getLogger(SecureLogger.class);

       public void logAuthSuccess(String userId, String participantName,
                                   String ip, String device) {
           // Mask sensitive data
           String maskedName = maskParticipantName(participantName);
           String maskedIp = maskIpAddress(ip);

           log.info("User {} ({}) logged in from {} - IP: {}",
               userId, maskedName, device, maskedIp);
       }

       private String maskParticipantName(String name) {
           if (name == null || name.length() <= 3) return "***";
           return name.substring(0, 3) + "***";
       }

       private String maskIpAddress(String ip) {
           if (ip == null) return "***";
           String[] parts = ip.split("\\.");
           if (parts.length == 4) {
               return parts[0] + "." + parts[1] + ".***." + parts[3];
           }
           return "***";
       }
   }
   ```

2. **Separate Audit Logs:**
   ```java
   // Create separate audit log for sensitive operations
   @Service
   public class AuditLogger {
       private static final Logger auditLog = LoggerFactory.getLogger("AUDIT");

       public void logTransaction(String userId, String action,
                                   BigDecimal amount, String reference) {
           // Audit logs stored separately with encryption at rest
           AuditEvent event = AuditEvent.builder()
               .timestamp(LocalDateTime.now())
               .userId(userId)
               .action(action)
               .amount(amount)
               .reference(reference)
               .ipAddress(WebUtil.getClientIpAddress())
               .build();

           auditLog.info(encryptAuditEvent(event));
       }
   }
   ```

3. **Log Configuration:**
   ```xml
   <!-- logback-spring.xml -->
   <configuration>
       <!-- Standard application logs -->
       <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
           <file>logs/application.log</file>
           <encoder>
               <pattern>%d{yyyy-MM-dd HH:mm:ss} - %msg%n</pattern>
           </encoder>
           <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
               <fileNamePattern>logs/application.%d{yyyy-MM-dd}.log</fileNamePattern>
               <maxHistory>7</maxHistory>
           </rollingPolicy>
       </appender>

       <!-- Separate encrypted audit logs -->
       <appender name="AUDIT" class="ch.qos.logback.core.rolling.RollingFileAppender">
           <file>logs/audit.log</file>
           <encoder>
               <pattern>%d{yyyy-MM-dd HH:mm:ss} - %msg%n</pattern>
           </encoder>
           <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
               <fileNamePattern>logs/audit.%d{yyyy-MM-dd}.log.enc</fileNamePattern>
               <maxHistory>90</maxHistory>
           </rollingPolicy>
       </appender>

       <logger name="AUDIT" level="INFO" additivity="false">
           <appender-ref ref="AUDIT" />
       </logger>
   </configuration>
   ```

**Verification:**
- Review logs for sensitive information
- Implement log encryption at rest
- Set up log access controls
- Establish log retention policies











### 2. ~~X-Forwarded-For Header Trust~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Original Location:** `src/main/java/zw/co/innbucks/online/banking/util/WebUtil.java:89-101`

**Resolution:**
Updated `WebUtil.getClientIpAddress()` with proper header priority and IP validation:

1. **CF-Connecting-IP first:** When behind CloudFlare, this header is authoritative (CloudFlare strips client-provided values)
2. **X-Forwarded-For rightmost IP:** Falls back to rightmost IP in X-Forwarded-For chain (added by trusted proxy)
3. **IP format validation:** Added IPv4/IPv6 regex validation to prevent header injection
4. **Configuration options:** Added `behindCloudFlare` and `behindReverseProxy` flags in `ServiceConfig.java`

**Current Implementation:**
```java
// WebUtil.java
public static String getClientIpAddress() {
    // 1. CF-Connecting-IP is authoritative when behind CloudFlare
    clientIp = request.getHeader("CF-Connecting-IP");

    // 2. Fallback to X-Forwarded-For rightmost IP
    if (!StringUtils.hasText(clientIp) || !isValidIpAddress(clientIp)) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwardedFor)) {
            String[] ips = forwardedFor.split(",");
            clientIp = ips[ips.length - 1].trim(); // Rightmost IP
        }
    }

    // 3. Fallback to remote address
    if (!StringUtils.hasText(clientIp) || !isValidIpAddress(clientIp)) {
        clientIp = request.getRemoteAddr();
    }

    // Validate and sanitize
    if (!isValidIpAddress(clientIp)) {
        log.warn("Invalid IP address detected: {}", clientIp);
        return "Unknown";
    }
    return clientIp;
}
```

**Deployment Architecture:**
- Client → CloudFlare → AWS ALB → Application
- CloudFlare sets `CF-Connecting-IP` to actual client IP
- AWS ALB appends to `X-Forwarded-For`

**Verification:**
- IP spoofing attempts will be rejected (header validation)
- Audit logs will contain accurate client IPs











### 3. ~~Feign Client Full Logging in Production~~ (RESOLVED — duplicate of Critical #8)

**Status:** **RESOLVED**

This was a **duplicate** of Critical Security Concern #8 — the same `feignLoggerLevel()` bean, recorded
twice at two different severities. It is fixed: the bean returns `Logger.Level.BASIC`, which logs method,
status and timing only, never request or response bodies.

See [Critical #8](#8-feign-client-full-logging-exposes-sensitive-data-resolved) for the proof.











### 4. Missing HTTP Security Headers

**Status:** **OPEN** (verified July 2026)

**Location:** `SecurityConfig.java` — the `.headers(...)` block at the end of `filterChain()`

**Issue:**
```java
.headers(headers -> headers
    .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
);
```
That is the whole block. Nothing else is set.

**Risk Level:** MEDIUM-HIGH

**Description:**
Only X-Frame-Options is configured. Several critical security headers are missing:
- `X-Content-Type-Options` - Prevents MIME-sniffing attacks
- `X-XSS-Protection` - Legacy XSS protection
- `Strict-Transport-Security` (HSTS) - Enforces HTTPS
- `Content-Security-Policy` - Prevents XSS and injection attacks
- `Referrer-Policy` - Controls referrer information leakage
- `Permissions-Policy` - Controls browser features

**Impact:**
- Vulnerable to clickjacking (partially mitigated)
- MIME-sniffing attacks possible
- No HTTPS enforcement at application level
- Cross-site scripting risks
- Information leakage through referrer

**Remediation:**

1. **Add Comprehensive Security Headers:**
   ```java
   @Bean
   public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
       http.authorizeHttpRequests(/* ... */)
           // ... other configurations
           .headers(headers -> headers
               // Prevent clickjacking
               .frameOptions(frame -> frame.sameOrigin())

               // Prevent MIME-sniffing
               .contentTypeOptions(contentType -> contentType.disable())

               // XSS Protection (legacy, but doesn't hurt)
               .xssProtection(xss -> xss
                   .headerValue(XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))

               // Enforce HTTPS for 1 year
               .httpStrictTransportSecurity(hsts -> hsts
                   .maxAgeInSeconds(31536000)
                   .includeSubDomains(true)
                   .preload(true))

               // Content Security Policy
               .contentSecurityPolicy(csp -> csp
                   .policyDirectives(
                       "default-src 'self'; " +
                       "script-src 'self' 'unsafe-inline' 'unsafe-eval'; " +
                       "style-src 'self' 'unsafe-inline'; " +
                       "img-src 'self' data: https:; " +
                       "font-src 'self' data:; " +
                       "connect-src 'self'; " +
                       "frame-ancestors 'self';"
                   ))

               // Referrer Policy
               .referrerPolicy(referrer -> referrer
                   .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))

               // Permissions Policy (formerly Feature-Policy)
               .permissionsPolicy(permissions -> permissions
                   .policy("geolocation=(), microphone=(), camera=()"))
           );

       return http.build();
   }
   ```

2. **Gradually Tighten CSP:**
   ```java
   // Start with permissive CSP, then tighten
   @Value("${security.csp.enabled:true}")
   private boolean cspEnabled;

   @Value("${security.csp.report-only:false}")
   private boolean cspReportOnly;

   private String getCspPolicy() {
       if (cspReportOnly) {
           // Report violations without blocking
           return "default-src 'self'; report-uri /api/csp-report";
       } else {
           // Enforce policy
           return "default-src 'self'; " +
                  "script-src 'self' 'nonce-{nonce}'; " +
                  "style-src 'self' 'nonce-{nonce}'; " +
                  "img-src 'self' data: https://banking.innbucks.co.zw; " +
                  "font-src 'self'; " +
                  "connect-src 'self'; " +
                  "frame-ancestors 'none';";
       }
   }
   ```

3. **CSP Violation Reporting:**
   ```java
   @RestController
   @RequestMapping("/api")
   public class SecurityReportingController {

       @PostMapping("/csp-report")
       public ResponseEntity<Void> cspViolationReport(@RequestBody String report) {
           log.warn("CSP Violation Report: {}", report);
           // Store in database for analysis
           securityReportService.saveCspViolation(report);
           return ResponseEntity.ok().build();
       }
   }
   ```

**Verification:**
- Use securityheaders.com to test headers
- Verify HSTS is working (test with browser)
- Check CSP violations in browser console
- Test with SSL Labs (ssllabs.com/ssltest)











### 5. Concurrent Session Management Notifications

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java:18`

**Issue:**
```java
private int userMaxConcurrentSessions = 1;
```

**Risk Level:** MEDIUM

**Description:**
While limiting sessions to 1 is secure, there's no notification mechanism when a user's session is terminated due to a new login from another location/device. Users are unaware of potential account hijacking.

**Impact:**
- Users unaware of unauthorized access
- Session hijacking goes undetected
- No early warning system for compromised accounts
- Poor user experience (confused why they were logged out)

**Remediation:**

1. **Session Termination Notifications:**
   ```java
   @Component
   public class SessionTerminationListener implements ApplicationListener<SessionDestroyedEvent> {

       @Autowired
       private NotificationService notificationService;

       @Autowired
       private UserService userService;

       @Override
       public void onApplicationEvent(SessionDestroyedEvent event) {
           List<SecurityContext> contexts = event.getSecurityContexts();

           for (SecurityContext context : contexts) {
               Authentication auth = context.getAuthentication();

               if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser) {
                   AuthenticatedUser user = (AuthenticatedUser) auth.getPrincipal();

                   // Check if session was forcefully terminated (not logout)
                   if (!wasNormalLogout(event)) {
                       sendSessionTerminationAlert(user, event);
                   }
               }
           }
       }

       private void sendSessionTerminationAlert(AuthenticatedUser user,
                                                 SessionDestroyedEvent event) {
           String message = String.format(
               "Your session was terminated because a new login was detected. " +
               "If this wasn't you, please change your password immediately. " +
               "Session ID: %s, Terminated at: %s",
               event.getId(), LocalDateTime.now()
           );

           notificationService.sendSecurityAlert(user.getEmail(),
               "Security Alert: Session Terminated", message);

           log.warn("Session terminated for user {} - Session ID: {}",
               user.getUsername(), event.getId());
       }

       private boolean wasNormalLogout(SessionDestroyedEvent event) {
           // Check if logout was initiated by user
           // This would need custom session attribute tracking
           return false; // Simplified for example
       }
   }
   ```

2. **Last Login Display:**
   ```java
   @Controller
   public class DashboardController {

       @GetMapping("/")
       public String dashboard(Model model) {
           AuthenticatedUser user = WebUtil.getCurrentUser();

           // Get last login info
           LoginInfo lastLogin = loginInfoService.getLastLogin(user.getId());

           if (lastLogin != null) {
               model.addAttribute("lastLoginTime", lastLogin.getTimestamp());
               model.addAttribute("lastLoginIp", lastLogin.getIpAddress());
               model.addAttribute("lastLoginDevice", lastLogin.getDevice());
               model.addAttribute("lastLoginLocation", lastLogin.getLocation());
           }

           return "client/index";
       }
   }
   ```

3. **Active Sessions Management:**
   ```html
   <!-- In user settings page -->
   <div class="card">
       <div class="card-header">
           <h4>Active Sessions</h4>
       </div>
       <div class="card-body">
           <table class="table">
               <thead>
                   <tr>
                       <th>Device</th>
                       <th>IP Address</th>
                       <th>Location</th>
                       <th>Last Active</th>
                       <th>Actions</th>
                   </tr>
               </thead>
               <tbody>
                   <tr th:each="session : ${activeSessions}">
                       <td th:text="${session.device}"></td>
                       <td th:text="${session.ipAddress}"></td>
                       <td th:text="${session.location}"></td>
                       <td th:text="${session.lastActive}"></td>
                       <td>
                           <button class="btn btn-danger btn-sm"
                                   th:onclick="'terminateSession(\'' + ${session.id} + '\')'">
                               Terminate
                           </button>
                       </td>
                   </tr>
               </tbody>
           </table>
       </div>
   </div>
   ```

4. **API for Session Management:**
   ```java
   @RestController
   @RequestMapping("/api/security")
   public class SessionManagementController {

       @Autowired
       private SessionRegistry sessionRegistry;

       @GetMapping("/sessions")
       public List<SessionInfo> getActiveSessions() {
           AuthenticatedUser user = WebUtil.getCurrentUser();

           List<SessionInformation> sessions = sessionRegistry.getAllSessions(
               user, false);

           return sessions.stream()
               .map(this::toSessionInfo)
               .collect(Collectors.toList());
       }

       @DeleteMapping("/sessions/{sessionId}")
       public ResponseEntity<Void> terminateSession(@PathVariable String sessionId) {
           SessionInformation session = sessionRegistry.getSessionInformation(sessionId);

           if (session != null) {
               session.expireNow();
               log.info("User {} terminated session {}",
                   WebUtil.getUserId(), sessionId);
               return ResponseEntity.ok().build();
           }

           return ResponseEntity.notFound().build();
       }
   }
   ```

**Verification:**
- Test session termination notifications
- Verify email delivery
- Test active session display
- Confirm session termination functionality











### 6. Missing HTTP Security Headers — DUPLICATE of Medium #4

**Status:** **OPEN** — but recorded once, not twice.

This document previously carried the missing-headers finding **twice** (as Medium #4 and again here as
Medium #6), which inflated the medium-risk count and made the list look longer than the work.

The finding is real and still open — only `X-Frame-Options` is set. See
[Medium #4](#4-missing-http-security-headers) for the detail and the remediation.

**Still missing:** `Content-Security-Policy`, `Strict-Transport-Security`, `X-Content-Type-Options`,
`Referrer-Policy` (and optionally `Permissions-Policy`).




### 7. ~~XSS Vulnerabilities in JavaScript Code~~ (FIXED - January 2026)

**Status:** **RESOLVED**

**Resolution Applied (2026-01-31):**

Fixed XSS vulnerabilities across 4 files by replacing unsafe `.html()` and `innerHTML` with safe alternatives:

| File | Fix Applied |
|------|-------------|
| `helper.js:335-336` | `innerHTML` → `textContent` (also added null check) |
| `users.js:124` | `.html()` → `.text()` for user names |
| `transfers.js:226-231` | Static HTML template + `.text()` for dynamic currency values |
| `exchange-rates.js:23-33` | Safe DOM construction with jQuery `.attr()` and `.text()` |

**Verification:**
- Toast messages display correctly
- User names render safely in admin table
- Currency mismatch errors display properly
- Exchange rates table renders with flags and currency names

**Note:** LOW risk `.html()` usages (static HTML badges, action buttons, formatted numbers via `formatAmount()`) were left as-is since they don't use user-controlled data.




### 8. Unvalidated Request Parameters in Batch Upload (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** `ClientBatchApiController.java:156-163`

**Risk Level:** MEDIUM-HIGH

**Issue:**
Batch upload endpoint accepts multiple unvalidated parameters (verified July 2026):
```java
ResponseEntity<ActionResponseDto> uploadBatch(@RequestParam("batchFile") MultipartFile batchFile,
                                              @RequestParam("batchReference") String batchReference,               // NO VALIDATION
                                              @RequestParam(value = "batchType") BatchType batchType,
                                              @RequestParam("batchImttWaiverReason") String batchImttWaiverReason, // NO SIZE LIMIT
                                              @RequestParam(value = "debitMode") DebitMode debitMode,
                                              @RequestParam(value = "batchSourceAccountId") String batchSourceAccountId, // NO FORMAT CHECK
                                              @RequestParam(value = "addBeneficiaryDetailsOnStatement") String addBeneficiaryDetailsOnStatement,
                                              @RequestParam(value = "batchEntryValidationMode") BatchEntryValidationMode batchEntryValidationMode)
```
The enum-typed params (`batchType`, `debitMode`, `batchEntryValidationMode`) are constrained by their
types. The four `String` params are not constrained at all.

**Impact:**
- Injection attacks through unvalidated parameters
- Buffer overflow from unbounded string lengths
- Business logic bypasses

**Remediation:**
```java
@PostMapping()
ResponseEntity<ActionResponseDto> uploadBatch(
    @RequestParam("batchFile") @NotNull MultipartFile batchFile,
    @RequestParam("batchReference")
    @NotBlank @Size(max = 50) @Pattern(regexp = "^[a-zA-Z0-9_-]+$") String batchReference,
    @RequestParam("batchImttWaiverReason") @Size(max = 255) String batchImttWaiverReason,
    @RequestParam(value = "batchSourceAccountId")
    @NotBlank @Pattern(regexp = "^[a-f0-9-]{36}$") String batchSourceAccountId,
    // ...
)
```




### 9. Missing Input Validation on DTOs (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** Multiple DTO classes

**Risk Level:** MEDIUM

**Issue:**
Several DTOs lack validation annotations:
- `TransactionDto.java` - No @NotBlank, @Size, @Pattern on fields
- `BatchDto.java` - No validation on batch fields
- `RtgsCsvLine.java` - Only basic isBlank check, no format validation
- `TransferCsvLine.java` - Insufficient validation

Example from `TransactionDto.java`:
```java
public class TransactionDto extends BaseDto {
    private BigDecimal amount;       // NO: @Min, @DecimalMin validation
    private String reference;        // NO: @NotBlank, @Size, @Pattern
    private String narration;        // NO: @Size limit
    private String beneficiaryAccount;  // NO: @Pattern for account format
    // ... 15+ more unvalidated fields
}
```

**Impact:**
- Malicious data persisted to database
- Potential injection through unvalidated fields
- No protection against oversized inputs

**Remediation:**
Add comprehensive validation to all DTOs:
```java
public class TransactionDto extends BaseDto {
    @NotNull @DecimalMin("0.01") @Digits(integer = 15, fraction = 2)
    private BigDecimal amount;

    @NotBlank @Size(min = 1, max = 50) @Pattern(regexp = "^[a-zA-Z0-9-]+$")
    private String reference;

    @NotBlank @Size(min = 1, max = 140)
    private String narration;

    @NotBlank @Size(max = 50) @Pattern(regexp = "^[a-zA-Z0-9]+$")
    private String beneficiaryAccount;
}
```




### 10. Remember-Me Token Security — NOT AN ISSUE

**Status:** NOT AN ISSUE (Verified 2026-01-31)

**Location:**
- `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java:14`
- `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:62`

**Finding:**
Remember-me functionality is **NOT implemented**. Investigation found:

1. **SecurityConfig.java** has NO `.rememberMe()` configuration
2. The `.deleteCookies("remember-me")` on line 62 is defensive cleanup during logout only
3. **ServiceConfig.java** has `rememberMeToken` and `rememberMeTokenValidity` fields but they are **never used**

```java
// SecurityConfig.java - NO rememberMe() call exists
.logout(config -> config
    .logoutUrl("/auth/logout")
    .clearAuthentication(true)
    .invalidateHttpSession(true)
    .logoutSuccessUrl("/auth/login?logout=success")
    .deleteCookies("JSESSIONID", "remember-me"))  // Defensive cleanup only
```

**Risk Level:** NONE

**Cleanup Applied (2026-01-31):**
- Removed unused `rememberMeToken` and `rememberMeTokenValidity` fields from ServiceConfig.java
- Kept `.deleteCookies("remember-me")` as defensive cleanup (harmless)











## Low-Risk Security Issues

### 1. BCrypt Strength Configuration - RESOLVED

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:90-93`

**Status:** ~~OPEN~~ **RESOLVED** (January 2026)

**Original Issue:**
BCrypt was using default strength of 10 rounds.

**Resolution Applied:**
```java
@Bean
public BCryptPasswordEncoder bCryptPasswordEncoder() {
    // Use 12 rounds instead of default 10
    return new BCryptPasswordEncoder(12);
}
```

**Risk Level:** ~~LOW~~ RESOLVED











### 2. SQL Injection Protection ✓ SECURE

**Assessment:**
The application uses JPA repositories with parameterized queries throughout. No use of `createNativeQuery` or `createQuery` with string concatenation was found.

**Status:** **SECURE**

**Examples of Proper Usage:**
```java
// From CredentialRepository
Credential findFirstByUsername(String username);

// From TokenRepository
Optional<AuthToken> findFirstByActionIdAndUserIdAndReference(
    String actionId, String userid, String reference);
```

All queries use method naming conventions or `@Query` with proper parameter binding.

**No action required** - Continue following JPA best practices.











### 3. XSS Protection ✓ MOSTLY SECURE

**Assessment:**
The application uses Thymeleaf templates which auto-escape output by default. Proper use of `th:text` attributes observed throughout.

**Status:** **MOSTLY SECURE**

**Recommendations:**
1. Audit for any `th:utext` usage (unescaped text)
2. Ensure JavaScript-generated content is properly sanitized
3. Implement Content Security Policy (covered in other sections)

**Examples of Secure Usage:**
```html
<!-- Secure - auto-escaped -->
<span th:text="${user.fullName}"></span>

<!-- Review carefully if used -->
<div th:utext="${htmlContent}"></div>
```

**Action:** Perform code review for `th:utext` usage.











### 4. Input Validation ⚠️ NOT AS SECURE AS IT LOOKS

**Status:** **PARTIAL — see Medium #9**

**Assessment:**
Controllers do apply `@Valid` widely, which reads as reassuring. **It is not.** `@Valid` only enforces
the constraints declared on the DTO — and `TransactionDto` declares **zero** validation annotations. The
annotation is present, the validation is absent:

```java
@PostMapping(value = "initiate")
ResponseEntity<ActionResponseDto> initiateTransaction(
    @RequestBody @Valid TransactionDto request)   // @Valid over a DTO with no constraints = a no-op
```

This is the most dangerous shape a gap can take: the guard is visible at every call site, so nobody
looks again. The fix is to put constraints **on the DTOs** (Medium #9), not to add more `@Valid`.

Where validation *is* real: `ActionApprovalRequest` and the other constrained DTOs, and the CSV parsers
(blank checks only — also thin).











## Positive Security Implementations ✓

The application demonstrates several **excellent security practices** that should be maintained:

### 1. Password Security ✓
- **BCrypt password hashing** - Passwords never stored in plain text
- **Salt automatically handled** by BCrypt
- **Strength 12** — ~4x the brute-force resistance of the default 10, and backward compatible (existing
  hashes at a lower strength still verify)
- **Admin-initiated password reset** with time-limited tokens (the tokens themselves are still stored
  unhashed — see Critical #6)

**Code Reference:**
```java
// SecurityConfig.java
@Bean
public BCryptPasswordEncoder bCryptPasswordEncoder() {
    return new BCryptPasswordEncoder(12);
}
```











### 2. Multi-Factor Authentication ✓
- **2FA implementation** with email/SMS delivery
- **Token-based approval** workflow for sensitive actions
- **Proper token expiration** (10 minutes default)
- **Token verification limits** (5 attempts max)
- **Configurable delivery channels** (EMAIL or SMS)

**Code Reference:**
```java
// TokenServiceImpl.java:64-84
if (queuedAction.isTwoFactorAuthEnabled()) {
    String clearToken = getRandomNumber(6);
    authToken.setToken(bCryptPasswordEncoder.encode(clearToken));
    // ... send via email or SMS
}
```

**Recommendation:** Keep 2FA mandatory for production environments.











### 3. Session Management ✓
- **Session fixation protection** with `newSession()` — a completely new session on login, so no attacker-
  seeded attribute survives authentication (stronger than `migrateSession()`, which carries attributes over)
- **Configurable concurrent session limits** (default: 1)
- **Proper session invalidation** on logout
- **Session registry** for tracking active sessions
- **Concurrent-login evictions are audited** as their own action — the victim is still in hand at the
  eviction point, so `CONCURRENT_SESSION_TERMINATED` records *who* was signed out and from which session
- **Live revalidation** — `SessionValidityInterceptor` re-checks every authenticated request against the
  database, so a deactivated user's session ends and a revoked permission bites on the *next request*,
  not at next sign-in

**Code Reference:**
```java
// SecurityConfig.java
.sessionManagement(config -> config
    .invalidSessionStrategy(saveTargetThenRedirect(LOGIN_INVALID_URL))
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().newSession() // SECURITY: prevents session attribute poisoning
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    .expiredSessionStrategy(event -> {
        recordConcurrentSessionTermination(event);
        ...
    }))
```











### 4. Account Lockout ✓
- **Login attempt tracking** per username
- **Automatic lockout** after 3 failed attempts
- **Locked account indication** in database
- **Admin unlock capability**
- **Reset on successful login**

**Code Reference:**
```java
// CredentialServiceImpl.java:117-129
public void incrementLoginAttempts(String username) {
    credential.setLoginAttempts(credential.getLoginAttempts() + 1);

    if (credential.getLoginAttempts() >= maxLoginAttempts) {
        credential.setLocked(true);
    }
}
```

**Recommendation:** Add IP-based rate limiting as additional layer (see remediation sections).











### 5. Role-Based Access Control (RBAC) ✓
- **Granular permission-based authorization.** Back office routes are gated on **one specific authority
  each** via `hasAnyAuthority(...)` — not on coarse role names. A `GET` maps to the domain's `_VIEW`
  permission; a mutation maps to the matching act permission. Reading the audit trail and *exporting* it
  are separate permissions, so a viewer cannot walk out with the file.
- **Break-glass** `ROLE_ADMIN` bypass on every rule, deliberately and visibly.
- **Backstops:** an unmatched `/back-office/**` path still requires at least one back office `_VIEW`
  authority; an unmatched `/admin/**` path requires an *admin-section* authority specifically — so a
  future unmatched admin endpoint is not reachable by, say, a teller.
- **Method-level security** enabled (`@EnableMethodSecurity`).
- Client routes gated on `hasRole("CLIENT")`, with the per-company mandate carried on the principal.

**Code Reference:**
```java
// SecurityConfig.java — granular authorities, GET vs mutation, export before search
.requestMatchers(HttpMethod.GET, "/admin/users/**", "/api/admin/user/paginated")
    .hasAnyAuthority("ROLE_ADMIN", "USERS_VIEW")
.requestMatchers("/api/admin/user/**")
    .hasAnyAuthority("ROLE_ADMIN", "USERS_MANAGE")
.requestMatchers(HttpMethod.GET, "/api/admin/audit/export")
    .hasAnyAuthority("ROLE_ADMIN", "AUDIT_EXPORT")
.requestMatchers(HttpMethod.GET, "/admin/audit/**", "/api/admin/audit/**")
    .hasAnyAuthority("ROLE_ADMIN", "AUDIT_VIEW")
// backstop: any unmatched back office path needs at least one back office _VIEW authority
.requestMatchers("/back-office/**", "/api/back-office/**")
    .hasAnyAuthority(backOfficeViewAuthorities())
```

See [Role Access Matrix](role-access-matrix.md) for the full route-to-permission mapping.











### 6. Audit Trail ✓ (a real one — not log lines)

This is a **first-class, queryable audit subsystem**, not application logging. An earlier revision of this
document described the trail as a set of `log.info` calls in the authentication listener; that undersold
what actually shipped.

- **Append-only `AuditLog` table**, monthly-partitioned, with a partition catalog that tracks runway
- **Every state-changing action recorded** — who, what, when, IP, session, device, user-agent, result
- **Approvals audited centrally** in `ApprovalDelegator`, so no service can forget to record one — and
  `ApprovalAuditActionsTest` **fails the build** if a new approvable action has no mapping
- **`AuditSanitizer`** masks the details payload: credentials (`password`, `token`, `otp`) are dropped
  entirely; identifiers (`account`, `pan`, `msisdn`) keep only their last four characters
- **Failures are recorded before the rollback** that would otherwise erase them; successes wait for commit
- **Back office reads it** at `/admin/audit` (`AUDIT_VIEW`; export needs `AUDIT_EXPORT`), and watches the
  trail's own health at `/admin/audit/dashboard` — because *every* failure mode of an audit trail is
  silent, and "the trail stopped" must not look like "a quiet day"

**Code Reference:**
```java
// Publish through AuditEventPublisher — never touch AuditLog or its repository directly.
auditEventPublisher.publishSuccess(AuditAction.TRANSACTION_INITIATED, AUDIT_RESOURCE_TYPE,
        transaction.getId(), transactionDetails(transaction));
```

See [Audit Trail](audit-trail.md).











### 7. Secure Token Generation ✓
- **SecureRandom** for cryptographically strong randomness
- **48-byte tokens** (384 bits) for password reset
- **6-digit OTP** for 2FA (properly hashed with BCrypt)
- **Token expiration** enforced
- **Token invalidation** after use

**Code Reference:**
```java
// ServiceUtils.java:191-196
public static String generateToken() {
    SecureRandom secureRandom = new SecureRandom();
    byte[] tokenBytes = new byte[48];
    secureRandom.nextBytes(tokenBytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
}
```











### 8. HTTPS and Cookie Security ✓
- **Frame options configured** (sameOrigin)
- **Session cookies** properly configured
- **Logout deletes cookies** (JSESSIONID, remember-me)
- **CSRF protection enabled** (mostly - see issues)

**Code Reference:**
```java
// SecurityConfig.java:57-62
.logout(config -> config
    .logoutUrl("/auth/logout")
    .clearAuthentication(true)
    .invalidateHttpSession(true)
    .logoutSuccessUrl("/auth/login?logout=success")
    .deleteCookies("JSESSIONID", "remember-me"))
```











### 9. Separation of Concerns ✓
- **Layered architecture** (Controller → Service → Repository)
- **DTO pattern** used for data transfer
- **Security service** separated from business logic
- **Authorization service** handles approval workflows
- **Clean separation** of authentication and authorization

**Architecture:**
```
Controllers → Services → Repositories
     ↓           ↓           ↓
  DTOs      Business    Entities
              Logic
```











### 10. Test Coverage as a Security Control ✓
- **JaCoCo coverage floors enforced on `mvn verify`** — the build fails below them
- **Invariant tests that fail on purpose** to force a decision: a new `TranStatus` value breaks the
  terminal/intermediate partitioning test; a new approvable `Action` with no audit mapping breaks
  `ApprovalAuditActionsTest`. Security-relevant omissions are caught by the build, not by a reviewer's
  memory

> **Input validation is deliberately NOT listed as a positive.** `@Valid` is applied widely but
> `TransactionDto` carries no constraints, so it enforces nothing — see Low-Risk #4 and Medium #9.











## Priority Recommendations

### RESOLVED — do not re-open these

Feign FULL logging (now `BASIC`) · actuator exposure (no starter, not `permitAll`) · public password-reset
enumeration (the email-keyed method was deleted) · JavaScript XSS (`escapeHtml`) · hardcoded report
recipients (now config) · CSRF · username-enumeration timing · BCrypt strength 12 · session fixation
(`newSession`) · X-Forwarded-For validation · hardcoded API secrets (dead code removed) · remember-me
(never implemented) · audit trail (shipped).

**Clear-token logging is mitigated, NOT removed** — the token is still written to the log, deliberately,
double-gated on `logClearToken` **and** a non-prod profile so it cannot fire in production. The flag
defaults off and the token is no longer persisted. Keep the flag off outside dev.




### IMMEDIATE (Critical)

1. **Implement Rate Limiting** — the largest open gap in the service
   - Login, 2FA verify/resend, password reset, transaction/batch token resend
   - Bucket4j over the existing Hazelcast cluster, so limits hold across nodes
   - **Severity:** CRITICAL
   - **Effort:** 8 hours
   - **Files:** new rate-limit filter + `SecurityConfig`; see `docs/plans/add-rate-limiting.md`

2. **Hash Password Reset Tokens**
   - Store the BCrypt hash; look up by `userId` and BCrypt-compare; drop the index on `token`
   - **Severity:** CRITICAL
   - **Effort:** 4 hours
   - **Files:** `UserService.java`, `PasswordResetToken.java`

3. **Confirm Session Cookie Security Attributes**
   - Not present in this repo's `application.yaml` — **check the config-server profile first.** If it does
     not set them, add `http-only` / `secure` / `same-site` wherever the properties are owned
   - **Severity:** MEDIUM-HIGH (unknown until confirmed)
   - **Effort:** 30 minutes











### HIGH PRIORITY

4. **Add HTTP Security Headers**
   - CSP, HSTS, X-Content-Type-Options, Referrer-Policy — only `X-Frame-Options` is set today
   - **Severity:** HIGH
   - **Effort:** 2 hours
   - **Files:** `SecurityConfig.java`

5. **Decide and Enforce the SIMPLE Same-User-Approval Policy**
   - An amount ceiling above which a second approver is forced / mandatory 2FA / notify the account owner
   - **Severity:** HIGH
   - **Effort:** 8 hours (product decision required first)
   - **Files:** `AuthorizationServiceImpl.java`, `ServiceConfig.java`











### MEDIUM PRIORITY

6. **Add DTO Input Validation** (and validate the batch-upload request parameters)
   - Add `@NotNull`, `@DecimalMin`, `@Size`, `@Pattern` to `TransactionDto`, `BatchDto`, the CSV line
     classes, and the bare `String` `@RequestParam`s on `ClientBatchApiController.uploadBatch(...)`
   - **`@Valid` is already on the controller — it is currently enforcing nothing.** This is the fix
   - **Severity:** MEDIUM
   - **Effort:** 8 hours
   - **Files:** Multiple DTO classes, `ClientBatchApiController.java`

7. **Add CAPTCHA to Forms**
    - Login form after 3 failures
    - Token verification after 2 failures
    - **Severity:** MEDIUM
    - **Effort:** 6-8 hours
    - **Files:** Controllers, templates, new CAPTCHA service

8. **Implement Session Termination Notifications**
    - Email the user when their session is terminated by a new login; show last-login info on the dashboard
    - The eviction is already **audited** (`CONCURRENT_SESSION_TERMINATED`) — what is missing is telling
      the user, who is the only person who knows whether it was them
    - **Severity:** MEDIUM
    - **Effort:** 4-6 hours
    - **Files:** New notification service, dashboard controller

9. **Implement Log Sanitization**
    - Mask PII in application logs
    - Note the **audit** trail already sanitises its own details payload (`AuditSanitizer`) — this item is
      about the ordinary application logs, not the trail
    - **Severity:** MEDIUM
    - **Effort:** 8-10 hours
    - **Files:** New logging utilities, `logback-spring.xml`











### ONGOING (Continuous Improvement)

12. **Regular Security Audits**
    - Quarterly penetration testing
    - Automated vulnerability scanning
    - Code security reviews

13. **Dependency Updates**
    - Weekly dependency checks
    - Security patch application
    - Spring Boot version updates

14. **Security Monitoring**
    - Implement SIEM integration
    - Real-time alerting for suspicious activities
    - Security dashboard

15. **Security Training**
    - Developer security awareness
    - OWASP Top 10 training
    - Secure coding practices











## OWASP Top 10 (2021) Assessment

Re-scored July 2026. A03, A05 and A09 previously cited issues that are now fixed (JS XSS, actuator
exposure, Feign FULL logging) and were scored too harshly as a result.

| # | Risk Category | Status | Score | Notes |
|---|---------------|--------|-------|-------|
| **A01** | **Broken Access Control** | ✓ Good | 8/10 | Granular per-route authorities with backstops. Actuator exposure **resolved**. Same-user approval under SIMPLE remains. |
| **A02** | **Cryptographic Failures** | ⚠️ Issues | 5/10 | **Password reset tokens unhashed** — the one real crypto gap. BCrypt 12 properly used; 2FA tokens hashed. Session cookie attrs: confirm config-server. |
| **A03** | **Injection** | ✓ Good | 8/10 | JPA parameterised throughout. JS XSS **resolved** (`escapeHtml`); Thymeleaf auto-escapes. Missing DTO constraints is the remaining weakness. |
| **A04** | **Insecure Design** | ⚠️ Issues | 6/10 | **No rate limiting.** Same-user approval under SIMPLE. Otherwise sound maker-checker / tiered-approval design. |
| **A05** | **Security Misconfiguration** | ⚠️ Issues | 6/10 | Missing HTTP headers (CSP, HSTS, X-Content-Type-Options, Referrer-Policy) is now the *only* item here — actuator **resolved**, Feign **resolved**. |
| **A06** | **Vulnerable Components** | ❓ Unknown | ?/10 | Dependency audit still recommended. Spring Boot 3.2.4. |
| **A07** | **Auth/Auth Failures** | ⚠️ Issues | 6/10 | Good 2FA, lockout, enumeration mitigation, live session revalidation. **No rate limiting** is the drag. |
| **A08** | **Software/Data Integrity** | ✓ Good | 8/10 | CSRF everywhere; append-only audit trail; optimistic locking on the money path. Missing CSP. |
| **A09** | **Logging Failures** | ✓ Good | 8/10 | Feign FULL logging **resolved**; a real audit trail with sanitisation and health monitoring shipped. Verbose PII in application logs remains. |
| **A10** | **Server-Side Request Forgery** | ✓ Secure | 9/10 | No SSRF vulnerabilities identified. |

### Overall OWASP Score: **7.1/10**

**Grade: B+** — up from B. The improvement is real (Feign, actuator, XSS, audit trail), but the ceiling
is held down by **the complete absence of rate limiting** and by unhashed password-reset tokens.











## Detailed Findings Summary

**Open: 8 findings (2 critical, 2 high, 4 medium). Resolved: 14.**

### Critical — OPEN (2)
1. **No rate limiting anywhere in the service** (verified: zero Bucket4j / rate-limit code)
2. **Password reset tokens stored unhashed**, on an indexed column

### High — OPEN (2)
1. **Missing HTTP security headers** — only `X-Frame-Options` is set
2. **Same initiator and approver permitted under SIMPLE auth** (a product decision; needs a ceiling,
   forced 2FA, or an owner notification)

### Medium — OPEN (4)
1. **Missing input validation on DTOs** — `TransactionDto` has no constraints, so its `@Valid` is a no-op
2. **Unvalidated request parameters in batch upload** — unbounded `String` params
3. **Session cookie attributes** not set in this repo's `application.yaml` — *confirm the config-server
   profile before acting*
4. **No session-termination notification to the user** (the eviction *is* audited; the user is not told)
5. Verbose logging of PII in application logs

### Resolved (14)
| Finding | Proof |
|---|---|
| Feign client FULL logging | `FeignClientConfig` returns `Logger.Level.BASIC` |
| Actuator endpoints exposed | Not in `permitAll()`; actuator starter not in `pom.xml` at all |
| Information disclosure in password reset | The public, email-keyed `initiatePasswordReset(String email)` was **deleted** — resets are admin-initiated only |
| XSS in JavaScript | `escapeHtml()` in `helper.js`, applied before every `.html()` of user data |
| Hardcoded report email recipients | `ReportsProcessor` reads `serviceConfig.get*ReportRecipients()` |
| Clear text token logging | **Mitigated, not removed** — still logged, double-gated on `logClearToken` AND a non-prod profile. Never fires in prod; the flag defaults off; the token is not persisted |
| Hardcoded API secrets | Dead `LocationService` / `ipInfoToken` removed |
| CSRF partially disabled | `.csrf(csrf -> {})` — enabled on all endpoints |
| Username enumeration | Dummy BCrypt comparison normalises timing |
| Session fixation | `.sessionFixation().newSession()` |
| X-Forwarded-For trust | `CF-Connecting-IP` first, rightmost-IP fallback, format validation |
| BCrypt strength | `new BCryptPasswordEncoder(12)` |
| Remember-me token | Never implemented; unused config fields removed |
| Audit trail | Append-only, partitioned `AuditLog` + `/admin/audit` shipped |

### Secure by Assessment (no action)
- **SQL injection** — JPA parameterised queries throughout; no string-concatenated SQL
- **Thymeleaf XSS** — auto-escaping `th:text`; no `th:utext` on user data

### Positive Implementations (12)
1. ✓ BCrypt password hashing (**strength 12**)
2. ✓ Multi-factor authentication (BCrypt-hashed OTPs, expiry, attempt caps)
3. ✓ Session fixation protection (**`newSession()`**)
4. ✓ Account lockout (3 attempts)
5. ✓ Granular permission-based access control with backstops
6. ✓ Append-only, partitioned audit trail with central approval auditing and a health dashboard
7. ✓ Secure token generation (`SecureRandom`)
8. ✓ CSRF protection (all endpoints)
9. ✓ Separation of concerns
10. ✓ Username enumeration timing mitigation
11. ✓ Concurrent session limits (max 1), audited on eviction, revalidated on every request
12. ✓ X-Forwarded-For header validation, and Feign logging that never emits bodies











## Compliance Considerations

### PCI-DSS
- ✓ Strong cryptography used (BCrypt strength 12)
- ✓ Upstream request/response bodies no longer logged (Feign at BASIC)
- ✓ Unique user IDs and authentication; 2FA on sensitive operations
- ⚠️ Clear-token logging is disabled in production but the code path still exists (dev-only, double-gated)
- ⚠️ Logging of PII in application logs needs addressing
- ⚠️ Need formal access control policy documentation

### GDPR
- ⚠️ Excessive logging of PII (names, IPs, locations) in application logs
- ✓ Audit trail sanitises its own details payload (credentials dropped, identifiers masked to last four)
- ✓ Right to erasure implemented (soft deletes)
- ⚠️ Need data retention policy (incl. the audit partitions)
- ⚠️ Need privacy by design documentation
- ✓ User consent mechanisms present

### SOC 2
- ✓ Access controls properly implemented (granular, per-route, with backstops)
- ✓ **Audit trail** — append-only, partitioned, centrally-enforced for approvals, with health monitoring
- ✓ Change management via git
- ⚠️ Monitoring/alerting still needs improvement (no rate limiting, no SIEM integration)
- ⚠️ Need incident response plan
- ✓ Encryption in transit and at rest











## Testing Recommendations

### Security Testing
1. **Penetration Testing**
   - External pen test by certified firm
   - Focus on authentication and authorization
   - Test rate limiting and CAPTCHA bypasses

2. **Automated Scanning**
   - OWASP ZAP for dynamic analysis
   - Burp Suite for API testing
   - Dependency-Check for vulnerable libraries

3. **Manual Testing**
   - Session hijacking attempts
   - Token brute force testing
   - CSRF attack scenarios
   - XSS injection attempts

### Performance Testing
1. **Load Testing**
   - BCrypt hash performance under load
   - Rate limiting effectiveness
   - Session management scalability

2. **Benchmarking**
   - Password hash timing (target: 200-500ms)
   - Token generation speed
   - Database query performance

### Code Review
1. **Security Code Review**
   - Manual review of authentication flows
   - Review all `th:utext` usage
   - Check for additional hardcoded secrets

2. **Dependency Audit**
   - Run `mvn dependency-check:check`
   - Review for known CVEs
   - Update vulnerable dependencies











## Monitoring and Alerting

### Security Monitoring
```java
// Implement security event monitoring
@Component
public class SecurityMonitor {

    public void monitorFailedLogins(String username, String ip) {
        if (getFailedAttemptsInLastHour(ip) > 10) {
            alertSecurityTeam("Potential brute force from IP: " + ip);
        }
    }

    public void monitorTokenGeneration(String userId) {
        if (getTokenGenerationsInLastHour(userId) > 5) {
            alertSecurityTeam("Excessive token generation for user: " + userId);
        }
    }

    public void monitorSessionAnomalies(String sessionId, String ip, String userAgent) {
        // Detect session hijacking attempts
        if (ipOrUserAgentChanged(sessionId, ip, userAgent)) {
            alertSecurityTeam("Possible session hijacking: " + sessionId);
        }
    }
}
```

### Recommended Alerts
1. Failed login attempts > 10 from single IP in 1 hour
2. Token generation > 5 per user in 1 hour
3. Password reset requests > 3 from single IP in 1 hour
4. Session IP/User-Agent changes
5. Same-user approvals over configured amount
6. Account lockouts
7. Authorization failures











## Conclusion

The InnBucks Online Banking application demonstrates **good security fundamentals**: Spring Security 6,
BCrypt at strength 12, multi-factor authentication, granular permission-based authorization, CSRF
everywhere, and a real append-only audit trail. Most of the findings raised in the January 2026 reviews
have since been fixed in code.

### Remaining Critical Risks
- **No rate limiting** — nothing in the application throttles login, 2FA, or token resend. This is now
  the single largest gap, and everything else on this list is smaller than it.
- **Password reset tokens unhashed** — a database breach makes every live reset token immediately usable.

### Also Open
- Missing HTTP security headers (CSP, HSTS, X-Content-Type-Options, Referrer-Policy)
- Same initiator and approver permitted under SIMPLE auth
- `TransactionDto` and the batch-upload parameters carry no constraints — the `@Valid` on the controller
  enforces nothing
- Session cookie attributes — **confirm the config-server profile** before treating this as open

### Security Strengths
- BCrypt strength 12; 2FA tokens BCrypt-hashed, expiring, attempt-capped
- Granular per-route authorities with backstops, and a separate permission to *export* the audit trail
- Session fixation protection (`newSession()`), live per-request session revalidation, audited evictions
- Feign logging pinned to BASIC — bodies, and therefore PII, never reach the log
- No actuator starter at all — no management surface to expose
- Append-only, partitioned audit trail with central approval auditing and a health dashboard
- No SQL injection; Thymeleaf auto-escaping; `escapeHtml()` on the JS side
- CSRF on all endpoints

### Overall Assessment

**Current Grade: B+** (up from B)
**Post-Remediation Grade: A** — reachable by fixing rate limiting, reset-token hashing, and the headers.

### Remediation Priorities

| Priority | Issue | Effort |
|----------|-------|--------|
| **IMMEDIATE** | Implement rate limiting | 8 hours |
| **IMMEDIATE** | Hash password reset tokens | 4 hours |
| **IMMEDIATE** | Confirm session cookie attributes in the config-server profile | 30 min |
| **HIGH** | Add HTTP security headers (CSP, HSTS, X-Content-Type-Options, Referrer-Policy) | 2 hours |
| **HIGH** | Decide the SIMPLE same-user-approval policy | 8 hours |
| **MEDIUM** | Add DTO + batch-upload input validation | 8 hours |
| **MEDIUM** | Session termination notifications to the user | 4-6 hours |
| **MEDIUM** | Sanitise PII in application logs | 8-10 hours |

### Next Steps

1. **Immediate:** rate limiting, reset-token hashing, confirm session cookies
2. **Next:** HTTP headers, SIMPLE approval policy
3. **Then:** input validation, CAPTCHA, session notifications, log sanitisation
4. **Ongoing:** dependency audits, automated scanning, monitoring

---

**Last Updated:** July 2026 (re-verified against `develop`)
**Confidentiality:** Internal Use Only




## Related Documentation

- [Security Implementation](security.md) - Security mechanisms and implementation details
- [Authentication Flow](../flows/authentication-flow.md) - Login, 2FA, and session management
- [Potential Issues](potential-issues.md) - Technical debt and known issues
- [Configuration](configuration.md) - Security-related configuration properties
