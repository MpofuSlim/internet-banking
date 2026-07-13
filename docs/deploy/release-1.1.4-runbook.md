# Release Runbook — 1.1.4

Branch: **`release/1.1.4`** (cut from `develop`) · legacy `-RELEASE` flow (no git-versioning extension; `ci.yml`
builds only, deployment is a separate step) · **No Flyway/Liquibase** — schema moves via Hibernate
`ddl-auto=update` on boot plus the enum-CHECK reconciler. Per house rule this runbook does **not** open DB
connections; any SQL is handed to whoever owns the DB.

Depends on **core `1.3.4`** (released + published; OB pom pins the bare version — not a SNAPSHOT).

`mvn verify` green on the release branch (**725 tests**, JaCoCo floors met) resolving core `1.3.4` from the
registry.

> ⚠️ **Production is on `1.1.2`.** 1.1.3 was cut but **never deployed to prod**, so shipping 1.1.4 takes customers
> **1.1.2 → 1.1.4 in one hop** — the operational steps from **both** the 1.1.3 and the 1.1.4 (P1/P2) work apply.
> This runbook is the **single consolidated checklist**; it unions
> [`release-1.1.3-runbook.md`](release-1.1.3-runbook.md) and
> [`p1-p2-remediation-runbook.md`](p1-p2-remediation-runbook.md), which remain the detailed references.
> 1.1.2's own migrations already ran in prod, so nothing from 1.1.2 is repeated here.

---

## What's in the 1.1.2 → 1.1.4 jump

**From 1.1.3** (see its runbook for detail): Batch Cash Requests, download-batch-entries-before-approval, CSV
formula-injection hardening, GL branch codes on multi-source internal batches, the ~70-template UI/UX sweep, and
the core `1.2.8 → 1.3.4` dependency jump.

**From 1.1.4:**
- Mobile/small-screen experience across the app + immediate asset updates (cache-busting) — UI only.
- Security hardening — IDOR owner-scoping on the four client detail views, actuator/feign-logging/active-profile
  lockdown, default-admin-password moved out of source.
- Money-path & reliability — multi-node exactly-once claims (no double debit) for per-transaction and bulk-debit
  processing; batch debit charges only approved entries; crashed-credit (`NULL` credit code) transfers now
  reversed; 2FA delivery wired for standing orders; standing-order per-run approval fixes.
- **Standing-order direct execution fix (this release cut):** standing orders that run **without** per-execution
  approval now post correctly. A `NOT_SUPPORTED` change on the develop line had left the freshly-saved execution
  transaction uncommitted when the dispatcher re-read it, so every such run failed `NOT_FOUND` and the order
  auto-paused (fail-safe — no money moved). The row is now committed before dispatch. **Develop-only regression;
  never shipped, so no customer-visible behaviour changed vs 1.1.2.**
- Faster transaction search on large histories (`pg_trgm` trigram indexes) — needs the SQL in §1.

---

## 0. Pre-deploy config — **REQUIRED**, coordinate with the config-server owner BEFORE the build ships

Union of 1.1.3 + 1.1.4 config prerequisites. Miss one and the app boots on the wrong config, can't seed a fresh
admin, drops verification codes, or rejects GL uploads.

- [ ] **`SPRING_PROFILES_ACTIVE` set on every environment** *(1.1.4 — new hard requirement).* The hardcoded
      `spring.profiles.active: staging` was removed from `application.yaml`; a target that doesn't set the profile
      boots with **no** profile and won't load its profile-specific config-server properties. Confirm each env's
      launch sets it (e.g. `SPRING_PROFILES_ACTIVE=prod`), including IDE run configs.
- [ ] **`service-config.defaultAdminPassword` defined in config-server** *(1.1.4).* The old public in-source
      default was removed. Read **only** when seeding the initial admin on a **fresh** DB; existing prod (already
      has an admin) never hits this path, but set it so clean environments seed. App boots fine without it (seed
      skipped with a warning).
- [ ] **`serviceConfig.logClearToken = false` in prod** *(1.1.3).* Gates 2FA-token logging; verify while in config.
- [ ] **Cash Management notification recipients configured** *(1.1.3)* —
      `serviceConfig.serviceRequestNotificationRecipients` / `…CcRecipients`. Drive the consolidated batch-cash
      approval email; if empty it falls back to cc/initiator only.
