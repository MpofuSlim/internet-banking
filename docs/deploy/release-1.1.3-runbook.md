# Release Runbook — 1.1.3

Branch: **`release/1.1.3`** (`develop` merged in — merge commit `54a41ab`) · legacy `-RELEASE` flow (no
git-versioning extension; `ci.yml` builds only, deployment is a separate step) · **No Flyway/Liquibase** — schema
moves via Hibernate `ddl-auto=update` on boot. **This release needs no manual deploy SQL** (see §1).

Depends on **core `1.3.4`** (released + published; OB pom pins the bare version — not a SNAPSHOT). This is a jump
from `1.2.8` on the prior 1.1.x line; see §7.

`mvn verify` green on the release branch (**699 tests**, JaCoCo floors met) resolving core `1.3.4` from the
registry — a reproducible build, no local jar. This runbook is handed to whoever owns the DB and the deploy; per
house rule it does **not** open DB connections.

## What's in 1.1.3

User-facing additions plus security/quality hardening, all already on `develop`:

1. **Batch Cash Requests** — upload a CSV of cash instructions against one custodial + one fee account; the whole
   batch takes a single approval (like Batch Payments), an approver can reject individual instructions and still
   approve the rest, and on approval the Cash Management team gets one consolidated email + one combined PDF. New
   entity `ServiceRequestBatch` (table `service_request_batches`), new `Action.SERVICE_REQUEST_BATCH`, and a new
   nullable `service_requests.batch_id` linking children to their parent batch. Batch Payments and Batch Cash
   Requests now sit under one "Batch Processing" menu.
2. **Download a batch's entries before approving** — internal batch payments uploaded with account verification now
   offer "Download Entries (CSV)" once accounts are checked, showing beneficiary account, resolved name, narration,
   amount and verification status (verified vs "Not verified - …") for both clients and back office.
3. **CSV download hardening (security)** — all downloaded CSV reports (account statements, batch payment exports,
   the new batch reports) now neutralise spreadsheet formula injection: client free-text that looks like a formula
   (`=`, `+`, `-`, `@`, TAB, CR) is kept as plain text so it cannot execute when opened in Excel/Sheets. Genuine
   amounts are unaffected.
4. **GL branch codes on multi-source internal batches** — the multi-source internal-transfer template gains two
   **optional** columns, `source_account_branch` and `beneficiary_account_branch`, so general-ledger rows (whose
   account number carries no branch) can supply the branch BankersRealm needs. Fixes the prior "Source and
   destination account branches are required" decline for GL-to-GL settlements. Columns are bound by **header name**
   (`Util.readCsvByHeader`), so they may be reordered or omitted and legacy 4-column files still upload. An upload
   with an unrecognised branch code is rejected up front, naming the row. New nullable
   `transactions.beneficiary_account_branch` column (see §1).
5. **UI/UX P1 hardening sweep (~70 templates)** — consistent dates (`DD MMM YYYY HH:mm`), `btn-soft-*` action
   buttons, humanised enum labels, empty-state copy, accessibility labels on 2FA inputs, a shared confirm-dialog
   fragment with confirmations on sensitive staff actions (deactivate/activate/unlock user, password-reset, unlink
   account), submit-button disabling, and XSS-escaping of user data. Retires the dead corporate
   transactions/authorizations pages.
6. **Core dependency `1.2.8` → `1.3.4`** — the platform library jumps several releases. OB does **not** call the
   one behaviour-changing core API (`Currency.fromCode` is now `Optional`-returning; OB has no callsite) or the new
   `NotificationClient`; the jump is otherwise additive to OB (new `Util.readCsvByHeader` used by item 4, provider
   catalog DTOs, `PaymentType.NONE`, `BILL_ACCOUNT_CURRENCY`). Still validate the core-backed flows once (§4 P2).

Production-readiness fixes folded in before cut: the per-instruction reject now works for the **finalizing
EXTENDED approver** (parent action at `PARTIALLY_APPROVED`, not only `PENDING`); the CSV guard above.

## 0. Pre-deploy checklist

- [ ] CI green on `release/1.1.3` (builds against published core `1.3.4`).
- [ ] **Confirm `serviceConfig.logClearToken=false`** in prod (gates 2FA-token logging — verify while in config).
- [ ] Confirm the Cash Management notification recipients are configured
      (`serviceConfig.serviceRequestNotificationRecipients` / `…CcRecipients`) — these drive the consolidated
      batch-approval email; if empty the email falls back to cc/initiator only.
- [ ] **Branch-codes setting (`BRANCH_CODES_KEY`) seeded + enabled** for the target env — drives the GL branch-code
      validation in item 4. Already live on all environments; confirm it survived the deploy. If empty, every GL row
      carrying a branch code is rejected at upload ("Unknown … branch code").
- [ ] RC validation period agreed (legacy flow: `release/1.1.3` is exercised before it merges to `main`).

