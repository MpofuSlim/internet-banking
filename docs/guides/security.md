# Security Implementation

**Last Updated:** July 2026

This document details the security mechanisms implemented in the Online Banking application.

**Note:** For security vulnerabilities and OWASP Top 10 assessment, see **[security-analysis.md](security-analysis.md)**.

## Table of Contents

- [Security Layers](#security-layers)
- [Layer 1: TLS/HTTPS](#layer-1-tlshttps)
- [Layer 2: Spring Security Filter Chain](#layer-2-spring-security-filter-chain)
- [Layer 3: Session-Based Authentication](#layer-3-session-based-authentication)
- [Layer 4: Two-Factor Authentication (2FA)](#layer-4-two-factor-authentication-2fa)
- [Layer 5: Role-Based Access Control (RBAC)](#layer-5-role-based-access-control-rbac)
- [Layer 6: Live Session Re-validation](#layer-6-live-session-re-validation)
- [Layer 7: Account Lockout & Failed Login Protection](#layer-7-account-lockout--failed-login-protection)
- [Layer 8: Input Validation](#layer-8-input-validation)
- [Layer 9: Audit Logging](#layer-9-audit-logging)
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
6. Live Session Re-validation (every authenticated request)
   ↓
7. Account Lockout & Failed Login Protection
   ↓
8. Input Validation
   ↓
9. Audit Logging
```





## Layer 1: TLS/HTTPS

**Requirement:** All production traffic must use HTTPS

**Configuration:** Handled by load balancer or reverse proxy (Nginx, AWS ALB)

**Spring Security Headers:**
**Location:** `SecurityConfig.java` (`.headers(...)` on the filter chain)

```java
.headers(headers -> headers
    .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
);
```

**Security Headers Applied:**
- `X-Frame-Options: SAMEORIGIN` - Prevents clickjacking
- `X-Content-Type-Options: nosniff` - Prevents MIME sniffing
- `X-XSS-Protection: 0` - Spring Security 6 emits `0` (**disabled**) by default, and that is deliberate: the
  legacy browser XSS auditor introduced its own vulnerabilities and every current browser has removed it.
  Do not "fix" this to `1; mode=block` — a CSP is the real answer.

**Missing Security Headers (Recommended):**
- `Strict-Transport-Security` (HSTS)
- `Content-Security-Policy` (CSP)





## Layer 2: Spring Security Filter Chain

**Configuration:** `SecurityConfig.java`

**Filter Chain Components:**
1. **CSRF Protection** - Cross-Site Request Forgery tokens
2. **Session Management** - Session creation, fixation protection, concurrent sessions
3. **Authentication Entry Point** — `AjaxAwareAuthenticationEntryPoint`. A browser navigation is redirected
   to `/auth/login?error=unauth`; an **AJAX** request (detected by `X-Requested-With` / `Accept`) gets a
   **JSON 401** instead, so a fetch never receives the login page's HTML as if it were data.
4. **Access Denied Handler** — `AccessDeniedHandlerImpl`. **Every 403 is audited** (`AuditAction.ACCESS_DENIED`
   via `AuditEventPublisher.publishDenied`, with the path and the denied authority) before the response is
   written. Like the entry point, it answers AJAX with JSON rather than a redirect.
5. **Form Login** - Processes login form submissions
6. **Logout Handler** — Spring's own handlers plus `AuditLogoutHandler`, which records `LOGOUT` **while the
   principal is still in hand**. The session-destroyed event cannot tell a deliberate sign-out from a timeout,
   so this is the only place the distinction can be captured.
7. **Request Cache** — a custom `RequestCache` bean saves the page the user was on before they are bounced to
   login, so they resume there afterwards.

**Security Configuration Overview:**
```java
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {
    // Configuration details...
}
```

Method security is *enabled*, but only three classes use it — see [Method vs URL security](#authorization-configuration).





## Layer 3: Session-Based Authentication

### Overview

Unlike stateless JWT authentication, this application uses **session-based authentication** with server-side session storage.

**Authentication Method:** Form-based login with username and password

**Session Storage:** Server-side (in-memory or database-backed via Spring Session + Hazelcast if configured)

**Session Cookie:** `JSESSIONID` (HTTP-only, secure in production)





### Login Process

**Location:** `SecurityConfig.java` (`.formLogin(...)`)

**Login Endpoint:** `POST /auth/login` (the page itself is `GET /auth/login`, template `auth/login.html`)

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

**Location:** `SecurityConfig.daoAuthenticationProvider()`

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

**Configuration:** `SecurityConfig.bCryptPasswordEncoder()`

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

**Configuration:** `SecurityConfig.java` (`.sessionManagement(...)`)

```java
.requestCache(config -> config.requestCache(requestCache))
.sessionManagement(config -> config
    .invalidSessionStrategy(saveTargetThenRedirect(LOGIN_INVALID_URL))
    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
    .sessionFixation().newSession() // SECURITY: Use newSession() to prevent session attribute poisoning
    .maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
    .sessionRegistry(sessionRegistry())
    .expiredSessionStrategy(event -> {
        recordConcurrentSessionTermination(event);   // audits CONCURRENT_SESSION_TERMINATED
        saveTargetThenRedirect(LOGIN_EXPIRED_URL)
                .onInvalidSessionDetected(event.getRequest(), event.getResponse());
    }))
```

**Key Settings:**

| Setting | Value | Purpose |
|---------|-------|---------|
| `sessionCreationPolicy` | `IF_REQUIRED` | Create session only when needed |
| `sessionFixation` | `newSession` | Maximum session fixation protection (changed from migrateSession in January 2026) |
| `maximumSessions` | Configurable (default: 1) | Concurrent session limit per user |
| `invalidSessionStrategy` | → `/auth/login?expired=invalid` | Dead session. **Not** `invalidSessionUrl` |
| `expiredSessionStrategy` | → `/auth/login?expired=session` | Evicted by a concurrent login. **Not** `expiredUrl` |

**Why strategies and not URLs.** Both bounces first **save the page the user was on** into the request cache,
so that after signing back in they resume where they were. Spring's `HttpSessionRequestCache` keeps the saved
request *in the session*, so a plain `invalidSessionUrl` / `expiredUrl` redirect would destroy it along with
the session. The strategy also calls `request.getSession(true)`: without a fresh session the browser carries
the dead session id into the redirect, the login page is itself judged invalid, and you get
`ERR_TOO_MANY_REDIRECTS`.

**AJAX callers get 401 JSON, not the 302.** `saveTargetThenRedirect` (like `AjaxAwareAuthenticationEntryPoint`
and `SessionValidityInterceptor`) detects `X-Requested-With: XMLHttpRequest` and answers `401` with
`{"error":"Unauthorized","redirect":"<login URL>"}` — an XHR follows a 302 silently, so a redirect would hand
its success callback the login page's HTML. The frontend's `loginRedirectUrl()` (helper.js) navigates to the
URL the body names, falling back to `?error=unauth`. The **reason** for the bounce is asserted server-side
only — the client cannot tell a timeout from a concurrent-login eviction, so it must never hardcode
`?expired=session`.

**Concurrent-login eviction is audited.** `expiredSessionStrategy` is the **only** place the eviction is
knowable — the session-destroyed listener sees a dead session and cannot say why it died, while here the
victim is still in hand. It publishes `AuditAction.CONCURRENT_SESSION_TERMINATED` naming the user and the
session taken from them. "You were signed out because your account was used on another device" is a security
signal; an ordinary timeout is not, and a trail that renders them identically hides the one an investigator
is looking for.

**Session Timeout:**
```yaml
server:
  servlet:
    session:
      timeout: 30m  # 30 minutes
```

**Location:** `application.yaml` (externalized via config server)





### Session Registry

**Location:** `SecurityConfig.sessionRegistry()`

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

**Location:** `SecurityConfig.httpSessionEventPublisher()`

**Function:** Publishes session lifecycle events to session registry





### Logout

**Configuration:** `SecurityConfig.java` (`.logout(...)`)

```java
.logout(config -> config
    .logoutUrl("/auth/logout")
    // Records LOGOUT while the principal is still in hand — Spring's own handler clears
    // the context, and the session-destroyed event cannot tell a sign-out from a timeout.
    .addLogoutHandler(auditLogoutHandler)
    .clearAuthentication(true)
    .invalidateHttpSession(true)
    .logoutSuccessUrl("/auth/login?logout=success")
    .deleteCookies("JSESSIONID", "remember-me"))
```

**Logout Process:**
1. User clicks logout
2. `AuditLogoutHandler` records the `LOGOUT` audit event — **first**, while the principal still exists
3. Session invalidated
4. Authentication cleared
5. Cookies deleted
6. Redirect to login page

**Endpoint:** `POST /auth/logout` (`AuthController` is mapped at `/auth`)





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
model) and the permissions of every assigned role (back office model).

⚠️ **They are NOT frozen at login.** Spring's session authentication builds the principal once and never
looks again — so this application re-validates every authenticated request against the database and re-issues
the principal when the mandate has changed. **A revoked permission bites on the very next request, not at the
next sign-in.** See [Layer 6](#layer-6-live-session-re-validation) — it is the load-bearing detail of this
whole layer.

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

Withdrawing a link bites immediately: `SessionValidityInterceptor` (Layer 6) sees the withdrawn access on the
next request and returns the session to the user's **own** profile — as well as blocking further switches and
cross-company reads. See [Multi-Profile Access flow](../flows/multi-profile-access-flow.md).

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

**Nine** roles are seeded at startup by `SeededRole` (insert-once by name; permission sets remain editable at
runtime, names are locked):

| Role | Grants |
|---|---|
| Teller | Corporates list, transfers + batches (view/capture), RTGS view, ZIMRA view + process |
| Teller Supervisor | Teller **+** `TRANSFER_APPROVE`, `RTGS_APPROVE`, `BATCH_APPROVE` |
| Operations Officer | As Teller, minus ZIMRA |
| Operations Supervisor | Operations Officer **+** the three approve permissions |
| International Banking Officer | `TELEGRAPHIC_TRANSFER_VIEW` + `_PROCESS` |
| International Banking Supervisor | IB Officer **+** `TELEGRAPHIC_TRANSFER_APPROVE` |
| System Support | Every back office `_VIEW` **+** corporate user/detail/account management, back office user management, ZIMRA process, profile-access management |
| System Support Supervisor | System Support **+** system settings, approval tiers, roles, departments |
| Auditor | Every back office `_VIEW`, read-only, nothing else |

Note `AUDIT_EXPORT` does not end in `_VIEW`, so **no seeded role holds it** — not even Auditor. Only
`ROLE_ADMIN` can export the trail until a custom role grants it.

The same is true, on purpose, of the bank's own ZIMRA tax pair: **`ZIMRA_TAX_PAY_INITIATE`** (register the
bank's tax accounts, capture its tax payments) and **`ZIMRA_TAX_PAY_APPROVE`** (approve or reject them).
Finance staff hold them through a custom role, per person, and never both. They are separate from
`ZIMRA_VIEW` / `ZIMRA_PROCESS` (front-counter lookups, held by tellers) and from `TRANSFER_*`: a bank tax
payment is queued as `Action.BANK_TAX_PAYMENT`, so the transfer pair reaches neither half of it. Three
layers enforce this and each is tested: the URL rules (`/back-office/zimra/registration`, `/back-office/zimra/domestic` and `/api/back-office/zimra/**`, matched ABOVE the front counter's `/back-office/zimra/**` rule; the tax pair also opens
the shared Transactions history, its paginated read and the one detail page `/back-office/transactions/{id}`,
and nothing else of the transfer tree — the read returns a viewer only the kinds of row their permissions
cover, and the detail page answers not-found for any other kind. `BackOfficeTransactionKind` holds each
kind's view / initiate / approve permissions and is THE place a new back-office transaction type is added),
the services
(`ZimraRegistrationServiceImpl.eligibilityRefusal`, `TransactionServiceImpl.initiate` / `cancelTransaction`)
and the approval engine. ⚠️ Nothing in the system proves an account belongs to the bank: the finance user
who registers an account sees the holder name core banking returns and confirms it alone. The control is
the second person on every payment, who sees the source account on the payment page.

They replace the retired `ROLE_BACK_OFFICE_*` bundles, which survive in `SystemPermission` as
`PermissionScope.LEGACY` values so that pre-migration database rows still resolve — **nothing checks them**.
An idempotent startup hook (`AppConfig.migrateLegacyBackOfficeUsers`) converts users still holding a legacy
permission row into the seeded role whose `legacyBundle` matches.

Full per-role breakdown: [role-access-matrix.md](role-access-matrix.md).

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

**SecurityConfig is the single source of truth.** Method security is enabled —

```java
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
```

— but **only three classes in the whole of `src/main` use it**: `ClientTransferController` and
`ClientPaymentController`, both carrying a class-level `@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")` on the
transfer/payment **capture pages**, and `ClientZimraApiController` (the corporate's own ZIMRA registration API,
the one API controller with method security — a non-initiator gets 403 there, where its page
`ClientZimraController` deliberately has NO `@Secured` and redirects them home instead). Do not read a
"required permission" into a controller from its name — read the URL rule.

### URL-Based Authorization

**Location:** `SecurityConfig.java` (locked by `SecurityConfigCoverageTest`)

Every back office rule checks ONE granular authority plus the `ROLE_ADMIN` bypass;
GET maps to the domain's `_VIEW` permission, mutations to the matching act
permission. Rule order is significant — specific paths precede their catch-alls
(e.g. `AUDIT_EXPORT` must precede the `AUDIT_VIEW` search rule, or an on-screen
reader could walk out with the file).

```java
// shape of every back office rule
.requestMatchers(HttpMethod.GET, "/back-office/batch-payments/**", "/api/back-office/batch/**")
    .hasAnyAuthority("ROLE_ADMIN", "BATCH_VIEW")
.requestMatchers(HttpMethod.POST, "/api/back-office/batch/approve", ...)
    .hasAnyAuthority("ROLE_ADMIN", "BATCH_APPROVE")
```

**Two backstops, not one:**

- `/back-office/**` + `/api/back-office/**` → any back office `_VIEW` authority (`backOfficeViewAuthorities()`,
  built from the enum, so new domains are covered automatically). Every back office role grants at least one,
  so this admits exactly the back office population and excludes client users.
- `/admin/**` + `/api/admin/**` → a `_VIEW` from the **admin-section domains only** (`adminViewAuthorities()`:
  Back office users, Roles, Departments, System settings). Deliberately tighter — a future unmatched `/admin`
  endpoint must not become reachable by every back office `_VIEW` holder (a Teller, say).

**Client authorization is coarse.** One rule covers the entire client surface:

```java
.requestMatchers("/accounts/**", "/batch-payments/**", "/service-request-batches/**", "/transactions/**",
        "/transfer/**", "/beneficiaries/**", "/payment/**", "/profiles/**", "/api/client/**")
    .hasRole("CLIENT")
```

So **every `/api/client/**` endpoint requires only `ROLE_CLIENT`.** The finer client permissions
(`ROLE_CLIENT_INITIATE_TRANSACTION`, `ROLE_CLIENT_APPROVE_TRANSACTION`) gate the **sidebar links** and the two
`@Secured` capture pages; they are **not** enforced at the client API layer. Maker-checker itself is enforced
inside the approval workflow (`AuthorizationService` — a self-approval is refused, an approver must hold the
mandate), not by an HTTP rule. Treat the client API as authenticated-client-scoped, and put any
permission-level check where the business decision is actually made.

The full rule table, in evaluation order, lives in [role-access-matrix.md](role-access-matrix.md).





### Whitelisted Endpoints (No Auth Required)

**Public matchers (exactly these):**

```java
.requestMatchers("/auth/**", "/api/auth/**", "/css/**", "/js/**",
        "/img/**", "/svg/**", "/vendor/**")
    .permitAll()
```

- `/auth/**` — the whole `AuthController` surface: `GET /auth/login`, `GET /auth/change-password/{token}`
  (password-reset landing), `GET /auth/multi-factor-auth`, `GET /auth/resume`, plus the `POST /auth/login`
  and `POST /auth/logout` processing URLs. **There are no `/auth/forgot-password` or `/auth/reset-password`
  routes** — a reset is initiated by an admin (`POST /api/admin/user/{userId}/initiatePasswordReset`) and
  completed by the user through the emailed `/auth/change-password/{token}` link.
- `/api/auth/**` — `POST /api/auth/change-password` (token-based password change).
- Static resources: `/css/**`, `/js/**`, `/img/**`, `/svg/**`, `/vendor/**`.

**📝 Note on `/actuator/**` — it is deliberately NOT permitted, and the starter is not on the classpath.**
`spring-boot-starter-actuator` does not appear in `pom.xml`, so there are no actuator endpoints to expose.
`SecurityConfig` additionally carries an explicit comment keeping `/actuator/**` out of the `permitAll` list,
so that adding the starter later cannot silently make `env` / `heapdump` / `loggers` world-readable — an
unmatched `/actuator` path falls through to `anyRequest().authenticated()`. If probes are needed, permit
**only** `health` and `info` and leave the rest authenticated.

*(Earlier revisions of this document described actuator as a permitAll security risk. That was never true of
this codebase — the finding was fictional and has been removed rather than carried forward.)*





## Layer 6: Live Session Re-validation

**The most important thing to know about authorisation here.** Session-based authentication builds the
principal **once**, at login, and never consults the database again. Left alone, every revocation is only a
promise:

- Deactivate or delete a user and their session keeps working — they carry on moving money until they happen
  to log out, while the back office screen says INACTIVE.
- Strip a user's `APPROVE_TRANSACTION` and they keep approving all day, because the authorities were baked
  into the principal at sign-in.
- Suspend someone's access to another company while they are switched into it, and their principal keeps that
  company's `participantId` and its authorities.

All three are one defect wearing different clothes: **an authority that was withdrawn but still works.** A
revocation that only takes effect at logout is not a revocation.

**`SessionValidityInterceptor` re-validates EVERY authenticated request against the database.** The response
is graduated, because these are not the same event:

| What changed | What happens on the very next request |
|---|---|
| Account **deleted or deactivated** | The **session ENDS** — `SecurityContextLogoutHandler`, then a redirect to `/auth/login?expired=account`. It is the emergency stop, and it must stop things. |
| **Mandate changed** (permission or role granted/revoked) | The principal is quietly **re-issued**. The user stays signed in and keeps working; they simply now hold exactly the authority they are supposed to. **A revoked permission bites on the NEXT REQUEST — not at next sign-in.** |
| **Profile access withdrawn** while switched into that company | The session is **returned to the user's own profile** — somewhere they are always entitled to be. (With multi-profile off there is no switcher to get home with, so leaving them there would strand them.) |

**Cost:** one indexed primary-key read per authenticated request. Permissions and roles are EAGER, so
re-deriving the mandate comes back free on that same read.

**Location:** `security/interceptor/SessionValidityInterceptor.java`, registered in `WebConfig`. The
re-validation itself is `ProfileSwitchService.revalidateSession()`, returning a `SessionStatus`.

⚠️ This is an **app-wide** behaviour, shipped alongside multi-profile access — it applies to every user,
including single-company clients and back office staff who have never seen a profile switcher.




## Layer 7: Account Lockout & Failed Login Protection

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
4. Account locked when counter reaches max attempts — the transition into locked is logged and audited
   **once** (an already-locked account failing again is not a new event)

**Database Fields:** `credential.login_attempts` (the counter) and `credential.locked` (the boolean).
There is no `failed_login_attempts` column, and no lock-expiry timestamp — because there is no expiry.





### Account Lockout

**Locked Account Behavior:**
- User cannot log in even with correct password
- Login page displays "Account locked" message
- User must contact an administrator

**⚠️ The lock is PERMANENT — there is no timed auto-unlock.** No lockout duration is configured and nothing
sweeps locked credentials. The **only** way out is an administrator calling
`CredentialService.unlockCredential(...)` from the back office, which clears `locked`, resets the attempt
counter, and audits who unlocked whom.

That is a deliberate trade (a bank, three attempts), but it has an operational cost: a locked-out user is
blocked until a human unlocks them. Do not tell users to "wait 30 minutes and try again" — there is no such
path, and they will simply wait.

**Location:** `CredentialServiceImpl.java` (`unlockCredential`, and the failure handler that sets `locked`),
`Credential` entity.





## Layer 8: Input Validation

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

**Configuration:** `SecurityConfig.java`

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





## Layer 9: Audit Logging

The audit trail is a real subsystem, not a logging convention. **Full reference:
[audit-trail.md](audit-trail.md)** — this section covers only the security-relevant surface.

### The one rule

Publish through **`AuditEventPublisher`**. NEVER touch `AuditLog` or `AuditLogRepository` directly — the
publisher captures the user / IP / session / user-agent from the calling thread, routes the write, swallows
its own failures (audit must never break a business flow) and honours the `AUDIT_ENABLED` kill switch.

### Where security events are recorded

| Event | Recorded by |
|---|---|
| Login success / failure | the authentication event listener (`security/listener/`) |
| Logout | `AuditLogoutHandler` — **before** Spring clears the principal, since the session-destroyed event cannot tell a sign-out from a timeout |
| Concurrent-session eviction (`CONCURRENT_SESSION_TERMINATED`) | `SecurityConfig.expiredSessionStrategy` — the only point at which the victim is still in hand |
| **Every 403** (`ACCESS_DENIED`) | `AccessDeniedHandlerImpl`, with the path and the denied authority |
| Account lock / unlock | `CredentialServiceImpl` |
| Approvals (approve / verify / reject) | **`ApprovalDelegator`, centrally.** A service must NEVER publish its own approve/reject — it would be double-recorded. New approvable actions are mapped in `audit/ApprovalAuditActions.java`; `ApprovalAuditActionsTest` fails the build if a mapping is missing |
| Profile switch (`PROFILE_SWITCHED`), grant / suspend / revoke | the multi-profile services |
| Everything else (initiated / cancelled / completed / failed) | the owning service, on the caller's thread |





### Database Audit Trail

**One table: `audit_logs`** — append-only and **monthly-partitioned**. (There is no `user_login_history` or
`transaction_log`; earlier revisions of this document listed tables that do not exist. `queued_action` is the
approval-workflow table, not an audit table.)

Each record carries the action, its category and result, the actor (user id, username, full name), the active
participant, the resource type + id, the IP address, session id, user agent, and a `details` payload.

`AuditSanitizer` masks that payload on the way in: credentials (`password`, `token`, `otp`, …) are dropped
entirely; identifiers (`account`, `pan`, `msisdn`, …) keep only their last four characters. A file-based
fallback catches writes that cannot reach the database.

⚠️ **Every failure mode of an audit trail is silent.** That is why `/admin/audit/dashboard` exists —
recording on/off, last record written, fallback backlog, partition runway — so that "the trail stopped" looks
different from "a quiet day". Reading the trail needs `AUDIT_VIEW`; **exporting** it needs the separate
`AUDIT_EXPORT`, held by **no seeded role** — only `ROLE_ADMIN`.

Two rules that are load-bearing — do not "tidy" them away:

1. **Publish on the CALLER's thread**, never inside the async listener — the user / IP / session live in
   thread-locals that no longer exist on the `ob-audit-*` threads.
2. **Publish a FAILURE *before* the throw that rolls the transaction back.** A `SUCCESS` waits for the commit
   (a change undone by a rollback must not be recorded as though it happened); a `FAILURE` / `DENIED` is
   written immediately, precisely because the rollback is coming.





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

**Configured in:** `SecurityConfig.java` (`.headers(...)`)

| Header | Status | Purpose |
|--------|--------|---------|
| `X-Frame-Options` | ✓ Configured | `SAMEORIGIN` - Prevents clickjacking |
| `X-Content-Type-Options` | ✓ Default | `nosniff` - Prevents MIME sniffing |
| `X-XSS-Protection` | ✓ Default `0` | Spring Security 6 **disables** the legacy XSS auditor on purpose — it caused vulnerabilities of its own and no current browser ships it. Not a gap; do not "restore" `1; mode=block` |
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
- **[role-access-matrix.md](role-access-matrix.md)** - Every URL guard, sidebar guard and seeded role, in rule order
- **[audit-trail.md](audit-trail.md)** - The audit subsystem in full
- **[configuration.md](configuration.md)** - Security configuration details
- **[authentication-flow.md](../flows/authentication-flow.md)** - Detailed authentication flow
- **[multi-profile-access-flow.md](../flows/multi-profile-access-flow.md)** - Per-company mandates and session re-issue
- **[potential-issues.md](potential-issues.md)** - Known security issues and workarounds
