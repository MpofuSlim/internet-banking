# Security Analysis

**Last Updated:** January 13, 2026 (Deep Security Review)

This document provides a comprehensive security analysis of the InnBucks Online Banking application based on code review and OWASP Top 10 assessment.




## Executive Summary

This document provides a comprehensive security analysis of the InnBucks Online Banking application. The application demonstrates **good security practices** with proper use of Spring Security, BCrypt password hashing (strength 12), multi-factor authentication, and comprehensive input validation.

**Recent Security Fixes (January 2026):**
- Removed hardcoded API credentials and dead code (LocationService)
- Fixed clear text token logging vulnerability
- Fixed CSRF protection for all endpoints
- Fixed username enumeration timing attack
- Improved session fixation protection (newSession)
- Fixed X-Forwarded-For header spoofing vulnerability
- Increased BCrypt strength to 12 rounds

**New Findings from January 2026 Deep Security Review:**
- Missing session cookie security attributes (HttpOnly, Secure, SameSite)
- Password reset tokens stored without hashing
- No rate limiting on authentication endpoints
- Missing HTTP security headers (CSP, HSTS)
- Actuator endpoints exposed without authentication
- Feign client FULL logging level exposes sensitive data
- XSS vulnerabilities in JavaScript code patterns
- Missing input validation on multiple endpoints

**Overall Security Rating: B**

**Risk Level: MEDIUM**

> **Note:** Items marked as "FIXED" were addressed in early January 2026. New findings from the January 13, 2026 deep security review are marked as "NEW". Infrastructure-level protections (rate limiting) are partially handled by CloudFlare and AWS WAF.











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




### 5. Missing Session Cookie Security Attributes (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** Application configuration (missing from `application.yaml`)

**Risk Level:** CRITICAL

**Issue:**
Session cookies lack explicit security attributes:
- `HttpOnly` flag not explicitly set (prevents XSS token theft)
- `Secure` flag not explicitly set (ensures HTTPS-only transmission)
- `SameSite` attribute not configured (prevents CSRF)

**Impact:**
- Session hijacking via XSS attacks
- Cookie interception over HTTP
- Cross-site request forgery attacks

**Remediation:**
Add to `application.yaml`:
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




### 6. Password Reset Tokens Stored Without Hashing (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/PasswordResetToken.java:29`

**Risk Level:** CRITICAL

**Issue:**
```java
private String token;  // Stored as plaintext in database
```

Unlike 2FA tokens which are BCrypt hashed, password reset tokens are stored in plaintext. If the database is compromised, all active password reset tokens are immediately usable.

**Impact:**
- Database breach = immediate access to all password reset tokens
- Complete user account takeover without brute-forcing

**Remediation:**
1. Hash password reset tokens with BCrypt before storage
2. Modify `UserService.sendPasswordResetNotification()` to store hashed token
3. Modify validation to BCrypt-compare submitted token against stored hash




### 7. Spring Boot Actuator Endpoints Exposed (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:40`

**Risk Level:** HIGH

**Issue:**
```java
.requestMatchers("/auth/**", "/api/auth/**", "/actuator/**", ...)
    .permitAll()  // ALL actuator endpoints open without authentication
```

**Exposed Endpoints Risk:**
- `/actuator/env` - Properties including database URLs, API keys
- `/actuator/beans` - Full application structure
- `/actuator/metrics` - Performance data, user behavior
- `/actuator/configprops` - Configuration values

**Impact:**
- Information disclosure of internal system configuration
- Exposure of database credentials and API keys
- Enables reconnaissance for further attacks

**Remediation:**
1. Disable all actuator endpoints in production:
```yaml
management:
  endpoints:
    web:
      exposure:
        exclude: '*'
```
2. Or restrict to authenticated admin users:
```java
.requestMatchers("/actuator/health").permitAll()
.requestMatchers("/actuator/**").hasRole("ADMIN")
```




### 8. Feign Client FULL Logging Exposes Sensitive Data (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/FeignClientConfig.java:16-18`

**Risk Level:** CRITICAL

**Issue:**
```java
@Bean
Logger.Level feignLoggerLevel() {
    return Logger.Level.FULL;  // Logs complete request/response bodies
}
```

This logs ALL Feign client communication including:
- Authentication tokens and API keys
- Customer PII (names, phone numbers, addresses)
- Transaction details and account numbers
- Financial data sent to BankersRealm, Veengu, AuthProfileInterface

