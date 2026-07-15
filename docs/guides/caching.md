# Caching Strategy

**Last Updated:** July 2026

This document explains the caching implementation in the Online Banking application, including what is cached, where, and why.

## Table of Contents

- [Overview](#overview)
- [Hazelcast Configuration](#hazelcast-configuration)
- [Cache Configuration](#cache-configuration)
- [Hazelcast Maps](#hazelcast-maps)
- [Spring Cache Annotations](#spring-cache-annotations)
- [Success-Only Caching (House Idiom)](#success-only-caching-house-idiom)
- [Cache Access Patterns](#cache-access-patterns)
- [Cache Monitoring](#cache-monitoring)
- [Caching Best Practices](#caching-best-practices)
- [Troubleshooting](#troubleshooting)
- [Related Documentation](#related-documentation)





## Overview

The Online Banking application uses **Hazelcast** as its primary distributed caching solution with **Spring Cache abstraction** for declarative caching.

**Caching Technology:**
- **Hazelcast IMDG** - Distributed in-memory data grid (shared across application instances)
- **Spring Cache** - Declarative caching via `@Cacheable`, `@CacheEvict`, `@CachePut` annotations

**Why Hazelcast?**
- Distributed cache (shared across multiple instances)
- Automatic data replication
- Cluster-aware (scales with application)
- Built-in TTL (time-to-live) support
- Spring Cache integration

**What is NOT cached:** nothing on the money path. No `Transaction`, `Batch` or `QueuedAction` is ever
served from cache — the caches hold upstream reference data, enquiry responses and read models only.

## Success-Only Caching (House Idiom)

Every cache fronting an **upstream call** MUST refuse to store a failed response:

```java
@Cacheable(value = "account-inquiry",
        key = "#accountNumber + '-' + ...",
        unless = "#result == null || !'000'.equals(#result.responseCode)")
public AccountInquiryResponseDto getAccountDetails(...) { ... }
```

Without the `unless`, one upstream blip is cached and **every** user is told the account does not
exist until the TTL expires. Poisoning a cache with a failure turns a transient outage into a
sticky one. Applied on `account-inquiry` and both `utility-inquiry` methods; copy it onto any new
upstream-backed cache.





## Hazelcast Configuration

**Configuration File:** `src/main/resources/hazelcast.yaml`

**Cluster Name:** `online-banking`

**Network Mode:** TCP-IP (multicast disabled for cloud compatibility)

```yaml
hazelcast:
  cluster-name: online-banking
  management-center:
    scripting-enabled: false
  network:
    join:
      multicast:
        enabled: false
      tcp-ip:
        enabled: true
        member-list:
          - 127.0.0.1
```

**Location:** `hazelcast.yaml:1-12`

**Cluster Setup:**
- TCP-IP mode for cloud/container environments
- Member list configured (can be dynamic in production)
- Each application instance joins cluster on startup
- Automatic member discovery among configured members





## Cache Configuration

**Configuration Class:** `src/main/java/zw/co/innbucks/online/banking/config/CacheConfig.java`

**Key Components:**
1. **@EnableCaching** - Enables Spring Cache abstraction
2. **Hazelcast Config Bean** - Loads hazelcast.yaml configuration
3. **CustomCacheMetricsRegistrar** - Registers caches with Spring Boot Actuator metrics

**Location:** `CacheConfig.java:14-41`

```java
@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public Config hazelCastConfig() {
        return new ClasspathYamlConfig("hazelcast.yaml");
    }
}
```

**Metrics Integration:**
- All configured caches are registered with Spring Boot Actuator
- Cache statistics available via `/actuator/metrics/cache.*`
- Enables monitoring of hit rates, eviction counts, and cache sizes

**Location:** `CacheConfig.java:32-39`





## Hazelcast Maps

**All TTLs live in `src/main/resources/hazelcast.yaml`.** Ten maps are TTL-configured there; two more
(`credentialCache`, `permissionsCache`) exist only because a `@Cacheable` names them, and so inherit
the Hazelcast default (no TTL).

| Map | TTL | Written by | Purpose |
|-----|-----|-----------|---------|
| `statement-data` | 12h | `CacheServiceImpl` (programmatic) | Full account statements |
| `statement-references` | 12h | `CacheServiceImpl` (programmatic) | Statement lookup key → reference |
| `available-banks` | 12h | `CacheServiceImpl` (programmatic) | Bank directory |
| `exchange-rates` | 32m | `AuthProfileServiceImpl` | FX rates |
| `account-inquiry` | 5m | `TransactionServiceImpl` | Upstream balance/name enquiry |
| `utility-inquiry` | 5m | `UtilityServiceImpl` | Bill-payment account lookups |
| `account-branches` | 1h | `SystemSettingServiceImpl` | Branch codes (evicted on settings change) |
| `eligiblePermissions` | 1h | `PermissionServiceImpl` | Assignable permissions per role prefix |
| `userCache` | 1h | `UserService` | User count (evicted on user create/delete) |
| `audit-stats` | 2m | `AuditStatsServiceImpl` | Audit dashboard aggregates |
| `credentialCache` | — | `CredentialServiceImpl` | Credential by username |
| `permissionsCache` | — | `PermissionServiceImpl` | Permission by name |

### 1. Statement Data Cache

**Map Name:** `statement-data`

**TTL:** 43,200 seconds (12 hours)

**Purpose:** Cache full account statements to reduce load on external services

**Data Structure:** `Map<String, StatementDto>`

**Key:** Statement reference ID

**Value:** Complete statement data with transactions

**Use Case:**
- User requests account statement
- Statement fetched from external service (Auth Profile)
- Cached for 12 hours
- Subsequent requests served from cache

**Trade-off:** Statements can be up to 12 hours stale

**Recommendation:** Reduce TTL to 1-2 hours for more current data

**Location:** `hazelcast.yaml:14-15`, `CacheServiceImpl.java:21-28`

**Code Example:**
```java
@Override
public void cacheFullStatement(String reference, StatementDto statementDto) {
    getStatementDataCache().put(reference, statementDto);
}
```




### 2. Statement References Cache

**Map Name:** `statement-references`

**TTL:** 43,200 seconds (12 hours)

**Purpose:** Map statement lookup keys to reference IDs

**Data Structure:** `Map<String, String>`

**Key:** Statement lookup key (account + date range hash)

**Value:** Statement reference ID

**Use Case:**
- User requests statement for account and date range
- Check if reference exists in cache
- If exists, fetch statement data using reference
- Avoids regenerating statement reference

**Location:** `hazelcast.yaml:16-17`, `CacheServiceImpl.java:22-34`

**Code Example:**
```java
@Override
public void cacheStatementReference(String statementKey, String reference) {
    getStatementReferenceCache().put(statementKey, reference);
}
```





### 3. Available Banks Cache

**Map Name:** `available-banks`

**TTL:** 43,200 seconds (12 hours)

**Purpose:** Cache list of banks available for RTGS and bank transfers

**Data Structure:** `Map<String, List<BankDto>>`

**Key:** the literal `"all"` — the whole directory is one entry

**Value:** List of bank details (name, code, supported tran types incl. ZIPIT eligibility)

**Use Case:**
- User initiates an RTGS or ZIPIT transfer
- Application displays the dropdown of available banks
- Banks fetched from AuthProfileInterface once, then filtered per `BankTranType` in memory
- Cached for 12 hours to reduce API calls

**Trade-off:** A newly onboarded bank (or a bank newly ZIPIT-eligible) won't appear for up to 12 hours

**Location:** `hazelcast.yaml`, `CacheServiceImpl.getBanks()` / `cacheBanks()` — accessed
**programmatically**, not via `@Cacheable`, which is why it does not show up in an annotation search.





### 4. Exchange Rates Cache

**Map Name:** `exchange-rates`

**TTL:** 1,920 seconds (32 minutes)

**Purpose:** Cache foreign exchange rates for multi-currency transactions

**Data Structure:** `Map<String, List<ExchangeRateDto>>`

**Key:** Cache key (e.g., "current-rates")

**Value:** List of exchange rates (currency pairs and rates)

**Use Case:**
- User views transaction form with currency conversion
- Application fetches current exchange rates
- Cached for 32 minutes
- Refreshed automatically after expiration

**Rationale:**
- Exchange rates change frequently but not every second
- 32-minute TTL balances accuracy with performance
- Reduces load on external FX services

**Location:** `hazelcast.yaml`, `AuthProfileServiceImpl.getExchangeRates()`

**Code Example:**
```java
@Override
@Cacheable(value = "exchange-rates")
public List<ExchangeRateDto> getExchangeRates() {
    return authProfileClient.getExchangeRates();
}
```




### 5. Account Inquiry Cache

**Map Name:** `account-inquiry`

**TTL:** 300 seconds (5 minutes)

**Purpose:** Cache the upstream account enquiry (name + balance) that every transfer form, account
link and source-account picker triggers. **This is why `ClientAccount` stores no balance** — the
balance is always an enquiry.

**Key:** `accountNumber + '-' + currency` (or `NONE`)

**Success-only:** `unless = "#result == null || !'000'.equals(#result.responseCode)"` — a failed
enquiry is never cached, so one core-banking blip cannot make an account look non-existent for the
next 5 minutes.

**TTL rationale:** short. A balance is the most perishable thing in the system; 5 minutes only
collapses the burst of repeat enquiries a single form fill produces.

**Location:** `TransactionServiceImpl.getAccountDetails(...)` — also annotated
`@Transactional(propagation = NOT_SUPPORTED)` so the class-level transaction does not hold a pooled DB
connection across the upstream round trip.




### 6. Utility Inquiry Cache

**Map Name:** `utility-inquiry`

**TTL:** 300 seconds (5 minutes)

**Purpose:** Cache bill-payment account lookups against the utility aggregator (validating a meter or
subscriber number before payment).

**Key:** prefixed by audience — `'client-'` / `'bo-'` + provider + product + destination account
(+ currency for the client path). The prefix keeps the two flows from sharing entries.

**Success-only:** same `unless` guard as `account-inquiry`.

**Location:** `UtilityServiceImpl.clientInquiry(...)` / `backOfficeInquiry(...)`




### 7. Account Branches Cache

**Map Name:** `account-branches`

**TTL:** 3,600 seconds (1 hour)

**Purpose:** Cache the branch-code mapping held in `system_settings`, read on every transfer form and
batch validation.

**Eviction:** `@CacheEvict(value = "account-branches", allEntries = true)` on the system-setting
write paths — a settings change can alter the mapping, so it drops immediately rather than waiting out
the hour. The TTL is the safety net.

**Location:** `SystemSettingServiceImpl.getAccountBranches()`




### 8. Eligible Permissions Cache

**Map Name:** `eligiblePermissions`

**TTL:** 3,600 seconds (1 hour)

**Purpose:** Cache the assignable permission list per role prefix — read every time the admin role or
user form renders the permission matrix.

**Key:** `#rolePrefix`

**Rationale:** the `permissions` table only changes when a release adds a `SystemPermission` value,
so an hour of staleness costs nothing and saves a query on every form render.

**Location:** `PermissionServiceImpl.getUserEligiblePermissions(...)`




### 9. Audit Stats Cache

**Map Name:** `audit-stats`

**TTL:** 120 seconds (2 minutes)

**Purpose:** Cache the `/admin/audit/dashboard` aggregates. Each refresh is several `GROUP BY` passes
over an `audit_logs` partition.

**TTL rationale:** the numbers are a picture of today's activity, not a live feed. **Nothing evicts
this** — it ages out and recomputes.

**⚠️ Deliberately NOT cached: audit trail *health*** (recording on/off, last record, fallback backlog,
partition runway). Every failure mode of an audit trail is silent, so a cached "healthy" would be the
one thing that must never go stale.

**Location:** `AuditStatsServiceImpl.getDashboardStats()`





## Spring Cache Annotations

The application uses Spring's declarative caching via annotations on service methods.

### 1. Credential Cache

**Cache Name:** `credentialCache`

**TTL:** Inherited from Hazelcast default configuration (no specific TTL configured)

**Purpose:** Cache user credentials to avoid database lookups on every request

**Annotation:** `@Cacheable(value = "credentialCache")`

**Location:** `CredentialServiceImpl.java:73`

**Code Example:**
```java
@Override
@Cacheable(value = "credentialCache")
public Optional<Credential> findByUsername(String username) {
    return credentialRepository.findByUsername(username);
}
```

**Use Case:**
- User logs in or accesses protected resource
- Credentials loaded from database first time
- Subsequent lookups served from cache
- Reduces database load for authentication

**Cache Key:** Username (automatically generated by Spring)

**Eviction:** Manual via `@CacheEvict` or application restart

**⚠️ Warning:** No TTL configured - credentials cached indefinitely until eviction

**Recommendation:** Configure TTL (e.g., 30 minutes) to ensure credential updates take effect





### 2. Permissions Cache

**Cache Name:** `permissionsCache`

**TTL:** Inherited from Hazelcast default configuration

**Purpose:** Cache system permissions to avoid repeated database queries

**Annotation:** `@Cacheable(value = "permissionsCache")`

**Location:** `PermissionServiceImpl.java:55`

**Code Example:**
```java
@Override
@Cacheable(value = "permissionsCache")
public Optional<Permission> getPermissionByName(SystemPermission permissionName) {
    return permissionRepository.findByName(permissionName);
}
```

**Use Case:**
- Application checks user permissions for authorization
- Permissions loaded from database first time
- Cached for subsequent authorization checks
- Reduces database queries for RBAC

**Cache Key:** Permission name (enum value)

**Rationale:** Permissions are static data that rarely changes

**⚠️ Warning:** No TTL configured - permission changes require cache eviction or restart





### 3. User Cache

**Cache Name:** `userCache`

**TTL:** 3,600 seconds (1 hour) — configured in `hazelcast.yaml`

**Purpose:** Cache user count for dashboard statistics

**Annotation:** `@Cacheable(value = "userCache", key = "#root.methodName")`

**Location:** `UserService.getNumberOfUsers()`

**Code Example:**
```java
@Cacheable(value = "userCache", key = "#root.methodName")
public long getNumberOfUsers() {
    return userRepository.count();
}
```

**Eviction:** `@CacheEvict(value = "userCache", allEntries = true)` on the user create/delete paths, so
the dashboard count moves the moment a user is added or removed. **The TTL is the safety net** — it
self-heals any mutation path that slips past eviction.

**Cache Key:** Method name (`getNumberOfUsers`)





> The other annotation-driven caches (`exchange-rates`, `account-inquiry`, `utility-inquiry`,
> `account-branches`, `eligiblePermissions`, `audit-stats`) are documented under
> [Hazelcast Maps](#hazelcast-maps), since they have TTLs configured there.





## Cache Access Patterns

### Pattern 1: Cache-Aside (Lazy Loading)

**Description:** Data loaded into cache on first access (cache miss), subsequent accesses served from cache

**Used For:** Statements, banks, exchange rates, user credentials

**Flow:**
1. Check cache first
2. If cache hit → return cached data
3. If cache miss → fetch from source (database or external service)
4. Store in cache
5. Return data

**Example:**
```java
public List<ExchangeRateDto> getExchangeRates() {
    // Spring Cache handles this automatically with @Cacheable
    // 1. Check exchange-rates cache
    // 2. If found, return cached rates
    // 3. If not found, call authProfileClient.getExchangeRates()
    // 4. Cache result
    // 5. Return rates
    return authProfileClient.getExchangeRates();
}
```

**Advantages:**
- Only cache data that's actually used
- Automatic cache population
- Simple to implement

**Disadvantages:**
- First request (cache miss) is slower
- Cache warming not automatic





### Pattern 2: Time-Based Expiration

**Description:** Most caches use TTL (time-to-live) for automatic expiration and refresh

**TTL Configuration:** see the [map table](#hazelcast-maps). Ranges from 2 minutes (`audit-stats`) to
12 hours (statements, banks). `credentialCache` and `permissionsCache` have **no TTL** (⚠️ indefinite
until evicted or restarted).

**Advantages:**
- Automatic stale data removal
- No manual invalidation needed
- Simple to configure

**Disadvantages:**
- Data can be stale for up to TTL duration
- No way to force immediate refresh (without restart)





### Pattern 3: Programmatic Cache Management

**Description:** Manual cache operations via `CacheService`

**Used For:** Statement caching with custom logic

**Operations:**
- `cacheFullStatement(reference, statementDto)` - Store statement
- `getFullStatement(reference)` - Retrieve statement
- `cacheStatementReference(key, reference)` - Store reference mapping
- `getStatementReference(key)` - Retrieve reference
- `removeStatementReference(reference)` - Manual eviction

**Location:** `CacheService.java`, `CacheServiceImpl.java`

**Advantages:**
- Fine-grained control over caching
- Custom eviction logic
- Explicit cache operations

**Disadvantages:**
- More code to maintain
- Risk of cache inconsistency if not managed properly





## Cache Monitoring

### Actuator Metrics

**Endpoint:** `/actuator/metrics/cache.*`

**Available Metrics:**
- `cache.gets` - Total cache get operations
- `cache.puts` - Total cache put operations
- `cache.evictions` - Total evictions
- `cache.size` - Current cache size
- `cache.hit.ratio` - Cache hit rate (percentage)

**Registration:** `CacheConfig.java:32-39` (CustomCacheMetricsRegistrar)

**Usage:**
```bash
# View all cache metrics
curl http://localhost:7095/actuator/metrics/cache.gets

# View hit ratio for specific cache
curl http://localhost:7095/actuator/metrics/cache.hit.ratio?tag=cache:exchange-rates
```

**Monitoring Recommendations:**
- Monitor hit ratios (target: >80% for static data, >50% for dynamic data)
- Alert on low hit ratios (indicates ineffective caching)
- Track cache sizes to prevent memory issues
- Monitor eviction rates





## Caching Best Practices

### Current Implementation

**Strengths:**
- ✅ Distributed caching with Hazelcast
- ✅ Automatic cache registration with Actuator
- ✅ Success-only caching on every upstream-backed map (a failed response is never stored)
- ✅ Eviction, not just TTL, where correctness demands it (`userCache`, `account-branches`)
- ✅ Nothing on the money path is cached
- ✅ Declarative caching with Spring annotations

**Areas for Improvement:**
- ⚠️ No TTL for `credentialCache` / `permissionsCache` (indefinite caching)
- ⚠️ Long TTL for statements and banks (12 hours may be too long)
- ⚠️ No cache invalidation API
- ⚠️ No cache warming on startup





### Recommendations

#### 1. Configure TTL for the Two Remaining Caches

**Current:** `credentialCache` and `permissionsCache` have no TTL.

**Recommendation:** Add TTL configuration in `hazelcast.yaml`

```yaml
map:
  credentialCache:
    time-to-live-seconds: 1800  # 30 minutes
  permissionsCache:
    time-to-live-seconds: 3600  # 1 hour
```

**Rationale:**
- Credentials change (password reset, account lock) — a stale entry keeps a locked account usable
  until eviction
- Permissions change when a release adds a `SystemPermission` value





#### 2. Reduce Statement Cache TTL

**Current:** 12 hours

**Recommendation:** Reduce to 1-2 hours

**Rationale:**
- 12 hours is too long for financial data
- Users expect recent transactions to appear
- Balance between performance and data freshness





#### 3. Implement Cache Invalidation Endpoint

**Current:** No way to manually clear caches

**Recommendation:** Add admin endpoint to clear specific caches

```java
@RestController
@RequestMapping("/api/admin/cache")
@PreAuthorize("hasRole('ADMIN')")
public class CacheManagementController {

    @Autowired
    private CacheManager cacheManager;

    @DeleteMapping("/{cacheName}")
    public void clearCache(@PathVariable String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }
}
```

**Use Cases:**
- Force refresh of banks after new bank added
- Clear credential cache after bulk password reset
- Manual refresh during troubleshooting





#### 4. Implement Cache Warming

**Current:** Caches start empty on startup (cold cache)

**Recommendation:** Pre-load frequently accessed data on startup

```java
@Component
public class CacheWarmer {

    @Autowired
    private AuthProfileService authProfileService;

    @EventListener(ApplicationReadyEvent.class)
    public void warmCaches() {
        log.info("Warming caches on startup...");
        authProfileService.getExchangeRates();  // Loads exchange rates
        // ... load other frequently accessed data
    }
}
```

**Benefits:**
- Faster response times for initial requests
- Predictable performance





#### 5. Monitor and Alert on Cache Metrics

**Recommendation:** Set up monitoring and alerts

**Thresholds:**
- Alert if hit ratio < 50% for any cache
- Alert if cache size exceeds 80% of max capacity
- Alert if eviction rate is unexpectedly high

**Tools:**
- Prometheus + Grafana
- ELK Stack (Elasticsearch, Logstash, Kibana)
- Application monitoring (New Relic, Datadog)





#### 6. Document Cache Dependencies

**Current:** Limited documentation of what depends on cached data

**Recommendation:** Document in code comments

```java
/**
 * Cache exchange rates for 32 minutes
 *
 * Dependencies:
 * - Transaction forms (displays current rates)
 * - Batch payment processing (uses rates for conversion)
 *
 * Staleness impact: Low (rates don't change drastically in 32 min)
 */
@Cacheable(value = "exchange-rates")
public List<ExchangeRateDto> getExchangeRates() {
    // ...
}
```





## Troubleshooting

### High Memory Usage

**Symptom:** Application memory consumption increases over time

**Check:**
1. Hazelcast cache sizes via `/actuator/metrics/cache.size`
2. Number of cache entries
3. Size of cached objects (use heap dump analysis)

**Solutions:**
- Configure max-size for Hazelcast maps
- Reduce TTL values
- Implement eviction policies (LRU, LFU)





### Low Cache Hit Rates

**Symptom:** Cache hit ratio < 50%

**Check:**
1. Cache hit ratio via `/actuator/metrics/cache.hit.ratio`
2. Access patterns (are cached items accessed multiple times?)
3. TTL configuration (is data expiring too quickly?)

**Solutions:**
- Increase TTL if data doesn't change frequently
- Review what's being cached (cache only frequently accessed data)
- Implement cache warming for predictable access patterns





### Stale Data Issues

**Symptom:** Users see outdated information

**Check:**
1. TTL values for affected cache
2. When data was last updated at source
3. Cache eviction logs

**Solutions:**
- Reduce TTL for time-sensitive data
- Implement manual cache invalidation
- Use cache update strategies (@CachePut) alongside @Cacheable





### Hazelcast Cluster Issues

**Symptom:** Caches not shared across instances, data inconsistency

**Check:**
1. Hazelcast cluster membership (logs show "Members {1}")
2. Network connectivity between instances
3. Firewall rules (port 5701 must be open)
4. Member list configuration in hazelcast.yaml

**Solutions:**
- Verify TCP-IP member list is correct
- Check network connectivity: `telnet <instance-ip> 5701`
- Review Hazelcast logs for connection errors





### Cache Not Working

**Symptom:** Data fetched from source every time (no caching)

**Check:**
1. `@EnableCaching` is present on configuration class
2. Method has `@Cacheable` annotation
3. Method is called from outside the same class (Spring proxy requirement)
4. Cache name matches Hazelcast map configuration

**Common Mistake:**
```java
public class MyService {

    @Cacheable("myCache")
    public String getData() { ... }

    public String process() {
        return getData();  // ❌ Cache not applied (same class call)
    }
}
```

**Fix:** Call cached method from another class or use self-injection





## Related Documentation

- **[configuration.md](configuration.md)** - Hazelcast configuration details
- **[security-analysis.md](security-analysis.md)** - Security implications of caching
- **[potential-issues.md](potential-issues.md)** - Known caching issues
