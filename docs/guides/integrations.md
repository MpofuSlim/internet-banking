# External Integrations

**Last Updated:** July 2026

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

**Example Usage:** the bank list is read **through `CacheService`** (upstream only on a miss) and then
**filtered by `BankTranType`** — that filter is what decides which banks a customer may send RTGS to and
which may receive ZIPIT. Pass `Optional.empty()` for the unfiltered list.

```java
@Service
@AllArgsConstructor
public class AuthProfileServiceImpl implements AuthProfileService {
    final AuthProfileInterfaceClient authProfileClient;
    final CacheService               cacheService;

    @Override
    public List<BankDto> getBanksByTranType(Optional<BankTranType> optionalTranType) {

        List<BankDto> banks = cacheService.getBanks().orElseGet(() -> {
            List<BankDto> fetched = authProfileClient.getBanks();
            cacheService.cacheBanks(fetched);
            return fetched;
        });

        return banks.stream()
                .filter(bank -> optionalTranType.map(tt -> bank.getTranTypes().contains(tt)).orElse(true))
                .sorted(Comparator.comparing(BankDto::getName))
                .collect(Collectors.toList());
    }
}
```

**Location:** `AuthProfileServiceImpl.java`

**Caching:** Bank list 12 hours, exchange rates 32 minutes (see [caching.md](caching.md))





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

**Suspense Accounts & routing ids:**
```java
// ServiceConfig.java — there is NO walletToBankSuspense; wallet-to-bank routes by participant id
private String walletToRtgsSuspense      = "2002256793030";
private String bankToWalletSuspense      = "2005888155805";
private String bankToWalletParticipantId = "910730e8-8126-4f55-a6f4-1e3ba84faa8a";
private String walletToBankParticipantId = "910730e8-8126-4f55-a6f4-1e3ba84faa8a";
```

**Also posts the bulk-debit basket.** A batch is debited once, into the suspense its children are paid
out of — including the **ZIPIT** basket, which must reach bankers-realm (`postZipitBulkDebit`) rather
than zimswitch. See [scheduled-jobs.md](scheduled-jobs.md).

**Location:** `TransactionServiceImpl.java`, `ServiceConfig.java`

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

**Held wallet legs.** A bank ↔ wallet transfer whose wallet leg answers `009` ("still being processed"), or
whose call timed out after it may have left, is held `PROCESSING` + `009` for the enquiry job or back office
(Unconfirmed Payments); so is a wallet-to-bank whose bank credit timed out after the wallet was debited.
A request to **bankers-realm** that may have left and was never answered is held the same way — an internal,
own-account or RTGS transfer, and a bank-to-wallet's bank debit (`unanswered-transfer-hold-enabled`, on by
default) — but always for back office: the bank is **never enquired**, and a request is never sent twice.
⚠️ **Prerequisite:** veengu-integration must already answer `009` for "still being processed" and no longer
use `009` for missing configuration. Before that build its in-progress answer is `002`, which this build does
not hold (it finishes as an ordinary answer), and a missing-configuration `009` WOULD be held. Met by
veengu-integration 1.3.7 (`009` in progress, `025` only for no record); the consent enquiry the held-line job
reads (`originalUpstreamReference`, outer `000`/`006`/`009`, `upstreamReference` proving the line) is 1.3.8.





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
- `TokenServiceImpl.java` — 2FA / OTP delivery by SMS. **This is the only caller.**
  (`NotificationServiceImpl` handles email; it does not use MessengerClient.)

**Communication:** REST API (via Feign client)

**Service Discovery:** Via Eureka (service name varies by environment)

**Location:** `TokenServiceImpl.java`

**Fallback:** Email is the primary notification channel if SMS fails




### 5. ZimSwitch (zimswitch-integration) — ZIPIT

**Purpose:** ZIPIT instant interbank sends

**Client Interface:** `zw.co.innbucks.core.rest.client.ZimSwitchClient`

**Used By:** `TransactionServiceImpl.java`

**Online-banking stays thin here — like RTGS.** `processRequest` routes **every** `ExtendedTypeDto.ZIPIT`
to `ZimSwitchClient.postTransaction` and **never** to `bankClient`. zimswitch-integration orchestrates
**both legs** (debit + credit) and **owns all reversals** — do not reverse a ZIPIT from this application.

**One deliberate exception:** the bulk-debit **basket** for a ZIPIT batch must fund the ZimSwitch
suspense, so it goes to **bankers-realm** via `TransactionServiceImpl.postZipitBulkDebit`, bypassing
`processRequest` (which would route it to zimswitch). Children are then sent `preApproved=true` so
zimswitch skips its own debit leg.