## 1. Deploy SQL — **none required**

Unlike 1.1.2, this release adds **no** manual SQL. All schema moves are additive and applied automatically on boot:

- **New table `service_request_batches`** — created by `ddl-auto` as a fresh `CREATE TABLE`, which honours its
  NOT NULL columns directly. The entity has **zero NOT NULL primitive** fields (every column is a String,
  STRING-enum, `StringListConverter` list, or `@Transient`), so no `@ColumnDefault` / backfill is needed.
- **`service_requests.batch_id`** — a **nullable `String`**, so `ALTER TABLE … ADD COLUMN` succeeds against
  existing rows (all pre-existing rows get NULL and stay visible in the standalone Service Requests list, which now
  filters `batch_id IS NULL`). New index `service_requests_batch_id_index` is created by `ddl-auto`.
- **`Action.SERVICE_REQUEST_BATCH`** (new enum value on `queued_actions.action`) — **no manual CHECK ALTER**. The
  `EnumCheckConstraintReconciler` rebuilds every `@Enumerated(STRING)` CHECK from its enum on each boot (widen-only,
  `NOT VALID`, atomic), so the new value is admitted automatically. See §3.
- **`transactions.beneficiary_account_branch`** (GL branch codes, item 4) — a **nullable `String`**, so
  `ALTER TABLE … ADD COLUMN` succeeds against existing rows (pre-existing transactions get NULL; non-GL transfers
  keep relying on BankersRealm auto-derivation). No `@ColumnDefault` needed (the rule applies only to NOT NULL
  primitives); it mirrors the existing `transactions.source_account_branch`.

## 2. Data spot-check before deploy

None specific to this release — no query semantics on existing data changed (the only repository change scopes the
standalone Service Requests list to `batch_id IS NULL`, which all legacy rows satisfy).

## 3. Deploy + first-boot behaviour (automatic)

Standard app deploy of the new build (no infra changes). On first start `ddl-auto=update` creates
`service_request_batches`, adds `service_requests.batch_id` + its index and the new
`transactions.beneficiary_account_branch` column, and the enum-CHECK reconciler rebuilds the `queued_actions.action`
CHECK to include `SERVICE_REQUEST_BATCH`. Expected and safe.

## 4. Post-deploy verification

**Boot log:**
- [ ] App boots **against core 1.3.4** — no `NoSuchMethodError` / `NoClassDefFoundError` / `ClassNotFoundException`
      from the core jump (the build is clean, but this confirms the deployed jar resolved 1.3.4 at runtime).
- [ ] `Enum CHECK reconciler: rebuilt N enum constraint(s)` with **NO `reconcile skipped` WARNs**.
- [ ] **No** `No enum constant …`, `bad SQL grammar`, or schema-validation errors.
- [ ] `Started OnlineBankingApplication`.

**Schema spot-check** (DBA, read-only):
```sql
-- batch_id column present and nullable
SELECT column_name, is_nullable, data_type
FROM information_schema.columns
WHERE table_name = 'service_requests' AND column_name = 'batch_id';
-- GL branch column present and nullable
SELECT column_name, is_nullable, data_type
FROM information_schema.columns
WHERE table_name = 'transactions' AND column_name = 'beneficiary_account_branch';
-- new enum value admitted by the rebuilt CHECK
SELECT pg_get_constraintdef(oid)
FROM pg_constraint
WHERE conrelid = 'queued_actions'::regclass AND conname = 'queued_actions_action_chk';  -- includes SERVICE_REQUEST_BATCH
```

### Smoke tests

The 699 automated tests already cover branch-code validation and `beneficiaryAccountBranch` propagation; the smoke
below targets only what tests can't — live BankersRealm/Veengu calls, the real DB ALTER, real CSV uploads, real
2FA/email, and rendered UI. Run **P0** as a gate, then **P1** (the new feature), **P2** (the core jump), **P3/P4**
(regression). Where a real GL settlement can't be driven, use a UAT/stub source account and note it.

**P0 — Deploy preconditions (gate)**
- [ ] **0.1** App boots against core 1.3.4 (boot-log check above), Spring context loads.
- [ ] **0.2** `transactions.beneficiary_account_branch` exists and is nullable (schema spot-check above).
- [ ] **0.3** `BRANCH_CODES_KEY` resolves a non-empty branch list (the GL branch dropdown / reference list populates).

**P1 — New feature: GL batch branch codes**
- [ ] **1.1** Upload a multi-source internal batch with `source_account_branch`/`beneficiary_account_branch` filled
      on a **GL row** → approve → process. Reaches BankersRealm with **both** branches and settles **COMPLETED**
      (the prior "Source and destination account branches are required" decline is gone).
