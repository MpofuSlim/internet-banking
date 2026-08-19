# Authentication Flow

**Last Updated:** July 2026

This document describes the complete authentication and authorization flow in the InnBucks Online Banking application, including login, multi-factor authentication (2FA), password management, and session handling.

## Table of Contents

- [Overview](#overview)
- [Authentication Components](#authentication-components)
- [Login Flow](#login-flow)
- [Session Resume After Login](#session-resume-after-login)
- [Session Validity — Revocation Bites on the Next Request](#session-validity--revocation-bites-on-the-next-request)
- [Authentication Events](#authentication-events)
- [Account Lockout Mechanism](#account-lockout-mechanism)
- [Password Reset (Staff-Initiated)](#password-reset-staff-initiated)
- [Self-Service Password Change](#self-service-password-change)
- [Session Management](#session-management)
- [Login Page Messaging](#login-page-messaging)
- [Role-Based Access Control (RBAC)](#role-based-access-control-rbac)
- [Security Features](#security-features)
- [Common Issues & Quirks](#common-issues--quirks)
- [Configuration Properties](#configuration-properties)
- [Testing Authentication](#testing-authentication)
- [Audit Trail](#audit-trail)
- [Security Best Practices](#security-best-practices)
- [Related Documentation](#related-documentation)






## Overview

The authentication system implements a **multi-layered security approach** combining:
- Username/password authentication with BCrypt hashing
- Optional multi-factor authentication (2FA) via Email or SMS
- Permission-based access control (granular authorities, not role names)
- Session management with concurrent session limits
- **Per-request session re-validation** — a deactivation or a revoked permission bites on the **next request**, not at next sign-in
- Account lockout mechanism
- **Staff-initiated** password reset (there is no self-service "forgot password")

> ⚠️ **There is no forgot-password / self-service reset.** A user who cannot get in must be reset **by staff**
> — admin or back office. No unauthenticated reset endpoint exists, and there is no `forgot-password.html`.
> **There is also no remember-me**: nothing configures it, and no persistent login token is ever issued.






## Authentication Components

### Core Components

**Location:** `src/main/java/zw/co/innbucks/online/banking/`

| Component | Location | Purpose |
|-----------|----------|---------|
| `SecurityConfig.java` | `config/` | Main Spring Security configuration |
| `AuthController.java` | `controller/` | Login / 2FA / reset-link / resume view endpoints |
| `AuthApiController.java` | `controller/api/` | Reset-link password change (`POST /api/auth/change-password`) |
| `MultiFactorAuthApiController.java` | `controller/api/` | 2FA verification + OTP resend (`POST /api/multi-factor-auth`) |
| `CustomAuthenticationSuccessHandler.java` | `security/handlers/` | Post-login processing, `LOGIN_SUCCESS` record |
| `AuditLogoutHandler.java` | `security/handlers/` | Records `LOGOUT` while the principal is still in hand |
| `AccessDeniedHandlerImpl.java` | `security/handlers/` | 403 handling + denial record |
| `AjaxAwareAuthenticationEntryPoint.java` | `security/handlers/` | 401 for XHR, redirect for a browser |
| `AuthenticationEventListener.java` | `security/listener/` | Failed-login, success and session-destroyed events |
| `MultiFactorAuthInterceptor.java` | `security/interceptor/` | 2FA enforcement |
| **`SessionValidityInterceptor.java`** | `security/interceptor/` | **Re-validates EVERY authenticated request against the DB** |
| `TermsAcceptanceInterceptor.java` | `security/interceptor/` | T&C verification |
| `SecurityService.java` | `service/` | Security operations |
| `AuthorizationService.java` | `service/` | Authorization logic |
| `CredentialService.java` | `service/` | Credential management, lockout |
| `TokenService.java` | `service/` | 2FA token handling |
| `ProfileSwitchService.java` | `service/` | Session re-validation + profile switching |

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
```

**Process:**
1. Spring Security intercepts the login request
2. Calls `UserDetailsService` to load user by username
3. Compares password using BCrypt encoder
4. If valid, triggers `AuthenticationSuccessEvent`
5. If invalid, triggers `AuthenticationFailureEvent`

An **unknown username still pays a dummy BCrypt comparison** (`UserService.loadUserByUsername`) so that a
missing account takes the same time as a wrong password — see [Known Issues](#issue-2-username-enumeration-mitigated).






### Step 2: Login Success Handler

**Class:** `CustomAuthenticationSuccessHandler.java`
**Location:** `security/handlers/`

```java
public void onAuthenticationSuccess(HttpServletRequest request,
                                    HttpServletResponse response,
                                    Authentication authentication) {
    var userDetails = (AuthenticatedUser) authentication.getPrincipal();

    // Records LOGIN_SUCCESS. Published HERE, not from the AuthenticationSuccessEvent listener:
    // session-fixation protection has already swapped in the new session by this point, so the
    // record carries the session the user will actually browse with. From the event it would
    // carry the doomed pre-login session id and join to nothing.
    recordLoginSuccess(userDetails);

    // Clear any pending auth actions for this user
    authorizationService.clearPendingAuthActions(userDetails.getId());

    if (userDetails.isTwoFactorAuthEnabled()) {
        var authToken = securityService.initiateMultiFactorAuth(userDetails);

        request.getSession().setAttribute("multiFactorActionId", authToken.getActionId());
        request.getSession().setAttribute("multiFactorTokenReference", authToken.getReference());
        request.getSession().setAttribute("tokenDeliveryChannel",
                String.valueOf(authToken.getDeliveryChannel()).toLowerCase());

        // The password is only half the login. Any saved request is left UNTOUCHED — consuming it
        // here would lose the target before MFA completes, and a half-authenticated user must never
        // be resumed to a protected page. /auth/resume picks it up once MFA passes.
        redirect(request, response, "/auth/multi-factor-auth");
    } else {
        log.warn("MFA is disabled for user {} ...", userDetails.getFullName());
        request.getSession().setAttribute("multiFactorAuthenticated", "true");

        // NOT "/" — the page they were bounced from, if one was saved. Consuming the saved request
        // is safe here: this user is fully authenticated already.
        redirect(request, response, resumeTarget(request, response));
    }
}
```

**Flow Decision:**
- **If 2FA enabled:** Redirect to `/auth/multi-factor-auth`; the saved request survives for `/auth/resume`
- **If 2FA disabled:** Mark session authenticated and redirect to the **saved page**, or the dashboard if none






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

**Endpoint:** `POST /api/multi-factor-auth` — served by `MultiFactorAuthApiController`
(`@RequestMapping(BASE_URI + "/multi-factor-auth")`, where `BASE_URI` is `/api`). **Not** `/api/auth/…`.
Resends are `POST /api/multi-factor-auth/resendToken` and `…/resendToken/alternateChannel`.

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
   - The page then sends the browser to **`GET /auth/resume`** — MFA completes over AJAX, so there is no
     server redirect for the browser to ride (see [Session Resume After Login](#session-resume-after-login))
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
- **Session Fixation Protection:** `newSession()` strategy — see [Session Fixation Protection](#3-session-fixation-protection)

**Cookies Set:**
- `JSESSIONID` — session identifier. **The only cookie issued.** (Logout also deletes a `remember-me`
  cookie, but purely defensively — nothing in the app ever sets one.)






### Step 5: Interceptors & Access Control

After successful authentication, requests go through interceptors:

**SessionValidityInterceptor** — re-validates the session against the database on **every** authenticated
request. Given a section of its own: [Session Validity](#session-validity--revocation-bites-on-the-next-request).

**MultiFactorAuthInterceptor:**
```java
var currentUser = WebUtil.getCurrentUser();

if (Objects.isNull(currentUser)) {
    new SecurityContextLogoutHandler().logout(request, null, null);
    response.sendRedirect("/auth/login");
    return false;
}

// LOAD-BEARING GUARD: only a 2FA-enabled user is held to the 2FA gate. Without this check a user
// who has 2FA switched off never gets the multiFactorAuthenticated attribute checked against
// anything meaningful — and any path that failed to set it would bounce them to the challenge
// page forever, with no challenge to answer.
if (currentUser.isTwoFactorAuthEnabled()) {
    var multiFactorAuthenticated = (String) request.getSession().getAttribute("multiFactorAuthenticated");
    if (!StringUtils.hasText(multiFactorAuthenticated)
            || !"true".equalsIgnoreCase(multiFactorAuthenticated)) {
        response.sendRedirect("/auth/multi-factor-auth");
        return false;
    }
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




## Session Resume After Login

A user who is bounced to login from a deep link should land back **on that page**, not the dashboard.

`SecurityConfig` registers a `RequestCache`, and both session bounces (`invalidSessionStrategy` and
`expiredSessionStrategy`) **save the requested page before redirecting**. A plain `invalidSessionUrl` /
`expiredUrl` could not: Spring's `HttpSessionRequestCache` keeps the saved request *in the session*, which
those strategies destroy.

Who consumes the saved request depends on whether 2FA is on:

| 2FA | Who resumes | Why |
|---|---|---|
| **Off** | `CustomAuthenticationSuccessHandler` — redirects straight to the saved target | The user is fully authenticated the moment the password passes |
| **On** | **`GET /auth/resume`** | MFA completes over **AJAX**, so the browser has no server redirect to ride. The success handler deliberately leaves the saved request alone — burning it before MFA passes would lose the target *and* resume a half-authenticated user to a protected page. The 2FA page sends the browser to `/auth/resume` once the code verifies. |

`/auth/resume` guards itself: `/auth/**` is `permitAll` and excluded from `MultiFactorAuthInterceptor`, so a
user parked at the challenge **can** reach it. If `multiFactorAuthenticated` is not set, it sends them back
to the challenge **with the saved request left intact** — exactly the bug it exists to prevent. With nothing
saved, it lands on `/`.






## Session Validity — Revocation Bites on the Next Request

**Session authentication builds the principal ONCE, at login, and never consults the database again.** Left
alone, that makes every revocation a promise rather than a fact:

- Deactivate or delete a user and their session keeps working — they carry on moving money until they happen
  to log out, while the back office screen says INACTIVE.
- Strip a user's `APPROVE_TRANSACTION` and they keep approving all day; the authorities were baked into the
  principal at sign-in.
- Suspend someone's access to another profile while they are switched into it, and their principal keeps that
  profile's `participantId` and its authorities.

All three are one defect in different clothes: **an authority that was withdrawn but still works.**

`SessionValidityInterceptor` closes it by re-validating **every authenticated request** against the database
(`ProfileSwitchService.revalidateSession()`). The response is **graduated**, because these are not the same
event:

| What changed | What happens | Why |
|---|---|---|
| Account **deactivated or deleted** | Session **ends** → `/auth/login?expired=account` | It is the emergency stop, and an emergency stop must stop things. A soft-deleted user reads as absent (`@Where(deleted is null)`), so deletion and deactivation collapse to the same answer. |
| **Mandate changed** (permission/role granted or revoked) | Principal **quietly re-issued** with the current authorities | They stay signed in and keep working; they simply now hold exactly what they are supposed to hold. A revoked permission bites on the **next request**, not at next sign-in. |
| **Profile access withdrawn** while switched into it | Returned to their **own** profile | Somewhere they are always entitled to be. |

**Cost: one indexed primary-key read per request.** The user's `permissions` and `roles` are `EAGER`, so the
current mandate arrives on that same read — re-deriving it is free. Beside the several queries
`ClientControllerAdvice` already runs on every client page, this is noise.

Authorities are compared as a **set of names**: derivation order is not meaningful, and comparing lists would
re-issue the principal on every request for nothing.

> ⚠️ This **changed an app-wide promise**. The admin screen used to say *"Changes take effect the next time
> the user signs in"*. It now says they take effect straight away — because they do.

See [Multi-Profile Access](multi-profile-access-flow.md) for the profile-switching half of the same service.




## Authentication Events

The system tracks authentication events for auditing and security:

### Event Listener

**Class:** `AuthenticationEventListener.java`
**Location:** `security/listener/`

**Events Tracked:**

**1. Successful Login:**
```java
/**
 * LOGIN_SUCCESS is deliberately NOT published here. This event fires MID-authentication, BEFORE
 * session-fixation protection mints the new session, so the record would carry the pre-login session
 * id — the one the user is about to lose — and could never be joined to anything they subsequently
 * did. CustomAuthenticationSuccessHandler runs after the swap and publishes it there.
 */
@EventListener
public void authenticationSuccess(AuthenticationSuccessEvent event) {
    var user = (AuthenticatedUser) event.getAuthentication().getPrincipal();

    log.info("{} ({}) successfully logged in from {} with IP: {}",
        user.getFullName(), user.getParticipantName(),
        WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

    credentialService.resetLoginAttempts(user.getUsername());
}
```

**2. Failed Login:** logs, publishes `LOGIN_FAILED` (naming the *attempted* username — there is no principal
to read it from, and that name is the whole value of the record), then increments the lockout counter.
```java
@EventListener
public void authenticationFailed(AbstractAuthenticationFailureEvent event) {
    String username = (String) event.getAuthentication().getPrincipal();
    String failureReason = event.getException().getMessage();

    log.info("Failed login attempt for user {} from {} with IP: {} - Reason: {}", username,
        WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress(), failureReason);

    auditEventPublisher.publish(AuditEvent.builder()
            .action(AuditAction.LOGIN_FAILED)
            .result(AuditResult.FAILURE)
            .username(username)
            .failureReason(failureReason)
            .build());

    credentialService.incrementLoginAttempts(username);
}
```

**3. Session Destroyed:** publishes `SESSION_DESTROYED` naming the **session's own** user and session id —
not whoever happens to be on the current thread. A concurrent login destroys someone else's session from
inside their own.
```java
@EventListener
public void onSessionDestroyed(SessionDestroyedEvent event) {
    // for each security context on the dying session: log + publish SESSION_DESTROYED
}
```

**4. Concurrent-session eviction** is recorded elsewhere — in `SecurityConfig`'s `expiredSessionStrategy`, as
`CONCURRENT_SESSION_TERMINATED`. That is **the only place it is knowable**: the session-destroyed listener
sees a dead session and cannot tell *why* it died, whereas the eviction point still holds the victim — who
they were, and which session was taken from them. "You were signed out because your account was used on
another device" is a security signal; an ordinary timeout is not, and a trail that renders them identically
hides exactly the one an investigator is looking for.






## Account Lockout Mechanism

### Lockout Logic

**Service:** `CredentialServiceImpl.incrementLoginAttempts()`

**Configuration:** `console.auth.maxLoginAttempts` (default **3**), bound with
`@Value("${console.auth.maxLoginAttempts:3}")`.

> ⚠️ **The key is camelCase.** Relaxed binding does not apply to `@Value` — a kebab-case YAML key
> (`console.auth.max-login-attempts`) **will not bind**, and the default of 3 silently stands. Write it
> exactly as `console.auth.maxLoginAttempts`.

**Process:**
```java
public void incrementLoginAttempts(String username) {
    Credential credential = repository.findFirstByUsername(username);

    if (!Objects.isNull(credential)) {
        credential.setLoginAttempts(credential.getLoginAttempts() + 1);

        // The TRANSITION into locked, not the state of being locked. An already-locked account
        // failing again is a LOGIN_FAILED, not a fresh lockout — without this it would emit one
        // ACCOUNT_LOCKED record per attempt, forever.
        boolean justLocked = !credential.isLocked()
                && credential.getLoginAttempts() >= maxLoginAttempts;

        if (justLocked) {
            credential.setLocked(true);
        }

        put(credential);

        if (justLocked) {
            // ... publish ACCOUNT_LOCKED exactly once, with the attempt count
        }
    }
}
```

**States:**
- **Attempts 1-2:** Account active, login allowed
- **Attempt 3+:** Account locked, login denied

**Unlocking — two paths:**
- **Explicit unlock** by staff via `CredentialService.unlockCredential()` — resets `loginAttempts` to 0 and
  clears `locked`; publishes an unlock record.
- **A password reset IS an unlock.** `UserService.changeUserPassword(...)` clears `loginAttempts`, clears
  `locked` **and** sets `active = true`. Staff resetting a locked-out user's password therefore restores
  their access in one step — there is no separate unlock to remember.
- A **successful login** also resets the counter (`resetLoginAttempts`).






## Password Reset (Staff-Initiated)

> ⚠️ **There is NO self-service "forgot password".** No unauthenticated reset endpoint exists, and there is
> no `forgot-password.html` — `templates/auth/` holds only `login.html`, `multi-factor-auth.html` and
> `change-password.html`. A reset is **always started by staff**, on behalf of an identified user.

### Step 1: Staff Initiates the Reset

Two entry points, both authenticated, both identifying the user by **path variable** — never by an email in
a request body:

| Caller | Endpoint |
|---|---|
| Admin (back office users) | `POST /api/admin/user/{userId}/initiatePasswordReset` |
| Back office (client users) | `POST /api/back-office/client/{clientId}/user/{userId}/initiatePasswordReset` |

Both land on `UserService.initiatePasswordReset(userId, clientId)` → `sendPasswordResetNotification(user, false)`:

1. Resolve the user by id; 404 if absent.
2. Mint a `PasswordResetToken` with a **24-hour expiry** — `LocalDateTime.now().plusHours(24)`, **hardcoded**.
3. Persist it and publish `PASSWORD_RESET_REQUESTED`.
4. Email the user a reset link.

> ⚠️ **`serviceConfig.passwordResetTokenExpiry` (60) is DEAD CONFIG — it has zero readers.** Setting it
> changes nothing; the lifetime is the hardcoded 24 hours above.

**Email enumeration does not arise here.** The whole surface is authenticated and the user is named by id —
there is no unauthenticated endpoint whose response could reveal whether an address exists.

The same method also mails a **brand new user** their welcome link (`isNewUser = true`). That case belongs to
`USER_CREATED` and deliberately publishes no `PASSWORD_RESET_REQUESTED`.

**Email Content:**
```
Subject: Password Reset

Click the link below to reset your password:
{appBaseUrl}/auth/change-password/{token}

If this was a mistake, just ignore this email.
```






### Step 2: The User Sets a New Password

**View:** `GET /auth/change-password/{token}` → `templates/auth/change-password.html`
**Submit:** `POST /api/auth/change-password` with `{ "token": "...", "password": "..." }`

Opening the link **logs out** any current session first, then validates the token. An invalid or expired
token redirects to `/auth/login` with *"Invalid or expired password reset link."*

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
    userService.changeUserPassword(resetToken.getUserId(), password);   // RAW password — it encodes
    deleteToken(resetToken.getId());
    return "Request processed successfully";
}
```

> **A reset IS the unlock path.** `changeUserPassword` does more than swap the hash — it clears
> `loginAttempts`, clears `locked`, **and** sets `active = true`. Resetting a locked-out user's password
> therefore restores their access in one step; staff do not need to unlock them separately.

**Password Hashing:**
- Callers pass the **raw** password; `changeUserPassword` performs the single, centralised BCrypt step
  (strength 12). Storing a caller-supplied string verbatim would persist cleartext the moment one caller
  forgot to pre-encode.
- Publishes `PASSWORD_RESET_COMPLETED`, naming the user **explicitly** — this path has no security context
  (the user is not signed in), so the record cannot be derived from the thread.






## Self-Service Password Change

Authenticated users can change their password from their profile page without requiring a reset token.

### Endpoint

**Endpoint:** `POST /api/user/change-password`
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
3. Validate new password length (8-30 chars)
4. Ensure new password differs from current password
5. Hash new password with BCrypt and update database
6. Return success response (user remains logged in)

### Validation Rules

`ChangePasswordDto` carries **only** `@NotBlank` + `@Size(min = 8, max = 30)`:

- Current password must be correct
- New password must be 8-30 characters
- New password must differ from current password
- New password and confirm password must match

> ⚠️ **Complexity is NOT enforced server-side.** There is no uppercase / lowercase / number / special-character
> rule anywhere in `ChangePasswordDto` or the service — any 8-character string is accepted. Earlier versions of
> this document claimed otherwise; they were wrong. **Treat this as an open gap**, not a feature: whatever the
> UI hints at, the server will take `password`.

### Security Notes

- User session is preserved after password change (no logout required)
- Publishes `PASSWORD_CHANGED`
- Generic error messages prevent information disclosure

**Location:** `UserApiController` (`POST /api/user/change-password`),
`UserService.changePasswordForAuthenticatedUser()`






## Session Management

### Configuration

**Location:** `SecurityConfig.java`

```java
// Save the page the user was on BEFORE bouncing them to login, so they can be returned to it.
// A plain invalidSessionUrl/expiredUrl could not: HttpSessionRequestCache keeps the saved request
// IN the session, which those strategies destroy.
.requestCache(config -> config.requestCache(requestCache))
.sessionManagement(config -> config
    .invalidSessionStrategy(saveTargetThenRedirect("/auth/login?expired=invalid"))
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().newSession()      // SECURITY: prevents session attribute poisoning
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    // The ONLY place a concurrent-login eviction is knowable — the victim is still in hand here.
    .expiredSessionStrategy(event -> {
        recordConcurrentSessionTermination(event);                       // CONCURRENT_SESSION_TERMINATED
        saveTargetThenRedirect("/auth/login?expired=session")
                .onInvalidSessionDetected(event.getRequest(), event.getResponse());
    }))
```

**Properties:**
- **Invalid session:** custom `invalidSessionStrategy` → saves the target page, then `/auth/login?expired=invalid`
- **Expired session (concurrent login):** custom `expiredSessionStrategy` → records the eviction, saves the
  target page, then `/auth/login?expired=session`
- **Creation Policy:** `IF_REQUIRED`
- **Fixation Strategy:** **`newSession()`** — not `migrateSession()`
- **Max Sessions:** 1 (default, configurable)

> ⚠️ `saveTargetThenRedirect` calls `request.getSession(true)` and that is **not optional**. Spring's default
> `SimpleRedirectInvalidSessionStrategy` mints a fresh session before redirecting; a custom strategy that
> omits it lets the browser carry the dead session id into the redirect — so the login page is itself judged
> to have an invalid session and redirects again: **ERR_TOO_MANY_REDIRECTS**. `saveRequest` cannot create the
> session for us either, because the cache matcher deliberately excludes `/auth/**`.

> ⚠️ **AJAX callers get 401 JSON, never the 302.** An XHR follows a redirect silently, so its success
> callback would receive the login page's HTML and the reason-specific banner would never show. Every
> server-side bounce (`AjaxAwareAuthenticationEntryPoint`, both session strategies via
> `saveTargetThenRedirect`, and `SessionValidityInterceptor`'s account stop) detects
> `X-Requested-With: XMLHttpRequest` and answers `401` with `{"error":"Unauthorized","redirect":"<login URL>"}`.
> The frontend (`loginRedirectUrl()` in helper.js) navigates to that URL — falling back to
> `?error=unauth` when the body carries none. **The reason is asserted server-side ONLY**: the client
> cannot tell a timeout from a concurrent-login eviction, and a frontend that hardcodes
> `?expired=session` turns every 401 — including a plain sign-out in another tab — into a scary
> "your account was used on another device" warning.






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
    // Records LOGOUT while the principal is still in hand — Spring's own handler clears the context,
    // and the session-destroyed event cannot tell a sign-out from a timeout.
    .addLogoutHandler(auditLogoutHandler)
    .clearAuthentication(true)
    .invalidateHttpSession(true)
    .logoutSuccessUrl("/auth/login?logout=success")
    .deleteCookies("JSESSIONID", "remember-me"))
```

**Process:**
1. `AuditLogoutHandler` publishes `LOGOUT` — **first**, while the principal still exists
2. Clear authentication from security context
3. Invalidate HTTP session
4. Delete session cookies (the `remember-me` deletion is purely defensive — nothing ever sets one)
5. Redirect to login page with success message






## Login Page Messaging

`AuthController.login(...)` turns the query string into an explained message, and — importantly — into the
right **colour**. Not every message is a failure: a successful sign-out and an explained session bounce were
both rendering in error red.

| Query param | Message | Style |
|---|---|---|
| `?logout=success` | "You have been logged out successfully!" | success |
| `?expired=invalid` | "Session timed out. Sign in to pick up where you left off." | info |
| `?expired=session` | "Signed out — your account was used on another device." | **warning** |
| `?expired=account` | "Your account is no longer active. Please contact support for assistance." *(set by `SessionValidityInterceptor` when the account is deactivated/deleted)* | **warning** |
| `?error=unauth` | "Please sign in to access that page." | info |
| *(none — an `AuthenticationException` on the session)* | Bad credentials / active session detected / locked-or-inactive / generic | **danger** (a failed sign-in IS an error) |

`?expired=session` is a **security signal** — the same account, live, in two places — and is deliberately
louder than a timeout. Both bounces preserve the page the user was on, which is why the copy promises the
resume rather than merely reporting the failure.

Paths that set no message type (the flash-attribute redirects from MFA and the reset link) are genuine
errors and default to danger.




## Role-Based Access Control (RBAC)

Back office access is **permission-based, not role-name-based.** Every back office rule checks **one granular
authority** via `hasAnyAuthority(...)` — there is no `hasAnyRole("ADMIN", "BACK_OFFICE")`, and no implicit
`ROLE_` prefix. `ROLE_ADMIN` survives only as a hardcoded **break-glass bypass** on every rule.

### The two populations

| Population | How it is gated |
|---|---|
| **Client users** | `hasRole("CLIENT")` on `/accounts/**`, `/transactions/**`, `/transfer/**`, `/beneficiaries/**`, `/batch-payments/**`, `/service-request-batches/**`, `/payment/**`, `/profiles/**`, `/api/client/**`. Their finer-grained mandate is a set of `ROLE_CLIENT_*` **permissions**, checked in services / templates. |
| **Back office & admin staff** | One granular authority per rule (e.g. `TRANSFER_APPROVE`, `AUDIT_EXPORT`, `CORPORATE_USERS_MANAGE`), bundled into **9 seeded roles** (`domain/enums/SeededRole.java`): Teller, Teller Supervisor, Operations Officer, Operations Supervisor, International Banking Officer, International Banking Supervisor, System Support, System Support Supervisor, Auditor. Ops may edit a seeded role's permission set at runtime; seeding never overwrites. |

### URL-Based Authorization

**Configuration:** `SecurityConfig.java`. **Rule order matters — specific paths MUST precede their catch-alls**
(first match wins).

```java
.authorizeHttpRequests(authorize -> authorize
    .requestMatchers("/auth/**", "/api/auth/**", "/css/**", "/js/**",
                     "/img/**", "/svg/**", "/vendor/**").permitAll()

    // GET maps to the domain's _VIEW permission; mutations map to the matching act permission
    .requestMatchers(HttpMethod.GET, "/admin/users/**", "/api/admin/user/paginated")
        .hasAnyAuthority("ROLE_ADMIN", "USERS_VIEW")
    .requestMatchers("/api/admin/user/**")
        .hasAnyAuthority("ROLE_ADMIN", "USERS_MANAGE")

    // Taking a COPY away is a separate permission from reading on screen, so export precedes search
    .requestMatchers(HttpMethod.GET, "/api/admin/audit/export")
        .hasAnyAuthority("ROLE_ADMIN", "AUDIT_EXPORT")
    .requestMatchers(HttpMethod.GET, "/admin/audit/**", "/api/admin/audit/**")
        .hasAnyAuthority("ROLE_ADMIN", "AUDIT_VIEW")

    // ... one rule per domain: RTGS, telegraphic transfer, transfers, batches, ZIMRA,
    //     corporates (per-tab), approval tiers, profile access ...

    // Backstops: an UNMATCHED back office path still needs a back office _VIEW authority (every
    // role grants one) — this admits exactly the back office population and excludes clients.
    // The /admin backstop is narrower: an admin-section _VIEW, not the whole back office, so a
    // future unmatched admin endpoint is not reachable by (say) a teller.
    .requestMatchers("/back-office/**", "/api/back-office/**").hasAnyAuthority(backOfficeViewAuthorities())
    .requestMatchers("/admin/**", "/api/admin/**").hasAnyAuthority(adminViewAuthorities())

    .requestMatchers("/accounts/**", "/batch-payments/**", "/service-request-batches/**",
                     "/transactions/**", "/transfer/**", "/beneficiaries/**", "/payment/**",
                     "/profiles/**", "/api/client/**").hasRole("CLIENT")
    .anyRequest().authenticated())
```

Both backstop lists are **derived from the `SystemPermission` enum**, so a new domain is covered without
touching `SecurityConfig`.

> `/actuator/**` is deliberately **not** `permitAll` — if the actuator starter is ever added, `env` /
> `heapdump` / `loggers` must not be world-readable.






### Method-Level Security

**Annotation:** `@Secured` — enabled via `@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)`.
In practice it guards **client view controllers with a permission name**, not services with a role name:

```java
@Controller
@RequestMapping(path = "/transfer/")
@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")   // the permission, not a role
public class ClientTransferController { ... }
```

**Permission Checks:**
```java
// WebUtil.hasPermission() — reads the CURRENT principal's authorities, so a mandate re-issued by
// SessionValidityInterceptor is honoured on the very next request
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

**Enabled for ALL endpoints, with NO exemptions.**

```java
.csrf(csrf -> {}) // CSRF protection enabled for all endpoints
```

There is **no `ignoringRequestMatchers`** — not for `/api/session/keep-alive`, not for anything. Every
state-changing request, including every AJAX POST, must carry the token.

**Form Usage:**
```html
<input type="hidden" th:name="${_csrf.parameterName}" th:value="${_csrf.token}"/>
```






### 3. Session Fixation Protection

**Strategy:** **`newSession()`** — `.sessionFixation().newSession()`

**Behavior:**
- Creates a brand-new session on login
- **Carries NOTHING across** from the pre-login session

**Why `newSession()` and not `migrateSession()`:** `migrateSession` copies the pre-login session's attributes
into the authenticated one. The pre-login session is one an **attacker can reach and write to** — anyone can
hit the login page. Migrating hands whatever they planted into the session the app is about to *trust*: an
attacker-seeded attribute would arrive already sitting inside an authenticated session. `newSession()` starts
clean, so there is nothing to poison. (The cost is that no pre-login attribute survives — which is precisely
why the bounced-from page is kept in the **request cache**, not in a session attribute.)






### 4. Remember-Me — DOES NOT EXIST

There is **no remember-me**. Nothing in `src/main` configures it; no persistent login token is ever issued,
and no `remember-me` cookie is ever set.

```java
.deleteCookies("JSESSIONID", "remember-me")   // the ONLY reference — a defensive delete on logout
```

The delete is belt-and-braces: it clears a stale cookie if one ever existed (an old deployment, a proxy). Do
not read it as evidence of a feature. Sessions end when they end.






## Common Issues & Quirks

### Issue 1: Clear Token Logging (dev-only, double-gated)

**What it actually does today:**
```java
// TokenServiceImpl.generateAndSaveToken(...)
String clearToken = getRandomNumber(6);
authToken.setToken(bCryptPasswordEncoder.encode(clearToken));   // ONLY the BCrypt hash is stored

boolean isProdProfile = Arrays.asList(environment.getActiveProfiles()).contains("prod");
if (serviceConfig.isLogClearToken() && !isProdProfile) {
    log.info("[QA] Token generated: ... clearToken [{}]", clearToken);   // dev/UAT only
}
```

**The token is NEVER persisted in clear.** `AuthToken` has **no `clearToken` field** — its columns are
`token` (the BCrypt hash), `userId`, `actionId`, `reference`, `expiryDate`, `resendAttempts`,
`verifyAttempts`, `deliveryChannel`. The "stores in database" claim in older versions of this document was
simply false.

**Logging is DOUBLE-gated:** it needs the `logClearToken` flag **and** a non-`prod` active profile, so it
cannot fire in production even if someone flips the flag by mistake.

**Residual risk:** in dev/UAT the OTP does land in `online-banking-human.log` — which is the point (it lets
Playwright and manual QA complete 2FA without a real inbox). Keep the flag **off** outside dev, and treat
dev logs as containing secrets.






### Issue 2: Username Enumeration (MITIGATED)

**The timing leak is closed.** An unknown username still pays a **dummy BCrypt comparison**, so a missing
account costs the same as a wrong password:

```java
// UserService.loadUserByUsername(...)
if (user == null) {
    // SECURITY: dummy BCrypt comparison to prevent timing-based username enumeration
    bCryptPasswordEncoder.matches("dummy-password", DUMMY_PASSWORD_HASH);
    throw new UsernameNotFoundException(...);
}
```

`CredentialServiceImpl.incrementLoginAttempts` still returns early for an unknown username, but that is
**after** authentication has already failed — the normalising cost was paid upstream, so no timing signal
survives.

**Residual risk:** the login *message* still says *"Your account will be locked after 3 failed attempts"*
for bad credentials, which is generic. Watch that any future error copy stays generic — the mitigation is in
timing, and a chatty message would give away by text what the timing no longer gives away by clock.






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
  default-token-expiry: 10  # minutes — the 2FA OTP lifetime
  max-token-verification-attempts: 5
  max-token-resend-attempts: 5
  log-clear-token: false  # MUST be false outside dev (also hard-blocked on the prod profile)

console:
  auth:
    maxLoginAttempts: 3     # camelCase — bound via @Value, so kebab-case will NOT bind
```

### Keys that do NOT work

Deleted from this document because they have **zero readers** in the codebase — setting them changes nothing:

| Dead key | Why it looks real | What actually governs it |
|---|---|---|
| `service-config.auth-token-expiry` (15) | Field exists on `ServiceConfig` | Nothing reads it. The OTP lifetime is `default-token-expiry`. |
| `service-config.password-reset-token-expiry` (60) | Field exists on `ServiceConfig` | Nothing reads it. Reset-token expiry is **hardcoded to 24 hours** in `UserService.sendPasswordResetNotification`. |
| `console.security.password.reset-token-expiry` (60) | Looks like a Spring key | No such property is bound anywhere. |

> ⚠️ And note the binding trap on the one key that IS live: `console.auth.maxLoginAttempts` is read with
> `@Value`, which does **not** do relaxed binding. `console.auth.max-login-attempts` silently fails to bind
> and the default (3) stands.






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

**Test Password Reset (staff-initiated — there is no "Forgot Password" link):**
1. Sign in as admin or back office
2. Open the user and trigger **Reset password**
   (`POST /api/admin/user/{userId}/initiatePasswordReset`, or the back-office equivalent)
3. Check the user's email for the reset link (valid **24 hours**)
4. Click the link and enter a new password
5. Log in with the new password — note this also **unlocks and reactivates** the account






### API Testing

**Login Request:**
```bash
curl -X POST http://localhost:8080/auth/login \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "username=user@example.com&password=MyPassword123" \
  -c cookies.txt
```

**2FA Verification:** (note the path — `/api/multi-factor-auth`, **not** `/api/auth/…`)
```bash
curl -X POST http://localhost:8080/api/multi-factor-auth \
  -H "Content-Type: application/json" \
  -b cookies.txt \
  -d '{"actionId":"uuid","reference":"ABC123","token":"123456"}'
```

CSRF is enabled with **no exemptions**, so a real request must also carry the token.






## Audit Trail

Every authentication and session event is recorded in the append-only audit trail, published through
`AuditEventPublisher` (never `AuditLog` / `AuditLogRepository` directly). Back office reads it at
`/admin/audit`. Full guide: [docs/guides/audit-trail.md](../guides/audit-trail.md).

| Audit action | Published by | When |
|---|---|---|
| `LOGIN_SUCCESS` | `CustomAuthenticationSuccessHandler` | The password step passed. **Deliberately not** in the event listener — the pre-fixation session id would join to nothing. With 2FA on this is only *half* the login; `MFA_VALIDATED` completes the story. |
| `LOGIN_FAILED` | `AuthenticationEventListener` | Bad credentials — names the **attempted** username, which is the whole value of the record |
| `ACCOUNT_LOCKED` | `CredentialServiceImpl` | The **transition** into locked, exactly once (an already-locked account failing again is a `LOGIN_FAILED`) |
| `MFA_REQUESTED` / `MFA_VALIDATED` / `MFA_FAILED` | 2FA flow | OTP issued / accepted / rejected |
| `PASSWORD_CHANGED` | `UserService` | Self-service change by a signed-in user |
| `PASSWORD_RESET_REQUESTED` | `UserService` | Staff initiated a reset (not for a new-user welcome link) |
| `PASSWORD_RESET_COMPLETED` | `UserService.changeUserPassword` | The user set a new password from the link |
| `LOGOUT` | `AuditLogoutHandler` | Deliberate sign-out — recorded **before** the context is cleared, while the principal is still in hand |
| `SESSION_DESTROYED` | `AuthenticationEventListener` | A session ended (timeout or otherwise) — names the session's **own** user |
| `CONCURRENT_SESSION_TERMINATED` | `SecurityConfig.expiredSessionStrategy` | Someone was evicted because the account signed in elsewhere |
| `PROFILE_SWITCHED` | `ProfileSwitchServiceImpl` | A multi-profile user switched active profile |

**Why `LOGOUT` and `CONCURRENT_SESSION_TERMINATED` are recorded where they are:** a `SessionDestroyedEvent`
sees a dead session and cannot tell *why* it died — a deliberate sign-out, a timeout, and an eviction all look
identical by then. Each is captured at the only point where its cause is still knowable. A trail that renders
them the same hides exactly the one an investigator is looking for.

### Supporting Records

- `credentials` — `lastLogin` timestamp, `loginAttempts` count, `locked` flag
- `auth_tokens` — 2FA tokens, **BCrypt-hashed**, with expiry (no clear token is ever stored)
- `password_reset_tokens` — reset requests, 24-hour expiry
- Spring Security `SessionRegistry` — active sessions (drives the concurrent-session limit)

### Authentication Logs

```
INFO: john.doe@example.com (ACME Corp) successfully logged in from Chrome 120.0 - Windows 10 with IP: 192.168.1.100
INFO: Failed login attempt for user john.doe@example.com from Chrome 120.0 - Windows 10 with IP: 192.168.1.100 - Reason: Bad credentials
WARN: MFA is disabled for user John Doe (ACME Corp), skipping process for login from Chrome 120.0 with IP: 192.168.1.100
WARN: Account locked for user john.doe@example.com after 3 failed login attempts
```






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
- **[Multi-Profile Access](multi-profile-access-flow.md)** - Profile switching, and the other half of `SessionValidityInterceptor`
- **[Audit Trail](../guides/audit-trail.md)** - How authentication events are recorded, and the health dashboard
- **[Security Analysis](../guides/security-analysis.md)** - Comprehensive security assessment including authentication vulnerabilities
- **[Potential Issues](../guides/potential-issues.md)** - Known authentication and security issues
- **[API Endpoints](../guides/api-endpoints.md)** - Authentication API endpoints reference
