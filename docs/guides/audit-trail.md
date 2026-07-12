# Audit Trail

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

// with detail, and a state change:
auditEventPublisher.publishChange(AuditAction.BENEFICIARY_UPDATED, "Beneficiary", id, before, after);
```

Two guarantees you can rely on:

1. **Audit never breaks a business flow.** Every publish is wrapped; a failure is logged and
   swallowed. A payment must not fail because we could not describe it.
2. **The event is self-contained.** The publisher copies the user, IP, session and user agent into
   the event on YOUR thread. The listener runs on `ob-audit-*` and cannot see thread-locals.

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
- **The sanitizer masks by field name** (`AuditSanitizer`): anything whose key contains `account`,
  `card`, `phone`, `msisdn`, `iban` keeps only its last four characters; `password`, `pin`, `token`,
  `otp`, `secret` are dropped entirely. Name your detail keys accordingly.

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
  runway. If it fails, audit inserts eventually get REJECTED and the trail silently stops.

`created` is when the event **happened**, not when the row was written — the listener is async and the
fallback job replays hours later.

## When the database is down

`AuditEventListener` spills failed writes to a JSONL file (`service-config.auditFallbackFile`), and
`AuditFallbackRetryJob` rotates and replays it every 5 minutes. A record survives the outage that
delayed it. See [scheduled-jobs.md](scheduled-jobs.md) for the rotate-then-read contract.
