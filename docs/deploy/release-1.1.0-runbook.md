# Release 1.1.0 — Deploy Runbook

Operational runbook for deploying Online Banking **1.1.0** to an environment currently running
1.0.9. Read it end-to-end before starting; one step opens a write-failure window if skipped.

## Why this needs a runbook

This project runs Hibernate `ddl-auto=update` (no Flyway/Liquibase). On startup Hibernate **adds
and widens** columns/tables but **never** backfills a new `@Version` column. New optimistic-lock
columns (`queued_actions.version`, `transactions.version`) ship as nullable and must be backfilled
by hand, at a specific moment, or in-flight approvals start failing.

Enum `CHECK` constraints used to need the same treatment, but no longer — see below.

## Enum CHECKs self-heal at boot (no manual SQL)

1.1.0 ships `EnumCheckConstraintReconciler` — a `CommandLineRunner` at `HIGHEST_PRECEDENCE` that,
on every boot, walks the JPA metamodel, derives each `@Enumerated(EnumType.STRING)` column's
allowed values **from the enum itself**, and rebuilds that column's `CHECK (col IN (…)) NOT VALID`
**before** permission seeding and the user migration run. So every new enum value in 1.1.0 — the
30 granular `SystemPermission`s, `AuthType.TIERED`, the `queued_actions.status`/`action` and
`transactions.status` additions — is admitted automatically. **No hand-written ALTERs, no
ordering to get right, no boot-time `violates check constraint`.** The reconciler touches
constraints only; it never backfills data.

## What's in this release

Back-office granular permissions + custom roles, back-office home dashboard, Standing Orders,
tiered approvals, and a batch of approval/security hardening fixes (see `CHANGELOG.md` →
`[1.1.0]`).

## The only mandatory SQL — `@Version` backfills

| Script | What it does | When |
|--------|--------------|------|
| `docs/db/tiered-approval-constraints.sql` → **STEP 2** | backfills `queued_actions.version`; adds `approval_tiers_participant_level_live_uq` | immediately after first healthy boot |
| `docs/db/transaction-optimistic-lock.sql` → **STEP 2** | backfills `transactions.version` | immediately after first healthy boot |

> Both are idempotent — safe to re-run. The STEP 1 (enum-CHECK) portions of these scripts are now
> redundant with the reconciler and do not need to be run.

## Procedure

### Phase 0 — Pre-flight

- [ ] Take a database backup / confirm a restore point exists.
- [ ] Confirm the artifact is the tagged `1.1.0` build (pom `1.1.0-RELEASE`).
- [ ] Confirm config-server is reachable (no new mandatory keys in 1.1.0).
- [ ] Have a DBA (or yourself) ready to run SQL — **the app never runs these; a human does.**

### Phase 1 — Deploy the new build

- [ ] Stop the 1.0.9 instance.
- [ ] Start the 1.1.0 instance.
- [ ] On startup, `ddl-auto` creates the new tables (`roles`, `role_permissions`, `user_roles`,
      `approval_tiers`, `approval_tier_limits`, `approval_tier_audit_log`, `standing_orders`) and
      adds the new columns; the reconciler rebuilds every enum CHECK; the app then seeds permissions
      + the seven system roles and migrates legacy back-office users.
- [ ] Confirm the app reaches healthy/up. Watch logs for the reconciler line
      (`rebuilt N enum constraint(s) from their enums`) and for any `WARN` about
      `ROLE_BACK_OFFICE_ADMIN` holders (expected if any exist — they need manual reassignment).

### Phase 2 — Run the `@Version` backfills IMMEDIATELY after first healthy boot

> ⚠️ **Write-failure window.** `ddl-auto` adds `version` as nullable, so every pre-deploy row has
> `version = NULL`. Hibernate's versioned UPDATE is `… WHERE id = ? AND version = ?`; binding NULL
> matches zero rows, so **every approve / reject / cancel of an in-flight pre-deploy action, and
> every write to a pre-existing transaction, fails** with `ObjectOptimisticLockingFailureException`
> until the backfill runs. Run these before resuming approval traffic.

- [ ] `tiered-approval-constraints.sql` → **STEP 2** (version backfill + `approval_tiers_participant_level_live_uq`)
- [ ] `transaction-optimistic-lock.sql` → **STEP 2** (`transactions.version` backfill)

### Phase 3 — Verify

- [ ] The seven system roles exist with sane permission counts, **zero** back-office users left on
      retired bundles (except deliberate `ROLE_BACK_OFFICE_ADMIN` holders), and **zero** back-office
      users with no role and no direct permission (a row here = someone locked out; assign a role via
      Admin → Users at once). Read-only checks 2.1–2.4 in `back-office-roles.sql`.
- [ ] No NULL versions remain:
      `SELECT count(*) FROM queued_actions WHERE version IS NULL;` → 0
      `SELECT count(*) FROM transactions WHERE version IS NULL;` → 0
- [ ] Index present:
      `SELECT count(*) FROM pg_indexes WHERE indexname = 'approval_tiers_participant_level_live_uq';` → 1
- [ ] Smoke test (live): back-office login lands on the dashboard; create a Standing Order; a
      two-approver transfer requires both approvers' 2FA; a tiered client routes by amount.

### Phase 4 — Ongoing watch (first 24h)

- [ ] Parked-PROCESSING watch (a transaction that died mid-dispatch stays visible for review):
      `SELECT id, status, modified FROM transactions WHERE status = 'PROCESSING' AND modified < now() - interval '15 minutes';`
      (ships in `transaction-optimistic-lock.sql`). Any persistent row needs manual review — confirm
      with the core bank whether the payment actually went out before re-driving it.

## Rollback

- New tables/columns left behind by `ddl-auto` are inert to 1.0.9; rebuilt CHECKs only *add*
  allowed values, so 1.0.9 keeps working unchanged.
- **If you roll back after STEP 2 ran and then roll forward again, RE-RUN both `@Version`
  backfills** — rows written by the rolled-back-to old build have `version = NULL` again.
- The user migration is idempotent; a re-deploy re-runs it harmlessly.

## Post-release housekeeping (next release, not now)

- Drop the retired `ROLE_BACK_OFFICE_*` legacy values from `permissions.name` once no rows hold them.
- Optional: drop the abandoned `participants.parallel_approval`, `queued_actions.parallel_approval`,
  `queued_actions.current_tier` columns (noted in `tiered-approval-constraints.sql`).
