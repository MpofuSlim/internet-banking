# External Integrations

**Last Updated:** January 2026

This document describes the external services and backend microservices that the Online Banking application integrates with.

## Table of Contents

- [Integration Architecture](#integration-architecture)
- [Backend Microservices (via Core Library)](#backend-microservices-via-core-library)
- [Direct External Integrations](#direct-external-integrations)
- [Infrastructure Services](#infrastructure-services)
- [Database](#database)
- [Distributed Cache](#distributed-cache)
- [Integration Patterns](#integration-patterns)
- [Store-and-Forward (SAF) Reversal](#store-and-forward-saf-reversal)
- [Error Handling Across Integrations](#error-handling-across-integrations)
- [Integration Security](#integration-security)
- [Monitoring and Observability](#monitoring-and-observability)
- [Common Integration Issues](#common-integration-issues)
- [Integration Testing](#integration-testing)
- [Future Integration Enhancements](#future-integration-enhancements)
- [Related Documentation](#related-documentation)





## Integration Architecture

The Online Banking application integrates with external services through a shared core library that provides Feign clients for backend services, plus direct integrations for infrastructure services.

```
Online Banking Application
    ↓
Core Library (Feign Clients)
    ↓
Backend Microservices → External Systems
```

**Benefits:**
- Shared DTOs and client interfaces across applications
- Consistent error handling
- Centralized retry logic
- Type-safe API contracts





## Backend Microservices (via Core Library)

### 1. auth-profile-interface

**Purpose:** User authentication and profile management

**Technology:** Spring Cloud OpenFeign

**Client Interface:** `zw.co.innbucks.core.rest.client.AuthProfileInterfaceClient`

**Key Functions:**
- Bank listing and details
- Exchange rate queries
- Profile management
- Account validation
- User registration

**Used By:**
- `AuthProfileServiceImpl.java` - Bank and exchange rate operations
- Transaction processing - Account validation

**Communication:** REST API (via Feign client)

**Service Discovery:** Via Eureka (service name: `auth-profile-interface`)

**Example Usage:**
```java
@Service
@AllArgsConstructor
public class AuthProfileServiceImpl implements AuthProfileService {
    final AuthProfileInterfaceClient authProfileClient;

    @Override
    public List<BankDto> getBanksByTranType(Optional<BankTranType> optionalTranType) {
        return authProfileClient.getBanks();
    }
}
```

**Location:** `AuthProfileServiceImpl.java:23`

**Caching:** Exchange rates cached for 32 minutes (see [caching.md](caching.md))





### 2. BankersRealm

**Purpose:** Core banking system integration for bank transactions

**Technology:** Spring Cloud OpenFeign

**Client Interface:** `zw.co.innbucks.core.rest.client.BankersRealmClient`

**Key Functions:**
- RTGS payment processing
- Bank-to-wallet transfers
- Wallet-to-bank transfers
- Transaction posting
- Balance inquiries
- Account validation

**Used By:**
- `TransactionServiceImpl.java` - All bank transaction processing
- Scheduled jobs - Batch transaction processing

**Communication:** REST API (via Feign client)

**Transaction Types Supported:**
- **RTGS** - Real-Time Gross Settlement to other banks
- **BANK_TO_WALLET** - Transfer from bank account to InnBucks wallet
- **WALLET_TO_BANK** - Transfer from InnBucks wallet to bank account

**Suspense Accounts:**
```java
// ServiceConfig.java
private String walletToRtgsSuspense = "2002256793030";
private String walletToBankSuspense = "2003726356628";
private String bankToWalletSuspense = "2005888155805";
```

**Location:** `TransactionServiceImpl.java:29`, `ServiceConfig.java:35-37`

**Error Handling:** Store-and-Forward (SAF) reversal mechanism for failed transactions





### 3. Veengu

**Purpose:** Wallet operations and inter-wallet transfers

**Technology:** Spring Cloud OpenFeign

**Client Interface:** `zw.co.innbucks.core.rest.client.VeenguClient`

**Key Functions:**
- Internal wallet-to-wallet transfers
- Wallet balance inquiries
- Transaction processing
- Account verification

**Used By:**
- `TransactionServiceImpl.java` - Internal transfer processing
- Batch payment processing

**Communication:** REST API (via Feign client)

**Transaction Types Supported:**
- **INTERNAL** - InnBucks wallet-to-wallet transfers

**Location:** `TransactionServiceImpl.java:30`

**Note:** Veengu handles all wallet-based transactions within the InnBucks ecosystem





### 4. Messenger Service

**Purpose:** SMS notification delivery

**Technology:** Spring Cloud OpenFeign

**Client Interface:** `zw.co.innbucks.core.rest.client.MessengerClient`

**Key Functions:**
- SMS delivery for 2FA tokens
- Transaction notifications
- Alert messages
- OTP delivery

**Used By:**
- `NotificationServiceImpl.java` - SMS notifications
- `TokenServiceImpl.java` - 2FA token delivery (likely)

**Communication:** REST API (via Feign client)

**Service Discovery:** Via Eureka (service name varies by environment)

**Location:** `NotificationServiceImpl.java:25`

**Fallback:** Email is primary notification method if SMS fails





## Direct External Integrations

### 1. IP Geolocation (ipinfo.io)

**Purpose:** IP address geolocation for security and audit logging

**Technology:** Direct HTTP integration via Feign

**Client Interface:** `zw.co.innbucks.online.banking.service.LocationClient`

**URL:** `https://ipinfo.io`

**Authentication:** API token (configured in `ServiceConfig.ipInfoToken`)

**Key Functions:**
- Get location details from IP address
- Country, city, region information
- ISP and organization details
- Timezone information

**Used By:**
- `LocationServiceImpl.java` - IP location tracking
- Login tracking and audit logs
- Security monitoring

**Configuration:**
```java
@FeignClient(value = "ipinfo-client", url = "https://ipinfo.io",
             configuration = FeignClientConfig.class)
public interface LocationClient {

    @GetMapping("/{clientIp}")
    @Cacheable(value = "ipLocation")
    LocationDto getLocation(@PathVariable("clientIp") String clientIp,
                           @RequestParam("token") String token);
}
```

**Location:** `LocationClient.java:11-17`

**Caching:** IP locations cached indefinitely (should have TTL - see [caching.md](caching.md))

**API Token:** ⚠️ Currently hardcoded in `ServiceConfig.java:32` (see [security-analysis.md](security-analysis.md))

**Rate Limits:** Free tier: 50,000 requests/month

**Error Handling:** Falls back gracefully if service unavailable (location is optional data)





### 2. Email Service (SMTP)

**Purpose:** Email notification delivery

**Technology:** Spring Boot Mail (JavaMailSender)

**Configuration:** SMTP settings externalized via Spring Cloud Config

**Key Functions:**
- 2FA token delivery
- Password reset emails
- Transaction notifications
- Approval request notifications
- Report delivery (PDF/CSV attachments)

**Used By:**
- `NotificationServiceImpl.java` - All email operations
- `TokenServiceImpl.java` - 2FA token emails
- `SecurityServiceImpl.java` - Password reset emails
- Transaction and batch services - Notifications

**Email Configuration:**
```yaml
spring:
  mail:
    host: <smtp-server>
    port: 587
    username: <smtp-username>
    password: <smtp-password>
    properties:
      mail:
        smtp:
          auth: true
          starttls:
            enable: true
```

**Sender Configuration:**
```java
// ServiceConfig.java
private String notificationSenderEmail = "banking@innbucks.co.zw";
private String notificationSenderName = "Online Banking";
```

**Location:** `NotificationServiceImpl.java:23-51`

**Features:**
- Plain text and HTML emails
- Attachment support (PDF reports, CSV exports)
- BCC support for bulk notifications
- Async delivery (non-blocking)

**Error Handling:** Logs errors but does not fail transactions if email fails





## Infrastructure Services

### 1. Config Server

**Purpose:** Centralized configuration management

**Technology:** Spring Cloud Config Server

**Configuration:** `src/main/resources/application.yaml`

```yaml
spring:
  application:
    name: online-banking
  config:
    import: 'configserver:'
  cloud:
    config:
      discovery:
        enabled: true
        serviceId: config-server
  profiles:
    active: staging
```

**How It Works:**
1. Application starts
2. Connects to Eureka (discovery-server)
3. Discovers config-server via Eureka
4. Loads configuration for active profile (staging, prod, dev)
5. Continues startup with loaded configuration

**Configurations Managed:**
- Database credentials
- SMTP settings
- External service URLs
- Session timeout values
- 2FA configuration
- Transaction limits
- Feature flags

**Location:** `application.yaml:1-12`

**Important:** Application cannot start without config-server

**See Also:** [configuration.md](configuration.md) for detailed configuration guide





### 2. Discovery Server (Eureka)

**Purpose:** Service discovery and registration

**Technology:** Spring Cloud Eureka

**Configuration:** Enabled via `@EnableDiscoveryClient` annotation

```java
@Configuration
@EnableDiscoveryClient
public class AppConfig {
    // Configuration...
}
```

**Registered Services:**
- online-banking (this application)
- auth-profile-interface
- config-server
- All backend microservices

**How It Works:**
- Application registers with Eureka on startup
- Services discover each other via Eureka (no hardcoded URLs)
- Feign clients use Eureka for service lookup
- Client-side load balancing across multiple instances
- Health checks and automatic de-registration of failed instances

**Benefits:**
- No hardcoded service URLs
- Automatic failover
- Load balancing
- Dynamic scaling

**Location:** `AppConfig.java:32`

**Client-Side Load Balancing:** Spring Cloud LoadBalancer (default with Spring Cloud 2023.0.1)





## Database

### PostgreSQL

**Purpose:** Primary data storage

**Technology:** PostgreSQL 12+

**Access:** Spring Data JPA / Hibernate

**Configuration:** Externalized via config-server

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/online_banking
    username: <db-username>
    password: <db-password>
  jpa:
    hibernate:
      ddl-auto: validate
```

**Key Data:**
- User accounts and credentials
- Transactions and batch payments
- Approval workflow (QueuedActions)
- Audit logs
- Session data (if Spring Session configured)

**Connection Pooling:** HikariCP (default)

**Backup:** Regular backups required for compliance

**See Also:** [data-model.md](data-model.md) for complete schema documentation





## Distributed Cache

### Hazelcast

**Purpose:** Distributed in-memory caching

**Technology:** Hazelcast IMDG

**Configuration:** `src/main/resources/hazelcast.yaml`

**Cached Data:**
- Statement data (12-hour TTL)
- Exchange rates (32-minute TTL)
- Bank listings (12-hour TTL)
- User credentials (no TTL - see [caching.md](caching.md))
- Session data

**Cluster Name:** `online-banking`

**Network Mode:** TCP-IP (for cloud/container compatibility)

**Benefits:**
- Shared cache across multiple application instances
- Automatic replication
- Data persistence across restarts (if configured)

**Location:** `hazelcast.yaml`, `CacheConfig.java`

**See Also:** [caching.md](caching.md) for complete caching strategy





## Integration Patterns

### Pattern 1: Synchronous Request-Response

**Used For:** Transactions, balance inquiries, bank listings

```
User → Online Banking → Feign Client → Backend Service → External System
     ← Response        ←              ←                ←
```

**Timeout:** Configurable per client (typically 30-60 seconds)

**Example:**
```java
// Synchronous call to get banks
List<BankDto> banks = authProfileClient.getBanks();
```

**Error Handling:**
- Network errors: Log and return error to user
- Business errors: Display user-friendly message
- Timeout errors: Return timeout message





### Pattern 2: Async Event-Driven (Email/SMS)

**Used For:** Notifications, audit logs

```
User → Online Banking → Process Transaction → Send Email (Async)
     ← Response (immediate)

Email Service ← Sends email (in background thread)
```

**Benefits:**
- Non-blocking (user doesn't wait for email)
- Improved performance
- Retry logic separate from main flow

**Example:**
```java
@Async
@Override
public void sendEmail(String[] destinations, String subject, String message) {
    // Email sent asynchronously
}
```

**Location:** `NotificationServiceImpl.java:28`





### Pattern 3: Approval Workflow (Multi-Step)

**Used For:** Transaction approvals

```
1. User initiates transaction
   ↓
2. Transaction saved with PENDING status
   ↓
3. QueuedAction created for approval
   ↓
4. Notification sent to approvers
   ↓
5. Approver logs in, verifies 2FA
   ↓
6. Approver approves/rejects
   ↓
7. If approved: Transaction posted to backend
   ↓
8. Result notification sent to initiator
```

**See Also:** [approval-workflow.md](../flows/approval-workflow.md) for detailed flow





## Store-and-Forward (SAF) Reversal

**Purpose:** Automatic reversal of failed transactions

**Mechanism:**
1. Transaction posted to backend system
2. If response not received or error returned
3. Transaction marked for reversal
4. Scheduled job attempts reversal
5. Retry up to maximum attempts (25 attempts over 1 hour)

**Configuration:**
```java
// ServiceConfig.java
private int maxReversalAttempts = 25;
private int reversalWindowHours = 1;
private List<String> reverseCreditResponseCodes;  // Codes that trigger reversal
private List<String> reverseDebitOnlyResponseCodes;
private List<String> reversalFinalResponseCodes;  // Final status codes
```

**Location:** `ServiceConfig.java:39-42`, `SafTransactionServiceImpl.java`

**Scheduled Job:** Runs every 5-10 minutes to process pending reversals

**See Also:** [scheduled-jobs.md](scheduled-jobs.md) for reversal job details





## Error Handling Across Integrations

### Timeout Handling

**Default Timeouts:**
- Bank operations (RTGS, transfers): 60 seconds
- Authentication operations: 30 seconds
- Quick lookups (banks, rates): 10 seconds

**Fallback:** Return timeout error to user, log for investigation

**Feign Configuration:**
```java
// FeignClientConfig.java
@Bean
public Request.Options options() {
    return new Request.Options(10, TimeUnit.SECONDS, 60, TimeUnit.SECONDS, true);
}
```

**Location:** `FeignClientConfig.java` (if exists)





### Retry Logic

**Configured At:** Feign client level (in core library)

**Strategy:**
- Network errors: Retry 2-3 times with exponential backoff
- Business errors (insufficient funds, invalid account): No retry
- Timeout errors: Single retry

**Not Currently Configured:** Circuit breakers (recommendation: add Resilience4j)





### Service Discovery Failures

**Issue:** If config-server or Eureka unavailable, application cannot start

**Mitigation:**
- High availability setup for config-server and Eureka
- Health checks and monitoring
- Fallback to local configuration (not recommended for production)

**See Also:** [configuration.md](configuration.md) troubleshooting section





## Integration Security

### Internal Services (Trusted Network)

**Security:**
- Service-to-service communication within InnBucks network
- No additional authentication (trusted network)
- HTTPS recommended but not enforced

**Future Enhancement:** Implement mutual TLS (mTLS) for service-to-service communication





### External Services

**Security Measures:**
1. **API Key Authentication**
   - ipinfo.io: Token-based authentication
   - All API keys stored in config-server (encrypted)

2. **HTTPS Only**
   - All external API calls use HTTPS
   - TLS 1.2+ required

3. **Secret Management**
   - API keys externalized to config-server
   - Environment variables for sensitive values
   - ⚠️ Some secrets currently hardcoded (see [security-analysis.md](security-analysis.md))

4. **Input Validation**
   - All external responses validated
   - Error responses sanitized before displaying to users

**Location:** Security configuration in [security.md](security.md)





## Monitoring and Observability

### Metrics

**Spring Boot Actuator Endpoints:**
- `/actuator/metrics/http.client.requests` - Feign client metrics
- `/actuator/metrics/cache.*` - Cache hit rates
- `/actuator/health` - Application health including integration health checks

**Metrics Tracked:**
- Integration call counts (success/failure)
- Response times
- Error rates
- Timeout counts

**Location:** Available via `/actuator/metrics` endpoint





### Logging

**Integration Call Logging:**
- Request ID (correlation across services)
- Request/response details (sanitized)
- Execution time
- Error details

**Log Format:**
```
2026-01-07 10:30:15.123 INFO  [AuthProfileServiceImpl] Fetching banks from auth-profile-interface
2026-01-07 10:30:15.456 INFO  [AuthProfileServiceImpl] Received 15 banks in 333ms
```

**Sensitive Data Redaction:**
- Passwords, PINs, tokens excluded from logs
- ⚠️ 2FA tokens currently logged if `serviceConfig.logClearToken = true` (see [security-analysis.md](security-analysis.md))





### Distributed Tracing

**Correlation IDs:** Generated per request and passed to all backend services

**Not Currently Implemented:**
- Zipkin/Jaeger for distributed tracing
- APM tools (New Relic, Datadog)

**Recommendation:** Add Spring Cloud Sleuth for automatic correlation ID propagation





## Common Integration Issues

### Issue 1: Config Server Dependency

**Symptom:** Application fails to start with "Failed to load configuration from config-server"

**Impact:** Single point of failure

**Mitigation:**
- High availability setup for config-server
- Fallback to local configuration (not recommended)

**Troubleshooting:**
```bash
# Check config-server health
curl http://config-server:8888/actuator/health

# Check Eureka registration
curl http://discovery-server:8761/eureka/apps
```

**See Also:** [configuration.md](configuration.md#troubleshooting)





### Issue 2: Service Discovery Lag

**Symptom:** Requests fail with "Service not found" after service restart

**Cause:** Eureka takes 30-60 seconds to register/de-register services

**Impact:** Brief service disruption during deployments

**Mitigation:**
- Implement retry logic at client side
- Use rolling deployments
- Health check delays in load balancers

**Workaround:** Wait 60 seconds after deployment before routing traffic





### Issue 3: Email Delivery Failures

**Symptom:** Users not receiving 2FA tokens or notifications

**Causes:**
- SMTP server unavailable
- Invalid email addresses
- Spam filters blocking emails
- Rate limiting by email provider

**Mitigation:**
- Async email delivery (doesn't block transactions)
- Log all email failures for investigation
- Fallback to SMS for 2FA

**Troubleshooting:**
- Check application logs for SMTP errors
- Verify SMTP configuration
- Test with known good email address





### Issue 4: Transaction Timeout

**Symptom:** Transactions fail with timeout errors

**Causes:**
- Backend service slow or unavailable
- Network latency
- Database locks or slow queries (in backend)

**Mitigation:**
- Configure appropriate timeouts
- Implement Store-and-Forward reversal
- Monitor backend service performance

**User Experience:** Display timeout message, advise user to check transaction status later





## Integration Testing

### Test Environments

**Development:** Local or sandbox services
**Staging:** Test instances of all backend services
**Production:** Live services with real data

**Test Data:** Separate test accounts and test data in non-production environments





### Testing Approaches

1. **Unit Tests:** Mock Feign clients
```java
@Mock
private AuthProfileInterfaceClient authProfileClient;

@Test
void testGetBanks() {
    when(authProfileClient.getBanks()).thenReturn(mockBanks);
    // Test logic...
}
```

2. **Integration Tests:** Test against running backend services (staging)

3. **Contract Tests:** Verify API compatibility between versions





## Future Integration Enhancements

1. **Add Circuit Breakers**
   - Implement Resilience4j
   - Prevent cascading failures
   - Graceful degradation

2. **Implement Distributed Tracing**
   - Add Spring Cloud Sleuth
   - Integrate with Zipkin/Jaeger
   - End-to-end request tracking

3. **Add API Gateway Layer**
   - Centralized authentication
   - Rate limiting
   - Request routing

4. **Implement Caching Layer**
   - Redis for distributed caching
   - Reduce load on backend services
   - Improve response times

5. **Add Async Processing**
   - Message queue for long-running operations
   - Background job processing
   - Event-driven architecture

6. **Implement Webhooks**
   - Callback mechanisms for async operations
   - Real-time status updates
   - Reduce polling





## Related Documentation

- **[configuration.md](configuration.md)** - Configuration details for integrations
- **[caching.md](caching.md)** - Caching strategy for external data
- **[security.md](security.md)** - Integration security implementation
- **[security-analysis.md](security-analysis.md)** - Known security issues with integrations
- **[scheduled-jobs.md](scheduled-jobs.md)** - Background jobs that call integrations
- **[potential-issues.md](potential-issues.md)** - Known integration issues