**Responses are code-driven** (`resolveZipitStatus`): `000` → `COMPLETED`, `006` → `ERROR`, anything else
(incl. `009`, a timeout, an unknown code) stays `PROCESSING` — the money may have moved, so we do not
guess. The `reconcileProcessingZipitTransactions` poller settles those with a read-only ENQUIRY; it fails a
send as never received only on `025`. ⚠️ Deploy zimswitch-integration's `025` change first or together: one
that still answers `004` leaves a never-received send polling to its cap instead of failing.

**Eligibility:** the beneficiary bank must carry `BankTranType.ZIPIT` in the auth-profile bank list.

**Gating:** the `ClientFeature.ZIPIT` matrix cell — per client type, with per-client overrides, from
Admin → Client Features (no restart). Bank-account sources only.




### 6. Trustlink — RTGS / SWIFT notifications

**Purpose:** MT notification messages that constitute the **credit leg** of an RTGS transfer

**Client Interface:** `zw.co.innbucks.core.rest.client.TrustlinkClient`

**Used By:** `TransactionProcessor.processPendingSwiftMessages()`

⚠️ **The bank leg of an RTGS transfer is the DEBIT only.** The beneficiary bank is credited by a
**per-transaction Trustlink notification** — which is why an RTGS child in a bulk-debit basket skips the
bank debit entirely and still gets paid. A batch that debits fine but whose notifications never go out
has moved money nowhere.

**Cut-off:** notifications go out every 5 min 09:00–11:00 and once more at **12:10** — the RTGS cut-off.
Miss it and settlement is next business day.

**STP manual-review gate:** a flagged participant or an over-threshold amount parks the transaction in
`PENDING_REVIEW` with a notification email instead of dispatching it.

**Success:** a `000` **or `094`** response marks the notification `SUBMITTED`.




### 7. Utility Aggregator

**Purpose:** Bill payments and airtime purchases

**Client Interface:** `zw.co.innbucks.core.rest.client.UtilityAggregatorClient`

**Used By:** `UtilityServiceImpl.java`

**Key Functions:** account/meter lookup, bill payment, airtime top-up

**Related config:** `service-config.airtime-products` — providers with a product list force the user to
pick from it rather than typing a custom amount.





## Direct External Integrations

> **Gone:** the ipinfo.io **IP geolocation** integration has been REMOVED. `LocationClient`,
> `LocationServiceImpl` and `ServiceConfig.ipInfoToken` are all deleted — the application calls ipinfo.io
> nowhere and holds no token for it. Client IPs come from request headers (`behindCloudFlare` /
> `behindReverseProxy`); they are not geolocated. SMTP is now the only direct external integration.

