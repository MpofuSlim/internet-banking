# Configuration & Deployment

**Last Updated:** July 2026

This document explains how the Online Banking application is configured and deployed.

## Table of Contents

- [Configuration Management](#configuration-management)
- [Key Configuration Properties](#key-configuration-properties)
- [Runtime Feature Flags (System Settings)](#runtime-feature-flags-system-settings)
- [Deployment Profiles](#deployment-profiles)
- [Deployment Architecture](#deployment-architecture)
- [Build Configuration](#build-configuration)
- [Environment Variables](#environment-variables)
- [Logging Configuration](#logging-configuration)
- [Health & Monitoring](#health--monitoring)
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
    # Upstream call ceiling, pinned explicitly (matches OpenFeign's built-in defaults).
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

**⚠️ There is NO active profile in `application.yaml` — on purpose.** Every environment MUST supply
`SPRING_PROFILES_ACTIVE` (or `-Dspring-boot.run.profiles`). A hardcoded `staging` used to live here and
silently ran staging configuration in any environment that forgot to override it — including production.
Start the app with no profile and its profile-specific config-server properties simply do not load.

**DEPLOY DEP:** confirm every target — dev, staging, prod, and local IDE run configurations — sets
`SPRING_PROFILES_ACTIVE`.

**Feign timeouts:** connect 10s / read 60s for every client, except the two money rails
(`veengu-integration`, `bankers-realm-integration`), which read for **90s**. The rule: wait LONGER than
the upstream's own worst case. When online banking gives up first, the upstream's answer never arrives,
and a payment that may have executed has no verdict. There is no per-operation tiering, so the 90s also
applies to those two clients' lookups. Feign calls run inside `@Transactional` methods in several flows,
so the read timeout is also the longest a pooled DB connection can be held by a slow upstream (payment
dispatch releases its connection first). Override per environment/client via config-server.

⚠️ A two-leg transfer (bank ↔ wallet) makes two such calls in a row, so one dispatch can take up to
**180s**. `spring.lifecycle.timeout-per-shutdown-phase` (2m in config-vault) should exceed that, or a
deploy's graceful shutdown can cut a dispatch between its legs — one side moved, the other never sent.

**How It Works:**
1. Application starts
2. Connects to Eureka (discovery-server)
3. Discovers config-server via Eureka
4. Loads configuration for the active profile supplied by the environment
5. Continues startup with loaded configuration

**Location:** `src/main/resources/application.yaml`





### Configuration Layers

**1. Default (Built-in):** `application.yaml`
- Application name
- Config server settings
- Feign connect/read timeouts
- **No active profile** — supplied by the environment

**2. Profile-Specific (Externalized):** From config-server (the profile comes from the environment)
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
  staff-only: false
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
- **staff-only:** Makes this deployment the admin portal (default: false). Customers cannot sign in: one who gives the right password is told exactly what a wrong password is told, the attempt is in the audit trail as `LOGIN_FAILED`, and it is NOT counted towards their lockout. Every customer page and customer API (`/api/client/**`) is refused. Staff are people whose home participant is the bank's own (`BACK_OFFICE`), read from the database at sign-in. Needs a restart. Run only on the bank's network; the customer-facing deployment sharing the database keeps it off
- **two-factor-auth-enabled:** Enable/disable 2FA (default: true)
- **max-user-pending-actions:** Maximum pending approval actions per user (default: 5) — **fallback only**; the live value is the `MAX_USER_PENDING_ACTIONS` System Setting when one exists (see [Runtime business rules](#runtime-business-rules))
- **max-statement-days:** Maximum statement date range (default: 365 days) — **fallback only**; the live value is the `MAX_STATEMENT_DAYS` System Setting when one exists

**Location:** `ServiceConfig.java`

#### Production-safety flags — get these wrong and money moves twice

| Key | Default | What it does |
|-----|---------|--------------|
| `qa-standing-order-run-now-enabled` | `false` | Opens `POST /api/back-office/utility/standing-orders/run-now`, a QA/ops back-door that runs the standing-order processor for an arbitrary (incl. back-dated) date and **can DOUBLE-EXECUTE orders**. **NEVER enable in production.** |
| `mock-business-wallet-account-inquiry` | **`true`** | TEMP workaround: back-office account linking **synthesizes** the account-inquiry response (USD/WALLET, name from the corporate participant) instead of calling upstream. Remove once the upstream inquiry for business wallet accounts is fixed. |
| `log-clear-token` | `false` | Logs 2FA tokens in clear. Dev only — **never in production.** |
| `behind-cloud-flare` | **`true`** | Trusts `CF-Connecting-IP` when resolving the client IP. |
| `behind-reverse-proxy` | **`true`** | Uses the rightmost `X-Forwarded-For` IP. Both default true; wrong values put the wrong IP on every audit record and every login trace. |
| `onboarding-maker-checker-enabled` | `false` | Client dual control: back-office onboarding and client-maintenance captures queue on **Client Approvals** for a second officer instead of applying immediately, and a new user's credentials email is sent only on approval. **Ships OFF** — a release with no entry must not change how the onboarding team works before ops has named the checkers; set `true` per environment once the approver roles are staffed. It is also the rollback: `false` restores immediate application with a restart, no new version. ⚠️ The `ONBOARDING_*` / `CLIENT_MAINTAIN_*` permission rules apply **regardless** of this flag — run `docs/db/client-dual-control-role-grants.sql` at the upgrade or the capture screens go dark for current `*_MANAGE` holders. Deliberately a config flag, NOT a `SystemSetting` (a one-person flip with no maker-checker) and NOT a `ClientFeature` (it changes how bank staff work, not what a client can do). |

#### Processing & polling

```yaml
service-config:
  tran-poller-limit: 200          # max rows a transaction/SAF poller claims per tick
  batch-processor-threads: 10     # bounded pool the batch jobs dispatch on (batch-processor-N)
  partition-size: 50              # chunk size for batch persistence
  standing-order-processor-threads: 5
  standing-order-poller-limit: 200
```

#### ZIPIT reconciliation

```yaml
service-config:
  zipit-reconciliation-grace-minutes: 2       # don't ENQUIRY a send younger than this
  zipit-reconciliation-escalation-hours: 24   # log loudly for back office past this
  zipit-reconciliation-max-attempts: 1440     # then PARK the row for manual reconciliation (~48h)
```

#### Held wallet-line enquiry

```yaml
service-config:
  wallet-outcome-enquiry-enabled: false            # ships OFF; switch on per env once veengu-integration 1.3.8+ (consent enquiry) is on every node
  wallet-outcome-enquiry-interval-seconds: 60      # ask a held line at most once per this
  wallet-outcome-enquiry-max-attempts: 45          # 45 x 60s ~ 45 min; a wallet consent lives ~30 min
```

While off, lines held on the wallet platform's `009` wait for back office. The cap is short on purpose:
whatever a consent has not become in its ~30-minute life it will not become. Schedule key:
`app.job.schedule.wallet-outcome-check` (default 60000 ms).

#### Held utility-payment enquiry

```yaml
service-config:
  utility-outcome-enquiry-enabled: true           # ships ON: the matching utility-aggregator build MUST be live first (below)
  utility-outcome-enquiry-grace-minutes: 10       # no enquiry before a payment is this old (the aggregator may still be saving it)
  utility-outcome-enquiry-interval-minutes: 5     # ask a held payment at most once per this
  utility-outcome-enquiry-max-attempts: 432       # 432 x 5 min ~ 36 h; ZIMRA resolves just after midnight
```

⚠️ **Deploy order: utility-aggregator first.** Its build that answers `025` (never received), `009` (not
confirmed) and `000` only for a payment the provider accepted MUST be live before this one. A retired `004`
from an older build is read as "ask again", but an older build answers `000` for a payment some billers
refused, and this side cannot detect that.

A repeated `096` (the aggregator's stored "unknown") reaches the cap after two enquiries. Past the cap the
payment waits for back office on Unconfirmed Payments. Schedule key: `app.job.schedule.utility-outcome-check`
(default 60000 ms).

#### Wallet debit give-back

```yaml
service-config:
  wallet-debit-reversal-enabled: false          # ships OFF; switch on per env once the wallet platform accepts a REVERSAL of a wallet debit
  reverse-wallet-debit-response-codes: []       # the BANK's answers that mean "definitely not credited"; ships empty
```

A wallet-to-bank whose wallet was debited and whose bank credit did not happen has the wallet debit reversed
at the wallet platform — when the bank refuses the credit with a listed answer, or when back office confirms on
Unconfirmed Payments that the bank account was not credited (which needs no code). While the switch is off the
refund is back office's to make by hand, as before. Turned off again later, a reversal already queued is
aborted for back office rather than sent.

⚠️ **List only answers the bank gives when it has NOT credited the account.** Never `096` or `009`: after
either the credit may still have landed, and a refund on top of it pays the customer twice. An answer that is
not listed is never refunded automatically. Bulk lines never are. The retries and final codes are the existing
reversal settings (`max-reversal-attempts`, `reversal-final-response-codes`). A reversal that ends on a final
code is closed **without** the transaction being marked as given back, exactly as a bank-side one is: list there
only answers after which the wallet has nothing left to give back.

#### Batch entry refund

```yaml
service-config:
  bulk-entry-refund-enabled: false              # ships OFF; switch on per env once bankers-realm pays a batch entry back to the paying account
  bulk-entry-refund-response-codes: []          # the BANK's answers to a payout that mean "definitely not paid"; ships empty
```

An entry of a batch debited in one go that is then known NOT to have been paid has its share handed back: a
payout of that entry's amount from the bulk disbursement pool to the account the batch was debited from —
never a reversal of the batch's debit. INTERNAL batches debited from a bank account only; RTGS and ZIPIT
batches are unchanged. While the switch is off such money stays in the pool until back office moves it by
hand, as before. Turned off again later, a refund already queued is aborted for back office rather than sent.
Turning it on does **not** go back for entries that finished unpaid while it was off: nothing queues a refund
for them, and they stay back office's to move by hand.

⚠️ **List only answers the bank gives when it has NOT paid the entry.** Never `096` or `009`: after either the
payout may still have landed, and a refund on top of it pays twice. A bank-to-wallet entry's credit is the
wallet platform's to decline, and is judged on `reverse-debit-only-response-codes` — the list a single
bank-to-wallet's refund already uses — not on this one. The refund itself is sent **once** and is never retried
on a refusal or on silence, so `max-reversal-attempts` only counts the tries of a request that never left and
the runs a refund waits for its entry's outcome to be saved.

#### Holding a transfer the bank never answered

```yaml
service-config:
  unanswered-transfer-hold-enabled: true        # ships ON; the kill switch for holding unanswered transfers
```

An internal, own-account or RTGS transfer — and a bank-to-wallet's bank debit — whose request may have left and
was never answered is held `PROCESSING` + `009` for back office (Unconfirmed Payments) instead of being marked
failed about money that may have moved. Nothing new is asked of any upstream, and nothing is enquired
automatically: each such transfer is one row for a person to settle against the bank's records.

Set it to `false` only to stop that queue filling during a prolonged spell of bank timeouts. New unanswered
transfers are then marked failed at once, as they were before this existed — with the old risk that some of
them were in fact paid — and whatever is already held stays held until someone settles it.

```yaml
service-config:
  held-decline-grace-seconds: 180               # how long "it did not go through" must wait on Unconfirmed Payments
```

On Unconfirmed Payments an officer may not answer that a payment did NOT go through until this long after the
payment last changed. ⚠️ **Keep it longer than the money rails' Feign read timeout (90 s).** It is what stops a
transfer being declined — and refunded — while its second leg, sent seconds earlier by a colleague or by the
enquiry, is still in flight. `0` switches the wait off. It applies to every kind of held payment.

#### Giving the first leg back when the second was never sent

```yaml
service-config:
  unsent-second-leg-give-back-enabled: true     # ships ON; the kill switch for this give-back
```

A bank-to-wallet or wallet-to-bank takes the money in its first leg and gives it in its second. When the first
leg has answered and the second was then **never handed to its upstream at all** — the request provably never
left (`WalletLegOutcome.mayHaveLeft` is false: no instance, unknown host, connection refused), or something
failed here before it could be sent — the second leg cannot have happened. The transfer ends failed, as it
always did, and the first leg is now given back on that fact alone; no answer list is consulted, because there
was no answer:

| First leg | Given back by | Needs |
|---|---|---|
| bank debit of a transfer debited on its own | the bank debit's `DEBIT_REVERSAL`, as for a refusal | nothing new |
| a batch entry paid for by its basket's debit | its own share from the bulk pool (`BulkEntryRefund`) | `bulk-entry-refund-enabled` |
| wallet debit of a wallet-to-bank (never a batch line) | the wallet debit's reversal, posted to the wallet platform | `wallet-debit-reversal-enabled` |

Where the "needs" switch is off, nothing is queued and an ERROR names the transfer and says the customer is owed
a manual refund. The same is logged for every case while this switch is `false` — which is the only thing
turning it off changes; before it existed there was not even that line. One line per affected transfer: a
payroll into a wallet platform that is down logs one for every row. Turning it off stops new give-backs being
queued; rows already queued are still sent.

⚠️ **It rests on a request being sent ONCE, and checks that at start-up.** "Never left" is read from the LAST
failure of a call. With a retry underneath, an attempt that reached the upstream and timed out can be followed
by one that could not connect, and the call ends looking as if it never left — refunding on that pays twice.
`config/NeverLeftProof` therefore looks once, after start-up, and the give-back stays **off** (with an ERROR
saying why, whatever this switch says) if any of these gives a POST a second attempt, or cannot be read:

- `spring.cloud.loadbalancer.retry.retry-on-all-operations` (also under `…loadbalancer.clients.<service>.retry`)
- a `retryer` under `spring.cloud.openfeign.client.config.default`, `.veengu-integration` or
  `.bankers-realm-integration` (or the older `feign.client.config.` prefix), or either client's own `Retryer`
  bean being anything but Feign's `NEVER_RETRY`
- a Feign HTTP client other than its default on the classpath (feign-hc5, feign-okhttp, …). The default streams
  the request body, which is what keeps the JDK from sending it again.

Never enable a POST retry towards the money rails for any other reason either: a retried payment is a second
payment.

⚠️ It is NOT for a second leg that was sent and not answered: that may have been carried out, and is held for
Unconfirmed Payments exactly as before. A reply with no response code counts as sent and not answered — an empty
body, or any body without a code (`TransactionDto` ignores fields it does not know, so a gateway's own error
page parses into one). That holds on all four wallet-crossing calls and on an internal, own-account or RTGS
transfer's one request; it used to finish such a transfer with no code at all, or — for a bank credit, with the
wallet give-back on — refund the wallet although the bank may have credited the account.

⚠️ It posts a `REVERSAL` to bankers-realm even where `reverse-debit-only-response-codes` is empty. That list
decides which wallet REFUSALS are refunded; this needs no answer. An environment that has never had a bank
reversal go through should turn this off until it has seen one succeed.

#### Audit trail

```yaml
service-config:
  audit-fallback-file: "/var/log/apps/audit-fallback.jsonl"  # where records spill when the DB write fails
  audit-retention-months: 6                                   # partitions older than this are REPORTED, never dropped
```

#### Client limits & business rules

```yaml
service-config:
  # ⚠️ The five values marked (fallback) are read from Admin → System Settings when a row exists —
  # see "Runtime business rules" below. The config-server value only applies while there is no row.
  max-beneficiaries-per-client: 30        # (fallback) MAX_BENEFICIARIES_PER_CLIENT
  payment-allowed-currencies: ["USD"]
  multi-source-batch-currencies: ["USD", "ZWG"]
  show-approver-names-to-initiator: true  # (fallback) SHOW_APPROVER_NAMES_TO_INITIATOR
  department-segregation-enabled: true    # (fallback) DEPARTMENT_SEGREGATION_ENABLED — approvers decide only their own department's work
  rtgs-notifications-enabled: true        # (fallback) RTGS_NOTIFICATIONS_ENABLED
  telegraphic-transfer-notifications-enabled: true  # (fallback) TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED
  telegraphic-transfer-supported-currencies: ["USD", "GBP", "EUR", "ZAR"]
  telegraphic-transfer-purpose-codes: []  # empty hides the purpose-code dropdown
```

#### Report & notification recipients

Every automated report and notification email addresses a configurable list — no code change to add a
recipient. All default to empty (the job logs a warning and sends nothing).

```yaml
service-config:
  payroll-report-recipients: []
  payroll-report-cc-recipients: []
  transactions-report-recipients: []
  transactions-report-cc-recipients: []
  rtgs-report-recipients: []
  rtgs-report-cc-recipients: []
  private-banking-activity-report-recipients: []
  private-banking-activity-report-cc-recipients: []
  transaction-summary-report-recipients: []
  transaction-summary-report-cc-recipients: []
  service-request-notification-recipients: []
  service-request-notification-cc-recipients: []
  rtgs-review-notification-recipients: []        # RTGS transactions held for STP manual review
  rtgs-review-notification-cc-recipients: []
  telegraphic-transfer-notification-recipients: []
  telegraphic-transfer-notification-cc-recipients: []
```





### Security Configuration

**BCrypt Password Hashing:**
```yaml
# Built-in - not configurable
bcrypt.rounds: 12   # new BCryptPasswordEncoder(12) in SecurityConfig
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
service-config:
  default-admin-password: <supplied per environment, never in source>
```

**No in-source default, on purpose.** The seeded back-office admin's password must come from
config-server. Leave it unset and the seed is **skipped** with a warning — the app starts, but no
initial admin exists. That is deliberate: the alternative was a public, source-controlled password
silently creating an admin on every fresh database.

Only read when seeding a fresh DB (no existing admin); harmless on already-provisioned environments.

**Location:** `ServiceConfig.defaultAdminPassword`, seeded in `AppConfig`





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

**Batch Account Validation:** ⚠️ **DEAD CONFIG.**
```yaml
service-config:
  batch-account-validation-cron-schedule: "0 0/2 * * * ?"   # declared, but NOTHING reads it
```
The property still sits on `ServiceConfig`, but **no `@Scheduled` method reads it** — changing it
changes nothing. Beneficiary verification is a **fixedDelay poller**
(`app.job.schedule.pending-beneficicary-verification`, default 2000ms — note the typo, which is in the
code). See [scheduled-jobs.md](scheduled-jobs.md).

**Standing Order Processor:**
```yaml
app:
  job:
    schedule:
      standing-orders: "0 */5 7-17 * * MON-FRI"  # Every 5 min, 7am-5pm Mon-Fri (Africa/Harare)
```
Property override on the `@Scheduled` cron in `StandingOrderProcessor`. 07:00 start gives ~2h cushion before Trustlink's 09:00 RTGS dispatch window. Leave this off in test profiles where the cron is unwanted by adding `${app.job.schedule.standing-orders:-}` (a hyphen disables the schedule).

**Invoice Disbursement Processor:**
```yaml
app:
  job:
    schedule:
      invoice-disbursement-delay: 300000   # ms between runs (the job only pays inside the window below)
      invoice-disbursement-register: "0 0 7 * * MON-FRI"   # daily payout register email
    invoice-disbursement:
      window-start: "08:00"   # weekday payout window (RTGS holidays honoured via BusinessDayGate)
      window-end: "17:00"
```
Property override on the `@Scheduled` **fixedDelay** in `InvoiceDisbursementProcessor`; the window
is enforced in code (weekday, `[start, end)`, not an RTGS holiday), never by a cron. ⚠️ **The old
key `app.job.schedule.invoice-disbursement` is dead — delete it from config server.** It carried a
banking-hours CRON expression; the job is now a fixedDelay poller (credit's UAT answer to I7 was
"anytime upon approval", and the bank integration is always available). Nothing reads the old key
any more, so a leftover entry is inert — the hazard is COPYING its cron value onto the new `-delay`
key, which must be a plain number of milliseconds: a cron string on a `fixedDelayString` key stops
the application from starting. Set `service-config.invoice-review-notification-recipients` — unset,
the terminal-failure email goes nowhere and the only surfaces left are the invoices attention chip
and the back-office dashboard card. The daily register's recipients are
`service-config.invoice-disbursement-register-recipients` / `-cc-recipients` (overridable from
System Settings like every other list). Set-up alerts (a supplier or anchor enabled or disabled, a
limit / expiry / rate change, a supplier added to or removed from an anchor's list) copy the bank on
`service-config.invoice-facility-notification-recipients` / `-cc-recipients`, overridable as
`INVOICE_FACILITY_NOTIFICATION_RECIPIENTS`. See [scheduled-jobs.md](scheduled-jobs.md) §10 / §10a.

**Standing Order business rules:**
```yaml
service-config:
  standing-order-max-retries: 2          # retries within one occurrence
  standing-order-auto-pause-threshold: 3 # consecutive failed occurrences before auto-pause
  standing-order-max-occurrences: 12     # (fallback) STANDING_ORDER_MAX_OCCURRENCES — cap on totalOccurrences at creation
  standing-order-max-months: 12          # (fallback) STANDING_ORDER_MAX_MONTHS — cap on (endDate − startDate) in months
  standing-order-execution-day-cap: 28   # cap day-of-month for monthly cadence
```
Retry policy is config-server only. The two mandate caps are read from Admin → System Settings when a
row exists (no restart); the config-server value is the fallback.

**Location:** `ServiceConfig.java`, `StandingOrderProcessor.java`

See **[scheduled-jobs.md](scheduled-jobs.md)** for complete job documentation.





### External Service Configuration

**Transaction Processing (suspense accounts + participant ids):**
```yaml
service-config:
  wallet-to-rtgs-suspense: "2002256793030"
  bank-to-wallet-suspense: "2005888155805"
  bank-to-wallet-participant-id: "910730e8-8126-4f55-a6f4-1e3ba84faa8a"
  wallet-to-bank-participant-id: "910730e8-8126-4f55-a6f4-1e3ba84faa8a"
```
There is **no** `wallet-to-bank-suspense`. Wallet-to-bank routes by participant id, not a suspense
account.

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

`reverse-credit-response-codes` is declared but its reversal path is an unimplemented TODO — see
[scheduled-jobs.md](scheduled-jobs.md).

⚠️ **All three lists default to EMPTY, and empty means nothing is given back.** A failed wallet credit
only has its bank debit reversed when the wallet's answer is in `reverse-debit-only-response-codes`; an
answer that is not listed is deliberately left for a person, because after an ambiguous one the credit
may still have happened. An environment that sets no list therefore reverses nothing — the application
logs an ERROR at start-up saying exactly that. (They used to have no default at all: the reversal sweep
threw a `NullPointerException` on every failed transfer instead.) List only the codes that mean the
credit **definitely** did not happen.

**Location:** `ServiceConfig.java`





## Runtime Feature Flags (System Settings)

**These are NOT `service-config`.** They are rows in the `system_settings` table, toggled from
**Admin → System Settings**, and take effect **immediately — no restart**. `service-config` values come
from config-server and need a restart; feature flags do not.

| Key | Controls |
|-----|----------|
| `AUDIT_ENABLED` | The audit trail kill switch. Off → nothing is recorded (except `CONFIG_CHANGED` — see [audit-trail.md](audit-trail.md)). |

⚠️ **A MISSING ROW READS AS OFF.** `isFeatureEnabled` is true only when the setting **exists AND is
enabled** — so a feature can be invisible not because someone turned it off, but because its row was
never seeded. Before debugging "the feature isn't there", **check the row exists**, not just its value.

### Runtime numeric settings (screen date-window ceilings)

Same table, same screen, but a **number**, not a flag — and a **missing or disabled row reads as the
built-in default**, so nothing needs seeding. Each key sets the widest date window one back-office
screen accepts, in days; one value per screen drives the picker's span, the search cap and the CSV
download cap together, so the UI never offers a range the server refuses. Create the row in
Admin → System Settings to change a ceiling; it bites on the next page load, no restart.

| Key | Screen | Default |
|-----|--------|---------|
| `STP_MESSAGES_MAX_RANGE_DAYS` | STP messages list + its CSV export | 31 |
| `RTGS_REVIEW_MAX_RANGE_DAYS` | RTGS review queue + its CSV download | 31 |
| `TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS` | Telegraphic transfer queue + its CSV report | 92 (the ceiling the screen shipped with) |
| `INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS` | Invoice discounting list + its CSV export | 31 |

A non-positive or non-numeric value is treated as misconfiguration and falls back to the default —
a zero ceiling would brick the screen, not tighten it. (The invoice-discounting risk keys in
`SystemSettingServiceImpl` follow the same read-live pattern; the audit trail's 30-day window is
deliberately NOT here — see its own guide.)

### Runtime business rules

Same table, same screen. Each of these is a rule the business tunes on its own timescale — a
beneficiary limit raised, a mandate cap changed by a regulator, a provider re-pricing airtime — and a
config-server edit plus restart was the wrong lever for that. **A missing, disabled or blank row falls
back to the matching `service-config` value**, so an environment with no row behaves exactly as it
did before; where config-server already overrides the code default (live runs the beneficiary cap at
40), that override keeps winning until an admin creates the row. Create the row in Admin → System
Settings; it bites on the next request, no restart.

| Key | Controls | Value | Fallback |
|-----|----------|-------|----------|
| `MAX_BENEFICIARIES_PER_CLIENT` | Active (non-archived) beneficiaries one client may hold | whole number ≥ 1 | `max-beneficiaries-per-client` |
| `MAX_STATEMENT_DAYS` | Widest statement window a client may request, in days | whole number ≥ 1 | `max-statement-days` |
| `MAX_USER_PENDING_ACTIONS` | Pending approval requests one user may have open at once | whole number ≥ 1 | `max-user-pending-actions` |
| `STANDING_ORDER_MAX_MONTHS` | Longest standing-order mandate, in months from start date | whole number ≥ 1 | `standing-order-max-months` |
| `STANDING_ORDER_MAX_OCCURRENCES` | Most occurrences a standing order may schedule | whole number ≥ 1 | `standing-order-max-occurrences` |
| `DEPARTMENT_SEGREGATION_ENABLED` | Back-office approvers may only decide their own department's work. **This is the emergency cross-department switch** — set `false` to let any approver decide without unassigning departments | `true` / `false` | `department-segregation-enabled` |
| `RTGS_NOTIFICATIONS_ENABLED` | A completed RTGS transfer queues a client notification | `true` / `false` | `rtgs-notifications-enabled` |
| `TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED` | Telegraphic transfers email the client and International Banking | `true` / `false` | `telegraphic-transfer-notifications-enabled` |
| `SHOW_APPROVER_NAMES_TO_INITIATOR` | The initiator's transaction page names the approvers still to act | `true` / `false` | `show-approver-names-to-initiator` |
| `<LIST>_RECIPIENTS` / `<LIST>_CC_RECIPIENTS` | The To / Cc addresses for one notification family. `<LIST>` is one of `PAYROLL_REPORT`, `TRANSACTIONS_REPORT`, `RTGS_REPORT`, `PRIVATE_BANKING_ACTIVITY_REPORT`, `TRANSACTION_SUMMARY_REPORT`, `SERVICE_REQUEST_NOTIFICATION`, `RTGS_REVIEW_NOTIFICATION`, `INVOICE_REVIEW_NOTIFICATION`, `INVOICE_DISBURSEMENT_REGISTER`, `INVOICE_FACILITY_NOTIFICATION`, `TELEGRAPHIC_TRANSFER_NOTIFICATION` (`RecipientList`) | comma-separated addresses, e.g. `ops@innbucks.co.zw, recon@innbucks.co.zw` — plain `mailbox@domain.tld` only, no display names; semicolons and line breaks are tolerated | the matching `*-recipients` / `*-cc-recipients` list |
| `AIRTIME_PRODUCTS` | Airtime product catalogue per provider; a provider with products makes the client pick one instead of typing an amount | JSON object, same shape as `airtime-products` (tick **JSON value**): `{"NetOne":[{"displayName":"$1 bundle","name":"BUNDLE_1","price":100}]}`, price in cents | `airtime-products` |

**Values are validated when saved.** The screen is generic, so `SystemSettingServiceImpl` checks every
known key's value on create and update — a non-number, a zero, a boolean typo like `ture`, or a
catalogue with a missing name or zero price is refused with a message naming the key, instead of
being accepted, audited and silently falling back at read time. The pre-existing numeric keys (the
range-day ceilings, `INVOICE_DISCOUNTING_MIN_TENOR_DAYS`, `_MAX_INVOICE_AGE_DAYS`,
`_MAX_INVOICE_AMOUNT`) get the same check. **Every recipient list is checked address by address** — a
typo, a bare domain (`finance@innbucks`) or a display-name form (`Recon <recon@…>`) is refused naming the
address, so whoever edits the list finds out on the screen and not weeks later when a report has quietly
stopped arriving. (An address that reaches a row anyway is skipped with a loud log at send time rather
than being allowed to abort the whole email, which is what the mail sender does with an unparseable
address.) A blank value is always accepted and means "no override".
Booleans are the literal text `true`/`false` — the row's own *enabled* flag means "this override is
active", exactly as for the numeric settings, so disabling a row falls back rather than reading as OFF
(`AUDIT_ENABLED`, whose enabled flag IS the switch, predates this convention).

**What deliberately stays on config-server:** security posture (2FA, token expiry and attempt caps,
concurrent sessions, proxy/CloudFlare trust, clear-token logging, the QA back doors), money routing
(suspense accounts, participant ids, reversal codes and caps), anything bound at boot (cron schedules,
thread pools, poller limits). A System Setting is a single-person edit with an audit record and no
maker-checker; those values need the change control a config-server release gives them.

⚠️ **Invoice discounting PRICING is not a system setting.** A supplier's discount rate and processing
fee live on the supplier's facility (`InvoiceDiscountingFacility.discountRate` / `feeRate`), set by
credit on the corporate's Invoice Discounting tab alongside the limit and expiry, and required whenever
a corporate is enabled as a supplier. The old global keys
`INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE` / `INVOICE_DISCOUNTING_DEFAULT_FEE_RATE` were **removed**
(UAT round 1, I5/J3 — credit prices each supplier); nothing has read them since 1.2.9, and
`docs/db/idc-schema-drop-legacy.sql` deletes any rows that are left. Do **not** reintroduce a global
rate: it would silently re-price every supplier nobody had priced individually. Note the settings that
remain (`INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT`, `_MAX_INVOICE_AGE_DAYS`, `_MIN_TENOR_DAYS`,
`_RECOURSE_TERMS`) are risk/eligibility rules, which are bank-wide — pricing is per customer.

## Client Feature Matrix

**`AUDIT_ENABLED` above is the only system feature flag left.** It is a system-wide pipeline switch, not
a per-client capability. Every **client-facing** gate lives on the **client feature matrix** instead —
`ClientFeature` (`domain/enums/`) + `ClientFeatureService`, edited at **Admin → Client Features**
(`/admin/client-features`), effective immediately with no restart.

Each feature is a cell per **client type** (Corporate / Individual). Features marked *client-overridable*
can additionally be granted or withdrawn for **one client**, from that client's Details tab. Resolution
order is **client override → type rule → OFF**; as with system settings, a **missing row reads as OFF**.

| Feature | Corporate | Individual | Per-client override |
|---------|-----------|------------|---------------------|
| Batch payments | on | off | no |
| Service requests | on | off | yes |
| Cash request batches | on | off | yes |
| Telegraphic transfers | **off** | **off** | yes |
| ZIPIT transfers | **off** | **off** | yes |
| RTGS transfers | on | on | yes |
| Internal transfers | on | on | yes |
| Own account transfers | on | on | yes |
| Wallet transfers | on | on | yes |
| Standing orders | on | on | no |
| Airtime | on | on | no |
| ZIMRA customs duty | on | on | yes |
| ZIMRA domestic tax | on | **off** | yes |
| Beneficiaries | on | on | yes |
| Multi-profile access | **off** | **off** | no |

Values above are the **seed** defaults written on first boot, not what a given environment resolves to —
back office's stored toggle wins from then on.

**Two seed conventions.** A genuinely new or dark-launched feature seeds **OFF** for both types: it ships
dark and ops enables it per environment. A feature that is already **live** and merely being brought under
the matrix as a kill switch seeds **ON**, or the deploy would withdraw a working capability. Telegraphic,
ZIPIT and multi-profile seed OFF because they were dark behind the retired flags; the transfer rails seed
ON because they are live.

**Both halves of a gate read this one service** — the nav hides what it says is off *and* the service
entry point refuses it. Hiding is never the control: every client user holds the same `ROLE_CLIENT`
authorities regardless of type, so a withdrawn feature must be refused server-side too.

⚠️ **NEVER add a new client feature as a system setting.** The old `ZIPIT_ENABLED`,
`TELEGRAPHIC_TRANSFER_ENABLED` and `MULTI_PROFILE_ACCESS_ENABLED` rows were retired onto this matrix and
are **deleted on boot** by a one-time migration. Because that migration removes them, **rolling the
application back does not restore them** — the old code would read the now-missing keys as OFF and all
three features would go dark. A rollback has to re-seed those rows (see
`docs/deploy/client-feature-toggle-migration-runbook.md`).

**Location:** `SystemSettingService` (key constants), `SystemSettingServiceImpl.isFeatureEnabled`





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

**Activation:** (no profile is active by default — it must be supplied)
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
docker build -t innbucks/online-banking:1.1.7 .
```

**Run:**
```bash
docker run -d \
  -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e CONFIG_SERVER_URL=http://config-server:8888 \
  innbucks/online-banking:1.1.7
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
        image: innbucks/online-banking:1.1.7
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
        # HTTP probes go to /actuator/health on the MANAGEMENT port (management.server.port,
        # 6095 in config-vault), not the application port — see Health & Monitoring. A TCP
        # probe on the server port is the fallback.
        livenessProbe:
          tcpSocket:
            port: 8080
          initialDelaySeconds: 60
          periodSeconds: 10
        readinessProbe:
          tcpSocket:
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
- **Version:** 1.1.7-SNAPSHOT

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

**⚠️ Security Warning:** with `service-config.log-clear-token: true`, 2FA tokens are logged in clear.
It **defaults to `false`** and is for local development only — never enable it in production.

**Location:** `ServiceConfig.logClearToken` (default `false`)





## Health & Monitoring

### Actuator: health and info only

`spring-boot-starter-actuator` is **not in `pom.xml`, but it IS on the classpath** — it arrives
transitively from `core`. Endpoints are served on the **management port** (`management.server.port`,
6095 in config-vault), not the application port.

`SecurityConfig` opens exactly two endpoints and denies the rest:

| Endpoint | Access | Why |
|----------|--------|-----|
| `/actuator/health`, `/actuator/info` | `permitAll` | Spring Boot Admin (admin-portal) and the load balancer probe them, and neither can sign in through the form |
| every other endpoint (`env`, `heapdump`, `loggers`, `metrics`, …) | `denyAll` | They leak the whole configuration; **denied, not authenticated**, because a signed-in client is an authenticated caller too |

The rule uses `EndpointRequest` (actuator-aware), so it follows the configured base path and management
port. `SecurityConfigCoverageTest` pins it — a bare `"/actuator/**"` permit fails the build.

⚠️ Between 1.1.4 and 1.2.9 the health endpoint was **behind the form login** (the hardening commit assumed
actuator was absent), so Spring Boot Admin showed every instance as `Unauthorized` and any HTTP probe
pointed at it failed. Runbooks written in that window that say "there is no actuator" are wrong.

**config-vault (`online-banking.yaml`):** `management.endpoints.web.exposure.include: health,info` and
`management.endpoint.health.show-details: never`. Widening `include` changes nothing until the
`SecurityConfig` rule changes too. `show-details: never` keeps the component breakdown (database,
Hazelcast, Eureka, mail) off a port that may be reachable beyond the admin portal — flip it to `always`
while debugging an environment, then flip it back. Confirm the management port is firewalled to the
internal network in every environment regardless.

### What monitoring does exist

| Signal | Where |
|--------|-------|
| Application health | `/actuator/health` on the management port (UP/DOWN only) — surfaced on the Spring Boot Admin portal; plus application logs (`/var/log/apps/online-banking*.log`) |
| Audit trail health | `/admin/audit/dashboard` (recording on/off, last record, fallback backlog, partition runway) — `AUDIT_VIEW` |
| Job execution | Per-job INFO/ERROR logs — see [scheduled-jobs.md](scheduled-jobs.md) |
| Cache | Hazelcast member logs |

### To open more of actuator (metrics, env, loggers on the admin portal)

Not a config change — the `denyAll` rule wins over any `exposure.include`. It needs a **second filter
chain** on the actuator paths with HTTP basic and a dedicated monitoring user, plus
`eureka.instance.metadata-map.user.name` / `.password` so the admin portal can authenticate to the
instance. Do it deliberately and secure it first: an unauthenticated `/actuator/env` on a banking app
leaks the whole configuration, including the config-server URLs.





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

**Default admin password:** supplied as `service-config.defaultAdminPassword` from config-server — there
is no in-source default. Unset = the admin seed is skipped with a warning.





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
- Health checks: `/actuator/health` on the **management port** (6095), or a TCP check on the server port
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
- Monitor heap usage from the JVM itself (JMX / `jcmd`) — the actuator metrics endpoint is denied over HTTP (see Health & Monitoring)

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

**Where to look:** application logs and JMX (JConsole / `jcmd`). The actuator metrics endpoint is denied over HTTP (see Health & Monitoring).

### Hazelcast Clustering Issues

**Check:**
1. Network configuration in `hazelcast.yaml`
2. Firewall allows TCP port 5701
3. Member list is correct
4. All instances can reach each other

**Verify Cluster:** the members log the cluster view on join/leave — grep the application log for the
Hazelcast `Members {size=…}` banner. (No HTTP endpoint reports cluster size.)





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
2. **Always set `SPRING_PROFILES_ACTIVE`** - dev, staging, prod. There is no default profile, and no profile means no profile-specific config
3. **Externalize all environment-specific values** - URLs, credentials, limits
4. **Know which switches are runtime** - feature flags live in System Settings (no restart); everything else is config-server (restart)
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
