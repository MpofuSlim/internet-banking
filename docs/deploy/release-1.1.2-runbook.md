# Release Runbook — 1.1.2

Branch: **`release/1.1.2`** (cut from `develop`) · legacy `-RELEASE` flow (no git-versioning extension; `ci.yml`
builds only, deployment is a separate step) · **No Flyway/Liquibase** — schema moves via Hibernate
`ddl-auto=update` on boot plus the one idempotent SQL below.

`mvn verify` green on the release branch (652 tests, JaCoCo floors met). This runbook is handed to whoever owns the
DB and the deploy; per house rule it does **not** open DB connections.

## What's in 1.1.2

A consolidation of two reviewed work streams plus three smaller fixes already on `develop`:

1. **Whole-service review remediation** (41 of 42 findings) — approvals, batch processing, reporting, security
   hardening, schema-default safety, and correctness/UX polish. Detailed deploy notes:
   **`docs/deploy/whole-service-review-runbook.md`** (still authoritative for the items below; this runbook
   supersedes it at the release level and adds the 2FA change).
2. **Unified pre-persist 2FA + maker-checker gate** — two-step verification and the initiator-refusal rule now run
   *before* an approval event is persisted, for **every** auth type (previously only TIERED). Kills the source of
   "poison" approval events rather than only neutralising their effect.
3. **Smaller fixes** — back office user-update false "username exists" error; team-scoped approval emails + batch
   payment notifications; back office dashboard exchange-rate table.

## 0. Pre-deploy checklist

- [ ] CI green on `release/1.1.2`.
- [ ] **Confirm the production config-server does NOT set `serviceConfig.qaStandingOrderRunNowEnabled=true`.**
      Defaults to `false` (the QA standing-order `run-now` back-door returns 404 when off, and is additionally
      gated by `ROLE_ADMIN` / `SYSTEM_SETTINGS_MANAGE`). It can double-execute standing orders, so it must stay
      off in prod.
