# Security Implementation

**Last Updated:** January 2026

This document details the security mechanisms implemented in the Online Banking application.

**Note:** For security vulnerabilities and OWASP Top 10 assessment, see **[security-analysis.md](security-analysis.md)**.

## Table of Contents

- [Security Layers](#security-layers)
- [Layer 1: TLS/HTTPS](#layer-1-tlshttps)
- [Layer 2: Spring Security Filter Chain](#layer-2-spring-security-filter-chain)
- [Layer 3: Session-Based Authentication](#layer-3-session-based-authentication)
- [Layer 4: Two-Factor Authentication (2FA)](#layer-4-two-factor-authentication-2fa)
- [Layer 5: Role-Based Access Control (RBAC)](#layer-5-role-based-access-control-rbac)
- [Layer 6: Account Lockout & Failed Login Protection](#layer-6-account-lockout--failed-login-protection)
- [Layer 7: Input Validation](#layer-7-input-validation)
- [Layer 8: Audit Logging](#layer-8-audit-logging)
- [Security Headers](#security-headers)
- [Secrets Management](#secrets-management)
- [Security Best Practices](#security-best-practices)
- [Compliance Considerations](#compliance-considerations)
- [Security Testing](#security-testing)
- [Incident Response](#incident-response)
- [Related Documentation](#related-documentation)





## Security Layers

The application implements defense in depth with multiple security layers:

```
1. TLS/HTTPS (Transport Security)
   ↓
2. Spring Security Filter Chain
   ↓
3. Session-Based Authentication
   ↓
4. Two-Factor Authentication (2FA)
   ↓
5. Role-Based Access Control (RBAC)
   ↓
6. Account Lockout & Failed Login Protection
   ↓
7. Input Validation
   ↓
8. Audit Logging
```





## Layer 1: TLS/HTTPS

**Requirement:** All production traffic must use HTTPS

**Configuration:** Handled by load balancer or reverse proxy (Nginx, AWS ALB)

**Spring Security Headers:**
**Location:** `SecurityConfig.java:74-76`

```java
.headers(headers -> headers
    .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
);
```

**Security Headers Applied:**
- `X-Frame-Options: SAMEORIGIN` - Prevents clickjacking
- `X-Content-Type-Options: nosniff` - Prevents MIME sniffing
- `X-XSS-Protection: 1; mode=block` - XSS protection (legacy browsers)

**Missing Security Headers (Recommended):**
- `Strict-Transport-Security` (HSTS)
- `Content-Security-Policy` (CSP)





## Layer 2: Spring Security Filter Chain

**Configuration:** `SecurityConfig.java:36-78`

**Filter Chain Components:**
1. **CSRF Protection** - Cross-Site Request Forgery tokens
2. **Session Management** - Session creation, fixation protection, concurrent sessions
3. **Authentication Entry Point** - Redirects to login on unauthorized access
4. **Access Denied Handler** - Handles 403 Forbidden responses
5. **Form Login** - Processes login form submissions
6. **Logout Handler** - Clears authentication and invalidates sessions

**Security Configuration Overview:**
```java
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {
    // Configuration details...
}
```

**Location:** `SecurityConfig.java:25-108`





## Layer 3: Session-Based Authentication

### Overview

Unlike stateless JWT authentication, this application uses **session-based authentication** with server-side session storage.

**Authentication Method:** Form-based login with username and password

**Session Storage:** Server-side (in-memory or database-backed via Spring Session + Hazelcast if configured)

**Session Cookie:** `JSESSIONID` (HTTP-only, secure in production)





### Login Process

**Location:** `SecurityConfig.java:52-56`

**Login Endpoint:** `POST /auth/login`

**Configuration:**
```java
.formLogin(config -> config
    .loginPage("/auth/login")
    .loginProcessingUrl("/auth/login")
    .successHandler(authenticationSuccessHandler)
    .permitAll())
```

**Steps:**
1. User submits username and password
2. Spring Security authenticates via `DaoAuthenticationProvider`
3. Password validated against BCrypt hash from database
4. On success, `CustomAuthenticationSuccessHandler` is invoked
5. Session created and `JSESSIONID` cookie set
6. User redirected to dashboard or intended destination

**Location:** `CustomAuthenticationSuccessHandler.java`





### Authentication Provider

**Location:** `SecurityConfig.java:80-87`

```java
@Bean
public AuthenticationProvider daoAuthenticationProvider() {
    DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
    provider.setPasswordEncoder(bCryptPasswordEncoder());
    provider.setUserDetailsService(userDetailsService);
    return provider;
}
```

**Components:**
- **UserDetailsService** - Loads user by username from database
- **PasswordEncoder** - BCrypt with 12 rounds
- **DaoAuthenticationProvider** - Validates credentials

**User Loading:**
- `UserDetailsService` queries `Credential` entity by username
- Returns `UserDetails` with username, password, authorities, and account status





### Password Security

**Algorithm:** BCrypt

**Configuration:** `SecurityConfig.java:90-94`

```java
@Bean
public BCryptPasswordEncoder bCryptPasswordEncoder() {
    // SECURITY: Strength 12 provides ~4x more resistance to brute-force than default (10)
    return new BCryptPasswordEncoder(12);
}
```

**Rounds:** 12 (increased from default 10 in January 2026)

**Strength:** BCrypt is adaptive and computationally expensive, making brute-force attacks impractical. Strength 12 takes ~400ms per hash, providing excellent protection against offline attacks.

**Password Storage:**
- Passwords stored as BCrypt hashes in `credential` table
- Original passwords never stored or logged
- Each password has unique salt (handled by BCrypt)

**Location:** `Credential` entity, `CredentialServiceImpl.java`





### Session Management

**Configuration:** `SecurityConfig.java:63-69`

```java
.sessionManagement(config -> config
    .invalidSessionUrl("/auth/login")
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().newSession() // SECURITY: Use newSession() to prevent session attribute poisoning
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    .expiredUrl("/auth/login?expired=session"))
```

**Key Settings:**

| Setting | Value | Purpose |
|---------|-------|---------|
| `sessionCreationPolicy` | `IF_REQUIRED` | Create session only when needed |
| `sessionFixation` | `newSession` | Maximum session fixation protection (changed from migrateSession in January 2026) |
| `maximumSessions` | Configurable (default: 1) | Concurrent session limit per user |
| `invalidSessionUrl` | `/auth/login` | Redirect on invalid session |
| `expiredUrl` | `/auth/login?expired=session` | Redirect on expired session |

**Session Timeout:**
```yaml
server:
  servlet:
    session:
      timeout: 30m  # 30 minutes
```

**Location:** `application.yaml` (externalized via config server)





### Session Registry

**Location:** `SecurityConfig.java:100-102`

```java
@Bean
public SessionRegistry sessionRegistry() {
    return new SessionRegistryImpl();
}
```

**Purpose:**
- Tracks active sessions per user
- Enables concurrent session control
- Allows session management (view/revoke sessions)

**HTTP Session Event Publisher:**
```java
@Bean
public static ServletListenerRegistrationBean httpSessionEventPublisher() {
    return new ServletListenerRegistrationBean(new HttpSessionEventPublisher());
}
```

**Location:** `SecurityConfig.java:104-107`

**Function:** Publishes session lifecycle events to session registry





### Logout

**Configuration:** `SecurityConfig.java:57-62`

```java
.logout(config -> config
    .logoutUrl("/auth/logout")
    .clearAuthentication(true)
    .invalidateHttpSession(true)
    .logoutSuccessUrl("/auth/login?logout=success")
    .deleteCookies("JSESSIONID", "remember-me"))
```

**Logout Process:**
1. User clicks logout
2. Session invalidated
3. Authentication cleared
4. Cookies deleted
5. Redirect to login page

**Endpoint:** `GET/POST /auth/logout`





## Layer 4: Two-Factor Authentication (2FA)

### Overview

After successful username/password authentication, users must verify a one-time token sent via email or SMS.

**Configuration:** `ServiceConfig.java:29`

```java
private boolean twoFactorAuthEnabled = true;
```

**Delivery Channels:**
- Email (primary)
- SMS (alternative)

**Location:** `SecurityService.java`, `TokenService.java`





### 2FA Flow

1. **User logs in** with username and password
2. **Authentication succeeds** (password verified)
3. **Session created** but user not fully authenticated yet
4. **Token generated** (6-digit numeric code)
5. **Token sent** via email or SMS
6. **Token stored** in database with expiration (10-15 minutes)
7. **User enters token** on verification page
8. **Token validated** against database
9. **On success**, user marked as fully authenticated
10. **Access granted** to application features

**Location:** `SecurityServiceImpl.java`, `TokenServiceImpl.java`





### Token Generation

**Algorithm:** Random 6-digit numeric code

**Location:** `TokenServiceImpl.java`

**Token Properties:**
- Length: 6 digits
- Type: Numeric only (000000-999999)
- Expiration: Configurable (default: 10 minutes for default tokens, 15 minutes for auth tokens)
- Maximum attempts: 5 (configurable via `ServiceConfig.maxTokenVerificationAttempts`)

**Storage:**
- Tokens stored in `AuthToken` entity
- Hashed or encrypted (should be validated in code review)
- Associated with user and action (login, approval, password reset)

**✅ Security Note:** Token logging is disabled by default (`logClearToken: false`) and additionally blocked in production profiles. The `clearToken` database field has been removed. (Fixed January 2026)





### Token Delivery

**Email Delivery:**
- Spring Mail integration
- SMTP configuration externalized
- Template-based emails (likely Thymeleaf or plain text)

**SMS Delivery:**
- Integration with SMS gateway (implementation details in external service client)

**Configuration:**
```java
// ServiceConfig.java
private String notificationSenderEmail = "banking@innbucks.co.zw";
private String notificationSenderName = "Online Banking";
```

**Location:** `EmailService.java` (likely), `SMSService.java` (if exists)





### Token Validation

**Location:** `TokenService.java`, `SecurityService.java`

**Validation Steps:**
1. Retrieve token from database by reference
2. Check token expiration
3. Check number of verification attempts
4. Compare entered token with stored token
5. Mark token as used on success
6. Increment failed attempts on failure
7. Lock user account after max failed attempts

**Maximum Attempts:** 5 (configurable via `ServiceConfig.maxTokenVerificationAttempts`)

**Token Resend:**
- Maximum resend attempts: 5 (configurable via `ServiceConfig.maxTokenResendAttempts`)
- Prevents token flooding





## Layer 5: Role-Based Access Control (RBAC)

### The model: granular permissions, composable roles

Authorisation is permission-based. A **permission** is one business action on one
domain (e.g. `BATCH_APPROVE`, `RTGS_VIEW`, `CORPORATE_USERS_MANAGE`) defined in the
`SystemPermission` enum — permissions live in code because code checks them. A
**role** is a named bundle of back office permissions stored in the `roles` table —
roles live in the database because bundling is a business decision, made at runtime
on the Admin → Roles screen without a deploy.

```
User ──many-to-many──> Role ──many-to-many──> Permission (enum-backed)
       (user_roles)         (role_permissions)
User ──many-to-many──> Permission                          (client model, direct)
       (user_permissions)
```

A session's authorities are the union of the user's direct permissions (client
model) and the permissions of every assigned role (back office model), built once
at login. Role edits therefore take effect at the user's **next** sign-in.

### Authorities are scoped to the ACTIVE company (multi-profile access)

A user may hold access to more than one company (CR-04). The session principal carries exactly one
**active** company, and its authorities are the mandate **at that company**:

- **home company** → the user's own `users.permissions` (unchanged behaviour, and what every
  single-company user has always had).
- **a linked company** → the permissions on that `user_profile_access` row, **alone**.

The two are **never unioned**. A full signatory at the parent who holds a view-only link at a subsidiary gets
view-only authorities the instant they switch — this is the asymmetric-mandate promise, and it is the reason
the switch re-issues the whole principal rather than swapping the participant id on it.

Switching (`POST /api/client/profiles/switch`) is an **authorisation** decision, not an identity one — login
already proved identity with password + 2FA — so it re-validates an **ACTIVE link, read fresh from the
database, on every single call** and audits `PROFILE_SWITCHED`. A suspended link, a soft-deleted link, or an
invented `participantId` are all refused and audited as DENIED.

**Switching is the only endpoint that accepts a company id from the client.** The My Profiles page is rendered
server-side from the caller's own links, so there is no cross-company *read* endpoint to probe — the IDOR
surface was removed rather than guarded.

Known limit: a principal already issued for a company survives until the next switch or logout, so revoking a
link takes effect on the **next** switch (it does immediately block further switches and cross-company reads).
See [Multi-Profile Access flow](../flows/multi-profile-access-flow.md).

### Permission catalog rules

- Verbs are business actions: `VIEW` / `INITIATE` / `APPROVE` / `MANAGE` / `PROCESS`.
  `APPROVE` covers the whole decision surface (approve AND reject); `MANAGE` covers
  the whole administration surface (create/update/status).
- Every domain has a `_VIEW` permission gating its GET endpoints — this is what makes
  the read-only **Auditor** role possible.
- A new back office feature ships **permissions, never roles**: add enum values plus
  their SecurityConfig checks; operations compose them into roles at runtime. Never
  widen an existing permission to cover a second business action — add a new one.
- `SystemPermission` carries `scope` (SYSTEM / BACK_OFFICE / CLIENT / LEGACY) and
  `domain` (role-matrix group label) metadata; only BACK_OFFICE values are
  composable into roles.

### Seeded system roles

Seven roles are seeded at startup (insert-once by name; permission sets remain
editable, names are locked): Teller, Teller Supervisor, Operations Officer,
Operations Supervisor, System Support, System Support Supervisor, and the read-only
Auditor. They replace the retired `ROLE_BACK_OFFICE_*` bundles; an idempotent
startup hook (`AppConfig.migrateLegacyBackOfficeUsers`) converts users still holding
legacy permission rows.

### The admin bypass

`ROLE_ADMIN` is a hardcoded break-glass authority listed in every back office rule.
It is deliberately NOT editable data — admin access cannot be lost to a bad role
edit.

### Client permissions (unchanged)

| Permission | Grants |
|------|-------------|
| `ROLE_CLIENT` | Base client access |
| `ROLE_CLIENT_ACCOUNT_BALANCE` / `_ACCOUNT_STATEMENT` | Account views |
| `ROLE_CLIENT_INITIATE_TRANSACTION` / `_APPROVE_TRANSACTION` / `_VIEW_TRANSACTIONS` | Maker-checker |

Client permissions are assigned directly per user (no roles) via the existing
permission matrix.

### Authorization Configuration

**Method Security Enabled:** `SecurityConfig.java`

```java
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
```

`@Secured` remains in use on client controllers; back office enforcement is
URL-rule based — SecurityConfig is the single source of truth there.

### URL-Based Authorization

**Location:** `SecurityConfig.java` (locked by `SecurityConfigCoverageTest`)

Every back office rule checks ONE granular authority plus the `ROLE_ADMIN` bypass;
GET maps to the domain's `_VIEW` permission, mutations to the matching act
permission. Rule order is significant — specific paths precede their catch-alls.

```java
// shape of every back office rule
.requestMatchers(HttpMethod.GET, "/back-office/batch-payments/**", "/api/back-office/batch/**")
    .hasAnyAuthority("ROLE_ADMIN", "BATCH_VIEW")
.requestMatchers(HttpMethod.POST, "/api/back-office/batch/approve", ...)
    .hasAnyAuthority("ROLE_ADMIN", "BATCH_APPROVE")
```

A final backstop requires at least one back office `_VIEW` authority for any
unmatched `/back-office/**` or `/admin/**` path (built from the enum, so new
domains are covered automatically), and client rules are unchanged
(`hasRole("CLIENT")`).





### Whitelisted Endpoints (No Auth Required)

**Public Endpoints:**
- `/auth/login` - Login page
- `/auth/forgot-password` - Password reset initiation
- `/auth/reset-password` - Password reset completion
- `/actuator/**` - Spring Boot Actuator (⚠️ Should be secured in production)
- Static resources: `/css/**`, `/js/**`, `/img/**`, `/svg/**`, `/vendor/**`

**Security Risk:** Actuator endpoints expose sensitive information and should be restricted in production

**Recommendation:** Add authentication for actuator endpoints or restrict to internal network only





## Layer 6: Account Lockout & Failed Login Protection

### Failed Login Tracking

**Location:** `CredentialServiceImpl.java`

**Configuration:**
```java
@Value("${console.auth.maxLoginAttempts:3}")
private int maxLoginAttempts;
```

**Default:** 3 failed attempts

**Mechanism:**
1. Failed login attempt recorded in `Credential` entity
2. Counter incremented on each failure
3. Counter reset on successful login
4. Account locked when counter reaches max attempts

**Lockout Duration:** 30 minutes (typical), configurable

**Database Field:** `credential.failed_login_attempts`





### Account Lockout

**Locked Account Behavior:**
- User cannot log in even with correct password
- Login page displays "Account locked" message
- User must wait for lockout duration or contact administrator

**Unlocking:**
- Automatic unlock after lockout duration expires
- Manual unlock by administrator via back office

**Location:** `Credential` entity (`locked` field), `UserService.java`





## Layer 7: Input Validation

### Bean Validation

**Technology:** Jakarta Bean Validation (Hibernate Validator)

**Annotations Used:**
- `@NotBlank` - String must have content
- `@NotNull` - Value must not be null
- `@Pattern` - Regex validation
- `@Valid` - Nested object validation
- `@Size` - Length constraints
- `@Email` - Email format validation
- `@Min/@Max` - Numeric range

**Example:** Login form validation

```java
public class LoginRequest {
    @NotBlank(message = "Username is required")
    private String username;

    @NotBlank(message = "Password is required")
    private String password;
}
```

**Enforcement:** Spring Boot validates automatically on `@Valid` parameter in controller methods

**Error Response:** Validation errors displayed on form with user-friendly messages





### CSRF Protection

**Status:** ENABLED for all endpoints (Fixed January 2026)

**Configuration:** `SecurityConfig.java:51`

```java
.csrf(csrf -> {}) // CSRF protection enabled for all endpoints
```

**CSRF Token:**
- Generated on each session
- Included in all forms as hidden field `_csrf`
- Validated on form submission
- Protects against Cross-Site Request Forgery attacks
- AJAX requests automatically include CSRF token via `initializeCsrf()` utility

**Note:** All endpoints now require CSRF tokens, including `/api/session/keep-alive` which uses the standard `initializeCsrf()` utility from `helper.js`.

**Thymeleaf Integration:**
```html
<form method="post" th:action="@{/auth/login}">
    <!-- CSRF token automatically added by Thymeleaf -->
    <input type="hidden" th:name="${_csrf.parameterName}" th:value="${_csrf.token}"/>
</form>
```





### SQL Injection Prevention

**Strategy:** Parameterized queries via JPA/Hibernate

**ORM:** Hibernate (JPA implementation)

**Repository Pattern:** Spring Data JPA repositories

**Protection:**
- All database queries use parameterized statements
- No string concatenation in queries
- JPA query methods are type-safe
- Native queries (if used) must use parameter binding

**Example:**
```java
@Repository
public interface CredentialRepository extends JpaRepository<Credential, String> {
    Optional<Credential> findByUsername(String username);  // Safe: parameterized
}
```

**Location:** All `*Repository.java` interfaces





### XSS Prevention

**Strategy:** Thymeleaf auto-escaping + Content-Type headers

**Thymeleaf Security:**
- Output escaped by default: `th:text="${userInput}"` (safe)
- Raw output requires explicit opt-in: `th:utext="${userInput}"` (dangerous)
- Prevents script injection in HTML context

**Additional Protection:**
- Content-Type headers set correctly
- CSP headers (recommended to add)

**Recommendation:** Review all uses of `th:utext` to ensure content is sanitized





### File Upload Validation

**Use Case:** Batch payment CSV uploads

**Validation:**
- File type: Must be CSV (`.csv`)
- File size: Maximum size limit (configurable)
- Content validation: CSV format, column count, data types
- Sanitization: Remove potentially dangerous content

**Location:** `BatchController.java`, `BatchService.java`

**Storage:** Temporary storage in `hazelcast` or filesystem, deleted after processing





## Layer 8: Audit Logging

### Security Event Logging

**Logged Events:**
- User login attempts (success and failure)
- User logout
- Password reset requests
- Account lockouts
- 2FA token generation and validation
- Transaction initiation
- Approval actions (approve, reject)
- Batch upload and processing
- Permission denied (403) responses
- Session expiration

**Log Format:** Structured logging with user context

**Example:**
```
2026-01-07 10:30:15.123 INFO  [SecurityService] User login successful: username=john.doe, ip=192.168.1.100, browser=Chrome
2026-01-07 10:35:42.456 WARN  [SecurityService] Failed login attempt: username=jane.smith, ip=192.168.1.101, reason=invalid_password
```





### Database Audit Trail

**Audit Tables:**
- `user_login_history` - Login/logout tracking
- `transaction_log` - Transaction audit trail (if exists)
- `queued_action` - Approval workflow tracking

**Audit Fields:**
- Created by (user ID)
- Created date/time
- Modified by (user ID)
- Modified date/time
- IP address
- User agent

**Location:** JPA entities with `@CreatedBy`, `@CreatedDate`, `@LastModifiedBy`, `@LastModifiedDate` annotations (if using Spring Data JPA auditing)





### Log Retention

**Application Logs:**
- Retention: 30-90 days (configurable)
- Rotation: Daily or size-based
- Storage: Filesystem or centralized logging (ELK, Splunk)

**Database Audit Logs:**
- Retention: 1-7 years (depending on compliance requirements)
- Archival: Move old records to archive tables or cold storage

**Compliance:** Ensure log retention meets regulatory requirements (PCI-DSS, GDPR, local banking regulations)





## Security Headers

**Configured in:** `SecurityConfig.java:74-76`

| Header | Status | Purpose |
|--------|--------|---------|
| `X-Frame-Options` | ✓ Configured | `SAMEORIGIN` - Prevents clickjacking |
| `X-Content-Type-Options` | ✓ Default | `nosniff` - Prevents MIME sniffing |
| `X-XSS-Protection` | ✓ Default | `1; mode=block` - XSS protection (legacy) |
| `Strict-Transport-Security` | ⚠️ Missing | Should be added for HTTPS enforcement |
| `Content-Security-Policy` | ⚠️ Missing | Should be added for XSS/injection protection |
| `Referrer-Policy` | ⚠️ Missing | Recommended: `strict-origin-when-cross-origin` |
| `Permissions-Policy` | ⚠️ Missing | Recommended to disable unused browser features |

**Recommendations:**

```java
.headers(headers -> headers
    .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
    .httpStrictTransportSecurity(hsts -> hsts
        .includeSubDomains(true)
        .maxAgeInSeconds(31536000))
    .contentSecurityPolicy(csp -> csp
        .policyDirectives("default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'"))
)
```





## Secrets Management

### Current Implementation

**Configuration Approach:**
- Spring Cloud Config Server (externalized configuration)
- Environment variables for sensitive values
- Encrypted properties in config server

**Secrets Stored in Config Server:**
- Database credentials
- Email SMTP credentials
- External service API keys (BankersRealm, Veengu, Auth Profile)
- Session encryption keys
- 2FA token secrets

**✅ Resolved Issues (January 2026):**
- ~~Hardcoded API token in `ServiceConfig.java`~~ - Removed (was dead code)
- Default admin password in `AppConfig.java:44` (should be changed immediately after deployment)





### Recommended Improvements

1. **HashiCorp Vault** or **AWS Secrets Manager**
   - Centralized secrets storage
   - Automatic rotation
   - Audit logging for secret access

2. **Spring Cloud Vault Integration:**
   ```yaml
   spring:
     cloud:
       vault:
         token: ${VAULT_TOKEN}
         scheme: https
         host: vault.innbucks.local
         port: 8200
   ```

3. **Secret Rotation:**
   - Rotate database passwords every 90 days
   - Rotate API keys every 90 days
   - Rotate session encryption keys every 180 days

4. **Pre-commit Hooks:**
   - Use `git-secrets` or `truffleHog` to prevent committing secrets
   - CI/CD pipeline secret scanning





## Security Best Practices

### For Developers

1. **Never log sensitive data** (passwords, tokens, PINs, API keys)
2. **Always validate input** at controller level with Bean Validation
3. **Use parameterized queries** (JPA does this by default)
4. **Sanitize user input** before displaying in Thymeleaf templates
5. **Use HTTPS only** in production
6. **Rotate secrets regularly** (passwords, API keys, tokens)
7. **Review security headers** and add missing ones
8. **Test authentication and authorization** thoroughly
9. **Keep dependencies updated** (security patches)
10. **Follow principle of least privilege** (grant minimum necessary permissions)





### For Operators

1. **Monitor failed login attempts** (alert on spikes)
2. **Review audit logs regularly** for suspicious patterns
3. **Keep software updated** (Spring Boot, Java, libraries)
4. **Run security scans** (OWASP ZAP, Burp Suite, Nessus)
5. **Implement Web Application Firewall (WAF)** in front of application
6. **Regular penetration testing** (annual or after major changes)
7. **Backup audit logs** to secure, immutable storage
8. **Incident response plan** (document and test)





## Compliance Considerations

### PCI-DSS (Payment Card Industry)

**Applicable If:** Handling card payments

**Requirements:**
- ✓ Encrypt data in transit (HTTPS)
- ✓ Don't store sensitive card data
- ✓ Implement access control (RBAC)
- ✓ Log and monitor access
- ⚠️ Regular security testing (Manual)
- ⚠️ Vulnerability management (Manual)





### GDPR (General Data Protection Regulation)

**Applicable For:** User data (if serving EU customers)

**Requirements:**
- ✓ Data minimization (collect only what's needed)
- ⚠️ Right to erasure (Implement data deletion functionality)
- ⚠️ Data portability (Implement export functionality)
- ⚠️ Breach notification (Implement monitoring and alerts)
- ⚠️ Consent management (Implement in UI)





### Local Banking Regulations

**Compliance Requirements:**
- Multi-factor authentication (✓ Implemented)
- Audit trail for all transactions (✓ Implemented)
- User session timeout (✓ Implemented)
- Account lockout after failed attempts (✓ Implemented)
- Secure password storage (✓ BCrypt implemented)

**Check with legal/compliance team for specific requirements in your jurisdiction.**





## Security Testing

### Recommended Tests

1. **Authentication Testing:**
   - Brute force protection
   - Session fixation prevention
   - Password reset flow security
   - 2FA bypass attempts

2. **Authorization Testing:**
   - Horizontal privilege escalation (access other users' data)
   - Vertical privilege escalation (elevate privileges)
   - IDOR (Insecure Direct Object Reference)

3. **Input Validation Testing:**
   - SQL injection (parameterized queries)
   - XSS (cross-site scripting)
   - CSRF (cross-site request forgery)
   - File upload vulnerabilities

4. **Session Management Testing:**
   - Session timeout enforcement
   - Concurrent session limits
   - Session hijacking prevention

5. **Automated Scanning:**
   - OWASP ZAP or Burp Suite
   - Dependency scanning (OWASP Dependency-Check)
   - Static code analysis (SonarQube)





## Incident Response

### Security Incident Playbook

**1. Detection:**
- Monitor alerts (failed logins, unusual traffic)
- Review security logs
- Investigate user reports

**2. Containment:**
- Lock compromised accounts
- Invalidate compromised sessions
- Block suspicious IPs (if applicable)

**3. Investigation:**
- Review audit logs for scope of breach
- Identify attack vector
- Document timeline

**4. Remediation:**
- Apply security patches
- Update passwords/secrets
- Fix vulnerabilities

**5. Recovery:**
- Restore normal operations
- Notify affected users
- Update documentation

**6. Post-Incident:**
- Review incident response
- Update security policies
- Implement preventive measures
- Report to regulatory bodies (if required)





## Related Documentation

- **[security-analysis.md](security-analysis.md)** - Security vulnerabilities and OWASP Top 10 assessment
- **[configuration.md](configuration.md)** - Security configuration details
- **[authentication-flow.md](../flows/authentication-flow.md)** - Detailed authentication flow
- **[potential-issues.md](potential-issues.md)** - Known security issues and workarounds
