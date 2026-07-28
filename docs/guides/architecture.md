# System Architecture

**Last Updated:** July 2026

This document describes the overall architecture of the InnBucks Online Banking application and its role in the corporate banking ecosystem.

## Table of Contents

- [High-Level Architecture](#high-level-architecture)
- [Layered Architecture (Within Application)](#layered-architecture-within-application)
- [Request Flow](#request-flow)
- [Design Patterns Used](#design-patterns-used)
- [Deployment Architecture](#deployment-architecture)
- [Caching Architecture](#caching-architecture)
- [Database Architecture](#database-architecture)
- [Security Architecture](#security-architecture)
- [Integration Architecture](#integration-architecture)
- [Data Flow Architecture](#data-flow-architecture)
- [Technology Stack Architecture](#technology-stack-architecture)
- [Scalability Considerations](#scalability-considerations)
- [Monitoring & Observability](#monitoring--observability)
- [Resilience Patterns](#resilience-patterns)
- [Deployment Checklist](#deployment-checklist)
- [Future Architecture Enhancements](#future-architecture-enhancements)
- [Related Documentation](#related-documentation)





## High-Level Architecture

```
┌─────────────────┐
│  Web Browser    │
│  (Corporate     │
│   Clients)      │
└────────┬────────┘
         │
         ↓
┌────────────────────────────┐
│  Online Banking App        │
│  (You are here)            │
│  - Session Auth + 2FA      │
│  - Transaction Initiation  │
│  - Approval Workflow       │
│  - Batch Processing        │
│  - Reporting               │
└────────┬───────────────────┘
         │
         ↓
┌────────────────────────────┐
│  Backend Services (Core)   │
│  ┌──────────────────────┐  │
│  │ AuthProfileInterface │  │
│  │ BankersRealm         │  │
│  │ Veengu               │  │
│  │ Messenger Service    │  │
│  └──────────────────────┘  │
└────────┬───────────────────┘
         │
         ↓
┌────────────────────────────┐
│  External Systems          │
│  - Core Banking            │
│  - RTGS Gateway            │
│  - SWIFT Network           │
│  - Wallet System           │
└────────────────────────────┘
```





## Layered Architecture (Within Application)

### Layer 1: Presentation Layer (Web)

**Technology:** Thymeleaf server-side rendering + Spring MVC

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/`

**Responsibility:**
- Receive HTTP requests from web browser
- Render HTML pages with Thymeleaf templates
- Handle form submissions
- Validate user input
- Session management
- Return views or redirect responses

**~67 Controller Classes**, split by transport and then by audience:

```
controller/
├── api/          REST — returns ResponseEntity (consumed by the page's JS)
│   ├── admin/        e.g. AdminUserApiController, AdminDepartmentApiController
│   ├── backoffice/   e.g. BackOfficeTransactionApiController
│   └── client/       e.g. ClientTransactionApiController, ClientBatchApiController
└── view/         Thymeleaf — returns a template name
    ├── admin/
    ├── backoffice/
    └── client/       e.g. ClientTransferController, ClientTransactionController
```

**Pattern:** MVC with server-side rendering. Controllers are **thin — routing only**; all logic lives
in services.

**Templates Location:** `src/main/resources/templates/`

**Static Resources:** `src/main/resources/static/` (CSS, JS, images)





### Layer 2: Business Logic Layer (Services)

**Location:** `src/main/java/zw/co/innbucks/online/banking/service/`

**Responsibility:**
- Business logic and orchestration
- Transaction processing and validation
- Approval workflow management
- 2FA token generation and validation
- Email/SMS notifications
- Batch processing logic
- Report generation
- Integration with backend services

**30+ Service Classes:**
- **TransactionService** - Core transaction processing
- **BatchService** - Batch payment processing
- **AuthorizationService** - Approval workflow logic
- **SecurityService** - 2FA and authentication
- **TokenService** - 2FA token management
- **NotificationService** - Email and SMS delivery
- **UserService** - User management
- **ParticipantService** - Client organization management
- **ActionService** - QueuedAction management
- **SafTransactionService** - Store-and-Forward reversals
- **FileExportService** - PDF/CSV generation
- **CacheService** - Caching operations
- **AuthProfileService** - Bank and exchange rate data
- etc.

**Pattern:** Service layer pattern with interfaces and implementations





### Layer 3: Data Access Layer (Repositories)

**Location:** `src/main/java/zw/co/innbucks/online/banking/repository/`

**Technology:** Spring Data JPA

**Responsibility:**
- Database queries and persistence
- CRUD operations
- Custom query methods
- Transaction management

**25+ Repository Interfaces:**
- **TransactionRepository** - Transaction entities
- **QueuedActionRepository** - Approval workflow
- **BatchRepository** - Batch payment entities
- **UserRepository** - User accounts
- **CredentialRepository** - Authentication data
- **PermissionRepository** - RBAC permissions
- **ParticipantRepository** - Client organizations
- **AuthTokenRepository** - 2FA tokens
- **ClientAccountRepository** - Linked bank accounts
- etc.

**Pattern:** Repository pattern via Spring Data JPA





### Layer 4: Domain Model (Entities & DTOs)

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/`

**Entities (JPA):** `domain/model/` (~30 entities)
- **User** - User accounts; **Credential** - login credentials
- **Permission** / **Role** - the mandate (roles are back-office only)
- **UserProfileAccess** - one login reaching several companies
- **Participant** - client organizations; **Group** - back office departments (`participant_groups`)
- **Transaction** - individual transactions (a batch child is a plain `transactions` row carrying `batchId`)
- **Batch** - batch payment containers
- **QueuedAction** / **QueuedActionEvent** - approval workflow items and decisions
- **ApprovalTier** / **ApprovalTierLimit** - TIERED approval configuration
- **AuthToken** - 2FA verification tokens
- **ClientAccount** - linked bank accounts; **Beneficiary** - saved payees
- **StandingOrder**, **ServiceRequest**, **TelegraphicTransferRequest**, **Attachment**
- **SystemSetting** - runtime feature flags; **AuditLog** - append-only audit trail

**Full catalogue:** [data-model.md](data-model.md)

**DTOs:** `domain/dto/`
- Request DTOs for form submissions
- Response DTOs for API responses
- Integration DTOs for backend services (from core library)

**Enums:** `domain/enums/`
- TranType, TranStatus, AuthType, Action, ApprovalStatus, etc.

**Pattern:** Domain-driven design with rich domain model





### Cross-Cutting Concerns

**Security:** `security/`
- `SecurityConfig` - Spring Security 6 configuration
- `security/handlers/` - authentication success/failure, 403 handling
- `security/listener/` - authentication event listener
- `security/interceptor/`:
  - **`SessionValidityInterceptor`** - re-validates **every** authenticated request against the
    database (one indexed read; permissions/roles are EAGER, so the mandate is free). A deactivated
    or deleted user's session **ends**; a changed mandate **re-issues the principal** so a revoked
    permission bites on the **next request**, not at next sign-in; withdrawn profile access returns
    the session to the user's own profile. Session auth otherwise builds the principal once at login
    and never looks again — without this, every revocation is a promise that only comes true when the
    person happens to log out.
  - `MultiFactorAuthInterceptor` - forces 2FA completion before any other page
  - `TermsAcceptanceInterceptor` - forces terms acceptance
  - `LoginRedirectInterceptor` - keeps authenticated users off the login page

**Configuration:** `config/`
- `AppConfig` - component scanning, async, initial data seeding
- `ServiceConfig` - externalized `serviceConfig.*` properties
- `SecurityConfig`, `WebConfig` (MVC + interceptor registration), `SchedulerConfig`
- `CacheConfig` - Hazelcast + Actuator cache metrics
- `AuditConfig` - audit executor, fallback file, kill switch
- `AttachmentsConfig` - document storage
- `FeignClientConfig` - shared Feign error decoding / interceptors
- `RequestCacheConfig` - saved-request handling for resume-after-login
- **`EnumCheckConstraintReconciler`** - rebuilds every enum `CHECK` constraint from its enum on each
  boot. This is why adding an enum value needs **no deploy SQL** (`ddl-auto=update` writes a CHECK
  once and never updates it).

**Scheduled Jobs:** `jobs/`
- **TransactionProcessor** - pending batch entries, bulk-debit baskets, SAF reversals, RTGS
  Trustlink notifications, ZIPIT reconciliation
- **StandingOrderProcessor** - emits due recurring payments
- **TokenProcessor** - removes expired 2FA tokens
- **ReportsProcessor** - scheduled report generation and distribution
- **AuditFallbackRetryJob** - replays audit records that fell back to file
- **AuditPartitionManagementJob** - creates next month's `audit_logs` partition
- **AttachmentSessionCleanupJob** - discards unbound upload sessions

**Audit trail:** `audit/`
- `AuditEventPublisher` - the ONLY way to write a record; captures user/IP/session on the caller's
  thread, honours the `AUDIT_ENABLED` kill switch, swallows its own failures
- `AuditEventListener` - async writer, with a file fallback
- `ApprovalAuditActions` - maps each approvable `Action` to its audit actions; approvals are audited
  **centrally** in `ApprovalDelegator`, never from a service
- `AuditSanitizer` - drops credentials, masks identifiers to their last four characters

**Exception Handling:**
- `GlobalControllerAdvice` - Centralized error handling
- Custom exception classes

**Utilities:**
- `WebUtil` - Web helper methods
- `ServiceUtils` - Business logic helpers
- Mappers - DTO/Entity conversion

**See Also:** [scheduled-jobs.md](scheduled-jobs.md) · [audit-trail.md](audit-trail.md)





## Request Flow

### Typical User Request Journey

```
1. User submits form in browser
   ↓
2. HTTP POST/GET request to controller
   ↓
3. Spring Security Filter Chain
   ↓
4. Session validation (check if authenticated)
   ↓
5. CSRF token validation (for POST requests)
   ↓
6. Controller method invoked
   ↓
7. Request validation (Bean Validation)
   ↓
8. Service layer (business logic)
   ↓
9. Check authorization type (SIMPLE, BASIC, EXTENDED, TIERED)
   ↓
10a. If approval required:
     → Create QueuedAction
     → Send notification to approvers
     → Return "pending approval" view

10b. If no approval required:
     → Call backend service (BankersRealm, Veengu)
     → Process transaction
     → Update database
     → Send confirmation email
     → Return success view
   ↓
11. Thymeleaf renders HTML view
    ↓
12. Browser displays page to user
```





### Approval Workflow Request Flow

```
1. Maker initiates transaction
   ↓
2. TransactionService creates Transaction (PENDING)
   ↓
3. AuthorizationService creates QueuedAction
   ↓
4. Notification sent to Verifier/Approver
   ↓
5. Verifier/Approver logs in
   ↓
6. Views pending approvals
   ↓
7. Requests 2FA token
   ↓
8. TokenService generates token, sends via email/SMS
   ↓
9. Approver enters token
   ↓
10. TokenService validates token
    ↓
11. If valid: AuthorizationService approves QueuedAction
    ↓
12. If BASIC (one-level): Transaction posted to backend
    If EXTENDED (two-level): Wait for second approval
    If TIERED: Wait until the required tier's quorum of approvers is met
    ↓
13. Backend service processes transaction
    ↓
14. Transaction status updated
    ↓
15. Notification sent to Maker
```

**See Also:** [approval-workflow.md](../flows/approval-workflow.md) for detailed flow





## Design Patterns Used

### 1. Model-View-Controller (MVC)

**Implementation:** Spring MVC + Thymeleaf

- **Model:** Domain entities and DTOs
- **View:** Thymeleaf templates
- **Controller:** Spring MVC controllers

**Benefits:**
- Clear separation of concerns
- Testable business logic
- Reusable templates





### 2. Service Layer Pattern

Business logic encapsulated in service classes:
- Controllers are thin (routing and view logic only)
- Services contain business rules
- Services are reusable and testable

**Example:**
```java
@Controller
public class TransactionController {
    @Autowired
    private TransactionService transactionService;

    @PostMapping("/transfer")
    public String initiateTransfer(@Valid TransferRequest request) {
        transactionService.processTransfer(request);
        return "redirect:/transactions";
    }
}
```





### 3. Repository Pattern

**Implementation:** Spring Data JPA

Data access abstraction:
- Repositories hide database complexity
- Query methods follow naming conventions
- Custom queries via @Query annotation

**Example:**
```java
public interface TransactionRepository extends JpaRepository<Transaction, String> {
    List<Transaction> findByParticipantIdAndStatusOrderByCreatedDesc(
        String participantId, TranStatus status);
}
```





### 4. Strategy Pattern

**Approval Workflow Strategies:**
- SIMPLE - No approval (direct posting)
- BASIC - Single approval (Maker-Checker)
- EXTENDED - Dual approval (Maker-Verifier-Approver)
- TIERED - Amount-banded approval tiers; the required tier is derived from the action's amount
  (`ApprovalTierService`), and a basket's tier comes from the **basket total**, not per-entry amounts

Selected by the participant's `authType`; the value (and, for TIERED, the required tier and the
quorum snapshot) is captured on the `QueuedAction` at creation, so a mid-flight config change cannot
rewrite the rules of an approval already in progress.





### 5. Template Method Pattern

**Transaction Processing:**
- Base transaction flow defined
- Specific steps overridden for different transaction types
- Common validation and error handling

**Scheduled Job Processing:**
- Abstract job template with common setup/teardown
- Specific processing logic in subclasses





### 6. Observer Pattern

**Event Notifications:**
- Transaction events trigger email/SMS notifications
- Approval events notify relevant parties
- Async processing via @Async annotation





### 7. Factory Pattern

**Entity Creation:**
- Transaction factory methods
- QueuedAction builder pattern
- DTO conversion factories





## Deployment Architecture

### Single Instance Deployment

```
┌─────────────────────────┐
│  Reverse Proxy (Nginx)  │
│  - SSL Termination      │
│  - Static File Serving  │
└────────┬────────────────┘
         │
         ↓
┌─────────────────────────┐
│  Online Banking App     │
│  - Spring Boot          │
│  - Embedded Tomcat      │
│  - Port 7095            │
└────────┬────────────────┘
         │
         ↓
┌─────────────────────────┐
│  PostgreSQL Database    │
│  - User data            │
│  - Transactions         │
│  - Approvals            │
└─────────────────────────┘
```

**Characteristics:**
- Simple deployment
- Session stored in memory or database
- Hazelcast single-node mode
- Suitable for small-medium deployments





### High Availability Deployment

```
            ┌→ Instance 1 ┐
Load ───────┼→ Instance 2 ├→ Backend Services
Balancer    └→ Instance 3 ┘
            (Sticky Sessions)
                   ↓
            ┌──────────────┐
            │  Hazelcast   │
            │  Cluster     │
            │  (Cache)     │
            └──────────────┘
                   ↓
            ┌──────────────┐
            │  PostgreSQL  │
            │  (Primary +  │
            │   Replica)   │
            └──────────────┘
```

**Characteristics:**
- Multiple application instances
- Sticky sessions required (session affinity by user ID)
- Hazelcast cluster for shared cache
- PostgreSQL with replication
- Suitable for large deployments





### Session Management

**Options:**

**1. In-Memory Sessions (Default):**
- Fast
- Lost on restart
- Requires sticky sessions in HA

**2. Database-Backed Sessions (Spring Session JDBC):**
- Persistent across restarts
- Shared across instances
- Slower than in-memory

**3. Hazelcast-Backed Sessions (Spring Session Hazelcast):**
- Fast and distributed
- Shared across instances
- No sticky sessions needed (recommended for HA)

**Current Implementation:** In-memory sessions (default Spring Security)

**Recommendation:** Add Spring Session Hazelcast for HA deployments





## Caching Architecture

### Hazelcast Distributed Cache

**Cache Maps (10 TTL-configured in `hazelcast.yaml`, plus 2 annotation-only):**

| Map | TTL | Holds |
|-----|-----|-------|
| `statement-data` | 12h | Account statements |
| `statement-references` | 12h | Statement lookup keys |
| `available-banks` | 12h | Bank listings |
| `exchange-rates` | 32m | FX rates |
| `account-inquiry` | 5m | Upstream balance/name enquiry |
| `utility-inquiry` | 5m | Bill-payment account lookups |
| `account-branches` | 1h | Branch codes from system settings |
| `eligiblePermissions` | 1h | Assignable permissions per role prefix |
| `userCache` | 1h | User count (also evicted on user create/delete) |
| `audit-stats` | 2m | Audit dashboard aggregates |
| `credentialCache` | *(none)* | Credential lookup by username |
| `permissionsCache` | *(none)* | Permission lookup by name |

**Spring Cache Annotations:**
- `@Cacheable` on service methods
- Automatic cache population
- Cache eviction on updates

**Cluster Configuration:**
- Cluster name: `online-banking`
- TCP-IP mode (cloud-compatible)
- Automatic member discovery

**See Also:** [caching.md](caching.md) for complete caching strategy





## Database Architecture

### PostgreSQL Schema

Managed by Hibernate `ddl-auto=update` — there is **no Flyway/Liquibase and no `schema.sql`**.
Anything Hibernate cannot express ships as a script under `docs/db/`.

**Identity & mandate:**
- `users`, `credentials`, `permissions`, `roles`, `user_permissions`, `user_roles`
- `user_profile_access` (one login → several companies)
- `auth_tokens` (2FA), `password_reset_tokens`

**Clients:**
- `participants`, `participant_groups` (back office departments — **not** a `groups` table)
- `client_accounts`, `beneficiaries`

**Money path:**
- `transactions` — **batch children are plain `transactions` rows carrying `batchId`**; there is no
  `batched_transactions` / `batched_transaction_items` table
- `batches`, `standing_orders`, `saf_transactions` (reversals)
- `telegraphic_transfer_requests`, `international_banks`
- `service_requests`, `service_request_batches`

**Approvals:**
- `queued_actions`, `queued_action_events`, `queued_action_tier_quorum`
- `approval_tiers`, `approval_tier_limits`, `approval_tier_audit_logs`
- `back_office_reviews`, `back_office_review_events`

**Supporting:**
- `system_settings` (runtime feature flags), `attachments`, `attachment_upload_sessions`
- `audit_logs` — append-only, monthly RANGE-partitioned, created by `docs/db/audit-trail.sql`, not by
  Hibernate

There are no `failed_login_attempts`, `user_login_history`, `authorization_types`,
`transaction_types` or `system_parameters` tables — lockout counters live on `credentials`,
auth/transaction types are Java enums, and settings live in `system_settings` + the config server.

**Relationships:** most are **logical** String FKs (`clientId`, `batchId`, `resourceId`), not JPA
associations — flexible and fast, but with no database-level referential integrity.

**See Also:** [data-model.md](data-model.md) for complete schema documentation





## Security Architecture

### Authentication Flow

```
1. User enters username + password
   ↓
2. Spring Security DaoAuthenticationProvider
   ↓
3. UserDetailsService loads user from database
   ↓
4. BCrypt password verification (12 rounds)
   ↓
5. If valid: Check account status (locked, active)
   ↓
6. Create authentication object
   ↓
7. Generate 2FA token
   ↓
8. Send token via email/SMS
   ↓
9. User enters token
   ↓
10. TokenService validates token
    ↓
11. If valid: Create session (JSESSIONID cookie)
    ↓
12. User authenticated and redirected to dashboard
```

**See Also:** [security.md](security.md) for complete security implementation





### Authorization Model

**The authority is the `SystemPermission` enum** (`domain/enums/SystemPermission.java`) — every value
carries a `PermissionScope`:

| Scope | Meaning |
|-------|---------|
| `SYSTEM` | `ROLE_ADMIN` only — hardcoded break-glass authority, never assignable through a role |
| `BACK_OFFICE` | Granular business actions (one per VIEW/INITIATE/APPROVE/MANAGE/PROCESS verb per domain) — the **only** scope composable into roles |
| `CLIENT` | Client-side permissions, assigned **directly per user** |
| `LEGACY` | Retired role-bundle values kept only so historic rows resolve during migration |

**Roles are back-office only.** `Role` rows are permission bundles, seeded from `SeededRole` (9 roles:
Teller, Teller Supervisor, Operations Officer, Operations Supervisor, International Banking Officer,
International Banking Supervisor, System Support, System Support Supervisor, Auditor). **Client users
carry permissions directly and NEVER carry a role** — including the per-company permission sets on a
`UserProfileAccess` link.

There are no MAKER / VERIFIER / APPROVER / VIEW_ONLY permissions — approval rights come from the
participant's `authType` plus the user's approve-scoped permissions (and, for TIERED, tier membership).

Adding a back-office capability means adding a **permission** (plus its SecurityConfig / `@Secured`
checks) — never a new role. Never widen an existing permission to cover a second business action.

**Authorization Checks:**
- URL-based rules in `SecurityConfig`
- Method-level `@Secured(...)` annotations
- Business logic: permission checks in services, department scoping via `Group`

**Live revalidation:** `SessionValidityInterceptor` re-reads the mandate on **every** authenticated
request, so a revoked permission or a deactivated user bites on the next request — not at next
sign-in.

**See Also:** [role-access-matrix.md](role-access-matrix.md)





## Integration Architecture

### Backend Service Integration

**Via Core Library Feign Clients:**

```
Online Banking App
    ↓
@Autowired Core Library Clients
    ↓
Spring Cloud OpenFeign
    ↓
Service Discovery (Eureka)
    ↓
Backend Microservices
```

**Key Integrations:**
- **AuthProfileInterfaceClient** - Banks (incl. ZIPIT eligibility), exchange rates
- **BankersRealmClient** - RTGS, bank transactions
- **VeenguClient** - Internal transfers, wallet operations
- **ZimSwitchClient** - ZIPIT instant interbank sends (gated by the `ClientFeature.ZIPIT` matrix cell)
- **UtilityAggregatorClient** - Bill payments
- **MessengerClient** - SMS notifications

**Communication:**
- REST API calls
- JSON request/response
- Service discovery via Eureka
- Load balancing across instances

**See Also:** [integrations.md](integrations.md) for complete integration details





### External Service Integration

**Direct Integrations:**
- **SMTP Server** - Email delivery (via JavaMailSender)

**Indirect Integrations (via Backend Services):**
- **Core Banking** (Kineto/BankersRealm)
- **RTGS Gateway**
- **SWIFT Network**
- **Wallet System**

**Configuration:**
- Service URLs externalized via Config Server
- Credentials stored securely
- Timeout and retry configuration





## Data Flow Architecture

### Synchronous Flow (Most Operations)

```
User → Form Submit → Controller → Service → Database
                                    ↓
                              Backend Service
                                    ↓
                              External System
                                    ←
                              Response
     ← View Render ← Controller ← Service ← Database
```

**Characteristics:**
- User waits for complete processing
- Typical latency: 1-5 seconds
- Used for: Login, transaction initiation, approvals





### Asynchronous Flow (Notifications)

```
User → Transaction → Service → Process → Immediate Response
                                  ↓
                           @Async Method
                                  ↓
                           Email/SMS Service
                                  ↓
                           User Receives Notification
```

**Characteristics:**
- User doesn't wait for email/SMS
- Background processing
- Improves user experience
- Used for: 2FA tokens, transaction notifications





### Batch Processing Flow

```
User → Upload CSV → Controller → Validate
                                    ↓
                           Create Batch (PENDING)
                                    ↓
                           Store in Database
                                    ←
                           Return Preview

Later (TransactionProcessor, polling every few seconds):

Batch jobs → Find PENDING batches
                         ↓
                  For each batch:
                    - Validate all items
                    - Bulk debit from source
                    - Process individual transactions
                    - Update statuses
                    - Send notifications
```

**See Also:** [batch-payment-flow.md](../flows/batch-payment-flow.md) for detailed flow





## Technology Stack Architecture

### Core Framework Stack

```
Spring Boot 3.2.4
    ├─ Spring Web MVC (Controllers + Views)
    ├─ Spring Security (Session Auth + RBAC)
    ├─ Spring Data JPA (Database Access)
    ├─ Spring Cloud (Microservices Integration)
    │   ├─ Config Client
    │   ├─ Eureka Client
    │   └─ OpenFeign
    ├─ Spring Mail (Email Delivery)
    ├─ Spring Cache (Hazelcast Integration)
    ├─ Spring Scheduling (Background Jobs)
    ├─ Spring Validation (Input Validation)
    └─ Spring Actuator (Monitoring)
```





### Supporting Libraries

```
View Layer:
    ├─ Thymeleaf (Template Engine)
    ├─ Thymeleaf Layout Dialect (Layouts)
    └─ Thymeleaf Spring Security 6 (Security Tags)

Database:
    ├─ PostgreSQL Driver
    └─ Hibernate (JPA Implementation)

Caching:
    └─ Hazelcast (Distributed Cache)

Security:
    └─ BCrypt (Password Hashing)

Reporting:
    ├─ iText PDF 5.5.13.3 (PDF Generation)
    └─ Apache Commons CSV (CSV Export)

Utilities:
    ├─ Lombok (Code Generation)
    ├─ UAP-Java (User Agent Parsing)
    └─ Spring Boot DevTools (Development)

Integration:
    └─ Core Library (Shared DTOs + Feign Clients)
```





## Scalability Considerations

### Current Limits

**Single Instance:**
- ~50-100 concurrent users
- ~10-20 transactions/minute
- Limited by database connection pool (20 connections)

**Horizontal Scaling:**
- Can scale to 3-5 instances with sticky sessions
- Limited by database capacity
- Hazelcast cluster adds overhead





### Bottlenecks

1. **Database** - Primary constraint
   - Connection pool exhaustion
   - Slow queries on approval workflow
   - Full table scans on transaction history

2. **Session Storage** - In-memory sessions don't scale
3. **Backend Services** - External service latency
4. **Email Delivery** - SMTP throughput limits
5. **Report Generation** - CPU-intensive PDF creation





### Scaling Recommendations

**Short-term:**
1. Add database connection pooling (increase max connections)
2. Add database indexes on frequently queried columns
3. Implement Spring Session Hazelcast for distributed sessions
4. Add read replicas for reporting queries
5. Cache frequently accessed data (exchange rates, bank lists)

**Long-term:**
1. Extract reporting to separate service
2. Move to async batch processing (message queue)
3. Implement database sharding by participant
4. Add Redis for session storage
5. Implement CQRS for read/write separation





## Monitoring & Observability

### Metrics (via Actuator)

**Application Metrics:**
- HTTP request count and latency
- Active sessions count
- Database connection pool usage
- Cache hit rates
- JVM metrics (heap, GC, threads)

**Business Metrics:**
- Transactions processed per minute
- Pending approvals count
- Failed login attempts
- 2FA token success rate

**Endpoint:** `/actuator/metrics`





### Logging

**Log Levels:**
- Production: WARN (errors and warnings only)
- Staging: INFO (important events)
- Development: DEBUG (detailed debugging)

**Log Format:**
```
timestamp [thread] LEVEL logger - message
2026-07-07 10:30:15.123 [http-nio-7095-exec-1] INFO  TransactionService - Processing transfer: amount=1000, from=123, to=456
```

**Logged Events:**
- User login/logout
- Transaction initiation and completion
- Approval actions
- 2FA token generation and validation
- Errors and exceptions

**⚠️ Security Warning:** 2FA tokens logged if `serviceConfig.logClearToken = true`

**See Also:** [security-analysis.md](security-analysis.md) for security issues





### Health Checks

**Actuator Health Endpoint:** `/actuator/health`

**Health Indicators:**
- Database connectivity
- Hazelcast cluster health
- Disk space
- Email server connectivity (if configured)

**Response:**
```json
{
  "status": "UP",
  "components": {
    "db": {"status": "UP"},
    "hazelcast": {"status": "UP"},
    "diskSpace": {"status": "UP"}
  }
}
```





## Resilience Patterns

### Currently Implemented

1. **Transaction Rollback** - Database transactions for data consistency
2. **Store-and-Forward Reversal** - Automatic reversal of failed transactions
3. **Retry Logic** - Scheduled jobs retry failed operations
4. **Account Lockout** - Protection against brute force attacks
5. **Session Timeout** - Automatic logout after inactivity





### Missing/Needed

**Recommendation: Add These Patterns**

1. **Circuit Breakers** - Prevent cascading failures to backend services
2. **Bulkheads** - Thread pool isolation for different operations
3. **Timeouts** - Configurable timeouts for all external calls
4. **Graceful Degradation** - Fallback behavior when services unavailable
5. **Health Checks** - Proactive monitoring and alerting

**Suggested Library:** Resilience4j for circuit breakers and resilience patterns





## Deployment Checklist

**Pre-Deployment:**
- [ ] Database schema initialized
- [ ] Config server accessible
- [ ] Eureka server running
- [ ] SMTP server configured
- [ ] Environment variables set
- [ ] SSL certificates installed
- [ ] Hazelcast cluster configured (if HA)

**Post-Deployment:**
- [ ] Health check passing (`/actuator/health`)
- [ ] Test login with 2FA
- [ ] Test transaction flow
- [ ] Test approval workflow
- [ ] Verify email delivery
- [ ] Check scheduled jobs running
- [ ] Monitor logs for errors

**See Also:** [configuration.md](configuration.md) for deployment guide





## Future Architecture Enhancements

1. **Microservices Extraction**
   - Extract batch processing to separate service
   - Extract reporting to separate service
   - Extract notification service

2. **Event-Driven Architecture**
   - Implement message queue (RabbitMQ/Kafka)
   - Async transaction processing
   - Event sourcing for audit trail

3. **API First**
   - Add REST API for mobile apps
   - GraphQL for flexible queries
   - API versioning strategy

4. **Modern Frontend**
   - Single Page Application (React/Vue)
   - Progressive Web App (PWA)
   - Real-time updates via WebSockets

5. **Cloud-Native**
   - Containerization (Docker)
   - Kubernetes orchestration
   - Cloud deployment (AWS/Azure/GCP)
   - Service mesh (Istio/Linkerd)

6. **Advanced Caching**
   - Redis for distributed sessions
   - CDN for static assets
   - Database query result caching

7. **Observability**
   - Distributed tracing (Zipkin/Jaeger)
   - APM integration (New Relic/Datadog)
   - Log aggregation (ELK stack)
   - Real-time dashboards (Grafana)





## Related Documentation

- **[configuration.md](configuration.md)** - Configuration and deployment details
- **[security.md](security.md)** - Security architecture and implementation
- **[integrations.md](integrations.md)** - External service integrations
- **[caching.md](caching.md)** - Caching architecture and strategy
- **[data-model.md](data-model.md)** - Database schema and design
- **[audit-trail.md](audit-trail.md)** - Audit trail, partitions, ops dashboard
- **[role-access-matrix.md](role-access-matrix.md)** - Seeded roles and their permissions
- **[scheduled-jobs.md](scheduled-jobs.md)** - Background processing architecture
- **[approval-workflow.md](../flows/approval-workflow.md)** - Approval workflow architecture
- **[multi-profile-access-flow.md](../flows/multi-profile-access-flow.md)** - One login, several companies
- **[transaction-flow.md](../flows/transaction-flow.md)** - Transaction processing flow
