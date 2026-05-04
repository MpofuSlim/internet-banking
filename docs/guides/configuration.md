# Configuration & Deployment

**Last Updated:** January 2026

This document explains how the Online Banking application is configured and deployed.

## Table of Contents

- [Configuration Management](#configuration-management)
- [Key Configuration Properties](#key-configuration-properties)
- [Deployment Profiles](#deployment-profiles)
- [Deployment Architecture](#deployment-architecture)
- [Build Configuration](#build-configuration)
- [Environment Variables](#environment-variables)
- [Logging Configuration](#logging-configuration)
- [Monitoring Endpoints](#monitoring-endpoints)
- [Secrets Management](#secrets-management)
- [High Availability Setup](#high-availability-setup)
- [Performance Tuning](#performance-tuning)
- [Troubleshooting](#troubleshooting)
- [Deployment Checklist](#deployment-checklist)
- [Configuration Best Practices](#configuration-best-practices)
- [Related Documentation](#related-documentation)





## Configuration Management

### Spring Cloud Config

The application uses **Spring Cloud Config** for externalized configuration.

**Configuration File:** `src/main/resources/application.yaml`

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

**Location:** `src/main/resources/application.yaml`





### Configuration Layers

**1. Default (Built-in):** `application.yaml`
- Application name
- Config server settings
- Active profile

**2. Profile-Specific (Externalized):** From config-server
- Database credentials
- External service URLs (BankersRealm, Veengu, Auth Profile)
- Email/SMS gateway settings
- Session timeout values
- 2FA configuration

**3. Environment Variables (Container/Cloud):**
- Override sensitive values
- Container-specific settings
- JVM options





## Key Configuration Properties

### Application Configuration

**File:** `src/main/java/zw/co/innbucks/online/banking/config/ServiceConfig.java`

**Configuration Prefix:** `service-config`

```yaml
service-config:
  app-name: "InnBucks Online Banking"
  app-base-url: "http://3.214.51.211:7095/"
  two-factor-auth-enabled: true
  user-max-concurrent-sessions: 1
  max-user-pending-actions: 5
  max-token-verification-attempts: 5
  max-token-resend-attempts: 5
  max-statement-days: 365
  default-token-expiry: 10  # minutes
  auth-token-expiry: 15  # minutes
  password-reset-token-expiry: 60  # minutes
```

**Key Settings:**
- **user-max-concurrent-sessions:** Maximum number of concurrent sessions per user (default: 1)
- **two-factor-auth-enabled:** Enable/disable 2FA (default: true)
- **max-user-pending-actions:** Maximum pending approval actions per user (default: 5)
- **max-statement-days:** Maximum statement date range (default: 365 days)

**Location:** `ServiceConfig.java:12-45`





### Security Configuration

**BCrypt Password Hashing:**
```yaml
# Built-in - not configurable
bcrypt.rounds: 10
```

**Session Configuration:**
```yaml
server:
  servlet:
    session:
      timeout: 30m  # 30 minutes
      cookie:
        http-only: true
        secure: true  # In production
```

**Default Admin Password:**
```yaml
app:
  security:
    default-admin-password: "admin16208P@sswOrD"
```

**⚠️ WARNING:** Change default admin password immediately after first deployment

**Location:** `AppConfig.java:44`





### Email Configuration

**Notification Settings:**
```yaml
service-config:
  notification-sender-email: "banking@innbucks.co.zw"
  notification-sender-name: "Online Banking"
```

**Spring Mail Configuration:**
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

**Externalized via Config Server**





### Database Configuration

**PostgreSQL Settings:**
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/online_banking
    username: <db-username>
    password: <db-password>
    driver-class-name: org.postgresql.Driver
  jpa:
    hibernate:
      ddl-auto: validate  # Production: validate, Dev: update
    show-sql: false  # Production: false, Dev: true
    properties:
      hibernate:
        dialect: org.hibernate.dialect.PostgreSQLDialect
        format_sql: true
```

**Connection Pool:**
```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 20
      minimum-idle: 5
      connection-timeout: 30000
```

**Externalized via Config Server**





### Scheduled Job Configuration

**Token Cleaner Schedule:**
```yaml
service-config:
  token-cleaner-cron-schedule: "0 0/20 * * * ?"  # Every 20 minutes
```

**Batch Account Validation:**
```yaml
service-config:
  batch-account-validation-cron-schedule: "0 0/2 * * * ?"  # Every 2 minutes
```

**Standing Order Processor:**
```yaml
app:
  job:
    schedule:
      standing-orders: "0 */5 7-17 * * MON-FRI"  # Every 5 min, 7am-5pm Mon-Fri (Africa/Harare)
```
Property override on the `@Scheduled` cron in `StandingOrderProcessor`. 07:00 start gives ~2h cushion before Trustlink's 09:00 RTGS dispatch window. Leave this off in test profiles where the cron is unwanted by adding `${app.job.schedule.standing-orders:-}` (a hyphen disables the schedule).

**Standing Order business rules:**
```yaml
service-config:
  standing-order-max-retries: 2          # retries within one occurrence
  standing-order-auto-pause-threshold: 3 # consecutive failed occurrences before auto-pause
  standing-order-max-occurrences: 12     # cap on totalOccurrences at creation
  standing-order-max-months: 12          # cap on (endDate − startDate) in months
  standing-order-execution-day-cap: 28   # cap day-of-month for monthly cadence
```
Override per env if regulators or business adjust mandate length / retry policy.

**Location:** `ServiceConfig.java`, `StandingOrderProcessor.java`

See **[scheduled-jobs.md](scheduled-jobs.md)** for complete job documentation.





### External Service Configuration

**Transaction Processing:**
```yaml
service-config:
  wallet-to-rtgs-suspense: "2002256793030"
  wallet-to-bank-suspense: "2003726356628"
  bank-to-wallet-suspense: "2005888155805"
  bank-to-wallet-participant-id: "910730e8-8126-4f55-a6f4-1e3ba84faa8a"
```

**Reversal Configuration:**
```yaml
service-config:
  max-reversal-attempts: 25
  reversal-window-hours: 1
  reverse-credit-response-codes:
    - "00"
    - "01"
  reverse-debit-only-response-codes:
    - "51"
  reversal-final-response-codes:
    - "00"
    - "96"
```

**Location:** `ServiceConfig.java:35-42`





### IP Geolocation

**IP Info Token:**
```yaml
service-config:
  ip-info-token: "6175a4681ff06a"
```

**Used For:** IP-based location tracking for audit and security

**Location:** `ServiceConfig.java:32`





## Deployment Profiles

### Development Profile (`dev`)

**Characteristics:**
- Local configuration
- Verbose logging (DEBUG level)
- 2FA token logging enabled
- H2 in-memory database (optional)
- Mock external services (optional)

**Activation:**
```bash
mvn spring-boot:run -Dspring.profiles.active=dev
```





### Staging Profile (`staging`)

**Characteristics:**
- Staging config server
- Test external services
- INFO level logging
- PostgreSQL database
- 2FA enabled
- Mirrors production setup

**Active Profile:** Currently active (see `application.yaml`)

**Activation:**
```bash
java -jar online-banking.jar --spring.profiles.active=staging
```





### Production Profile (`prod`)

**Characteristics:**
- Production config server
- Live external services
- WARN/ERROR level logging
- PostgreSQL database (production instance)
- Strict security settings
- Session timeout: 30 minutes
- High availability setup

**Activation:**
```bash
java -jar online-banking.jar --spring.profiles.active=prod
```





## Deployment Architecture

### Traditional Deployment

**Application Server:**
- Spring Boot embedded Tomcat
- Java 17 JVM
- Systemd service (Linux) or Windows Service

**Configuration:**
1. Build JAR: `mvn clean package`
2. Copy JAR to server
3. Set environment variables
4. Start service:
   ```bash
   java -jar online-banking.jar \
     --spring.profiles.active=prod \
     --server.port=8080
   ```

**Systemd Service Example:**
```ini
[Unit]
Description=InnBucks Online Banking
After=network.target

[Service]
User=innbucks
WorkingDirectory=/opt/online-banking
ExecStart=/usr/bin/java -jar online-banking.jar --spring.profiles.active=prod
Restart=on-failure

[Install]
WantedBy=multi-user.target
```





### Container Deployment (Docker)

**Dockerfile:**
```dockerfile
FROM eclipse-temurin:17-jre

WORKDIR /app
COPY target/online-banking.jar app.jar

ENV SPRING_PROFILES_ACTIVE=prod
ENV JAVA_OPTS="-Xmx2g -Xms1g"

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
```

**Build:**
```bash
docker build -t innbucks/online-banking:1.0.5 .
```

**Run:**
```bash
docker run -d \
  -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e CONFIG_SERVER_URL=http://config-server:8888 \
  innbucks/online-banking:1.0.5
```





### Kubernetes Deployment

**Deployment YAML:**
```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: online-banking
  namespace: innbucks
spec:
  replicas: 3
  selector:
    matchLabels:
      app: online-banking
  template:
    metadata:
      labels:
        app: online-banking
    spec:
      containers:
      - name: online-banking
        image: innbucks/online-banking:1.0.5
        ports:
        - containerPort: 8080
        env:
        - name: SPRING_PROFILES_ACTIVE
          value: "prod"
        - name: CONFIG_SERVER_URL
          valueFrom:
            configMapKeyRef:
              name: app-config
              key: configServerUrl
        resources:
          requests:
            memory: "1Gi"
            cpu: "500m"
          limits:
            memory: "2Gi"
            cpu: "1000m"
        livenessProbe:
          httpGet:
            path: /actuator/health
            port: 8080
          initialDelaySeconds: 60
          periodSeconds: 10
        readinessProbe:
          httpGet:
            path: /actuator/health/readiness
            port: 8080
          initialDelaySeconds: 30
          periodSeconds: 5
---
apiVersion: v1
kind: Service
metadata:
  name: online-banking
spec:
  type: LoadBalancer
  selector:
    app: online-banking
  ports:
  - port: 80
    targetPort: 8080
```





## Build Configuration

### Maven POM

**File:** `pom.xml`

**Key Settings:**
- **Java Version:** 17
- **Spring Boot Version:** 3.2.4
- **Spring Cloud Version:** 2023.0.1
- **Artifact:** `online-banking`
- **Version:** 1.0.5-SNAPSHOT

**Build:**
```bash
mvn clean package
```

**Output:** `target/online-banking.jar` (executable JAR with embedded Tomcat)

**Skip Tests:**
```bash
mvn clean package -DskipTests
```





### Dependencies

**Key Dependencies:**
- **Spring Boot Starter Web** - Web application support
- **Spring Boot Starter Security** - Security framework
- **Spring Boot Starter Data JPA** - Database access
- **Spring Boot Starter Thymeleaf** - Template engine
- **Spring Boot Starter Mail** - Email support
- **Spring Boot Starter Cache** - Caching abstraction
- **Hazelcast** - Distributed cache
- **PostgreSQL Driver** - Database driver
- **iText PDF** - PDF generation
- **Apache Commons CSV** - CSV processing

**Location:** `pom.xml:23-86`





## Environment Variables

### Required

```bash
SPRING_PROFILES_ACTIVE=prod
CONFIG_SERVER_URL=http://config-server:8888
```

### Optional

```bash
SERVER_PORT=8080
JAVA_OPTS="-Xmx2g -Xms1g -XX:+UseG1GC"
HAZELCAST_MEMBERS=banking1:5701,banking2:5701
EUREKA_URL=http://discovery-server:8761/eureka
```





## Logging Configuration

**File:** `src/main/resources/logback-spring.xml` (if exists) or default Spring Boot logging

**Configuration via Properties:**
```yaml
logging:
  level:
    root: INFO
    zw.co.innbucks: DEBUG
    org.springframework.security: WARN
  file:
    name: logs/online-banking.log
    max-size: 10MB
    max-history: 30
  pattern:
    console: "%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n"
    file: "%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n"
```

**Log Levels:**
- Development: DEBUG
- Staging: INFO
- Production: WARN

**⚠️ Security Warning:** In development mode, 2FA tokens are logged. This must be disabled in production.

**Location:** `ServiceConfig.java:28` (`logClearToken: true`)





## Monitoring Endpoints

### Spring Boot Actuator

**Enabled Endpoints:** `/actuator/*`

**Configuration:**
```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics
  endpoint:
    health:
      show-details: when-authorized
```

**Key Endpoints:**

| Endpoint | Purpose |
|----------|---------|
| `/actuator/health` | Health check (liveness) |
| `/actuator/health/readiness` | Readiness probe |
| `/actuator/metrics` | Application metrics |
| `/actuator/info` | Build info |

**Security:** Actuator endpoints should be secured in production (not publicly accessible)

**Access Control:** `SecurityConfig.java:40` - Actuator endpoints are permitAll in current config (⚠️ should be restricted)





## Secrets Management

### Current Approach

**Config Server:**
- Secrets stored in encrypted format in Git
- Decrypted by config server
- Delivered to application via HTTPS

**Encryption:**
```yaml
app:
  security:
    access-token-key: '{cipher}AQA...'
```

**⚠️ Security Concern:** Hardcoded default admin password in `AppConfig.java:44`





### Recommended Approach (Production)

**Vault Integration:**
- Use HashiCorp Vault or AWS Secrets Manager
- Secrets never stored in Git
- Automatic rotation
- Audit logging

**Spring Cloud Vault:**
```yaml
spring:
  cloud:
    vault:
      token: ${VAULT_TOKEN}
      scheme: https
      host: vault.innbucks.local
      port: 8200
      kv:
        enabled: true
        backend: secret
```





## High Availability Setup

### Multi-Instance Deployment

**Minimum:** 2 instances (for redundancy)

**Recommended:** 3+ instances (for load distribution)

**Load Balancer:**
- Nginx, HAProxy, or cloud LB (AWS ALB, Azure Load Balancer)
- Health checks: `/actuator/health`
- Session affinity: REQUIRED (sticky sessions) due to session-based authentication

**Session Replication:**
- Spring Session with Redis/Hazelcast (recommended)
- Or sticky sessions (current approach)

**Hazelcast Cluster:**
- All instances join same cluster
- Automatic member discovery via TCP-IP
- Data replication across nodes

**Configuration:** `hazelcast.yaml:2` - Cluster name: `online-banking`





### Database Considerations

**PostgreSQL High Availability:**
- Primary-Replica setup
- Automatic failover (using tools like Patroni)
- Connection pooling via HikariCP
- Read replicas for reporting queries

**Backup Strategy:**
- Daily full backups
- Transaction log backups (every 15 minutes)
- Retention: 30 days
- Off-site backup storage

**Disaster Recovery:**
- RTO (Recovery Time Objective): < 15 minutes
- RPO (Recovery Point Objective): < 15 minutes





## Performance Tuning

### JVM Settings

```bash
JAVA_OPTS="
  -Xms1g
  -Xmx2g
  -XX:+UseG1GC
  -XX:MaxGCPauseMillis=200
  -XX:+HeapDumpOnOutOfMemoryError
  -XX:HeapDumpPath=/var/log/heapdump.hprof
  -Dfile.encoding=UTF-8
  -Duser.timezone=Africa/Harare
"
```

**Recommendations:**
- Set `-Xms` equal to `-Xmx` to avoid heap resizing
- Use G1GC for applications with heap > 4GB
- Monitor heap usage via `/actuator/metrics/jvm.memory.used`

### Connection Pooling

**HikariCP (Default):**
```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 20
      minimum-idle: 5
      connection-timeout: 30000
      idle-timeout: 600000
      max-lifetime: 1800000
```

### Hazelcast Tuning

**Network Threads:**
- Configured in `hazelcast.yaml`
- Default: Based on CPU cores
- Increase for high-throughput scenarios

**Location:** `hazelcast.yaml`

### Session Timeout

**Configuration:**
```yaml
server:
  servlet:
    session:
      timeout: 30m  # Adjust based on security requirements
```

**Trade-off:** Shorter timeout = better security, more frequent logins





## Troubleshooting

### Application Won't Start

**Check:**
1. Config server is running and accessible
2. Eureka (discovery server) is running
3. Active profile is correct
4. Java version is 17+
5. Database is accessible

**Logs:**
```
Failed to load configuration from config-server
→ Check CONFIG_SERVER_URL environment variable
→ Verify config-server is running on the specified URL
```

### Database Connection Errors

**Check:**
1. PostgreSQL is running
2. Database credentials are correct
3. Network connectivity to database server
4. Database exists (`online_banking`)
5. Schema is initialized

**Test Connection:**
```bash
psql -h <host> -U <username> -d online_banking
```

### Session Issues

**Symptoms:**
- Users logged out unexpectedly
- Session timeout too short

**Check:**
1. Session timeout configuration
2. Hazelcast cluster health (if using session replication)
3. Load balancer sticky session configuration

### 2FA Token Not Received

**Check:**
1. Email/SMS gateway configuration
2. SMTP server is accessible
3. Check application logs for email delivery errors
4. In dev mode, check console output for logged tokens

### Slow Performance

**Check:**
1. Database query performance (check slow query logs)
2. Hazelcast cluster health
3. JVM heap usage
4. External service response times (BankersRealm, Veengu)
5. Cache hit rates

**Metrics to Monitor:**
- `/actuator/metrics/http.server.requests`
- `/actuator/metrics/jvm.memory.used`
- `/actuator/metrics/cache.gets`

### Hazelcast Clustering Issues

**Check:**
1. Network configuration in `hazelcast.yaml`
2. Firewall allows TCP port 5701
3. Member list is correct
4. All instances can reach each other

**Verify Cluster:**
```bash
curl http://localhost:8080/actuator/metrics/hazelcast.cluster.size
```





## Deployment Checklist

### Pre-Deployment

- [ ] Code reviewed and approved
- [ ] Tests passing (unit, integration)
- [ ] Configuration updated in config server
- [ ] Secrets rotated (if needed)
- [ ] Database migration scripts prepared
- [ ] Performance testing completed
- [ ] Security scan completed
- [ ] User acceptance testing (UAT) completed

### Deployment

- [ ] Backup current version
- [ ] Backup database
- [ ] Deploy new version (rolling update or blue-green)
- [ ] Run database migrations
- [ ] Verify health checks pass
- [ ] Monitor metrics and logs
- [ ] Smoke test critical flows:
  - [ ] Login with 2FA
  - [ ] Transaction initiation
  - [ ] Approval workflow
  - [ ] Batch payment upload
  - [ ] Report generation

### Post-Deployment

- [ ] Monitor error rates
- [ ] Check database performance
- [ ] Verify cache hit rates
- [ ] Review application logs
- [ ] Monitor session count
- [ ] Check scheduled job execution
- [ ] Verify external service integrations
- [ ] Update documentation (if needed)
- [ ] Notify users of deployment (if user-facing changes)





## Configuration Best Practices

1. **Never commit secrets to Git** - Use config server encryption or vault
2. **Use environment-specific profiles** - dev, staging, prod
3. **Externalize all environment-specific values** - URLs, credentials, limits
4. **Enable actuator only on secure networks** - Or require authentication
5. **Monitor configuration changes** - Audit log for config server
6. **Test configuration changes in staging first** - Before production
7. **Document custom configuration properties** - In this file and code comments
8. **Use sensible defaults** - Application should work with minimal configuration
9. **Validate configuration on startup** - Fail fast if misconfigured
10. **Keep configuration DRY** - Use profiles and inheritance to avoid duplication





## Related Documentation

- **[scheduled-jobs.md](scheduled-jobs.md)** - Background job schedules and configuration
- **[security-analysis.md](security-analysis.md)** - Security configuration and concerns
- **[caching.md](caching.md)** - Cache configuration details
- **[potential-issues.md](potential-issues.md)** - Known configuration issues
