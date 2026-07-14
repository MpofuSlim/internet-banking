# Release Runbook — 1.1.6

Branch: **`release/1.1.6`** (cut from `develop`) · legacy `-RELEASE` flow (no git-versioning extension) · **No
Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update` on boot plus the enum-CHECK reconciler. Per
house rule this runbook does **not** open DB connections; all SQL is handed to whoever owns the database.

Depends on **core `1.3.4`** — **unchanged from 1.1.4/1.1.5**. No core release is needed and there is no core
dependency jump in this release.

`mvn verify` green on the release branch: **1056 tests, 0 failures, 0 errors**, JaCoCo floors met.

> ✅ **Production is on `1.1.5`.** This is a clean single-release jump — 1.1.5 shipped no manual SQL, so
> everything below is the `1.1.5 → 1.1.6` delta only. Nothing from earlier runbooks needs repeating.

> 🌑 **This is a DARK deploy.** The two new money rails — **Telegraphic Transfer** and **ZIPIT** — ship
> **inert**, behind runtime flags seeded OFF. They are switched on later from Admin → System Settings, with no
> redeploy. Do not turn either on during this deploy window. §7 is the separate go-live checklist for each.

---

## What's in the 1.1.5 → 1.1.6 jump

- **Audit trail** — an append-only, monthly-partitioned record of who did what, when and from where, plus a
  back-office search screen and health dashboard. **This is the one new feature that is LIVE on deploy** (it
  must be — it records the other features). It has its own runtime kill switch.
- **Telegraphic Transfer** — outbound international payments (client wizard + back-office review queue).
  **Ships dark** behind `TELEGRAPHIC_TRANSFER_ENABLED`.
- **ZIPIT** — instant interbank transfers (single, beneficiaries, standing orders, batches). **Ships dark**
  behind `ZIPIT_ENABLED`.
- **Bulk debit for every batch type** — RTGS and ZIPIT batches can now be debited once for the basket total,
  not just internal transfers. **LIVE on deploy, no flag** — but opt-in per upload, and the default (switch
  unticked) is byte-identical to 1.1.5. See §6 for the money-path risk and the ops procedure it needs.
- **Session resume after login** — you return to the page you were on after re-authenticating. Low risk:
  server-side saved request only, GET-only, no POST replay.
- UI/UX fixes — toast restyle, "Back to …" links, dropdown placeholder bug, warning-colour legibility,
  stray-`$` on currency amounts.

### Fixed during the release cut (not in `develop` before this branch)

Two blockers found by the pre-release review. Both have regression tests that fail without the fix.

1. **Wallet-sourced RTGS batch could debit the customer twice.** Making bulk debit available to RTGS meant a
   client could pick a **wallet** as the source of an RTGS batch and tick bulk. A wallet is debited by
   `walletClient`, which has no bulk path and cannot mark a child already-funded — so the basket debit **and**
   every child would each hit the wallet. RTGS batches are now **bank-account sources only** (in *both* debit
   modes), exactly as ZIPIT batches already were. Single, non-batch RTGS from a wallet is **unaffected**.
2. **Telegraphic Transfer had no off-switch.** It would have gone live to every client on restart, with no way
   to withdraw it short of rolling back the whole app. It now has `TELEGRAPHIC_TRANSFER_ENABLED`, mirroring
   `ZIPIT_ENABLED`, gating the sidebar link, the `/transfer/telegraphic` page and server-side initiation.
   This is also what makes the rollback story in §8 honest.

---

## 0. Pre-flight — before the deploy window

- [ ] **App DB user has `ALTER TABLE` rights.** The `EnumCheckConstraintReconciler` (already live since 1.1.4)
      rebuilds every string-enum CHECK from its enum at boot. It swallows per-column failures as WARNs — but if
      it cannot rebuild `permissions.name`, the startup permission seed then inserts `AUDIT_VIEW` against a
      stale CHECK and **the application fails to start**. Step §2.2 removes that CHECK for good as belt-and-braces,
      so run it and this cannot bite.
- [ ] **The app DB user OWNS `audit_logs`** — not merely `INSERT` on it. If a DBA runs the audit SQL,
      the app user ends up with **no privileges at all** and every audit write fails with
      `permission denied for table audit_logs`. See **§2.7** — this is the single most likely thing to
      go wrong on this deploy, and it already has once.
- [ ] **App DB user has `CREATE` rights on the schema** (for `CREATE TABLE … PARTITION OF audit_logs`).
      `AuditPartitionManagementJob` runs at every startup and monthly, keeping the partition runway ahead. If it
      cannot create a partition it logs an ERROR — and when the seeded runway runs out, **PostgreSQL rejects
      every audit insert and the trail silently stops recording.** If ops policy denies the app DDL, the
      `CREATE TABLE … PARTITION OF` statements must be scheduled as deploy SQL instead. **Decide this now.**
- [ ] **Time the reconciler against a prod-sized DB.** It runs `SELECT DISTINCT "<col>" FROM "<table>"` for
      *every* string-enum column at *every* boot, then takes a brief `ACCESS EXCLUSIVE` lock per column to
      rebuild the constraint. On a multi-million-row `transactions` table this can add minutes to startup and
      momentarily block writes. Run `EXPLAIN ANALYZE SELECT DISTINCT status FROM transactions;` on a prod-sized
      copy and budget the deploy window accordingly. (Not new in 1.1.6, but `audit_logs` now adds to it and grows
      without bound.)
- [ ] **Filesystem paths exist and are writable by the app user** on **every** node:
      `/var/log/apps` (audit fallback file), `/opt/innbucks/blobs`, `/opt/innbucks/uploads` (TT attachments).
      The app only WARNs if they are not writable; uploads then fail at runtime.
- [ ] **If more than one app node runs**, `/opt/innbucks/blobs` must be **shared storage** (NFS/EFS) or object
      storage. Attachments are written to the local filesystem, so a TT document uploaded via node A is a 404
      from node B. **Only blocks TT go-live (§7), not this deploy** — TT ships dark.
- [ ] **Config-server keys set** (§1).

---

## 1. Config-server keys

Every key below has a code default, so **none is boot-fatal if missing**. These are the ones that matter:

| Key (`service-config.*`) | Default | Production value |
|---|---|---|
| `log-clear-token` | `false` | **MUST be `false`** — gates 2FA tokens being logged in clear text. Verify the prod profile does not override it. |
| `qa-standing-order-run-now-enabled` | `false` | **MUST be `false`/absent in prod.** |
| `audit-retention-months` | `6` | `6` unless the business/regulator says otherwise (§5). |
| `audit-fallback-file` | `/var/log/apps/audit-fallback.jsonl` | keep, or point at a persistent writable path. |
| `telegraphic-transfer-notification-recipients` | *(empty)* | Set before **TT go-live** (§7), not needed for this deploy. Empty ⇒ the International Banking team get **no email** for a submitted application (skipped with a WARN only). |
| `telegraphic-transfer-supported-currencies` | `USD, GBP, EUR, ZAR` | Set to the offered list before TT go-live. ⚠️ TIERED clients need approval tiers configured for **every** enabled currency, else authorisation fails with *"Approval tiers not configured for currency: X"*. |
| `attachments.fs.root` / `attachments.upload.root` | `/opt/innbucks/blobs` / `/opt/innbucks/uploads` | see §0. |

**Cleanup:** delete any legacy `tt-*` keys from the prod profile (`tt-notification-recipients` etc.) — they were
renamed and are now dead.

---

## 2. Deploy SQL — PRE-BOOT (app stopped / old build still running)

Run against the **online-banking** database, in this order.

**2.1 — `docs/db/audit-trail.sql` STEPS 1–4.** Creates `audit_logs` as a **monthly range-partitioned** table
(PK `(id, created)`), 12 partitions (**July 2026 → June 2027**), the 8 search indexes, and seeds `AUDIT_ENABLED`
**enabled**. Idempotent.

> ⛔ **The ordering is load-bearing.** If the app boots first, `ddl-auto` creates a plain, non-partitioned
> `audit_logs` with enum CHECK constraints — the wrong table shape. STEP 0 of the script tells you how to detect
> and undo that; it is commented out because it drops history. **Read it before running it.**
>
> ⚠️ If you are deploying **outside July 2026 – June 2027**, regenerate the partition range first. An insert
> whose `created` falls outside every partition is **rejected**.

**2.2 — `docs/db/audit-trail.sql` STEP 5.1.** Drops every CHECK on `permissions.name`, and does not re-add it.
This is what lets the boot-time seed insert `AUDIT_VIEW` / `AUDIT_EXPORT` / `TELEGRAPHIC_TRANSFER_*`. The
reconciler re-adds a correct, enum-derived CHECK at boot. Idempotent.

**2.3 — `docs/db/zipit-beneficiary-account-name-nullable.sql`** — makes `beneficiaries.account_name` nullable
(`ddl-auto` never *drops* a NOT NULL). Idempotent.

**2.4 — `docs/db/zipit-standing-order-beneficiary-name-nullable.sql`** — same for
`standing_orders.beneficiary_name`. Idempotent.

**2.5 — `docs/db/zipit-enabled-setting.sql`** — seeds `ZIPIT_ENABLED` **disabled**. Idempotent.

**2.6 — `docs/db/telegraphic-transfer-enabled-setting.sql`** *(new in this release)* — seeds
`TELEGRAPHIC_TRANSFER_ENABLED` **disabled**. Idempotent.

**2.7 — `docs/db/audit-logs-ownership.sql` — REQUIRED whenever a DBA (not the app user) runs §2.1.**

> ⛔ **This bit us on the first real deploy.** `audit-trail.sql` issues **no SQL `GRANT` and no
> `ALTER … OWNER`** — so whoever runs it *owns* `audit_logs`, and the application, connecting as a
> different user, has **no privileges on it at all**. Symptom:
> `ERROR: permission denied for table audit_logs` (SQLSTATE 42501) on every audit write, with
> `AuditEventListener: Could not persist audit record […] — writing to the fallback file`.
> In dev this never appears, because there Hibernate creates the table *as the app user*.
>
> **A plain `GRANT INSERT, SELECT` is NOT sufficient.** `AuditPartitionManagementJob` runs
> `CREATE TABLE … PARTITION OF audit_logs`, which requires **ownership of the parent** (it is an
> implicit ATTACH). Grant without ownership and recording resumes while the **partition runway
> silently stops growing** — and when the calendar passes the last seeded partition, PostgreSQL
> rejects every audit insert and the trail stops recording. The script's Option A transfers
> ownership of the parent **and every partition** to the app user, which fixes both.
>
> **Nothing is lost while this is broken.** The fallback file holds the refused records and
> `AuditFallbackRetryJob` replays them (with their original timestamps) within 5 minutes of the
> permissions being fixed. Do not delete the fallback file. Do check for a `.rejected` file.

If the app user is the one running all the SQL, ownership is implicit and this step is a no-op — but
**run the verification block at the bottom of the script either way.**

### ⛔ Two scripts were DELETED rather than skipped

Both shipped in the telegraphic-transfer work and both were traps. Leaving them in `docs/db/` meant
someone working through the deploy bundle could run them, so they are **gone** (recoverable from git
history if ever needed). Do not reinstate them; if you find a copy in an old checkout, do not run it.

| Deleted script | Why it had to go |
|---|---|
| `telegraphic-transfer-constraints.sql` | **Would abort, and take its own row-purge down with it.** Its rebuilt `permissions_name_check` list omitted `DEPARTMENTS_VIEW` / `DEPARTMENTS_MANAGE`, which **already exist as rows in prod** — `ADD CONSTRAINT … CHECK` validates against existing rows, so it failed, and the whole file was one `BEGIN…COMMIT`. It was also **entirely redundant**: `EnumCheckConstraintReconciler` rebuilds `permissions.name` and `transactions.extended_type` from their enums at every boot, widen-only. Nothing is lost by deleting it. |
| `telegraphic-transfer-rename.sql` | **Destructive, and mislabelled "idempotent".** `DROP TABLE telegraphic_transfer_requests` + `DELETE FROM attachments …`. It was a dev/UAT clean-slate script from before TT shipped. **Now that TT has shipped, running it destroys live TT applications and their supporting documents.** There is no scenario in which it should run again. |

---

## 3. Enum CHECK constraints — automatic, verify on first boot

No hand-written ALTER is needed for any new enum value in this release. `EnumCheckConstraintReconciler` walks the
JPA metamodel and rebuilds the CHECK on every `@Enumerated(STRING)` column from its enum — **widen-only** (enum ∪
values already on disk), `NOT VALID`, and it runs *before* the permission seed. It covers all of:

- `ExtendedType.ZIPIT`, `ExtendedType.TELEGRAPHIC` → `transactions.extended_type`, `standing_orders.extended_type`
- `BatchType.ZIPIT_TRANSFER` → `batches.type`
- `BeneficiaryType.ZIPIT_TRANSFER` → `beneficiaries.type`
- `SystemPermission.AUDIT_VIEW` / `AUDIT_EXPORT` / `TELEGRAPHIC_TRANSFER_*` → `permissions.name`
- the new `attachments.category`, `back_office_reviews.status` columns

**Confirm in the boot log:** `Enum CHECK reconciler: rebuilt N enum constraint(s)` with no `reconcile skipped`
WARNs on `permissions` or `transactions`.

> A `reconcile skipped for audit_logs.*` WARN is **benign** — the audit table is designed to carry no enum CHECK,
> precisely so that a future `AuditAction` value needs no SQL.

**Column adds:** the only new NOT NULL primitive on an existing table is `Transaction.reconciliationAttempts`,
and it carries `@ColumnDefault("0")` — so the `ALTER … ADD COLUMN` succeeds against existing rows. Everything
else NOT NULL is on a brand-new table.

---

## 4. Deploy + POST-BOOT SQL

**4.1** Deploy and start the 1.1.6 build. Watch the boot log for the reconciler line (§3), the partition job
creating partitions, no `permissions_name_check` violation, and no `attachments.fs.root … not writable` WARN.

**4.2 — `docs/db/audit-trail.sql` STEP 5.2.** Grants `AUDIT_VIEW` to **Auditor**, **System Support** and
**System Support Supervisor**. This *must* run after boot, because the permission **rows** only exist once
startup seeding inserts them — and **seeded roles are insert-once and never re-synced**, so an existing role
never picks up a new permission on its own. Skip this and **nobody can open `/admin/audit`.** Idempotent.

> **`AUDIT_EXPORT` is deliberately granted to nobody.** Taking a copy of the audit trail out of the system is a
> deliberate act — assign it per role from Admin → Roles when someone needs it.

**4.3 — `docs/db/back-office-review-optimistic-lock.sql`.** A no-op on prod (`back_office_reviews` is a new
table, created *with* `version`). Safe to run; run it for consistency across environments.

**4.4 — Verify** with the queries at the bottom of `audit-trail.sql`:

```sql
SELECT relkind FROM pg_class WHERE relname = 'audit_logs';   -- 'p' = partitioned (right), 'r' = plain (WRONG)
SELECT inhrelid::regclass FROM pg_inherits WHERE inhparent = 'audit_logs'::regclass ORDER BY 1;  -- 12 partitions
SELECT setting_key, enabled FROM system_settings
 WHERE setting_key IN ('AUDIT_ENABLED','ZIPIT_ENABLED','TELEGRAPHIC_TRANSFER_ENABLED');