- [ ] **1.2** **Legacy 4-column** file (no branch columns) still uploads and processes; branches null, BR derives.
- [ ] **1.3** **Reordered / omitted** branch columns parse correctly (header-name binding); values are not shifted.
- [ ] **1.4** **Unknown** branch code on a row → upload rejected **up front**, message naming the row + account.
- [ ] **1.5** Blank branch on an **ordinary** (non-GL) account → succeeds; BR auto-derives.

**P2 — Core 1.2.8 → 1.3.4 jump: exercise each OB→core touchpoint once**
- [ ] **2.1** Account inquiry (transfer-form account lookup) resolves the holder name.
- [ ] **2.2** Exchange-rates dashboard widget loads.
- [ ] **2.3** Banks list (RTGS form) populates.
- [ ] **2.4** One real **RTGS** transfer end-to-end → `000`, COMPLETED.
- [ ] **2.5** One real **internal** transfer end-to-end → COMPLETED.
- [ ] **2.6** 2FA token email/SMS delivered.

**P3 — UI/UX sweep regression (high-traffic pages)**
- [ ] **3.1** Login + 2FA (client + back office); Transactions / Beneficiaries / Standing-Orders / Batch Payments
      lists render.
- [ ] **3.2** Confirmation dialogs fire (deactivate user, unlink account, reject) via the shared confirm-dialog.
- [ ] **3.3** Dates render `DD MMM YYYY HH:mm` across detail/approval pages.
- [ ] **3.4** After-action toasts show **before** reload/redirect.
- [ ] **3.5** Retired corporate transactions/authorizations pages leave no stale-link 404s; sidebar correct.

**P4 — Existing-flow regression (this release line)**
- [ ] **4.1** **Batch Cash Requests happy path:** upload the sample CSV (`static/samples/cashRequestBatchSample.csv`)
      against a read-only custodial source + a fee account → one approval for the whole batch; children created and
      individually viewable.
- [ ] **4.2** **Per-instruction reject (the EXTENDED fix):** on a dual-approver (EXTENDED) client, first approver
      approves (batch → partially approved), then the **second** approver rejects ONE instruction and approves the
      rest → the rejected child is REJECTED, the rest COMPLETE, the batch is approved.
- [ ] **4.3** **Consolidated notification:** on full approval, the Cash Management recipient receives ONE email with
      ONE combined PDF listing the approved (COMPLETED) instructions only.
- [ ] **4.4** **Download Entries (CSV)** on a verification-complete internal batch shows resolved names +
      verification status.
- [ ] **4.5** **CSV injection guard:** download any CSV report containing a narration/name beginning with
      `=`/`+`/`-`/`@` → the value opens as inert text (leading apostrophe), not a live formula. Amounts display normally.

## 5. Rollback

- Redeploy the previous build/tag. **No DB rollback needed:** the new table and nullable column are additive and
  ignored by the old build; the reconciler's CHECK rebuild is widen-only + `NOT VALID` (no row rejected). All other
  changes are code-only.

## 6. Release steps (legacy `-RELEASE` flow)

1. `release/1.1.3` cut from `develop`; pom bumped `1.1.3-SNAPSHOT` → `1.1.3-RELEASE`; CHANGELOG `[Unreleased]`
   renamed to `[1.1.3] - 2026-06-30` (+ fresh `[Unreleased]`); committed + pushed. **Do NOT merge to `main` yet** —
   exercise on the release branch first.
2. **`develop` merged into `release/1.1.3`** (merge `54a41ab`) to pick up GL branch codes + the UI/UX sweep, and the
   **core dependency pinned `1.3.4`** (released bare version, not a SNAPSHOT). Core 1.3.4 was cut from core
   `develop`: `release/1.3.4` → `main`, tag `1.3.4` (CI-published), develop back-bumped to `1.3.5-SNAPSHOT`.
3. On sign-off: merge `release/1.1.3` → `main`, tag bare **`1.1.3`** on the merge commit, push.
4. Merge `main` back into `develop`; hand-bump `develop` pom to the next snapshot (`1.1.4-SNAPSHOT` by default).

## 7. Top risks for the release owner

- **Core `1.2.8` → `1.3.4` jump** — six core releases land at once. The build is green and OB has no callsite on the
  one behaviour-changing API, but this is the widest unknown; P0.1 + the P2 integration pass exist specifically to
  flush a runtime/transitive surprise early.
- **GL settlement to BankersRealm** (§4 P1.1) — the headline fix touches a live core-banking path; drive a real (or
  UAT-account) GL settlement, don't sign off on the upload-validation alone.
- **Per-instruction reject under EXTENDED** (§4 P4.2) — an approval path that moves the batch-cash feature; do the
  second-approver reject check live.
- **Consolidated email recipients** (§0) — confirm the Cash Management list is configured, else the approval proof
  email won't reach the team.
- **Reconciler** admits the new `SERVICE_REQUEST_BATCH` value on first boot (§3) — confirm via the boot-log check.
