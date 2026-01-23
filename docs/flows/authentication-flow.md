# Authentication Flow

**Last Updated:** January 2026

This document describes the complete authentication and authorization flow in the InnBucks Online Banking application, including login, multi-factor authentication (2FA), password management, and session handling.

## Table of Contents

- [Overview](#overview)
- [Authentication Components](#authentication-components)
- [Login Flow](#login-flow)
- [Authentication Events](#authentication-events)
- [Account Lockout Mechanism](#account-lockout-mechanism)
- [Password Reset Flow](#password-reset-flow)
- [Self-Service Password Change](#self-service-password-change)
- [Session Management](#session-management)
- [Role-Based Access Control (RBAC)](#role-based-access-control-rbac)
- [Security Features](#security-features)
- [Common Issues & Quirks](#common-issues--quirks)
- [Configuration Properties](#configuration-properties)
- [Testing Authentication](#testing-authentication)
- [Monitoring & Auditing](#monitoring--auditing)
- [Security Best Practices](#security-best-practices)
- [Related Documentation](#related-documentation)






## Overview

The authentication system implements a **multi-layered security approach** combining:
- Username/password authentication with BCrypt hashing
- Optional multi-factor authentication (2FA) via Email or SMS
- Role-based access control (RBAC)
- Session management with concurrent session limits
- Account lockout mechanism
- Password reset workflow






## Authentication Components

### Core Components

**Location:** `src/main/java/zw/co/innbucks/online/banking/`

| Component | Location | Purpose |
|-----------|----------|---------|
| `SecurityConfig.java` | `config/` | Main Spring Security configuration |
| `AuthController.java` | `controller/` | Login/logout view controllers |
| `AuthApiController.java` | `controller/api/` | Authentication REST endpoints |
| `CustomAuthenticationSuccessHandler.java` | `security/handlers/` | Post-login processing |
| `AuthenticationEventListener.java` | `security/listener/` | Login event tracking |
| `MultiFactorAuthInterceptor.java` | `security/interceptor/` | 2FA enforcement |
| `TermsAcceptanceInterceptor.java` | `security/interceptor/` | T&C verification |
| `SecurityService.java` | `service/` | Security operations |
| `AuthorizationService.java` | `service/` | Authorization logic |
| `CredentialService.java` | `service/` | Credential management |
| `TokenService.java` | `service/` | 2FA token handling |

### Domain Models

| Model | Purpose |
|-------|---------|
| `User.java` | User account details |
| `Credential.java` | Login credentials (username/password) |
| `AuthToken.java` | 2FA tokens |
| `PasswordResetToken.java` | Password reset tokens |
| `Permission.java` | User permissions |
| `AuthenticatedUser.java` | Spring Security UserDetails implementation |






## Login Flow

### Step 1: User Submits Credentials

**Endpoint:** `POST /auth/login`
**View:** `templates/auth/login.html`
**Controller:** Spring Security handles automatically

**Request:**
```
username: user@example.com
password: ********
remember-me: (optional)
```

**Process:**
1. Spring Security intercepts the login request
2. Calls `UserDetailsService` to load user by username
3. Compares password using BCrypt encoder
4. If valid, triggers `AuthenticationSuccessEvent`
5. If invalid, triggers `AuthenticationFailureEvent`






### Step 2: Login Success Handler

**Class:** `CustomAuthenticationSuccessHandler.java`
**Location:** `security/handlers/`

```java
public void onAuthenticationSuccess(HttpServletRequest request,
                                    HttpServletResponse response,
                                    Authentication authentication) {
    var userDetails = (AuthenticatedUser) authentication.getPrincipal();

    // Clear any pending auth actions for this user
    authorizationService.clearPendingAuthActions(userDetails.getId());

    if (userDetails.isTwoFactorAuthEnabled()) {
        // Generate 2FA token
        var authToken = securityService.initiateMultiFactorAuth(userDetails);

        // Store in session
        request.getSession().setAttribute("multiFactorActionId", authToken.getActionId());
        request.getSession().setAttribute("multiFactorTokenReference", authToken.getReference());

        // Redirect to 2FA page
        response.sendRedirect("/auth/multi-factor-auth");
    } else {
        // Mark as authenticated and redirect to home
        request.getSession().setAttribute("multiFactorAuthenticated", "true");
        response.sendRedirect("/");
    }
}
```

**Flow Decision:**
- **If 2FA enabled:** Redirect to `/auth/multi-factor-auth`
- **If 2FA disabled:** Mark session as authenticated and redirect to dashboard






### Step 3a: Two-Factor Authentication (If Enabled)

**View:** `templates/auth/multi-factor-auth.html`
**Service:** `SecurityServiceImp.initiateMultiFactorAuth()`

**Process:**
1. Create a `QueuedAction` with `Action.AUTH` type
2. Generate 6-digit OTP using `SecureRandom`
3. Hash OTP with BCrypt and store in `AuthToken` entity
4. Send OTP via email or SMS based on user preference
5. Store token reference in session

**Token Generation:**
```java
// TokenServiceImpl.java
String clearToken = getRandomNumber(6);  // e.g., "123456"
authToken.setToken(bCryptPasswordEncoder.encode(clearToken));
authToken.setExpiryDate(LocalDateTime.now().plusMinutes(10));
```

**Delivery Options:**
- **EMAIL:** Sends formatted HTML email with OTP
- **SMS:** Sends SMS via MessengerClient

**Session Attributes:**
- `multiFactorActionId` - QueuedAction ID
- `multiFactorTokenReference` - Token reference for lookup
- `tokenDeliveryChannel` - "email" or "sms"






### Step 3b: Verify 2FA Token

**Endpoint:** `POST /api/auth/multi-factor-auth`
**Request:**
```json
{
  "actionId": "uuid-of-queued-action",
  "reference": "ABC123",
  "token": "123456"
}
```

**Process:**
1. Lookup `AuthToken` by actionId and reference
2. Check if token is expired (10 minute TTL)
3. Check verification attempts (max 5)
4. Compare submitted token with hashed token using BCrypt
5. If valid:
   - Invalidate the token (delete from database)
   - Set session attribute `multiFactorAuthenticated = "true"`
   - Redirect to dashboard
6. If invalid:
   - Increment verification attempts
   - Return error message

**Verification Logic:**
```java
// TokenServiceImpl.verifyAndValidateActionToken()
boolean tokenMatches = bCryptPasswordEncoder.matches(request.getToken(), authToken.getToken());

if (tokenMatches) {
    invalidateToken(authToken);  // Delete token
} else {
    throw new ValidationException("Invalid token");
}
```






### Step 4: Session Establishment

Once authenticated (either directly or after 2FA):

**Session Attributes Set:**
- `multiFactorAuthenticated` = "true"
- Spring Security authentication object in security context

**Session Properties:**
- **Session Timeout:** Configurable (typically 30 minutes inactive)
- **Max Concurrent Sessions:** 1 (configurable via `serviceConfig.userMaxConcurrentSessions`)
- **Session Fixation Protection:** `migrateSession()` strategy

**Cookies Set:**
- `JSESSIONID` - Session identifier
- `remember-me` (if selected) - Persistent login token






### Step 5: Interceptors & Access Control

After successful authentication, requests go through interceptors:

**MultiFactorAuthInterceptor:**
```java
// Checks if user bypassed 2FA verification
var multiFactorAuthenticated = session.getAttribute("multiFactorAuthenticated");
if (!hasText(multiFactorAuthenticated) || !"true".equals(multiFactorAuthenticated)) {
    response.sendRedirect("/auth/multi-factor-auth");
    return false;
}
```

**TermsAcceptanceInterceptor:**
```java
// Checks if user accepted terms and conditions
if (!currentUser.isTermsAccepted()) {
    response.sendRedirect("/");  // Redirect to T&C page
    return false;
}
```






## Authentication Events

The system tracks authentication events for auditing and security:

### Event Listener

**Class:** `AuthenticationEventListener.java`
**Location:** `security/listener/`

**Events Tracked:**

**1. Successful Login:**
```java
@EventListener
public void authenticationSuccess(AuthenticationSuccessEvent event) {
    var user = (AuthenticatedUser) event.getAuthentication().getPrincipal();

    log.info("{} ({}) successfully logged in from {} with IP: {}",
        user.getFullName(), user.getParticipantName(),
        WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

    credentialService.resetLoginAttempts(user.getUsername());
}
```

**2. Failed Login:**
```java
@EventListener
public void authenticationFailed(AbstractAuthenticationFailureEvent event) {
    String username = (String) event.getAuthentication().getPrincipal();
    String failureReason = event.getException().getMessage();

    log.info("Failed login attempt for user {} from {} with IP: {}",
        username, WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

    credentialService.incrementLoginAttempts(username);
}
```

**3. Session Destroyed:**
```java
@EventListener
public void onSessionDestroyed(SessionDestroyedEvent event) {
    // Log session expiration
    log.info("Session expired for user {} with session ID {}",
        username, event.getId());
}
```






## Account Lockout Mechanism

### Lockout Logic

**Service:** `CredentialServiceImpl.incrementLoginAttempts()`
**Configuration:** `max

LoginAttempts = 3` (from `application.yaml`)

**Process:**
```java
public void incrementLoginAttempts(String username) {
    Credential credential = repository.findFirstByUsername(username);

    if (credential != null) {
        credential.setLoginAttempts(credential.getLoginAttempts() + 1);

        if (credential.getLoginAttempts() >= maxLoginAttempts) {
            credential.setLocked(true);  // Lock account
        }

        put(credential);
    }
}
```

**States:**
- **Attempts 1-2:** Account active, login allowed
- **Attempt 3+:** Account locked, login denied

**Unlocking:**
- Manual unlock by admin via `CredentialService.unlockCredential()`
- Resets `loginAttempts` to 0 and sets `locked = false`






## Password Reset Flow

### Step 1: Request Password Reset

**Endpoint:** `POST /api/auth/password-reset`
**View:** `templates/auth/forgot-password.html`

**Request:**
```json
{
  "email": "user@example.com"
}
```

**Process:**
1. Check if email exists in database
2. Generate secure random token (48 bytes, Base64 encoded)
3. Create `PasswordResetToken` with 60-minute expiry
4. Send password reset email with link

**Security Note:**
- Response is always the same regardless of email existence (prevents email enumeration)
- "An email will be sent to this email address if an account is registered under it"

**Email Content:**
```
Subject: Password Reset

Click the link below to reset your password:
{appBaseUrl}/auth/change-password/{token}

If this was a mistake, just ignore this email.
```






### Step 2: Reset Password

**Endpoint:** `GET /auth/change-password/{token}`
**View:** `templates/auth/change-password.html`

**Token Validation:**
```java
PasswordResetToken passwordResetToken =
    resetTokenRepository.findFirstByTokenAndExpiryDateIsGreaterThanEqual(
        token, LocalDateTime.now()
    );

if (passwordResetToken == null) {
    throw new InvalidPasswordResetTokenException("Invalid or expired token");
}
```

**Password Change:**
```java
public String changePassword(String token, String password) {
    PasswordResetToken resetToken = validatePasswordResetToken(token);
    userService.changeUserPassword(resetToken.getUserId(), password);
    deleteToken(resetToken.getId());
    return "Request processed successfully";
}
```

**Password Hashing:**
- New password is hashed with BCrypt (strength: 12 rounds)
- Old hashed password is replaced in database






## Self-Service Password Change

Authenticated users can change their password from their profile page without requiring a reset token.

### Endpoint

**Endpoint:** `POST /api/v1/user/change-password`
**View:** `templates/user/user-profile.html`

### Request

```json
{
  "currentPassword": "oldPassword123",
  "newPassword": "newPassword456",
  "confirmPassword": "newPassword456"
}
```

### Process

1. Verify user is authenticated
2. Validate current password against stored hash
3. Validate new password meets policy (8-30 chars, mixed case, number, special char)
4. Ensure new password differs from current password
5. Hash new password with BCrypt and update database
6. Return success response (user remains logged in)

### Validation Rules

- Current password must be correct
- New password must be 8-30 characters
- New password must contain: uppercase, lowercase, number, special character
- New password must differ from current password
- New password and confirm password must match

### Security Notes

- User session is preserved after password change (no logout required)
- Failed attempts are logged for security auditing
- Generic error messages prevent information disclosure

**Location:** `UserApiController.java:40-62`, `UserService.changePasswordForAuthenticatedUser()`






## Session Management

### Configuration

**Location:** `SecurityConfig.java`

```java
.sessionManagement(config -> config
    .invalidSessionUrl("/auth/login")
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().migrateSession()
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    .expiredUrl("/auth/login?expired=session"))
```

**Properties:**
- **Invalid Session URL:** `/auth/login`
- **Creation Policy:** `IF_REQUIRED`
- **Fixation Strategy:** `migrateSession()`
- **Max Sessions:** 1 (default, configurable)
- **Expired URL:** `/auth/login?expired=session`






### Session Registry

**Bean:** `SessionRegistry sessionRegistry()`

**Purpose:**
- Tracks active sessions per user
- Enforces concurrent session limits
- Allows session invalidation

**Usage:**
```java
// Get all sessions for a user
List<SessionInformation> sessions = sessionRegistry.getAllSessions(
    userPrincipal, false
);

// Expire a session
SessionInformation session = sessionRegistry.getSessionInformation(sessionId);
session.expireNow();
```






### Logout Process

**Endpoint:** `POST /auth/logout`
**Configuration:**
```java
.logout(config -> config
    .logoutUrl("/auth/logout")
    .clearAuthentication(true)
    .invalidateHttpSession(true)
    .logoutSuccessUrl("/auth/login?logout=success")
    .deleteCookies("JSESSIONID", "remember-me"))
```

**Process:**
1. Clear authentication from security context
2. Invalidate HTTP session
3. Delete session cookies
4. Redirect to login page with success message






## Role-Based Access Control (RBAC)

### Roles

| Role | Description | Access Level |
|------|-------------|--------------|
| `ROLE_CLIENT` | End user/client | Client banking features |
| `ROLE_ADMIN` | System administrator | Full system access |
| `ROLE_BACK_OFFICE` | Back office staff | Transaction oversight |
| `ROLE_BACK_OFFICE_SYSTEM_SUPPORT` | System support | System configuration |
| `ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR` | Support supervisor | Advanced system access |
| `ROLE_BACK_OFFICE_TELLER_SUPERVISOR` | Teller supervisor | Transaction approvals |
| `ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR` | Operations supervisor | Operations oversight |

### URL-Based Authorization

**Configuration:** `SecurityConfig.java`

```java
.authorizeHttpRequests(authorize -> authorize
    .requestMatchers("/auth/**", "/api/auth/**").permitAll()
    .requestMatchers("/back-office/**", "/api/back-office/**")
        .hasAnyRole("ADMIN", "BACK_OFFICE")
    .requestMatchers("/admin/**", "/api/admin/**")
        .hasAnyRole("ADMIN", "BACK_OFFICE_SYSTEM_SUPPORT", ...)
    .requestMatchers("/accounts/**", "/batch-payments/**", "/transactions/**")
        .hasRole("CLIENT")
    .anyRequest().authenticated())
```






### Method-Level Security

**Annotation:** `@Secured` on service methods

```java
@Secured("ROLE_ADMIN")
public User createUser(User user) {
    // Only admins can create users
}
```

**Permission Checks:**
```java
// WebUtil.hasPermission()
if (WebUtil.hasPermission("ROLE_CLIENT_INITIATE_TRANSACTION")) {
    // User has permission to initiate transactions
}
```






## Security Features

### 1. Password Security

**Hashing Algorithm:** BCrypt
**Strength:** 12 rounds
**Salt:** Automatically generated per password

**Code:**
```java
credential.setPassword(bCryptPasswordEncoder.encode(credential.getPassword()));
```

**Verification:**
```java
boolean matches = bCryptPasswordEncoder.matches(rawPassword, hashedPassword);
```






### 2. CSRF Protection

**Configuration:** Enabled for most endpoints

```java
.csrf(csrf -> csrf
    .ignoringRequestMatchers("/api/session/keep-alive")  // Only exception
)
```

**Form Usage:**
```html
<input type="hidden" th:name="${_csrf.parameterName}" th:value="${_csrf.token}"/>
```






### 3. Session Fixation Protection

**Strategy:** `migrateSession()`

**Behavior:**
- Creates new session ID on login
- Migrates old session attributes to new session
- Prevents session fixation attacks






### 4. Remember-Me Functionality

**Configuration:**
```java
.deleteCookies("JSESSIONID", "remember-me")
```

**Note:** Remember-me is configured but token is externalized in `ServiceConfig`






## Common Issues & Quirks

### Issue 1: Clear Token Logging (CRITICAL)

**Problem:**
```java
// TokenServiceImpl.java:77-83
if (serviceConfig.isLogClearToken()) {
    log.info("... token [{}] ...", clearToken);  // Logs plain OTP!
    authToken.setClearToken(clearToken);  // Stores in database!
}
```

**Impact:** 2FA tokens logged and stored in plain text
**Workaround:** Set `logClearToken: false` in production configuration
**Fix Required:** Remove `clearToken` field entirely from `AuthToken` entity






### Issue 2: Username Enumeration

**Problem:**
```java
public void incrementLoginAttempts(String username) {
    Credential credential = repository.findFirstByUsername(username);
    if (credential != null) {
        // Process only if username exists
    }
    // Returns immediately if username doesn't exist
}
```

**Impact:** Timing attack can determine valid usernames
**Workaround:** Add random delay for non-existent usernames
**Fix Required:** Constant-time response regardless of username validity






### Issue 3: IP Address Spoofing

**Problem:**
```java
// WebUtil.getClientIpAddress()
clientIp = request.getHeader("X-Forwarded-For");  // Can be spoofed
```

**Impact:** IP-based security controls can be bypassed
**Workaround:** Deploy behind trusted reverse proxy that validates headers
**Deployment Requirement:** Must run behind nginx/CloudFlare with proper header sanitization






### Issue 4: MFA Bypass Warning

**Problem:**
```java
if (userDetails.isTwoFactorAuthEnabled()) {
    // Initiate 2FA
} else {
    log.warn("MFA is disabled for user {} ...", userDetails.getFullName());
    session.setAttribute("multiFactorAuthenticated", "true");  // Bypass!
}
```

**Impact:** Users can disable 2FA if allowed
**Recommendation:** Enforce 2FA for all users in production






## Configuration Properties

### Security Settings

**File:** `ServiceConfig.java` or Spring Cloud Config

```yaml
service-config:
  user-max-concurrent-sessions: 1
  two-factor-auth-enabled: true
  default-token-expiry: 10  # minutes
  auth-token-expiry: 15     # minutes
  password-reset-token-expiry: 60  # minutes
  max-token-verification-attempts: 5
  max-token-resend-attempts: 5
  log-clear-token: false  # MUST be false in production

console:
  auth:
    max-login-attempts: 3
  security:
    password:
      reset-token-expiry: 60
```






## Testing Authentication

### Manual Testing

**Test Login:**
1. Navigate to `/auth/login`
2. Enter valid username/password
3. If 2FA enabled, check email/SMS for OTP
4. Enter OTP on 2FA page
5. Verify redirect to dashboard

**Test Lockout:**
1. Enter wrong password 3 times
2. Verify account is locked
3. Admin unlocks via admin panel
4. Verify login works again

**Test Password Reset:**
1. Click "Forgot Password"
2. Enter email address
3. Check email for reset link
4. Click link and enter new password
5. Login with new password






### API Testing

**Login Request:**
```bash
curl -X POST http://localhost:8080/auth/login \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "username=user@example.com&password=MyPassword123" \
  -c cookies.txt
```

**2FA Verification:**
```bash
curl -X POST http://localhost:8080/api/auth/multi-factor-auth \
  -H "Content-Type: application/json" \
  -b cookies.txt \
  -d '{"actionId":"uuid","reference":"ABC123","token":"123456"}'
```






## Monitoring & Auditing

### Authentication Logs

**Logged Events:**
- Successful login (INFO level)
- Failed login attempts (INFO level)
- Account lockouts (WARN level)
- Session expiration (INFO level)
- Password resets initiated (WARN level)
- 2FA token generation (INFO level if enabled)

**Log Format:**
```
INFO: john.doe@example.com (ACME Corp) successfully logged in from Chrome 120.0 - Windows 10 with IP: 192.168.1.100
INFO: Failed login attempt for user john.doe@example.com from Chrome 120.0 - Windows 10 with IP: 192.168.1.100
WARN: MFA is disabled for user John Doe (ACME Corp), skipping process for login from Chrome 120.0 with IP: 192.168.1.100
```






### Audit Trail

**Database Records:**
- `credentials` table tracks `lastLogin` timestamp
- `credentials` table tracks `loginAttempts` count
- `auth_tokens` table stores all generated 2FA tokens (with expiry)
- `password_reset_tokens` table stores all password reset requests

**Session Information:**
- Spring Security `SessionRegistry` tracks active sessions
- Session attributes include user ID, participant ID, IP address






## Security Best Practices

### For Developers

1. **Never log sensitive data**
   - Passwords
   - Clear text tokens
   - Session IDs
   - API keys

2. **Always use parameterized queries**
   - JPA repositories do this automatically
   - Never concatenate user input in queries

3. **Validate all user input**
   - Use `@Valid` annotation on controller methods
   - Implement custom validators for business logic

4. **Use HTTPS in production**
   - All authentication must happen over encrypted connection
   - Set `secure` flag on cookies

5. **Implement rate limiting**
   - Login attempts per IP address
   - Password reset requests per email
   - 2FA token generation per user






### For Operations

1. **Monitor failed login attempts**
   - Set up alerts for excessive failures from single IP
   - Block IPs with suspicious activity

2. **Review audit logs regularly**
   - Check for unusual login patterns
   - Investigate off-hours access

3. **Keep sessions short**
   - Configure appropriate session timeout
   - Force re-authentication for sensitive operations

4. **Enforce strong passwords**
   - Minimum length requirements
   - Complexity requirements
   - Password history

5. **Enable 2FA for all users**
   - Especially for admin accounts
   - Consider making it mandatory

## Related Documentation

- **[Approval Workflow](approval-workflow.md)** - Multi-level approval system with 2FA integration
- **[Security Analysis](../guides/security-analysis.md)** - Comprehensive security assessment including authentication vulnerabilities
- **[Potential Issues](../guides/potential-issues.md)** - Known authentication and security issues
- **[API Endpoints](../guides/api-endpoints.md)** - Authentication API endpoints reference