- [ ] **`BRANCH_CODES_KEY` seeded + enabled** for the target env *(1.1.3).* Drives GL branch-code validation;
      already live on all envs — confirm it survived. If empty, every GL row carrying a branch code is rejected at
      upload.
- [ ] **Core `1.3.4`** published + resolvable; OB pom pins the bare version *(1.1.3)*. First prod exposure of the
      `1.2.8 → 1.3.4` jump.

---

## 1. Deploy SQL

**`docs/db/transaction-search-trgm.sql` — required** *(1.1.4, transaction-search perf).* Enables `pg_trgm`, adds
trigram GIN indexes on `LOWER(col)` for the five transaction-search columns, and drops the five redundant default
btrees (which never served leading-wildcard search). Read the header — `CREATE EXTENSION` needs
`rds_superuser`/superuser, and `CREATE/DROP INDEX CONCURRENTLY` must run **outside** a transaction block. The
script is **not self-healing**: if an index build fails it leaves an INVALID index — `DROP` it and re-run; verify
with the `is_valid` SELECT at the bottom. **Confirm with the reporting owner that no external BI/DBA query relies
on the old btrees before they're dropped.**

**1.1.3 adds no manual SQL** — its schema moves (new `service_request_batches` table, nullable
`service_requests.batch_id` + index, nullable `transactions.beneficiary_account_branch`) are all additive and
applied by `ddl-auto` on boot.

---

## 2. Enum CHECK constraints — automatic, **verify on first boot** (no manual ALTER)

New `@Enumerated(STRING)` enum values in this jump are widened automatically by `EnumCheckConstraintReconciler`,
which rebuilds **every** such CHECK from its enum on each boot (widen-only, `NOT VALID`, atomic, across all entity
columns). No hand-written ALTER for any of:

- `TranStatus.PROCESSING_BULK_DEBIT` on `batches.status` / `transactions.status` *(1.1.4)*.
- `TranStatus.PROCESSING` newly written to **`saf_transactions.status`** for the first time by the atomic reversal
  claim *(1.1.4)* — covered by the same generic reconciler; confirm it widened this column too.
- `Action.SERVICE_REQUEST_BATCH` on `queued_actions.action` *(1.1.3)*.

Confirm the boot log: `Enum CHECK reconciler: rebuilt N enum constraint(s)` with **no** `reconcile skipped` WARNs.

---

## 3. Deploy + first-boot behaviour (automatic)

Standard app deploy of the new jar (no infra changes). On first start `ddl-auto=update` creates
`service_request_batches`, adds `service_requests.batch_id` (+ index) and `transactions.beneficiary_account_branch`,
and the reconciler widens the enum CHECKs in §2. Expected and safe.

---

## 4. Post-deploy smoke

Run **P0** as a gate, then the rest. The 725 automated tests cover logic; smoke targets what they can't — live
BankersRealm/Veengu, the real DB ALTER, real CSV/2FA/email, rendered UI, and multi-node/transaction behaviour.

**P0 — Deploy preconditions (gate)**
- [ ] App boots **against core 1.3.4** — no `NoSuchMethodError` / `NoClassDefFoundError` from the core jump;
      `Started OnlineBankingApplication`.
- [ ] Enum-CHECK reconciler logged its rebuild with **no** `reconcile skipped` WARNs (§2).
- [ ] **No** cleartext admin password in startup logs.
- [ ] `transaction-search-trgm.sql` applied; the `is_valid` SELECT shows all trigram indexes valid.

**P1 — Security (1.1.4)**
- [ ] **IDOR** — as client A, open a transaction detail URL whose id belongs to client B → redirected to **your**
      transactions list with a red "Transaction not found" toast; B's detail is not shown. Repeat for
      `/service-requests/{id}`, `/service-request-batches/{id}`, `/batch-payments/{id}`. Your own id still renders.
- [ ] **OTP autofill (375px)** — paste/auto-fill a 6-digit code on airtime/bill payment → all six boxes fill.