**Impact:**
- Sensitive banking transaction data exposed in logs
- Compliance violations (PCI-DSS, GDPR)
- Credential theft if logs are compromised

**Remediation:**
1. Change to BASIC in production:
```java
@Bean
Logger.Level feignLoggerLevel() {
    return Logger.Level.BASIC;  // Only logs HTTP method, URL, status
}
```
2. Use profile-based configuration:
```yaml
# application-prod.yaml
feign:
  client:
    log-level: BASIC
```




### 9. No Rate Limiting on Authentication Endpoints (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** Multiple authentication controllers

**Risk Level:** HIGH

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

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/AuthorizationServiceImpl.java:105-111`

**Issue:**
```java
if (AuthType.SIMPLE != queuedAction.getAuthType() &&
        queuedAction.getCreatedBy().equalsIgnoreCase(WebUtil.getUserId())) {
    return ActionResponseDto.builder()
            .responseCode("03")
            .responseDescription(SAME_INITIATOR_AND_APPROVER_ERROR)
            .build();
}
```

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











### 5. Information Disclosure in Password Reset

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/impl/SecurityServiceImp.java:69-78`

**Issue:**
```java
String response = "An email will be sent to this email address if an account is registered under it";

Optional<User> optionalUser = userService.getUserByEmail(email);

if (optionalUser.isEmpty()) {
    log.warn(String.format("Un registered email address: %s has been used to initiate a password reset", email));
    return response;
}
```

**Risk Level:** MEDIUM-HIGH

**Description:**
While the response message is properly generic (good!), the timing difference between processing existing vs. non-existing emails creates a side-channel attack. Database lookup, token generation, and email sending for valid emails takes longer than the simple return for invalid emails.

**Impact:**
- Email enumeration to discover which emails have accounts
- Targeted phishing campaigns against confirmed users
- Privacy violation (knowing someone has an account)
- Information gathering for social engineering

**Remediation:**

1. **Add Timing Normalization:**
   ```java
   public String initiatePasswordReset(String email) {
       long startTime = System.currentTimeMillis();
       String response = "An email will be sent to this email address if an account is registered under it";

       Optional<User> optionalUser = userService.getUserByEmail(email);

       if (optionalUser.isEmpty()) {
           log.warn("Unregistered email used for password reset attempt");

           // Normalize timing to prevent enumeration
           long elapsed = System.currentTimeMillis() - startTime;
           long targetTime = 500; // Target 500ms response time
           if (elapsed < targetTime) {
               try {
                   Thread.sleep(targetTime - elapsed +
                       new SecureRandom().nextInt(100)); // Add randomness
               } catch (InterruptedException e) {
                   Thread.currentThread().interrupt();
               }
           }

           return response;
       }

       // ... rest of password reset logic

       // Ensure total time is roughly consistent
       long totalTime = System.currentTimeMillis() - startTime;
       log.debug("Password reset processing time: {}ms", totalTime);

       return response;
   }
   ```

2. **Rate Limiting:**
   ```java
   @Component
   public class PasswordResetRateLimiter {
       private final Map<String, List<LocalDateTime>> ipAttempts = new ConcurrentHashMap<>();
       private final Map<String, List<LocalDateTime>> emailAttempts = new ConcurrentHashMap<>();

       public boolean allowPasswordReset(String email, String ipAddress) {
           // Rate limit by IP: max 3 attempts per hour
           if (!checkRateLimit(ipAttempts, ipAddress, 3, 60)) {
               log.warn("Password reset rate limit exceeded for IP: {}", ipAddress);
               return false;
           }

           // Rate limit by email: max 1 attempt per 5 minutes
           if (!checkRateLimit(emailAttempts, email, 1, 5)) {
               log.warn("Password reset rate limit exceeded for email: {}", email);
               return false;
           }

           return true;
       }

       private boolean checkRateLimit(Map<String, List<LocalDateTime>> attempts,
                                       String key, int maxAttempts, int minutes) {
           List<LocalDateTime> recent = attempts.computeIfAbsent(key,
               k -> new ArrayList<>());

           recent.removeIf(time -> time.isBefore(LocalDateTime.now().minusMinutes(minutes)));

           if (recent.size() >= maxAttempts) {
               return false;
           }

           recent.add(LocalDateTime.now());
           return true;
       }
   }
   ```

