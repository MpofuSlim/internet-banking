# Release 1.1.0 — Deploy Runbook

Operational runbook for deploying Online Banking **1.1.0** to an environment that is
currently running 1.0.9. Read it end-to-end before starting; the database steps have a
strict order and two of them open a write-failure window if skipped.

## Why this needs a runbook

This project runs Hibernate `ddl-auto=update` (no Flyway/Liquibase). On startup Hibernate
**adds and widens** columns/tables but **never** regenerates an enum `CHECK` constraint and
**never** backfills a new `@Version` column. So every new enum value and every new optimistic
-lock column needs a hand-run SQL step at a specific moment. Four scripts cover 1.1.0.

## What's in this release

Back-office granular permissions + custom roles, back-office home dashboard, Standing Orders,
tiered approvals, and a batch of approval/security hardening fixes (see `CHANGELOG.md` →
`[1.1.0]`).

## Deploy SQL — the four scripts

| Script | What it fixes | When to run |
|--------|---------------|-------------|
| `docs/db/back-office-roles.sql` | `permissions.name` CHECK gets 30 granular values | **STEP 1 before** new build starts; **STEP 2 (read-only verify) after** first boot |
| `docs/db/tiered-approval-constraints.sql` | `participants.auth_type` + `queued_actions.auth_type` (+`TIERED`), `queued_actions.status` rebuild; `queued_actions.version` backfill; one-live-tier index | **STEP 1 before** traffic; **STEP 2 after** first boot |
| `docs/db/transaction-optimistic-lock.sql` | `transactions.status` CHECK (+`PROCESSING`); `transactions.version` backfill | **STEP 1 before** traffic; **STEP 2 after** first boot |
| `docs/db/standing-order-constraints.sql` | `queued_actions.action` CHECK (+`STANDING_ORDER`) | run-once **before** traffic |

> All scripts are **idempotent** and self-correcting (they look up and drop whatever the
> Hibernate-generated constraint name actually is, then re-add the canonical one). Safe to re-run.

## Procedure

### Phase 0 — Pre-flight

- [ ] Take a database backup / confirm a restore point exists.
- [ ] Confirm the artifact is the tagged `1.1.0` build (pom `1.1.0-RELEASE`).
- [ ] Confirm config-server has any new keys the release needs (no new mandatory keys in 1.1.0; verify `BRANCH_CODES` etc. unchanged).
- [ ] Have a DBA (or yourself) ready to run SQL — **the app never runs these; a human does.**

### Phase 1 — Run all STEP 1 scripts (old build still serving)

Run, in any order, the "before traffic / before new build" portions. Running them while the
**old** build is still up is fine — they only widen constraints, never narrow them.

- [ ] `back-office-roles.sql` → **STEP 1** (must be done before the new build *starts* — see note)
- [ ] `tiered-approval-constraints.sql` → **STEP 1**
- [ ] `transaction-optimistic-lock.sql` → **STEP 1**
- [ ] `standing-order-constraints.sql` → (single block)

> **Why `back-office-roles.sql` STEP 1 must precede new-build start, not just traffic:** the
> rewritten `SecurityConfig` stops honouring the legacy `ROLE_BACK_OFFICE_*` bundles the moment
> the new build boots, and the user migration (`AppConfig.migrateLegacyBackOfficeUsers`) runs
> *inside* that startup. The new granular permission values must already be insertable, or the
> migration fails and back-office staff are locked out.

### Phase 2 — Deploy the new build

- [ ] Stop the 1.0.9 instance.
- [ ] Start the 1.1.0 instance.
- [ ] On startup, `ddl-auto` creates the new tables (`roles`, `role_permissions`, `user_roles`,
      `approval_tiers`, `approval_tier_limits`, `approval_tier_audit_log`, `standing_orders`) and
      adds the new columns (`queued_actions.version`, `transactions.version`, `*.required_tier`, …);
      the app then seeds permissions + the seven system roles and migrates legacy back-office users.
- [ ] Confirm the app reaches healthy/up. Watch logs for any `WARN` about
      `ROLE_BACK_OFFICE_ADMIN` holders (expected if any exist — they need manual reassignment).

### Phase 3 — Run STEP 2 scripts IMMEDIATELY after first healthy boot

> ⚠️ **Write-failure window.** `ddl-auto` adds `version` as nullable, so every pre-deploy row
> has `version = NULL`. Hibernate's versioned UPDATE is `… WHERE id = ? AND version = ?`; binding
> NULL matches zero rows, so **every approve / reject / cancel of an in-flight pre-deploy action,
> and every write to a pre-existing transaction, fails** with `ObjectOptimisticLockingFailureException`
> until the backfill runs. Run STEP 2 before resuming approval traffic.

- [ ] `tiered-approval-constraints.sql` → **STEP 2** (version backfill + `approval_tiers_participant_level_live_uq`)
- [ ] `transaction-optimistic-lock.sql` → **STEP 2** (`transactions.version` backfill)
- [ ] `back-office-roles.sql` → **STEP 2** (read-only verification — see below)

### Phase 4 — Verify

Run the read-only checks and confirm expected results:

- [ ] `back-office-roles.sql` 2.1 — the seven system roles exist with sane permission counts.
- [ ] `back-office-roles.sql` 2.2 — **zero** back-office users left on retired bundles (except any
      deliberate `ROLE_BACK_OFFICE_ADMIN` holders pending manual reassignment).
- [ ] `back-office-roles.sql` 2.3 — **zero** back-office users with no role and no direct permission
      (a row here = someone locked out; assign a role via Admin → Users at once).
- [ ] `back-office-roles.sql` 2.4 — spot-check per-user authorities against the pre-deploy state.
- [ ] No NULL versions remain:
      `SELECT count(*) FROM queued_actions WHERE version IS NULL;` → 0
      `SELECT count(*) FROM transactions WHERE version IS NULL;` → 0
- [ ] Indexes present:
      `SELECT count(*) FROM pg_indexes WHERE indexname = 'approval_tiers_participant_level_live_uq';` → 1
- [ ] Smoke test (live): back-office login lands on the dashboard; create a Standing Order
      (exercises `queued_actions.action = STANDING_ORDER`); a two-approver transfer requires both
      approvers' 2FA; a tiered client routes by amount.

### Phase 5 — Ongoing watch (first 24h)

- [ ] Parked-PROCESSING watch (a transaction that died mid-dispatch stays visible for review):
      `SELECT id, status, modified FROM transactions WHERE status = 'PROCESSING' AND modified < now() - interval '15 minutes';`
      (the exact query ships in `transaction-optimistic-lock.sql`). Any persistent row needs manual
      review — confirm with the core bank whether the payment actually went out before re-driving it.

## Rollback

- The STEP 1 constraint widenings are backward-compatible (they only *add* allowed enum values),
  so they do **not** need reverting if you roll back to 1.0.9 — the old build simply never writes
  the new values.
- New tables/columns left behind by `ddl-auto` are inert to 1.0.9.
- **If you roll back after STEP 2 ran and then roll forward again, RE-RUN both STEP 2 backfills** —
  rows written by the rolled-back-to old build have `version = NULL` again.
- The user migration is idempotent; a re-deploy re-runs it harmlessly.

## Post-release housekeeping (next release, not now)

- Drop the retired `ROLE_BACK_OFFICE_*` legacy values from `permissions.name` once no rows hold
  them (cleanup release — they're intentionally kept listed in `back-office-roles.sql` STEP 1 today).
- Optional: drop the abandoned `participants.parallel_approval`, `queued_actions.parallel_approval`,
  `queued_actions.current_tier` columns (noted in `tiered-approval-constraints.sql`).
