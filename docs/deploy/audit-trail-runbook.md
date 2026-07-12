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

## Ordering, in full

| # | Step | Where | Notes |
|---|------|-------|-------|
| 1 | `docs/db/audit-trail.sql` STEPS 1–5.1 | online-banking DB | BEFORE the app starts. 5.1 drops the `permissions.name` CHECK — without it, seeding `AUDIT_VIEW` fails and takes the rest of the permission seed with it |
| 2 | Deploy + start the build | app server | Startup seeds the `AUDIT_VIEW` / `AUDIT_EXPORT` permission rows |
| 3 | `docs/db/audit-trail.sql` STEP 5.2 | online-banking DB | Grants `AUDIT_VIEW` to Auditor / System Support / System Support Supervisor. Needs the rows step 2 created |
| 4 | Verify (queries at the bottom of the script) | online-banking DB | |

**`AUDIT_EXPORT` is granted to nobody by default.** Taking a copy of the audit trail out of the
system is a deliberate act — assign it per role from **Admin → Roles** when someone needs it.

## Scheduled jobs

| Job | Default schedule | Property |
|-----|------------------|----------|
| `AuditFallbackRetryJob` | every 5 minutes | `app.job.schedule.audit-fallback-retry` |
| `AuditPartitionManagementJob` | 01:00 on the 1st | `app.job.schedule.audit-partition-management` |

## Watch after go-live

- **Fallback file** — `service-config.auditFallbackFile` (default `/var/log/apps/audit-fallback.jsonl`).
  Records land here only when the database write fails. `AuditFallbackRetryJob` rotates and replays it
  once the database recovers; a file that keeps growing means audit records are NOT reaching the
  database, and the job logs an ERROR past 10 MB.
- **Partition runway** — `AuditPartitionManagementJob` keeps two months of partitions ahead and needs
  DDL rights on `audit_logs` for the app's DB user. It runs **on startup as well as monthly**, so an
  environment stood up long after the deploy SQL was written still gets its partitions. **If it cannot
  create a partition it logs an ERROR — act on it.** Once the calendar passes the last partition,
  PostgreSQL REJECTS every audit insert and the trail silently stops recording. If ops policy denies
  the app DDL rights, ship the `CREATE TABLE … PARTITION OF` statements as scheduled deploy SQL instead.
- **Retention — 6 months** (`service-config.auditRetentionMonths`, tunable from config-server without
  a release; takes effect on restart). The job **deletes nothing**: it names partitions older than the
  window at WARN and a human archives and drops them. Dropping six months of a bank's audit history
  unattended at 1am is the one mistake that cannot be undone, so the DROP stays manual:

  ```sql
  -- Read the WARN line for the partition names first. Archive before you drop.
  DROP TABLE audit_logs_2026_01;
  ```

  Revisit if a regulator sets a longer statutory period — raise `auditRetentionMonths` and the job
  simply stops reporting those months as droppable.
- **Quarantined records** — a record the database will never accept (rather than one it is merely too
  unwell to take right now) is moved to `<auditFallbackFile>.rejected` and logged at ERROR. It is
  **not** in the audit trail. The file existing at all means unexplained audit loss: read it, find out
  why the rows were refused, and replay them by hand.