### 1. Email Service (SMTP)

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
# No active profile here, on purpose — every environment MUST set SPRING_PROFILES_ACTIVE.
```

**How It Works:**
1. Application starts
2. Connects to Eureka (discovery-server)
3. Discovers config-server via Eureka
4. Loads configuration for the profile supplied by the environment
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
2. Failure response code lands in `reverseDebitOnlyResponseCodes`
3. A SAF entry is created for the transaction
4. The reversals poller attempts it, up to `maxReversalAttempts`

**Scope — narrower than it looks:**

- **Individual debits only, by direction.** A `DEBIT_REVERSAL` posts to BankersRealm when the original is a
  `BANK_TO_WALLET` (its bank debit), and to the **wallet platform** when it is a `WALLET_TO_BANK` (its wallet
  debit). No other extended type is reversed.
- **The wallet-side reversal ships OFF** (`service-config.wallet-debit-reversal-enabled`). ⚠️ **Prerequisite:**
  veengu-integration must accept a `REVERSAL` of a wallet debit. What is sent is the withdrawal leg as
  `processWalletToBank` sent it — `WITHDRAWAL` / `WALLET_TO_BANK`, same wallet, amount and
  `walletToBankParticipantId` — with `messageType` `REVERSAL`, `reference` `rev-<our reference>`,
  `originalReference` our reference and `originalUpstreamReference` the platform's own reference for the debit.
  That last one is whatever the platform handed back for the debit: the `upstreamReference` of its answer, which
  for a debit first answered `009` is the consent id. It is **absent** in one case — the debit was never answered
  at all and back office confirmed it by hand — so the platform must find the debit by `originalReference`
  alone, and when both are given they must name the same debit.
  It must answer `000` once the wallet is credited back, and must be **safe to repeat**: a reversal whose answer
  was lost is sent again under the same `rev-` reference (up to `max-reversal-attempts`), and a second one must
  not credit the wallet twice. Until a wallet platform build does this, leave the switch off.
- ⛔ **Bulk-debit reversals are DISABLED.** A `BULK_DEBIT_REVERSAL` entry is created **already
  `ABORTED`**, and the job that would have posted the bulk credit has its `@Scheduled` **commented out**.
  Reversing a basket debit unwinds the whole basket, so a child that fails after it strands its funds in
  the suspense until back office moves them by hand.
- **One entry of an INTERNAL basket CAN be refunded — ships OFF**
  (`service-config.bulk-entry-refund-enabled`, `util/BulkEntryRefund`). ⚠️ **Prerequisite:** bankers-realm must
  accept a payout whose destination is the account the basket was debited from: `TRANSFER` +
  `BULK_DISBURSEMENT`, `REQUEST`, the basket's debit reference, the entry's amount, the paying account as both
  `sourceAccount` (as every payout names it) and `destinationAccount`, narration `Refund of unpaid batch
  entry - <batch reference>`. It must pay it from the same pool the basket's debit funded, and answer `000`
  only once the paying account is credited. It **should** refuse to pay out of a basket more than that basket's
  debit put in: payouts of a basket share one reference, so that limit — not the reference — is what stops a
  repeated refund paying twice. online-banking for its part sends each refund once, and never again after a
  refusal or an unanswered request. Until a bankers-realm build does this, leave the switch off.
- **Credit reversal is an unimplemented TODO.** `reverseCreditResponseCodes` is configured but nothing
  acts on it.
- **ZIPIT reversals are owned by zimswitch-integration**, not by this application.

**Configuration:**
```java
// ServiceConfig.java
private int maxReversalAttempts = 25;
private int reversalWindowHours = 1;
private List<String> reverseCreditResponseCodes    = List.of();   // configured, but NOT implemented (todo)
private List<String> reverseDebitOnlyResponseCodes = List.of();   // the only list actually acted on
private List<String> reversalFinalResponseCodes    = List.of();   // final status codes
```

**Location:** `ServiceConfig.java`, `SafTransactionServiceImpl.java`, `TransactionProcessor.java`

**Scheduled Job:** `processPendingReversals` — **70s fixed delay** (45s initial), claims each row
`PENDING` → `PROCESSING` so only one node posts a reversal.

**See Also:** [scheduled-jobs.md](scheduled-jobs.md) for reversal job details





## Error Handling Across Integrations

### Timeout Handling

**One default, and a longer wait on the two money rails — there is no per-operation tiering.** Pinned in
`application.yaml`:

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          default:
            connect-timeout: 10000   # 10s
            read-timeout: 60000      # 60s
          veengu-integration:
            connect-timeout: 10000
            read-timeout: 90000      # 90s
          bankers-realm-integration:
            connect-timeout: 10000
            read-timeout: 90000      # 90s
```

⚠️ **A money rail's read timeout MUST exceed the upstream's own worst case.** The wallet platform can
take ~30 s on a transfer plus ~40 s confirming it settled, and bankers-realm's own upstream ceiling is
60 s. At 60 s online banking gave up at the same moment the upstream answered, so its verdict — including
"still being processed" — never arrived and the payment was left with no outcome at all.

⚠️ **A two-leg transfer can take up to 180 s** (bank ↔ wallet: two 90 s reads in a row).
`spring.lifecycle.timeout-per-shutdown-phase` (2m in config-vault) should exceed that, or a deploy's graceful
shutdown can cut a dispatch between its legs.

⚠️ **The read timeout is also a database concern.** Feign calls run **inside `@Transactional` methods**
in several flows, so the timeout is the longest a pooled DB connection can be held hostage by a slow
upstream: 60s by default, 90s on the two money rails' lookups (balance, statement, account enquiry).
Payment dispatch releases its connection for the round trip. Raise a timeout and you shorten the time it
takes a sick upstream to exhaust the connection pool.

Override per environment/client via config-server.

**Fallback:** Return timeout error to user, log for investigation

**Location:** `src/main/resources/application.yaml`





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
   - Any API key is stored in config-server (encrypted) — never in source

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

⚠️ **There are none.** `spring-boot-starter-actuator` is **not a dependency**, and `SecurityConfig` does
not permit `/actuator/**`. No Feign-client metrics, no cache hit rates, no HTTP health endpoint — any
runbook pointing a probe or a scrape at `/actuator/...` is pointing at nothing.

**What you actually have:** the application logs (call sites log outcome and reference), and
`/admin/audit/dashboard` for the audit pipeline's own health.

**To add metrics:** add the actuator starter, expose only `health,info`, and **secure it in
`SecurityConfig` before exposing anything** — see [configuration.md](configuration.md#health--monitoring).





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
- ⚠️ 2FA tokens are logged in clear if `serviceConfig.logClearToken = true` — it **defaults to `false`** and is for local development only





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
