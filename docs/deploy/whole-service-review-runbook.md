# Release Runbook — Whole-Service Review Remediation

Branch: **`fix/whole-service-review`** (off `develop` @ 1.1.2-SNAPSHOT) · 27 commits · `mvn verify` green (642 tests,
JaCoCo floors met) · boot + entity-rendering + batch-dispatch smoke-tested on dev.

Covers **41 of 42** review findings (Phases 1–9). Deferred: **F15** (audit-log), **F19** (MFA-in-filter-chain),
**F28 remainder** (report-streaming OOM) — see *Carry-forward* below.

> Pick up when ready to cut the release. **No Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update`
> on boot plus the one idempotent SQL below. Per house rule, SQL is handed to whoever owns the DB; this runbook
> does not open DB connections.

---

## 0. Pre-merge checklist (do before opening the PR / cutting the release)

- [x] **QA back-door is now gated.** `POST /api/back-office/utility/standing-orders/run-now` (which can
      double-execute standing orders) is behind `service-config.qaStandingOrderRunNowEnabled` (**default
      false**) and returns **404** when off. **Action for the release owner:** confirm the production
      config-server profile does **not** set `service-config.qaStandingOrderRunNowEnabled: true` (it should be
      absent or false). Enable it only on QA/non-prod when needed.
- [ ] PR `fix/whole-service-review` → `develop` (or a `release/x.y.z` branch per the project release flow); CI
      `mvn verify` green.
- [ ] Confirm the deferred items are acceptable to ship without (F15 / F19 / F28-remainder are all
      forward-looking / hardening — none block this release).
- [ ] Bump the version per the project release flow when the release branch is cut (not in this branch).

---

## 1. Deploy SQL — **required**, run BEFORE or WITH the new build

**`docs/db/column-defaults-backfill.sql`** — idempotent safety-net. Sets the SQL `DEFAULT` on
`@Column(nullable=false)` boolean columns that an OLD build may have added *without* a default, and backfills any
NULLs. Covers Participant, QueuedAction, Batch, Transaction, User, StandingOrder. **Two of these gate 2FA
enforcement (`participants.two_factor_auth_enabled`, `queued_actions.two_factor_auth_enabled`), so an unsynced
column is also a security risk** — do not skip.

- Idempotent: safe to re-run; only touches existing columns; does **not** create missing columns (the new
  `@ColumnDefault` build creates those correctly on first boot).
- Hand to the DBA to run against the target DB ahead of (or alongside) the deploy.

**No manual enum CHECK ALTERs are needed.** The `EnumCheckConstraintReconciler` rebuilds every
`@Enumerated(STRING)` CHECK from the enum on every boot (widen-only, `NOT VALID`, atomic). See §3.

*(Optional, not a migration: `docs/db/username-case-collision-detection.sql` is a read-only diagnostic for the
deferred F34 username-index decision — see Carry-forward. Do **not** add a `lower(username)` unique index without
a data-cleanup decision; the live DB has ~94 case-variant username groups.)*

---

## 2. Deploy

Standard app deploy of the new jar (no infra changes). On first start, `ddl-auto=update` adds any new columns
(now with correct DEFAULTs) and the reconciler runs (§3).

---

## 3. First-boot behaviour to expect (automatic)

The enum-CHECK reconciler runs at startup. **This release's snake_case fix means it now reconciles ~12 columns
it had silently skipped on prior boots** (extended_type, notification_status, auth_type, debit_mode, …): it drops
the old Hibernate `_check` and adds a widen-only `_chk` (`NOT VALID`, in one transaction — nothing on disk is
rejected). This is expected and safe.

---

## 4. Post-deploy verification

**Boot log** (`/var/log/apps/online-banking-human.log` or equivalent):
- [ ] `Enum CHECK reconciler: rebuilt N enum constraint(s)` with **N ≈ 36 and NO `reconcile skipped` WARNs**
      (dev showed 36/0). A higher N than before is correct (the formerly-skipped columns now reconcile).
- [ ] **No** `No enum constant …`, `bad SQL grammar`, or schema-validation errors.
- [ ] `Started OnlineBankingApplication`.

**Schema spot-check** (DBA, read-only) — confirm the boolean defaults synced:
```sql
SELECT table_name, column_name, column_default
FROM information_schema.columns
WHERE column_name IN ('two_factor_auth_enabled','rtgs_stp_enabled','imtt_waived',
                      'beneficiary_details_on_statement','terms_accepted','multi_source_account')
ORDER BY table_name, column_name;   -- column_default should be 'true'/'false', not NULL
```

**Smoke (UI):**
- [ ] Login (client + back-office). 2FA still enforced for 2FA users.
- [ ] Transactions / Beneficiaries / Standing-Orders lists render (validates the `@Data`→`@Getter/@Setter`
      entity change, F41 — verified on dev: 292 / 4 / 25 rows).
- [ ] One batch payment: approve → poller claims → dispatches to a terminal state (validates the atomic claim,
      F20 — money path; dev-verified end-to-end, 0 optimistic-lock errors).
- [ ] Spot-checks: save the same account as a beneficiary in a **second currency** → now allowed (F40);
      admin activate/deactivate a user (F35); trigger a forgot-password reset end-to-end (F37 changed the
      encoding path — confirm a reset actually logs the user in with the new password).

---

## 5. Rollback

- Redeploy the previous build/tag. **No DB rollback needed:** the reconciler's rebuilds are widen-only +
  `NOT VALID` (no row is rejected), and `column-defaults-backfill.sql` only *adds* defaults (idempotent, safe to
  leave in place). All other changes (native-query soft-delete filters, `@Getter/@Setter`, perf, polish) are
  code-only.
- The only forward-incompatibility to watch: once the new build replaces the Hibernate `_check` constraints with
  `_chk`, the **old** build won't re-add `_check` (ddl-auto doesn't touch existing CHECKs) — harmless, the
  `_chk` constraints remain valid for the old code too.

---

## 6. Carry-forward (deferred — not in this release)

| Item | Status | Pick-up |
|------|--------|---------|
| **F15** role-escalation audit-log | deferred — no generic audit infra exists | fold into `docs/plans/add-audit-trail.md` |
| **F19** 2FA enforced only by MVC interceptor, not the filter chain | deferred (hardening) | plan: `docs/plans/fix-mfa-filter-chain.md` |
| **F28** report-streaming OOM (only the ORDER-BY half shipped) | deferred | plan: `docs/plans/fix-report-streaming-oom.md` |
| **F34** no DB unique index on username | left as documented comment | live DB has ~94 case-variant groups — needs a data-cleanup decision before any `lower(username)` index. Diagnostic: `docs/db/username-case-collision-detection.sql` |

---

## 7. Risk notes for the release owner

- **2FA columns** (§1) — the highest-stakes part of the deploy SQL; verify their `column_default` post-deploy.
- **F37 password-reset** now encodes centrally (controller stops pre-encoding, `changeUserPassword` BCrypts the
  raw value). Behaviour-equivalent and unit-tested, but it's an auth path — do the live reset check in §4.
- **F20 batch claim** sits in the hot dispatch loop (money path). Dev-verified, but watch the first prod batch
  run for `PROCESSING`-stuck rows or optimistic-lock errors.
- **Reconciler** mutates more constraints on first boot than before (§3) — expected; the boot-log check in §4 is
  the confirmation.
