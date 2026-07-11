# Audit Trail — Deploy Runbook

Applies to the audit trail feature (`audit_logs` + the `AUDIT_ENABLED` kill switch).

## Ordering — SQL FIRST, then the app

| # | Step | Where |
|---|------|-------|
| 1 | Run `docs/db/audit-trail.sql` | online-banking database |
| 2 | Verify (queries at the bottom of the script) | online-banking database |
| 3 | Deploy the build | app server |

**Step 1 must happen BEFORE step 3.** If the app starts first, Hibernate (`ddl-auto=update`) creates
a plain, non-partitioned `audit_logs` with enum CHECK constraints on `action`/`category`/`result` —
the wrong table shape, and every audit action added in a later release would then fail its CHECK.
The script's STEP 0 tells you how to detect and undo that (it is commented out; it drops history, so
read it before running it).

## What the script does

- Creates `audit_logs` partitioned monthly by `created`, with a `(id, created)` primary key —
  PostgreSQL requires the partition key in the PK. The entity maps a single `@Id`; `ddl-auto=update`
  never alters a primary key, so the two coexist.
- Creates 12 monthly partitions, **July 2026 → June 2027**. If you are deploying outside that window,
  regenerate the range first — **an insert whose `created` falls outside every partition is rejected**.
- Creates the eight indexes the search screen filters on.
- Seeds `AUDIT_ENABLED` **enabled**. The setting is read live: an absent or disabled row means
  nothing is recorded, so this row is what actually switches the feature on.

## Verify after deploy

```sql
SELECT relkind FROM pg_class WHERE relname = 'audit_logs';   -- 'p' = partitioned (right), 'r' = plain (wrong)

SELECT inhrelid::regclass FROM pg_inherits WHERE inhparent = 'audit_logs'::regclass ORDER BY 1;

SELECT setting_key, enabled FROM system_settings WHERE setting_key = 'AUDIT_ENABLED';

-- records arriving? (log in, then:)
SELECT created, username, action, result, ip_address FROM audit_logs ORDER BY created DESC LIMIT 20;
```

In the application log, audit writes run on threads named `ob-audit-*`.

## Rolling back / switching off

Flip `AUDIT_ENABLED` off in **Admin → System Settings** — takes effect within ten seconds, no
restart, and no business flow is affected (audit failures are always swallowed). Leave the table in
place; it holds history.

## Watch after go-live

- **Fallback file** — `service-config.auditFallbackFile` (default `/var/log/apps/audit-fallback.jsonl`).
  Records land here only when the database write fails. A growing file means the DB is unhappy;
  `AuditFallbackRetryJob` replays it once the database recovers.
- **Partition runway** — `AuditPartitionManagementJob` creates each next month's partition, which
  needs DDL rights on `audit_logs` for the app's DB user. If ops policy denies that, ship the
  `CREATE TABLE … PARTITION OF` statements as scheduled deploy SQL instead — running out of
  partitions rejects inserts.
