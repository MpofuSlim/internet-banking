# Release Runbook — 1.1.3

Branch: **`release/1.1.3`** (cut from `develop`) · legacy `-RELEASE` flow (no git-versioning extension; `ci.yml`
builds only, deployment is a separate step) · **No Flyway/Liquibase** — schema moves via Hibernate
`ddl-auto=update` on boot. **This release needs no manual deploy SQL** (see §1).

`mvn verify` green on the release branch (696 tests, JaCoCo floors met). This runbook is handed to whoever owns the
DB and the deploy; per house rule it does **not** open DB connections.

## What's in 1.1.3

Two user-facing additions plus a security-hardening fix, all already on `develop`:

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

Production-readiness fixes folded in before cut: the per-instruction reject now works for the **finalizing
EXTENDED approver** (parent action at `PARTIALLY_APPROVED`, not only `PENDING`); the CSV guard above.

## 0. Pre-deploy checklist

- [ ] CI green on `release/1.1.3`.
- [ ] **Confirm `serviceConfig.logClearToken=false`** in prod (gates 2FA-token logging — verify while in config).
- [ ] Confirm the Cash Management notification recipients are configured
      (`serviceConfig.serviceRequestNotificationRecipients` / `…CcRecipients`) — these drive the consolidated
      batch-approval email; if empty the email falls back to cc/initiator only.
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

## 2. Data spot-check before deploy

None specific to this release — no query semantics on existing data changed (the only repository change scopes the
standalone Service Requests list to `batch_id IS NULL`, which all legacy rows satisfy).

## 3. Deploy + first-boot behaviour (automatic)

Standard app deploy of the new build (no infra changes). On first start `ddl-auto=update` creates
`service_request_batches`, adds `service_requests.batch_id` + its index, and the enum-CHECK reconciler rebuilds the
`queued_actions.action` CHECK to include `SERVICE_REQUEST_BATCH`. Expected and safe.

## 4. Post-deploy verification

**Boot log:**
- [ ] `Enum CHECK reconciler: rebuilt N enum constraint(s)` with **NO `reconcile skipped` WARNs**.
- [ ] **No** `No enum constant …`, `bad SQL grammar`, or schema-validation errors.
- [ ] `Started OnlineBankingApplication`.

**Schema spot-check** (DBA, read-only):
```sql
-- new column present and nullable
SELECT column_name, is_nullable, data_type
FROM information_schema.columns
WHERE table_name = 'service_requests' AND column_name = 'batch_id';
-- new enum value admitted by the rebuilt CHECK
SELECT pg_get_constraintdef(oid)
FROM pg_constraint
WHERE conrelid = 'queued_actions'::regclass AND conname = 'queued_actions_action_chk';  -- includes SERVICE_REQUEST_BATCH
```

**Smoke (UI):**
- [ ] Login (client + back office); existing Transactions / Beneficiaries / Standing-Orders / Batch Payments lists render.
- [ ] **Batch Cash Requests happy path:** upload the sample CSV (`static/samples/cashRequestBatchSample.csv`)
      against a read-only custodial source + a fee account → one approval is raised for the whole batch; children
      are created and individually viewable.
- [ ] **Per-instruction reject (the EXTENDED fix):** on a dual-approver (EXTENDED) client, first approver approves
      (batch → partially approved), then the **second** approver rejects ONE instruction and approves the rest →
      the rejected child is REJECTED, the rest COMPLETE, the batch is approved.
- [ ] **Consolidated notification:** on full approval, the Cash Management recipient receives ONE email with ONE
      combined PDF listing the approved (COMPLETED) instructions only.
- [ ] **Download Entries (CSV)** on a verification-complete internal batch shows resolved names + verification status.
- [ ] **CSV injection guard:** download any CSV report containing a narration/name beginning with `=`/`+`/`-`/`@`
      → the value opens as inert text (leading apostrophe), not a live formula. Statement amounts display normally.

## 5. Rollback

- Redeploy the previous build/tag. **No DB rollback needed:** the new table and nullable column are additive and
  ignored by the old build; the reconciler's CHECK rebuild is widen-only + `NOT VALID` (no row rejected). All other
  changes are code-only.

## 6. Release steps (legacy `-RELEASE` flow)

1. `release/1.1.3` cut from `develop`; pom bumped `1.1.3-SNAPSHOT` → `1.1.3-RELEASE`; CHANGELOG `[Unreleased]`
   renamed to `[1.1.3] - 2026-06-25` (+ fresh `[Unreleased]`, compare-links updated); committed + pushed. **Do NOT
   merge to `main` yet** — exercise on the release branch first.
2. On sign-off: merge `release/1.1.3` → `main`, tag bare **`1.1.3`** on the merge commit, push.
3. Merge `main` back into `develop`; hand-bump `develop` pom to the next snapshot (`1.1.4-SNAPSHOT` by default).

## 7. Top risks for the release owner

- **Per-instruction reject under EXTENDED** (§4 smoke) — it's an approval path that moves the headline feature; do
  the second-approver reject check live.
- **Consolidated email recipients** (§0) — confirm the Cash Management list is configured, else the approval proof
  email won't reach the team.
- **Reconciler** admits the new `SERVICE_REQUEST_BATCH` value on first boot (§3) — confirm via the boot-log check.