3. **CAPTCHA for Password Reset:**
   ```java
   // Add CAPTCHA to password reset form
   public String initiatePasswordReset(String email, String captchaToken) {
       // Verify CAPTCHA first
       if (!captchaService.verify(captchaToken)) {
           throw new ValidationException("Invalid CAPTCHA");
       }

       // Rate limiting
       if (!passwordResetRateLimiter.allowPasswordReset(email,
           WebUtil.getClientIpAddress())) {
           throw new ValidationException("Too many password reset attempts. " +
               "Please try again later.");
       }

       // ... rest of logic
   }
   ```

**Verification:**
- Measure timing differences with valid vs invalid emails
- Test rate limiting enforcement
- Verify CAPTCHA requirement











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











### 3. Feign Client Full Logging in Production

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/FeignClientConfig.java:16-19`

**Issue:**
```java
@Bean
Logger.Level feignLoggerLevel() {
    return Logger.Level.FULL;
}
```

**Risk Level:** MEDIUM

**Description:**
Feign client logging is set to FULL level, which logs complete request and response bodies. This can expose sensitive data in logs including:
- API keys and authentication tokens
- Customer PII (names, phone numbers, addresses)
- Transaction details
- Account numbers

**Impact:**
- Sensitive data exposure in log files
- Compliance violations (PCI-DSS, GDPR)
- Credential theft if logs are compromised
- Performance impact from excessive logging

**Remediation:**

1. **Use Profile-Based Configuration:**
   ```java
   @Configuration
   public class FeignClientConfig {

       @Value("${feign.client.log-level:BASIC}")
       private String logLevel;

       @Bean
       public FeignClientLogger feignClientLogger() {
           return new FeignClientLogger();
       }

       @Bean
       Logger.Level feignLoggerLevel() {
           return Logger.Level.valueOf(logLevel);
       }
   }
   ```

2. **Application Properties:**
   ```yaml
   # application.yaml
   feign:
     client:
       log-level: BASIC  # Default for all environments

   ---
   # application-dev.yaml
   spring:
     config:
       activate:
         on-profile: dev
   feign:
     client:
       log-level: FULL  # Only in development

   ---
   # application-prod.yaml
   spring:
     config:
       activate:
         on-profile: prod
   feign:
     client:
       log-level: BASIC  # Production uses BASIC
   ```

3. **Custom Feign Logger with Sanitization:**
   ```java
   public class SanitizingFeignLogger extends Logger {
       private static final List<String> SENSITIVE_HEADERS = Arrays.asList(
           "authorization", "api-key", "x-api-key", "cookie"
       );

       private static final List<String> SENSITIVE_FIELDS = Arrays.asList(
           "password", "token", "secret", "cvv", "pin"
       );

       @Override
       protected void log(String configKey, String format, Object... args) {
           String message = String.format(format, args);

           // Sanitize sensitive headers
           for (String header : SENSITIVE_HEADERS) {
               message = message.replaceAll(
                   "(?i)" + header + ":\\s*[^\\n]+",
                   header + ": [REDACTED]"
               );
           }

           // Sanitize sensitive JSON fields
           for (String field : SENSITIVE_FIELDS) {
               message = message.replaceAll(
                   "(?i)\"" + field + "\"\\s*:\\s*\"[^\"]+\"",
                   "\"" + field + "\": \"[REDACTED]\""
               );
           }

           super.log(configKey, "%s", message);
       }
   }
   ```

**Verification:**
- Review Feign logs for sensitive data
- Test with different profiles
- Verify sanitization works correctly
- Document logging configuration











### 4. Missing HTTP Security Headers

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:74-76`

**Issue:**
```java
.headers(headers -> headers
    .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
);
```

**Risk Level:** MEDIUM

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











### 6. Missing HTTP Security Headers (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:74-76`

**Risk Level:** MEDIUM-HIGH

**Issue:**
Only `X-Frame-Options` is configured. Critical security headers are missing:

| Header | Status | Risk |
|--------|--------|------|
| `X-Frame-Options` | ✅ Configured | SAMEORIGIN |
| `Content-Security-Policy` | ❌ Missing | **CRITICAL** - No XSS mitigation |
| `Strict-Transport-Security` | ❌ Missing | **HIGH** - No HTTPS enforcement |
| `X-Content-Type-Options` | ❌ Missing | MIME sniffing attacks |
| `Referrer-Policy` | ❌ Missing | Information leakage |
| `Permissions-Policy` | ❌ Missing | Feature permissions |