-- expect: AUDIT_ENABLED = true; ZIPIT_ENABLED = false; TELEGRAPHIC_TRANSFER_ENABLED = false
```

---

## 5. Post-deploy smoke

The 1056 automated tests cover the logic. Smoke targets what they cannot: the real DB, the real ALTERs, live
BankersRealm/Veengu, rendered UI, and multi-node behaviour.

**P0 — Deploy gate**
- [ ] App boots — `Started OnlineBankingApplication`. No `permissions_name_check` violation.
- [ ] Enum reconciler logged its rebuild, no `reconcile skipped` on `permissions` / `transactions` (§3).
- [ ] `audit_logs` is `relkind = 'p'` with 12 partitions; `AUDIT_ENABLED` = true (§4.4).
- [ ] **ZIPIT and Telegraphic Transfer are both OFF** — neither appears in the client sidebar, and
      `/transfer/zipit` and `/transfer/telegraphic` both redirect to the dashboard. This is the dark-deploy gate.
- [ ] No cleartext 2FA token in the logs (`log-clear-token = false`).

**P1 — Audit trail (the one live new feature)**
- [ ] Sign in → a `LOGIN_SUCCESS` row appears in `audit_logs`. Sign in wrongly → `LOGIN_FAILED`.
- [ ] `/admin/audit` opens for a user with `AUDIT_VIEW`; search and the detail modal work.
- [ ] **Negative RBAC:** a user *without* `AUDIT_VIEW` gets 403 on the page, the dashboard and the API. A user
      with `AUDIT_VIEW` but **not** `AUDIT_EXPORT` is **denied** the CSV export. (Verified in dev — re-confirm
      against the real prod role grants, since 4.2 is what wires them up.)
- [ ] `/admin/audit/dashboard` health strip reads **recording**, not UNKNOWN — every audit failure mode is
      silent, so this strip is the only thing that distinguishes "the trail stopped" from "a quiet day".
- [ ] A payment the bank declines is recorded as **FAILED**, not as if the money had gone.

**P2 — Money path (regression — these paths are unchanged from 1.1.5 but are the blast radius)**
- [ ] One real internal transfer and one real RTGS transfer settle COMPLETED.
- [ ] An **internal** batch with bulk debit ticked settles as it did in 1.1.5 (one debit line, each child paid).
- [ ] **An RTGS batch offers no wallet source** — pick a wallet and the upload is refused with *"RTGS batches are
      available from bank accounts only"*. A **bank**-sourced RTGS batch still uploads normally, bulk or not.
      *(This is the fix from the release cut — confirm it live.)*
- [ ] A single (non-batch) RTGS **from a wallet** still works — that path was deliberately left alone.
- [ ] Approvals: SIMPLE / BASIC / EXTENDED / TIERED each still authorise, and each approval lands in the audit
      trail exactly **once** (not twice).

**P3 — Regression sweep**
- [ ] Session resume: let a session time out mid-navigation → sign back in → you land on the page you wanted, and
      **an in-flight payment is never resubmitted**.
- [ ] Dates render `DD MMM YYYY HH:mm`; toasts appear before reload; currency amounts read `GBP 150.00` with no
      stray `$`.
- [ ] At **375px and landscape**: lists reflow to cards with no sideways scroll; the audit screens included.

---

## 6. Bulk debit for RTGS/ZIPIT — what ops must know

This is **live on deploy with no flag** (the flags were removed deliberately). It is opt-in per upload and the
unticked default is identical to 1.1.5, but two things must be understood before the first client uses it:

**The reference rule (enforced, but know why it exists).** A basket's children may share the one bulk-debit
reference **only for INTERNAL** transfers. Anything sent to another bank (RTGS, ZIPIT) carries its **own**
reference — downstreams deduplicate on the reference we send, so a shared one would make every child after the
first look like a retry, and **only one beneficiary in the batch would ever get paid**. This is enforced at a
single choke point (`processApprovedTransaction`'s `outgoingReference`) and covered by regression tests. The
basket stays linked to each child via `debitReference`, and the daily recon extract emits **both** — note that
recon consumers will see a **new `bulk_debit_reference` column**; tell them.

**There is no per-entry refund from a basket debit.** Bulk-debit reversals are disabled by design (reversing the
basket debit would unwind the *whole* basket). If a child fails *after* the basket has been debited, its funds
are **stranded in suspense** until back office moves them by hand:

1. The child row is `ERROR`/`ABORTED` with an `ABORTED` `BULK_DEBIT_REVERSAL` record — that is the trigger.
2. Find where the money is: INTERNAL → the bulk-disbursement pool; RTGS → RTGS suspense; ZIPIT → ZimSwitch suspense.
3. Correlate the child's own `reference` with the basket's `debitReference` (both are in the recon extract).
4. Move that child's amount out of suspense back to the source account **by hand**. **Never re-drive the batch** —
   reversing the basket debit unwinds every child, including the ones that were paid.

> ⚠️ **Known gap:** only **ZIPIT** logs a loud error naming the stranded child/batch/amount/source. An **RTGS or
> INTERNAL** bulk child that fails after the basket debit has **no equivalent alarm** — today ops would learn about
> it from the customer. Until that alarm is added, watch for `ABORTED` children on bulk batches. Tracked as a
> follow-up; not a deploy blocker while no client has opted into bulk on the new types.

---

## 7. Go-live checklists — AFTER this deploy, when the business is ready

Each is a runtime toggle from **Admin → System Settings**. No redeploy, effective within seconds.

### 7a. Telegraphic Transfer
- [ ] The **production international bank (SWIFT/BIC) directory** is loaded into `international_banks`. The table
      is created **empty**, there is **no admin upload screen**, and the wizard's bank picker is remote-search
      only — **an empty table makes the feature unusable.** The business must supply the directory; load it as
      `INSERT … ON CONFLICT`. **This is the hard prerequisite.**
- [ ] `telegraphic-transfer-notification-recipients` set (§1), else no application email reaches the team.
- [ ] `International Banking Officer` and `International Banking Supervisor` assigned to **two distinct** back
      office users — the same person may never both process and approve.
- [ ] TIERED clients have approval tiers for every enabled TT currency.
- [ ] If more than one app node: attachment storage is shared (§0), or documents will 404 for the reviewer.
- [ ] Then flip **`TELEGRAPHIC_TRANSFER_ENABLED`** on.

### 7b. ZIPIT

> **Do not flip `ZIPIT_ENABLED` from this runbook.** ZIPIT has its own go-live procedure with gates this
> deploy does not cover — see **[zipit-go-live-runbook.md](zipit-go-live-runbook.md)**. The 1.1.6 deploy
> only has to leave ZIPIT **off**, which §2.5 and the §5 dark-deploy gate already assure.

- [ ] **ZIPIT is OFF** after deploy — no sidebar link, `/transfer/zipit` redirects to the dashboard.
- [ ] **Nothing to seed for bank eligibility.** ZIPIT is already live on other channels and the eligible banks
      are already configured in auth-profile. `docs/db/zipit-bank-eligibility.sql` is now a **read-only
      verification** script — earlier revisions carried an INSERT with a placeholder bin list, which must
      **never** be run.

---

## 8. Rollback

**Redeploy the previous build (1.1.5).** No DB rollback is needed — but the window is not open forever:

| Item | Reversible? |
|---|---|
| New tables (`audit_logs`, `telegraphic_transfer_requests`, `attachments`, `international_banks`, …) | ✅ additive; 1.1.5 ignores them |
| New columns (`transactions.reconciliation_attempts`, `debit_reference`, …) | ✅ additive |
| Enum CHECKs rebuilt by the reconciler | ✅ widen-only + `NOT VALID` — a *wider* constraint cannot reject 1.1.5's writes |
| `permissions.name` CHECK dropped (§2.2) | ⚠️ irreversible in practice, and **harmless** — dropping a CHECK loosens, never corrupts. 1.1.5 runs fine without it. **Do not try to re-add it.** |
| **New enum values written to disk** (`ExtendedType.TELEGRAPHIC` / `ZIPIT`) | ❌ **IRREVERSIBLE.** 1.1.5's enums do not contain these values, so any row carrying one throws on read. |

**This is exactly why both features ship dark.** While `TELEGRAPHIC_TRANSFER_ENABLED` and `ZIPIT_ENABLED` are OFF,
no such row can be created, and **rollback to 1.1.5 is clean.** The moment the first TT application or ZIPIT
transfer exists, that window closes. Audit rows are safe either way (1.1.5 has no `AuditLog` entity).

**To withdraw a feature without a rollback:** flip its system setting off. That is the whole point of §7.

---

## 9. Release steps (legacy `-RELEASE` flow)

1. ✅ `release/1.1.6` cut from `develop`; pom bumped `1.1.6-SNAPSHOT` → `1.1.6-RELEASE`; CHANGELOG `[Unreleased]`
   renamed to `[1.1.6] - 2026-07-12` (+ fresh `[Unreleased]`, compare-links updated). **Do NOT merge to `main`
   yet** — exercise on the release branch first (RC validation = §5).
2. On sign-off: merge `release/1.1.6` → `main`, tag bare **`1.1.6`** on the merge commit, push.
3. Merge `main` back into `develop`; hand-bump the `develop` pom to **`1.1.7-SNAPSHOT`**.

---

## 10. Top risks for the release owner

1. **Deploy SQL ordering** (§2). `audit-trail.sql` STEPS 1–4 **before** the app boots, or you get a plain
   non-partitioned `audit_logs` and have to undo it destructively. STEP 5.2 **after**, or nobody can read the trail.
2. **Two scripts in `docs/db/` that must not run on prod** (§2) — one aborts and rolls back its own work, the
   other is destructive after go-live. Both are redundant or dev-only. **Make sure whoever runs the SQL knows.**
3. **Partition DDL rights** (§0). Get this wrong and the audit trail stops recording — *silently*, months from
   now, when the seeded runway ends. Every failure mode of an audit trail is silent; that is why the dashboard
   health strip exists.
4. **Bulk debit on RTGS/ZIPIT is live and unQA'd against a real upstream** (§6). Nothing changes unless a client
   ticks the switch — but there is no flag stopping them, no stranded-funds alarm for RTGS/INTERNAL, and no
   per-entry refund. Consider telling corporate clients it exists only once you have driven it once yourself.
5. **Boot time** (§0) — the reconciler's `SELECT DISTINCT` sweep on prod-sized tables. Budget the window.
6. **The dark-deploy gate** (§5 P0) — if TT or ZIPIT appear in the sidebar after deploy, stop: the seeds in §2.5 /
   §2.6 did not run, and the clean-rollback window (§8) is closing.