**P2 — Money path & standing orders (1.1.4)**
- [ ] **Standing order — direct execution (this release's fix):** an ACTIVE standing order with per-execution
      approval **OFF** fires on its due run → the execution transaction reaches **COMPLETED** and the schedule
      advances (it must **not** land in RETRYING/PAUSED with a `NOT_FOUND`).
- [ ] **Standing order — per-run approval ON:** a due run queues an approval and the **verification code is
      delivered** (email/SMS), not silently dropped.
- [ ] **Batch funding** — approve a batch with some per-entry rejected/failed children → the bulk debit charges
      only the **approved** entries (not the original total); no child left stranded `INITIATED`.
- [ ] **Reversal** — a `BANK_TO_WALLET` transfer whose debit succeeded but credit did not (incl. a crashed/NULL
      credit) is picked up and reversed (money returned), not stranded.
- [ ] **Transaction search** — list search returns correct rows incl. a **surname** (mid-string) and an account's
      **last 4 digits** (suffix); in staging confirm a bitmap index scan, not seq scan (EXPLAIN in the SQL file).

**P3 — 1.1.3 feature + regression** (see 1.1.3 runbook §4 for the full list)
- [ ] **GL batch branch codes** — upload a multi-source internal batch with branch columns on a GL row → settles
      COMPLETED (prior "branches are required" decline gone); legacy 4-column file still uploads; unknown branch
      code rejected up front.
- [ ] **Batch Cash Requests** — CSV upload → one approval; per-instruction reject leaves the rest approved;
      Cash Management gets ONE consolidated email + combined PDF.
- [ ] **CSV injection guard** — a report with a narration starting `=`/`+`/`-`/`@` opens as inert text.
- [ ] **UI/UX** — dates render `DD MMM YYYY HH:mm`; `btn-soft-*` actions; confirm dialogs fire; toasts show before
      reload; core-backed flows (account inquiry, exchange rates, banks list, one real RTGS + one internal
      transfer) succeed.

**P4 — Mobile (1.1.4)** — at 375px + landscape: lists reflow to cards (no sideways scroll), OTP row fits, modals
centred/scrollable, back-office pages fit.

---

## 5. Carry-forward — deferred, NOT in this release

- **P2-E (wallet-to-bank reversal):** only the safe half shipped — `getFailedTransactions` now also catches
  **NULL** `credit_response_code` for `BANK_TO_WALLET`, whose reversal path already works. `WALLET_TO_BANK`
  credit-failures are **still not auto-reversed** (need a wallet-side reversal branch). Reconciliation-only until
  then. Tracked in `docs/plans/p1-p2-remediation-followups.md`.

---

## 6. Rollback

Redeploy the previous build/tag. **No DB rollback needed:** new tables/columns are additive and ignored by the old
build; the reconciler's CHECK rebuilds are widen-only + `NOT VALID` (no row rejected); the trigram indexes are
inert to an older build. The dropped btrees (§1) would need re-creating only if a rollback also reverts to a build
that depends on them — the shipped build does not.

---

## 7. Release steps (legacy `-RELEASE` flow)

1. `release/1.1.4` cut from `develop`; pom bumped `1.1.4-SNAPSHOT` → `1.1.4-RELEASE`; CHANGELOG `[Unreleased]`
   renamed to `[1.1.4] - 2026-07-03` (+ fresh `[Unreleased]`, compare-links updated); committed. **Do NOT merge to
   `main` yet** — exercise on the release branch first (RC validation = §4).
2. On sign-off: merge `release/1.1.4` → `main`, tag bare **`1.1.4`** on the merge commit, push.
3. Merge `main` back into `develop`; hand-bump `develop` pom to the next snapshot (`1.1.5-SNAPSHOT` by default).

## 8. Top risks for the release owner

- **Skipped release (1.1.2 → 1.1.4)** — customers absorb two releases at once; the config union in §0 is the most
  likely deploy-break (a missing `SPRING_PROFILES_ACTIVE` or `BRANCH_CODES_KEY` fails silently at runtime, not at
  build).
- **Core `1.2.8 → 1.3.4` jump** — first prod exposure; P0 boot check + the core-backed flows in P3 flush surprises.
- **Standing-order direct execution** (§4 P2) — the fix this cut carries; drive a real due run with per-execution
  approval OFF, don't sign off on the per-run-approval path alone.
- **GL settlement to BankersRealm** (§4 P3) — live core-banking path; drive a real/UAT GL settlement.
- **`saf_transactions.status` PROCESSING** (§2) — first write of a new enum value to that table; confirm the
  reconciler widened its CHECK on boot or reversals will throw.