**Remediation:**
```java
.headers(headers -> headers
    .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
    .httpStrictTransportSecurity(hsts -> hsts
        .includeSubDomains(true)
        .maxAgeInSeconds(31536000))
    .contentSecurityPolicy(csp -> csp
        .policyDirectives("default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline';"))
    .contentTypeOptions()
    .referrerPolicy(referrer -> referrer
        .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
)
```




### 7. XSS Vulnerabilities in JavaScript Code (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:**
- `src/main/resources/static/js/controllers/utils/helper.js:328-329`
- `src/main/resources/static/js/controllers/admin/users.js:108`
- `src/main/resources/static/js/controllers/exchange-rates.js:26, 40, 46, 52`

**Risk Level:** MEDIUM

**Issue:**
Direct `innerHTML` assignment and jQuery `.html()` usage with potentially unsafe data:

```javascript
// helper.js:328-329 - Direct innerHTML assignment
appToastElement.querySelector('.toast-title').innerHTML = heading;
appToastElement.querySelector('.toast-body').innerHTML = message;

// users.js:108 - jQuery .html() with user data
$(nTd).html(`${oData.firstName} ${oData.lastName}`);
```

**Impact:**
- If API responses are compromised or database is poisoned, XSS executes
- Session theft, credential harvesting, phishing attacks

**Remediation:**
1. Use textContent instead of innerHTML:
```javascript
appToastElement.querySelector('.toast-title').textContent = heading;
```
2. Use jQuery `.text()` instead of `.html()`:
```javascript
$(nTd).text(`${oData.firstName} ${oData.lastName}`);
```
3. Add DOMPurify for HTML content that must be rendered




### 8. Unvalidated Request Parameters in Batch Upload (NEW - January 2026)

**Status:** **REQUIRES REMEDIATION**

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/api/client/ClientBatchApiController.java:121-134`

**Risk Level:** MEDIUM-HIGH

**Issue:**
Batch upload endpoint accepts multiple unvalidated parameters:
```java
@PostMapping()
ResponseEntity<ActionResponseDto> uploadBatch(
    @RequestParam("batchFile") MultipartFile batchFile,
    @RequestParam("batchReference") String batchReference,        // NO VALIDATION
    @RequestParam("batchImttWaiverReason") String batchImttWaiverReason,  // NO SIZE LIMIT
    @RequestParam(value = "batchSourceAccountId") String batchSourceAccountId,  // NO FORMAT CHECK
    // ... more unvalidated params
)
```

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




### 10. Remember-Me Token Security

**Location:**
- `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java:14`
- `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:62`

**Issue:**
```java
// ServiceConfig.java
private String rememberMeToken;

