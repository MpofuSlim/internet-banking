# Audit Trail

**Last Updated:** July 2026

A permanent, queryable record of who did what, when, and from where.

## For back office users

**Admin → Audit Trail** (`/admin/audit`) — search by date range, category, action or result, or type
a user, resource id or IP into the search box. Open any record to see the full picture, including
what changed. **Export CSV** takes what you are looking at away as a spreadsheet.

**Dashboard** (`/admin/audit/dashboard`) — today at a glance: sign-ins, failed sign-ins, payments
started, approvals granted, the busiest actions, who is failing to sign in, and how activity spreads
across the day.

Two permissions, deliberately separate:

| Permission | Grants |
|------------|--------|
| `AUDIT_VIEW` | Search and open records on screen |
| `AUDIT_EXPORT` | Take a copy out of the system as CSV |

`AUDIT_VIEW` is held by **Auditor**, **System Support** and **System Support Supervisor**.
**`AUDIT_EXPORT` is held by nobody by default** — assign it from Admin → Roles when someone needs it.

**Searching the audit trail is itself audited.** Whoever searches, opens or exports a record leaves a
record of their own (`AUDIT_LOG_SEARCHED` / `VIEWED` / `EXPORTED`). The people watching everyone else
are not exempt.

## For developers

### Recording something new

Publish through `AuditEventPublisher`. Never touch `AuditLog` or the repository directly.

```java
auditEventPublisher.publishSuccess(AuditAction.TERMS_ACCEPTED, "User", userId, null);

// no resource at all (a sign-in, a search) — action only:
auditEventPublisher.publishSuccess(AuditAction.USER_LOGGED_IN);

// with detail, and a state change:
auditEventPublisher.publishChange(AuditAction.BENEFICIARY_UPDATED, "Beneficiary", id, before, after);
```

Three guarantees you can rely on:

1. **Audit never breaks a business flow.** Every publish is wrapped; a failure is logged and
   swallowed. A payment must not fail because we could not describe it.
2. **The event is self-contained.** The publisher copies the user, IP, session and user agent into
   the event on YOUR thread. The listener runs on `ob-audit-*` and cannot see thread-locals.
3. **The session id in a record is a SHA-256 FINGERPRINT, never the live id.** An Auditor with
   `AUDIT_VIEW` reads *other people's* records — a raw `JSESSIONID` sitting in one is a session-takeover
   primitive handed to the very screen we built for oversight. The fingerprint still correlates a
   person's actions within a session, which is all the trail needs. It is applied at **one choke point**
   in the publisher, and it fingerprints **caller-supplied ids too** (a listener that already knows the
   session id is no exception). Do not route around it by writing the id in `details`.

### Rules that are easy to get wrong

- **Never call `AuditDiffUtil.diff` from the listener thread.** Diff on the caller's thread, while the
  entity's Hibernate session is still open. `publishChange` already does.
- **`details` must hold plain values** — never a lazily-loaded entity.
- **SUCCESS inside a transaction waits for the commit; FAILURE and DENIED are written immediately.**
  The throw that follows a failure is usually what rolls the transaction back, and an after-commit
  record would never be written at all.
- **Approvals are already audited, centrally,** in `ApprovalDelegator` — every approvable resource
  dispatches through it. Do NOT publish approve/verify/reject from a service.
- **A new approvable `Action` needs a mapping in `ApprovalAuditActions`,** or its approvals are never
  recorded. `ApprovalAuditActionsTest` fails the build if you forget.
- **The sanitizer masks by field name** (`AuditSanitizer`), case-insensitively, on a **substring** match
  of the key — and it **recurses into nested maps and lists**, so a masked field stays masked inside a
  before/after diff. **The key always survives; only the value is replaced.** Name your detail keys
  accordingly — `sourceAccount` masks, `src` does not.

  | Treatment | Key contains | Result |
  |-----------|--------------|--------|
  | **Last four kept** — enough to identify, not to reuse | `account`, `accountnumber`, `card`, `cardnumber`, `pan`, `phone`, `phonenumber`, `mobile`, `msisdn`, `wallet`, `iban` | `****5023` (a value of ≤4 chars becomes `****`) |
  | **Replaced entirely** | `password`, `pin`, `token`, `cleartoken`, `secret`, `otp`, `authcode`, `apikey`, `authorization` | `****` |

  Never hand it a real credential anyway — the mask is the last line of defence, not the first.

### Switching it off

`AUDIT_ENABLED` is a runtime system setting (Admin → System Settings). Off = nothing is recorded, no
restart, no effect on business flows. The publisher re-reads it every 10 seconds.

**With one exception, on purpose:** `CONFIG_CHANGED` is in `ALWAYS_RECORDED` and is published even when
the switch is off. Otherwise the act of turning the trail off would be the first thing the trail failed
to record — it would simply go quiet, with nothing in it to say who silenced it or when. Add to that set
only for the same reason: a record whose absence would hide the reason for all the other absences.

### Is it actually recording?

Every way an audit trail fails is **silent**. The switch is off; the monthly partitions ran out and
PostgreSQL is rejecting every insert; the database is refusing writes and records are queuing on disk. In
all three the counters read zero — which is exactly what a quiet Sunday looks like.

`/admin/audit/dashboard` leads with a **trail-health strip** that tells the two apart, fed by
`GET /api/admin/audit/health`. That endpoint is deliberately **not cached** (unlike the dashboard's
counts, which are cached for two minutes): whoever switches the trail off and opens the screen to check
must be told the truth on the first read, not after the cache ages out.

It also reports the **partition runway** — how many months of partitions exist from this one on. At zero,
inserts are being rejected right now. When it cannot be determined (a non-partitioned table, or a role
that cannot read `pg_inherits`) it reports **Unknown** and the strip warns. *Unknown is not the same as
fine, and must never be rendered as a green tick.*

## Shape of the data

`audit_logs` is **partitioned monthly by `created`** and **append-only**. Every delete method on
`AuditLogRepository` throws; the entity is `@Immutable`. Records age out by DROPPING a partition, which
never travels through the repository.

Two consequences:

- **Every query MUST be bounded by a date range,** or PostgreSQL scans every partition ever written.
  Search is capped at 30 days and defaults to the last week; the dashboard reads today.
- **Partitions must stay ahead of the calendar.** `AuditPartitionManagementJob` keeps a two-month
  runway (on the 1st of each month, **and on startup**). If it fails, audit inserts eventually get
  REJECTED and the trail silently stops.

**Retention is 6 months** (`service-config.audit-retention-months`, tunable from config-server so
*lengthening* the window never waits for a release — the day someone needs older history is the day they
cannot wait). The job **NAMES** partitions past the window at WARN **and stops**. It deletes nothing: a
scheduled job must not destroy audit history on its own authority, and a dropped partition is a month of
evidence gone irreversibly. A human archives and drops them.

`created` is when the event **happened**, not when the row was written — the listener is async and the
fallback job replays hours later.

## When the database is down

`AuditEventListener` spills failed writes to a JSONL file (`service-config.auditFallbackFile`), and
`AuditFallbackRetryJob` rotates and replays it every 5 minutes. A record survives the outage that
delayed it.

**A poison record is QUARANTINED, not retried.** If the bulk replay fails, the job retries the records
one by one. If the database accepts **none**, it is still unwell and they go back on the fallback file.
If it accepts most and refuses a few, the database is healthy and the fault is in **those** records — so
they are moved aside. Retrying a record the database will never accept would jam the replay of every good
record behind it: the trail would faithfully keep the one broken record and quietly lose everything else.

See [scheduled-jobs.md](scheduled-jobs.md) for the rotate-then-read contract.