- [ ] **Confirm `serviceConfig.logClearToken=false`** in prod (unchanged by this release, but it gates 2FA-token
      logging — verify while you're in the config).
- [ ] RC validation period agreed (legacy flow: `release/1.1.2` is exercised before it merges to `main`).

## 1. Deploy SQL — **required**, run BEFORE or WITH the new build

**`docs/db/column-defaults-backfill.sql`** — idempotent safety-net. Sets the SQL `DEFAULT` on the
`@Column(nullable=false)` boolean columns whose defaults an *old* build may have added without one, and backfills
any NULLs. Covers `participants`, `queued_actions`, `batches`, `transactions`, `users`, `standing_orders`,
`client_accounts`, `system_settings`. **Two of these gate 2FA enforcement
(`participants.two_factor_auth_enabled`, `queued_actions.two_factor_auth_enabled`), so an unsynced column is also a
security risk** — do not skip.

- Idempotent: safe to re-run; only touches existing columns; does **not** create missing columns (the new build
  creates those correctly on first boot via `@ColumnDefault`).
- Hand to the DBA to run against the target DB ahead of (or alongside) the deploy.

**No manual enum CHECK ALTERs are needed.** The `EnumCheckConstraintReconciler` rebuilds every
`@Enumerated(STRING)` CHECK from the enum on every boot (widen-only, `NOT VALID`, atomic). See §3.

## 2. Data spot-check before deploy (DBA, read-only) — RTGS beneficiary bank names

This release tightened RTGS beneficiary-bank resolution from a substring match to an exact (case/space-insensitive)
match. Any in-flight RTGS row whose stored `beneficiary_bank_name` is only a *substring* of the canonical bank-list
name would now be rejected (loudly: status `COMPLETED` + "Beneficiary bank not valid"), not silently mis-routed.

- [ ] Confirm in-flight `AUTH_APPROVED` / `BULK_DEBIT_APPROVED` RTGS rows have `beneficiary_bank_name` values that
      exactly match the live RTGS bank list. Names are normally chosen from a dropdown sourced from the same list,
      so this usually holds; the check surfaces dirty historical/free-text data before it fails a real payment.

## 3. Deploy + first-boot behaviour (automatic)

Standard app deploy of the new build (no infra changes). On first start `ddl-auto=update` adds any new columns
(now with correct DEFAULTs) and the enum-CHECK reconciler runs. The snake_case fix means it now reconciles ~12
columns it had silently skipped on prior boots: it drops the old Hibernate `_check` and adds a widen-only `_chk`
(`NOT VALID`, in one transaction — nothing on disk is rejected). Expected and safe.

## 4. Post-deploy verification

**Boot log:**
- [ ] `Enum CHECK reconciler: rebuilt N enum constraint(s)` with **N ≈ 36 and NO `reconcile skipped` WARNs**.
- [ ] **No** `No enum constant …`, `bad SQL grammar`, or schema-validation errors.
- [ ] `Started OnlineBankingApplication`.

**Schema spot-check** (DBA, read-only) — boolean defaults synced:
```sql
SELECT table_name, column_name, column_default
FROM information_schema.columns
WHERE column_name IN ('two_factor_auth_enabled','rtgs_stp_enabled','imtt_waived',
                      'beneficiary_details_on_statement','terms_accepted','multi_source_account',
                      'zimra_tax_account','require_auth_per_execution')
ORDER BY table_name, column_name;   -- column_default should be 'true'/'false', not NULL
```

**Smoke (UI):**
- [ ] Login (client + back office). 2FA still enforced for 2FA users.
- [ ] **2FA refusal path (the headline change):** start an approval requiring 2FA, submit a WRONG token →
      rejected with no state change, and **no orphan "approved" event** is left behind; then submit the correct
      token → approval completes. Do this for a BASIC/EXTENDED approval (the types whose gate moved pre-persist).
- [ ] **Maker-checker:** the initiator cannot approve their own BASIC/EXTENDED/TIERED request; a self-service
      (SIMPLE) action you raise for yourself still completes.
- [ ] Transactions / Beneficiaries / Standing-Orders lists render.
- [ ] One batch payment: approve → poller claims → dispatches to a terminal state (atomic-claim money path).
- [ ] Save the same account as a beneficiary in a **second currency** → now allowed.
- [ ] Admin activate/deactivate a user; trigger a forgot-password reset end-to-end (confirm it signs in with the
      new password).
- [ ] Back office: a department-scoped transfer/batch emails only the raising team's approvers; dashboard shows
      exchange rates as a table; updating a back office user's department no longer errors on "username exists".

## 5. Rollback

- Redeploy the previous build/tag. **No DB rollback needed:** the reconciler's rebuilds are widen-only + `NOT
  VALID` (no row rejected), and `column-defaults-backfill.sql` only *adds* defaults (idempotent, safe to leave).
  All other changes are code-only.
- Forward-incompatibility note: once the new build replaces the Hibernate `_check` constraints with `_chk`, the
  old build won't re-add `_check` (ddl-auto doesn't touch existing CHECKs) — harmless; the `_chk` constraints stay
  valid for the old code too.

## 6. Carry-forward (deferred — not in this release)

| Item | Status |
|------|--------|
| **F15** role-escalation audit-log | deferred — no generic audit infra; fold into `docs/plans/add-audit-trail.md` |
| **F19** 2FA enforced only by MVC interceptor, not the filter chain | deferred (hardening); plan `docs/plans/fix-mfa-filter-chain.md` |
| **F28 remainder** report-streaming OOM (only the ORDER-BY half shipped) | deferred; plan `docs/plans/fix-report-streaming-oom.md` |
| **F34** no DB unique index on username | documented only — live DB has ~94 case-variant groups; needs a data-cleanup decision before any `lower(username)` index |
| "Approved By" derived from COMPLETED events | durable follow-up to the 2FA work — removes the stuck-display perception |

## 7. Release steps (legacy `-RELEASE` flow)

1. `release/1.1.2` cut from `develop`; pom bumped `1.1.2-SNAPSHOT` → `1.1.2-RELEASE`; CHANGELOG `[Unreleased]`
   renamed to `[1.1.2] - 2026-06-22` (+ fresh `[Unreleased]`, compare-links updated); committed + pushed. **Do NOT
   merge to `main` yet** — exercise on the release branch first.
2. On sign-off: merge `release/1.1.2` → `main`, tag bare **`1.1.2`** on the merge commit, push.
3. Merge `main` back into `develop`; hand-bump `develop` pom to the next snapshot (`1.1.3-SNAPSHOT` by default).

## 8. Top risks for the release owner

- **2FA columns** (§1) — highest-stakes part of the deploy SQL; verify their `column_default` post-deploy.
- **2FA gate move** (§4 smoke) — it's an auth path; do the wrong-token-then-right-token refusal check live.
- **RTGS exact bank-name match** (§2) — confirm in-flight bank names match the live list before deploy.
- **Reconciler** mutates more constraints on first boot than before (§3) — expected; the boot-log check confirms it.