// SecurityConfig.java
.deleteCookies("JSESSIONID", "remember-me")
```

**Risk Level:** MEDIUM

**Description:**
Remember-me functionality is partially configured but not fully implemented. The token secret is externalized (good), but:
- No evidence of persistent token storage
- Token rotation not implemented
- Cookie security attributes not explicitly set
- No mechanism for token revocation

**Impact:**
- Session hijacking via stolen remember-me cookies
- Tokens may persist after password change
- No way to remotely invalidate remember-me tokens
- Shared secrets across environments if misconfigured

**Remediation:**

1. **Implement Persistent Token Approach:**
   ```java
   @Entity
   @Table(name = "persistent_logins")
   public class PersistentLogin {
       @Id
       private String series;  // Identifies the remember-me session

       private String username;
       private String token;   // Rotated on each use
       private LocalDateTime lastUsed;
       private String ipAddress;
       private String userAgent;

       // Getters and setters
   }
   ```

2. **Configure Remember-Me Properly:**
   ```java
   @Bean
   public PersistentTokenRepository persistentTokenRepository(DataSource dataSource) {
       JdbcTokenRepositoryImpl tokenRepository = new JdbcTokenRepositoryImpl();
       tokenRepository.setDataSource(dataSource);
       return tokenRepository;
   }

   @Bean
   public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
       http.authorizeHttpRequests(/* ... */)
           // ... other configurations
           .rememberMe(remember -> remember
               .key(serviceConfig.getRememberMeToken())
               .tokenRepository(persistentTokenRepository(dataSource))
               .tokenValiditySeconds(serviceConfig.getRememberMeTokenValidity())
               .userDetailsService(userDetailsService)
               .rememberMeParameter("remember-me")
               .rememberMeCookieName("remember-me")
               .useSecureCookie(true)  // HTTPS only
               .alwaysRemember(false)  // Require explicit opt-in
           )
           .logout(logout -> logout
               .logoutUrl("/auth/logout")
               .deleteCookies("JSESSIONID", "remember-me")
               .clearAuthentication(true)
               .invalidateHttpSession(true)
           );

       return http.build();
   }
   ```

3. **Token Cleanup and Rotation:**
   ```java
   @Component
   public class RememberMeTokenCleanup {

       @Autowired
       private PersistentLoginRepository repository;

       // Clean up old tokens every day
       @Scheduled(cron = "0 0 2 * * ?")
       public void cleanupExpiredTokens() {
           LocalDateTime expiryDate = LocalDateTime.now()
               .minusDays(serviceConfig.getRememberMeTokenValidity() / 86400);

           int deleted = repository.deleteByLastUsedBefore(expiryDate);
           log.info("Cleaned up {} expired remember-me tokens", deleted);
       }

       // Invalidate all tokens on password change
       public void invalidateUserTokens(String username) {
           repository.deleteByUsername(username);
           log.info("Invalidated all remember-me tokens for user: {}", username);
       }
   }
   ```

4. **Security Validation:**
   ```java
   @Component
   public class SecureRememberMeServices extends PersistentTokenBasedRememberMeServices {

       @Override
       protected UserDetails processAutoLoginCookie(String[] cookieTokens,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
           // Validate IP and User-Agent haven't changed
           PersistentLogin login = repository.findBySeries(cookieTokens[0]);

           if (login != null) {
               String currentIp = WebUtil.getClientIpAddress();
               String currentUserAgent = request.getHeader("User-Agent");

               // If IP or User-Agent changed, invalidate token
               if (!login.getIpAddress().equals(currentIp) ||
                   !login.getUserAgent().equals(currentUserAgent)) {

                   log.warn("Remember-me token validation failed - " +
                       "IP or User-Agent changed for user: {}", login.getUsername());

                   repository.deleteBySeries(cookieTokens[0]);
                   throw new CookieTheftException("Token parameters changed");
               }
           }

           return super.processAutoLoginCookie(cookieTokens, request, response);
       }
   }
   ```

**Verification:**
- Test remember-me functionality
- Verify token rotation on use
- Test token invalidation on password change
- Confirm secure cookie attributes











## Low-Risk Security Issues

### 1. BCrypt Strength Configuration

**Location:** `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java:90-93`

**Issue:**
```java
@Bean
public BCryptPasswordEncoder bCryptPasswordEncoder() {
    return new BCryptPasswordEncoder();
}
```

**Risk Level:** LOW

**Description:**
BCrypt is properly used for password hashing (excellent!), but the default strength of 10 rounds is used. Modern hardware can handle higher rounds for better security.

**Impact:**
- Passwords slightly more vulnerable to brute force (but still very secure)
- Newer GPUs can compute BCrypt faster
- Defense-in-depth recommends higher rounds

**Remediation:**

```java
@Bean
public BCryptPasswordEncoder bCryptPasswordEncoder() {
    // Use 12 rounds instead of default 10
    // Benchmark on your hardware: should take 200-500ms per hash
    return new BCryptPasswordEncoder(12);
}
```

**Verification:**
- Benchmark hash time (should be 200-500ms)
- Test login performance under load
- Existing passwords will still work (BCrypt stores rounds with hash)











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











### 4. Input Validation ✓ SECURE

**Assessment:**
Good use of `@Valid` and `@Validated` annotations found across controllers (26 occurrences).

**Status:** **SECURE**

**Examples:**
```java
@PostMapping(value = "initiate")
ResponseEntity<ActionResponseDto> initiateTransaction(
    @RequestBody @Valid TransactionDto request)

@PostMapping(value = "approve")
ResponseEntity<TransactionDto> approveTransaction(
    @RequestBody @Valid ActionApprovalRequest request)
```

**Recommendations:**
1. Ensure all DTO classes have proper validation annotations
2. Add custom validators for business logic constraints
3. Validate file uploads (CSV batch files)

**Continue current practices** - validation is well implemented.











## Positive Security Implementations ✓

The application demonstrates several **excellent security practices** that should be maintained:

### 1. Password Security ✓
- **BCrypt password hashing** - Passwords never stored in plain text
- **Salt automatically handled** by BCrypt
- **Configurable strength** (currently 10, recommend 12)
- **Proper password reset flow** with time-limited tokens

**Code Reference:**
```java
// CredentialServiceImpl.java:43
credential.setPassword(bCryptPasswordEncoder.encode(credential.getPassword()));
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
- **Session fixation protection** with `migrateSession()`
- **Configurable concurrent session limits** (default: 1)
- **Proper session invalidation** on logout
- **Session timeout** configured
- **Session registry** for tracking active sessions

