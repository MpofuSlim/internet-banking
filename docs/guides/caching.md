# Caching Strategy

**Last Updated:** January 2026

This document explains the caching implementation in the Online Banking application, including what is cached, where, and why.

## Table of Contents

- [Overview](#overview)
- [Hazelcast Configuration](#hazelcast-configuration)
- [Cache Configuration](#cache-configuration)
- [Hazelcast Maps](#hazelcast-maps)
- [Spring Cache Annotations](#spring-cache-annotations)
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

The application defines 4 distributed Hazelcast maps for caching different types of data.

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

**Key:** Cache key (e.g., "all-banks" or country code)

**Value:** List of bank details (name, code, branch codes)

**Use Case:**
- User initiates RTGS or bank transfer
- Application displays dropdown of available banks
- Banks fetched from external service once
- Cached for 12 hours to reduce API calls

**Rationale:**
- Bank lists don't change frequently
- Reduces latency for transaction forms
- Reduces load on external bank lookup services

**Trade-off:** New banks won't appear immediately (up to 12-hour delay)

**Recommendation:** Reduce TTL to 6 hours or implement manual cache refresh endpoint

**Location:** `hazelcast.yaml:18-19`

**Note:** No direct usage found in codebase (may be used by core library)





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

**Location:** `hazelcast.yaml:20-21`, `AuthProfileServiceImpl.java:37-38`

**Code Example:**
```java
@Override
@Cacheable(value = "exchange-rates")
public List<ExchangeRateDto> getExchangeRates() {
    return authProfileClient.getExchangeRates();
}
```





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

**TTL:** Inherited from Hazelcast default configuration

**Purpose:** Cache user count for dashboard statistics

**Annotation:** `@Cacheable(value = "userCache", key = "#root.methodName")`

**Location:** `UserService.java:326`

**Code Example:**
```java
@Cacheable(value = "userCache", key = "#root.methodName")
public long getNumberOfUsers() {
    return userRepository.count();
}
```

**Use Case:**
- Dashboard displays total user count
- Count calculated once and cached
- Subsequent page loads use cached value
- Reduces expensive COUNT queries

**Cache Key:** Method name (`getNumberOfUsers`)

**Trade-off:** User count may be stale

**Recommendation:** Configure short TTL (e.g., 5-10 minutes) for acceptable staleness





### 4. IP Location Cache

**Cache Name:** `ipLocation`

**TTL:** Inherited from Hazelcast default configuration

**Purpose:** Cache IP geolocation lookups to avoid repeated external API calls

**Annotation:** `@Cacheable(value = "ipLocation")`

**Location:** `LocationClient.java:16`

**Code Example:**
```java
@GetMapping("/{clientIp}")
@Cacheable(value = "ipLocation")
LocationDto getLocation(@PathVariable("clientIp") String clientIp,
                       @RequestParam("token") String token);
```

**Use Case:**
- User logs in from IP address
- Application looks up IP geolocation (country, city)
- Result cached for future logins from same IP
- Reduces calls to IP info service

**Cache Key:** Client IP address

**Rationale:**
- IP geolocation doesn't change (for static IPs)
- External API has rate limits
- Improves login performance

**Trade-off:** Mobile/dynamic IPs may have stale location data

**Recommendation:** Configure TTL (e.g., 24 hours) to refresh occasionally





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

**Description:** All caches use TTL (time-to-live) for automatic expiration and refresh

**Used For:** All caches in the application

**TTL Configuration:**
- Statement data: 12 hours
- Exchange rates: 32 minutes
- User credentials: No TTL (⚠️ indefinite)
- Permissions: No TTL (⚠️ indefinite)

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
curl http://localhost:8080/actuator/metrics/cache.gets

# View hit ratio for specific cache
curl http://localhost:8080/actuator/metrics/cache.hit.ratio?tag=cache:exchange-rates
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
- ✅ Reasonable TTL for exchange rates (32 min)
- ✅ Declarative caching with Spring annotations

**Areas for Improvement:**
- ⚠️ No TTL for credential/permission caches (indefinite caching)
- ⚠️ Long TTL for statements (12 hours may be too long)
- ⚠️ Long TTL for banks (12 hours may be too long)
- ⚠️ No cache invalidation API
- ⚠️ No cache warming on startup





### Recommendations

#### 1. Configure TTL for All Caches

**Current:** Some caches have no TTL (credentialCache, permissionsCache, userCache, ipLocation)

**Recommendation:** Add TTL configuration in hazelcast.yaml

```yaml
map:
  credentialCache:
    time-to-live-seconds: 1800  # 30 minutes
  permissionsCache:
    time-to-live-seconds: 3600  # 1 hour
  userCache:
    time-to-live-seconds: 300   # 5 minutes
  ipLocation:
    time-to-live-seconds: 86400 # 24 hours
```

**Rationale:**
- Credentials can change (password reset, account lock)
- Permissions can be modified by admin
- User count should be relatively current
- IP location doesn't change often (can be cached longer)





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
