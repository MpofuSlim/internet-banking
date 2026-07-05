# Release Runbook — P1/P2 Remediation

Merged to **`develop`** 2026-07-02 · merge `ab3c71e` (5 commits, `16e0826..6e4559f`) · `mvn verify` green
(721 tests, JaCoCo floors met) · IDOR + OTP-autofill live-smoked on dev via the UI.

Covers the P1/P2 findings from the develop deep-review (`docs/plans/p1-p2-remediation.md`). Three items were
deferred by design — see *Carry-forward* below.

> Pick up when cutting the release that ships current `develop` (next is 1.1.4). **No Flyway/Liquibase** — schema
> moves via Hibernate `ddl-auto=update` on boot plus the enum-CHECK reconciler. Per house rule, no DB connections
> are opened from here; any SQL is handed to whoever owns the DB.

---

## 0. Pre-deploy config — **REQUIRED**, coordinate with config-server owner BEFORE the build ships

These two are hard prerequisites introduced by this work. Miss them and the app either starts on the wrong
config or can't seed a fresh admin.

- [ ] **`SPRING_PROFILES_ACTIVE` must be set on every environment** (dev, staging, prod — and local IDE run
      configs). The hardcoded `spring.profiles.active: staging` was removed from `application.yaml` (it silently
      ran staging config anywhere the env var was missing). With it gone, a target that doesn't set the profile
      boots with **no** profile and won't load its profile-specific config-server properties. Confirm each
      environment's launch sets it (e.g. `SPRING_PROFILES_ACTIVE=prod`).
- [ ] **`service-config.defaultAdminPassword` defined in config-server** (config-vault `online-banking.yaml`).
      The old public in-source default (`app.secuirity.defaultAdminPassword:admin16208P@sswOrD`, note the typo)
      was removed and the value moved to `ServiceConfig.defaultAdminPassword`.
      - The app now **boots fine without it** — it is read **only** when seeding the initial admin on a **fresh**
        DB (no back-office participant yet). If unset at that moment, seeding is **skipped with a warning**
        (`service-config.defaultAdminPassword is not set — skipping initial back office participant + admin
        seeding`) and a restart with the key set re-runs the full seed. Existing DBs never hit this path.
      - **Action:** set the key so a genuinely fresh environment seeds its admin; production almost certainly
        already has an admin, so this mainly matters for new/clean environments.

---

## 1. Deploy SQL

**`docs/db/transaction-search-trgm.sql` — required for P2-J (transaction search perf).** Enables `pg_trgm`,
adds trigram GIN indexes on `LOWER(col)` for the five transaction-search columns, and drops the five redundant
default btrees (which never served the leading-wildcard search). Read the header — `CREATE EXTENSION` needs
`rds_superuser`/superuser, and `CREATE/DROP INDEX CONCURRENTLY` must run outside a transaction block. Hand to
the DBA to run before/with the deploy. **Confirm with the reporting owner that no external BI/DBA query relies
on the old btrees before they're dropped.** The build removes the matching `@Index` annotations, so a fresh DB
needs this script to gain the trigram indexes.

**No enum SQL.** This release adds one new enum value, `TranStatus.PROCESSING_BULK_DEBIT`, on the
`@Enumerated(STRING)` `batches.status` and `transactions.status` columns. The `EnumCheckConstraintReconciler`
(config/) rebuilds every such CHECK from the enum on **every boot** (widen-only, `NOT VALID`, atomic), so the
constraint is widened automatically on first start of the new build.

---

## 2. Deploy

Standard app deploy of the new jar (no infra changes). On first start, `ddl-auto=update` runs and the
enum-CHECK reconciler widens `batches_status_check` / `transactions_status_check` to admit
`PROCESSING_BULK_DEBIT` (§1). Nothing else schema-wise.

---

## 3. Post-deploy smoke (P0 — do these)

- [ ] **IDOR** — as client A, open a transaction detail URL whose id belongs to client B →
      you are redirected to **your own** transactions list with a red **"Transaction not found"** toast; B's
      detail is **not** shown. Repeat for `/service-requests/{id}`, `/service-request-batches/{id}`,
      `/batch-payments/{id}` (all four now behave the same). Opening your **own** id still renders normally.
- [ ] **OTP autofill (mobile / 375px)** — on an airtime or bill payment that needs a code, paste/auto-fill the
      6-digit SMS code into the first box → all six boxes fill (`1 2 3 4 5 6`), submission works. (Previously all
      digits landed in box 1.)
- [ ] **Standing order 2FA** — for a 2FA-enabled client, approve/create a standing order and an
      add/remove-account request → the verification code is actually **delivered** (email/SMS), not silently
      dropped.
- [ ] **Batch payment funding** — approve a batch that has some per-entry rejected/failed children; confirm the
      bulk debit charges only the **approved** entries (not the full original total), and no child is left
      stranded `INITIATED`.
- [ ] **Transaction search (P2-J)** — the transaction list search still returns the right rows, including a
      **surname** (mid-string) and an account's **last 4 digits** (suffix). In staging, confirm the query plan is
      a bitmap index scan, not a seq scan (EXPLAIN at the bottom of `docs/db/transaction-search-trgm.sql`).
- [ ] **Boot log** — confirm the enum-CHECK reconciler logged its rebuild and there is **no** cleartext admin
      password in the startup logs (P2-A redaction).

---

## 4. Carry-forward — deferred, NOT in this release

Tracked in `docs/plans/p1-p2-remediation-followups.md` (local planning doc). None block this release; all are
hardening/perf.

- **P2-E (wallet-to-bank reversal):** only the safe half shipped — `getFailedTransactions` now also catches
  **NULL** `credit_response_code` (crashed credits) for `BANK_TO_WALLET`, whose reversal path already works.
  `WALLET_TO_BANK` credit-failures are **still not auto-reversed** — they need a wallet-side reversal branch
  (`walletClient` + `walletToBankParticipantId`) that doesn't exist yet. Reconciliation-only until then.

*(P2-J search perf is no longer deferred — it ships in this release via the trigram indexes in §1. Validate the
search uses a bitmap index scan (not a seq scan) with the EXPLAIN at the bottom of that SQL file, in staging.)*

---

## 5. Rollback

Code-only release with no destructive schema change — redeploy the previous jar to roll back. The widened enum
CHECK (admitting `PROCESSING_BULK_DEBIT`) is harmless to an older build (it never writes that value); no data
migration to reverse.
