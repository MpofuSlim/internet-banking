# System Architecture

**Last Updated:** January 2026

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

**20+ Controller Classes:**
- **AuthController** - Login, logout, password reset
- **DashboardController** - User dashboard
- **TransactionController** - Transaction management
- **BatchController** - Batch payment uploads
- **ApprovalController** - Transaction approvals
- **ReportController** - PDF/CSV report generation
- **BackOfficeController** - Administrative functions
- **ClientTransferController** - Transfer operations
- etc.

**Pattern:** MVC (Model-View-Controller) with server-side rendering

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

**Entities (JPA):** `domain/model/`
- **User** - User accounts with credentials
- **Participant** - Client organizations
- **Transaction** - Individual transactions
- **Batch** - Batch payment containers
- **BatchedTransaction** - Individual items in batch
- **QueuedAction** - Approval workflow items
- **AuthToken** - 2FA verification tokens
- **Permission** - RBAC permissions
- **Credential** - Login credentials
- **ClientAccount** - Linked bank accounts
- etc.

**DTOs:** `domain/dto/`
- Request DTOs for form submissions
- Response DTOs for API responses
- Integration DTOs for backend services (from core library)

**Enums:** `domain/enums/`
- TranType, TranStatus, AuthType, Action, ApprovalStatus, etc.

**Pattern:** Domain-driven design with rich domain model





### Cross-Cutting Concerns

**Security:**
- `SecurityConfig` - Spring Security configuration
- `CustomAuthenticationSuccessHandler` - Login success handling
- `AccessDeniedHandlerImpl` - 403 error handling
- `SecurityService` - 2FA operations

**Configuration:**
- `AppConfig` - Application setup, initial data seeding
- `ServiceConfig` - Externalized configuration properties
- `CacheConfig` - Hazelcast configuration
- `SchedulerConfig` - Scheduled job configuration
- `WebConfig` - Web MVC configuration

**Scheduled Jobs:**
- **TransactionProcessor** - Process pending transactions
- **BatchProcessor** - Process batch payments
- **TokenCleaner** - Remove expired tokens
- **SwiftMessageScheduler** - SWIFT message generation
- **ReportGenerator** - Daily report generation

**Exception Handling:**
- `GlobalControllerAdvice` - Centralized error handling
- Custom exception classes

**Utilities:**
- `WebUtil` - Web helper methods
- `ServiceUtils` - Business logic helpers
- Mappers - DTO/Entity conversion

**See Also:** [scheduled-jobs.md](scheduled-jobs.md) for complete job details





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
9. Check authorization type (SIMPLE, BASIC, EXTENDED)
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

Selected based on participant configuration and transaction type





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
│  - Port 8080            │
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

**Cache Maps:**
1. **statement-data** (12 hour TTL) - Account statements
2. **statement-references** (12 hour TTL) - Statement lookup keys
3. **available-banks** (12 hour TTL) - Bank listings
4. **exchange-rates** (32 minute TTL) - FX rates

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

**50+ Tables** organized into:

**Core Tables:**
- users, credentials, permissions, user_roles
- participants (client organizations)

**Transaction Tables:**
- transactions, batched_transactions, batched_transaction_items
- queued_actions (approval workflow)
- client_accounts (linked bank accounts)

**Security Tables:**
- auth_tokens (2FA verification)
- password_reset_tokens
- failed_login_attempts
- user_login_history

**Configuration Tables:**
- authorization_types (SIMPLE, BASIC, EXTENDED)
- transaction_types
- system_parameters

**Relationships:**
- User → Participant (many-to-one)
- User → Permissions (many-to-many)
- Transaction → QueuedAction (one-to-many)
- Batch → BatchedTransaction (one-to-many)
- QueuedAction → User (maker, verifier, approver)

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
4. BCrypt password verification (10 rounds)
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

**Role-Based Access Control (RBAC):**
- Roles: CLIENT, ADMIN, BACK_OFFICE, SYSTEM_SUPPORT, etc.
- Permissions: MAKER, VERIFIER, APPROVER, VIEW_ONLY
- Stored in database (not in JWT)
- Loaded from database on each session
- Cached in session for performance

**Authorization Checks:**
- URL-based: `hasRole('CLIENT')` in SecurityConfig
- Method-level: `@Secured("ROLE_ADMIN")` annotations
- Business logic: Custom permission checks in services

**Approval Workflow:**
- Participant-level authorization type configuration
- Transaction-level approval requirements
- User-level roles determine approval rights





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
- **AuthProfileInterfaceClient** - Banks, exchange rates
- **BankersRealmClient** - RTGS, bank transactions
- **VeenguClient** - Internal transfers, wallet operations
- **MessengerClient** - SMS notifications

**Communication:**
- REST API calls
- JSON request/response
- Service discovery via Eureka
- Load balancing across instances

**See Also:** [integrations.md](integrations.md) for complete integration details





### External Service Integration

**Direct Integrations:**
- **ipinfo.io** - IP geolocation (via FeignClient)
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

Later (Scheduled Job every 10 minutes):

Batch Processor → Find PENDING batches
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
2026-01-07 10:30:15.123 [http-nio-8080-exec-1] INFO  TransactionService - Processing transfer: amount=1000, from=123, to=456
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
- **[scheduled-jobs.md](scheduled-jobs.md)** - Background processing architecture
- **[approval-workflow.md](../flows/approval-workflow.md)** - Approval workflow architecture
- **[transaction-flow.md](../flows/transaction-flow.md)** - Transaction processing flow