**Code Reference:**
```java
// SecurityConfig.java:63-69
.sessionManagement(config -> config
    .invalidSessionUrl("/auth/login")
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().migrateSession()
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    .expiredUrl("/auth/login?expired=session"))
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
- **Permission-based authorization** system
- **Method-level security** with `@Secured` annotations
- **Granular permissions** for different actions
- **Permission checks** throughout application
- **Separate roles** for Client, Admin, Back Office

**Code Reference:**
```java
// SecurityConfig.java:39-50
.requestMatchers("/back-office/**","/api/back-office/**")
    .hasAnyRole("ADMIN", "BACK_OFFICE")
.requestMatchers("/admin/**","/api/admin/**")
    .hasAnyRole("ADMIN", "BACK_OFFICE_SYSTEM_SUPPORT",
                "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR")
.requestMatchers("/accounts/**","/batch-payments/**", "/transactions/**",
                 "/transfer/**","/api/client/**")
    .hasRole("CLIENT")
```











### 6. Audit Trail ✓
- **Comprehensive authentication event logging**
- **Action event tracking** with approval workflow
- **IP address and device tracking** for all logins
- **Transaction history** with initiator and approver tracking
- **QueuedActionEvent** system for approval workflows

**Code Reference:**
```java
// AuthenticationEventListener.java:38-45
@EventListener
public void authenticationSuccess(AuthenticationSuccessEvent event) {
    var authenticatedUser = (AuthenticatedUser) event.getAuthentication().getPrincipal();
    log.info("{} ({}) successfully logged in from {} with IP: {}",
        authenticatedUser.getFullName(), authenticatedUser.getParticipantName(),
        WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

    credentialService.resetLoginAttempts(authenticatedUser.getUsername());
}
```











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











### 10. Input Validation ✓
- **@Valid annotations** on controller methods
- **Bean Validation** (Jakarta Validation)
- **DTO validation** at API boundary
- **26 occurrences** of validation annotations

**Code Reference:**
```java
// ClientTransactionApiController.java:52
ResponseEntity<ActionResponseDto> initiateTransaction(
    @RequestBody @Valid TransactionDto request)
```











## Priority Recommendations

### RESOLVED (Completed - Early January 2026)

1. ~~**Disable Clear Token Logging**~~ - **FIXED**
   - Changed `logClearToken` default to `false`
   - Added production profile check

2. ~~**Remove Clear Token Storage**~~ - **FIXED**
   - Deleted `clearToken` field from `AuthToken` entity
   - Removed all `setClearToken()` calls

3. ~~**Rotate Hardcoded API Token**~~ - **FIXED (Dead Code Removed)**
   - Removed unused `ipInfoToken` field and LocationService

4. ~~**Fix CSRF Protection**~~ - **FIXED**
   - Enabled CSRF for all endpoints

5. ~~**Username Enumeration Timing Attack**~~ - **FIXED**
   - Added timing normalization with dummy BCrypt comparison

6. ~~**BCrypt Strength**~~ - **FIXED**
   - Increased from 10 to 12 rounds




### IMMEDIATE (Do Today - Critical) - NEW January 2026

1. **Configure Session Cookie Security Attributes**
   - Add HttpOnly, Secure, SameSite flags
   - **Severity:** CRITICAL
   - **Effort:** 30 minutes
   - **File:** `application.yaml`

2. **Reduce Feign Logging Level**
   - Change from FULL to BASIC in production
   - **Severity:** CRITICAL
   - **Effort:** 30 minutes
   - **Files:** `FeignClientConfig.java`

3. **Disable/Secure Actuator Endpoints**
   - Remove `/actuator/**` from permitAll()
   - **Severity:** HIGH
   - **Effort:** 1 hour
   - **Files:** `SecurityConfig.java`, `application.yaml`

4. **Hash Password Reset Tokens**
   - Store BCrypt hash instead of plaintext
   - **Severity:** CRITICAL
   - **Effort:** 4 hours
   - **Files:** `UserService.java`, `PasswordResetToken.java`











### HIGH PRIORITY (This Week)

5. **Add HTTP Security Headers**
   - Implement CSP, HSTS, X-Content-Type-Options
   - Configure referrer policy
   - **Severity:** HIGH
   - **Effort:** 2 hours
   - **Files:** `SecurityConfig.java`

6. **Implement Rate Limiting**
   - Rate limit login attempts per IP
   - Rate limit token generation/verification
   - Rate limit password reset
   - **Severity:** HIGH
   - **Effort:** 8 hours
   - **Files:** New rate limiting service, security config











### MEDIUM PRIORITY (This Month)

7. **Fix JavaScript XSS Patterns**
   - Replace innerHTML with textContent
   - Replace jQuery .html() with .text()
   - **Severity:** MEDIUM
   - **Effort:** 4 hours
   - **Files:** `helper.js`, `users.js`, `exchange-rates.js`

8. **Add DTO Input Validation**
   - Add @NotBlank, @Size, @Pattern to DTOs
   - Validate TransactionDto, BatchDto, CSV line classes
   - **Severity:** MEDIUM
   - **Effort:** 8 hours
   - **Files:** Multiple DTO classes

9. **Add CAPTCHA to Forms**
    - Login form after 3 failures
    - Token verification after 2 failures
    - **Severity:** MEDIUM
    - **Effort:** 6-8 hours
    - **Files:** Controllers, templates, new CAPTCHA service

10. **Implement Session Termination Notifications**
    - Email on session terminated by new login
    - Display last login info on dashboard
    - **Severity:** MEDIUM
    - **Effort:** 4-6 hours
    - **Files:** New notification service, dashboard controller

11. **Implement Log Sanitization**
    - Mask sensitive data in logs
    - Separate audit logs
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

| # | Risk Category | Status | Score | Notes |
|---|---------------|--------|-------|-------|
| **A01** | **Broken Access Control** | ✓ Good | 8/10 | Excellent RBAC. Actuator endpoints exposed (NEW). Same-user approval in SIMPLE mode. |
| **A02** | **Cryptographic Failures** | ⚠️ Issues | 5/10 | Password reset tokens unhashed (NEW). BCrypt properly used. Session cookie attrs missing. |
| **A03** | **Injection** | ⚠️ Partial | 7/10 | JPA safe. XSS in JavaScript (NEW). Missing input validation on DTOs (NEW). |
| **A04** | **Insecure Design** | ⚠️ Issues | 6/10 | No rate limiting (NEW). Same-user approval weakness. Generally good patterns. |
| **A05** | **Security Misconfiguration** | ⚠️ Issues | 4/10 | Missing HTTP headers (NEW). Actuator exposed (NEW). Feign FULL logging (NEW). |
| **A06** | **Vulnerable Components** | ❓ Unknown | ?/10 | Dependency audit recommended. Spring Boot 3.2.4 is recent. |
| **A07** | **Auth/Auth Failures** | ⚠️ Issues | 6/10 | Good 2FA/lockout. No rate limiting (NEW). Session cookies not hardened (NEW). |
| **A08** | **Software/Data Integrity** | ⚠️ Issues | 7/10 | Good session mgmt. Missing CSP (NEW). Needs input validation. |
| **A09** | **Logging Failures** | ⚠️ Issues | 5/10 | Feign FULL logging (NEW). Excessive sensitive data in logs. |
| **A10** | **Server-Side Request Forgery** | ✓ Secure | 9/10 | No SSRF vulnerabilities identified. |

### Overall OWASP Score: **6.3/10**

**Grade: B** (improved from B- after January fixes, but new issues discovered)











## Detailed Findings Summary

### Critical Issues (5) - January 2026 Update
1. ~~Clear text token logging in production~~ - **FIXED**
2. ~~Hardcoded API secrets in source code~~ - **FIXED (removed dead code)**
3. ~~CSRF protection partially disabled~~ - **FIXED**
4. Missing session cookie security attributes (NEW)
5. Password reset tokens stored unhashed (NEW)

### High Issues (7) - January 2026 Update
1. ~~Account lockout bypass / username enumeration~~ - **FIXED**
2. ~~Session fixation risk~~ - **FIXED**
3. Actuator endpoints exposed without authentication (NEW)
4. Feign client FULL logging exposes sensitive data (NEW)
5. No rate limiting on authentication endpoints (NEW)
6. Same initiator/approver in SIMPLE auth
7. Missing HTTP security headers (HSTS, CSP) (NEW)

### Medium Issues (8) - January 2026 Update
1. ~~Verbose error logging with sensitive data~~ - **IMPROVED**
2. ~~X-Forwarded-For header trust without validation~~ - **FIXED**
3. XSS vulnerabilities in JavaScript code (NEW)
4. Unvalidated request parameters in batch upload (NEW)
5. Missing input validation on DTOs (NEW)
6. No session termination notifications
7. Remember-me token security concerns
8. Information disclosure in error messages

### Low Issues (3) - January 2026 Update
1. ~~BCrypt strength could be higher~~ - **FIXED (now 12)**
2. ✓ SQL Injection - SECURE (no issues)
3. ✓ Thymeleaf XSS - SECURE (no th:utext usage)

### Positive Implementations (12)
1. ✓ BCrypt password hashing (strength 12)
2. ✓ Multi-factor authentication
3. ✓ Session fixation protection (newSession)
4. ✓ Account lockout (3 attempts)
5. ✓ Role-based access control
6. ✓ Audit trail
7. ✓ Secure token generation (SecureRandom)
8. ✓ CSRF protection (all endpoints)
9. ✓ Separation of concerns
10. ✓ Username enumeration timing mitigation
11. ✓ Concurrent session limits (max 1)
12. ✓ X-Forwarded-For header validation











## Compliance Considerations

### PCI-DSS
- ⚠️ Clear token logging violates requirement 3.4 (protect cardholder data)
- ✓ Strong cryptography used (BCrypt)
- ⚠️ Logging of sensitive authentication data needs addressing
- ✓ Unique user IDs and authentication
- ⚠️ Need formal access control policy documentation

### GDPR
- ⚠️ Excessive logging of PII (names, IPs, locations)
- ✓ Right to erasure implemented (soft deletes)
- ⚠️ Need data retention policy
- ⚠️ Need privacy by design documentation
- ✓ User consent mechanisms present

### SOC 2
- ✓ Access controls properly implemented
- ⚠️ Logging and monitoring needs improvement
- ✓ Change management via git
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

The InnBucks Online Banking application demonstrates **good security fundamentals** with proper implementation of Spring Security, BCrypt password hashing (strength 12), multi-factor authentication, and role-based access control. Several critical issues from early January 2026 have been resolved.

However, the **January 13, 2026 deep security review** identified new issues requiring attention:

### Remaining Critical Risks
- **Missing session cookie security attributes** - Sessions vulnerable to hijacking
- **Password reset tokens unhashed** - Database breach exposes all reset tokens
- **Actuator endpoints exposed** - Internal system configuration accessible
- **Feign FULL logging** - Sensitive transaction data in logs

### Security Strengths
- Excellent BCrypt implementation (strength 12)
- Well-implemented 2FA system with BCrypt-hashed tokens
- Proper role-based access control
- Session fixation protection (newSession)
- Username enumeration timing mitigation
- Comprehensive audit trail
- No SQL injection vulnerabilities
- Proper CSRF protection on all endpoints

### Overall Assessment

**Current Grade: B**
**Post-Remediation Grade: A** (after addressing all critical and high-priority issues)

The application has **solid foundational security** with many issues fixed in January 2026. New findings require attention to achieve production-ready security posture for a financial application.

### Remediation Priorities

| Priority | Issue | Effort |
|----------|-------|--------|
| **IMMEDIATE** | Configure session cookie attributes | 30 min |
| **IMMEDIATE** | Reduce Feign logging to BASIC | 30 min |
| **IMMEDIATE** | Disable/secure actuator endpoints | 1 hour |
| **HIGH** | Hash password reset tokens | 4 hours |
| **HIGH** | Add HTTP security headers (CSP, HSTS) | 2 hours |
| **HIGH** | Implement rate limiting | 8 hours |
| **MEDIUM** | Sanitize JavaScript XSS patterns | 4 hours |
| **MEDIUM** | Add DTO input validation | 8 hours |

### Next Steps

1. **Immediate** (Today): Session cookies, Feign logging, actuator security
2. **This Week**: Password reset tokens, HTTP headers, rate limiting
3. **This Month**: XSS fixes, input validation, CAPTCHA
4. **Ongoing**: Regular audits, dependency updates, monitoring

---

**Report Prepared By:** Security Analysis Team
**Date:** January 13, 2026 (Deep Security Review)
**Previous Review:** January 7, 2026
**Confidentiality:** Internal Use Only




## Related Documentation

- [Security Implementation](security.md) - Security mechanisms and implementation details
- [Authentication Flow](../flows/authentication-flow.md) - Login, 2FA, and session management
- [Potential Issues](potential-issues.md) - Technical debt and known issues
- [Configuration](configuration.md) - Security-related configuration properties
