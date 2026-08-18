# Release Runbook — 1.2.3 + 1.2.4 + 1.2.5 combined deploy (production goes 1.2.2 → 1.2.5)

Neither 1.2.3, 1.2.4 nor 1.2.5 has reached production, so this ONE runbook covers the whole
jump — it **supersedes** `release-1.2.4-runbook.md` (removed; the 1.2.4 tag keeps a copy).
Legacy `-RELEASE` flow · **No Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update`
on boot plus the enum-CHECK reconciler. Per house rule this runbook does **not** open DB
connections; all SQL is handed to whoever owns the database.

**This is a THREE-SERVICE release train.** Depends on **core `1.4.5`** (TrustLink
resubmit + repair/reprocess client; a library, compiled in, no deploy of its own) and
**trustlink-integration `1.1.2`** (resubmit + repair/reprocess endpoints, message-event
timeline). Deploy **trustlink-integration FIRST, online-banking `1.2.5` SECOND**.

**bankers-realm-integration is deliberately NOT in this train.** Invoice discounting ships
**dark** (`ClientFeature.INVOICE_DISCOUNTING` OFF/OFF); the BR invoice-discounting work is a
**go-live gate** (§7), not a deploy dependency — nothing in this deploy calls BR's new procs
while the feature is off.

---

## 0. Before the cut (release prerequisites — none of §1+ applies until these are done)

- [x] ~~Fix the pre-cut review finding that is live even while dark~~ **FIXED** (2026-08-18):
      `GET /api/client/invoice-discounting/debtors` now returns a slim id+name projection
      (`DebtorOptionDto`) from a service method gated the same way as `initiate` (feature
      matrix + supplier enablement) — the full `ParticipantDto` (bank exposure limits, contact
      email, auth/2FA posture, BR identifiers) no longer reaches any client wire.
- [x] ~~Decide on the latent money-path criticals~~ **FIXED pre-cut** (2026-08-18): the
      disbursement job now takes a cluster FencedLock, claims each invoice with a committed
      atomic UPDATE, runs outside the class transaction (per-invoice claim/call/record), parks
      an unknown-outcome attempt in ERROR instead of retrying (a lost BR response may mean the
      settlement transfer executed), counts every failure path against the attempt cap,
      whitelist-stamps `initiate` server-side (mass-assignment closed), gates the initiator on
      `ROLE_CLIENT_INITIATE_TRANSACTION`, escapes invoice free text in DataTables and email
      bodies, and audits supplier/debtor config changes. See §7.2 for what remains.
- [ ] Commit `docs/db/stp-repair-reprocess-role-grants.sql` and
      `docs/db/release-1.2.5-rollback.sql` (currently untracked) — the release must carry
      its own grant + rollback SQL.
- [ ] Cut **core `1.4.5`** and **trustlink-integration `1.1.2`**; pin OB's pom off
      `1.4.5-SNAPSHOT` onto the released core in the `release/1.2.5` branch.
- [ ] `mvn verify` green on `release/1.2.5`, all coverage floors met (they are a ratchet).

---

## 1. What's in the 1.2.2 → 1.2.5 jump

**From 1.2.3 + 1.2.4 (unchanged, still undeployed):**

- **Cash requests on USD bank accounts** — widened from custodial-only to full-access USD/FCA
  **bank** accounts (wallets excluded), behind the dark `USD_CASH_REQUESTS` client feature.
  **Ships OFF; the business has asked for it — §6 is the go-live step.** Revert = toggle off.
- **STP message resubmit, maker-checker** — operations officer requests, operations supervisor
  approves with 2FA, only then is TrustLink instructed. Fresh payment reference per attempt
  (`{base}R{n}`), same UETR. **Needs §4 SQL + grants to be reachable.**
- **STP work-queue summary + message journey** — count tiles, approval queue, per-message
  event timeline.
- **Batch dispatch, both halves:** entries that debit the SAME customer bank account now go
  out one after another (stops core banking's same-account deadlocks that failed good
  entries), while bulk-debit children and wallet-sourced entries pay out in parallel. Net
  effect: fewer failures, large payouts still fast. Live on deploy, money path, no config.
- **Pre-approval batches skip the dispatch-time beneficiary re-inquiry.** Live on deploy.
- **Intra-day RTGS reports respect the holiday calendar.** Live on deploy.
- **ROLE_ADMIN break-glass honoured at the back-office initiate/approve service gates.**
  Maker≠checker still enforced. Live on deploy.
- Sign-in pages no longer paint a white strip below the form.

**New in 1.2.5:**

- **STP repair + reprocess, maker-checker (LIVE on deploy)** — for FAILED/ERROR **inbound**
  credits: *repair* proposes beneficiary corrections (account/name/narration whitelist only;
  TrustLink re-validates) then re-settles; *reprocess* retries the same inbound **unchanged**.
  Neither rotates the payment reference or UETR (that is resubmit-only). Repair sits
  **supervisor-and-up on BOTH halves** (a second supervisor must approve); reprocess is
  officer-initiate / supervisor-approve. **Needs §4 grants to be reachable.**
- **Invoice discounting (SAF) — ships DARK.** Full client submission + client approval leg +
  bank-side review/approve with dual control, hold/release, job-driven BR disbursement.
  Gated by `ClientFeature.INVOICE_DISCOUNTING` (OFF/OFF, verified: an absent feature row
  resolves to OFF — no seed SQL needed). The disbursement job runs from deploy but finds no
  rows while dark. **Do NOT enable — §7 lists the go-live gate.**
- **Two new back-office roles** — Credit Officer (invoice view/process) and Credit Supervisor
  (+approve). New roles seed COMPLETE on first boot; no grant SQL for them.
- Startup bean-cycle fix (`@Lazy` on the overdraft dependency); add-holiday modal centred.

---

## 2. Deploy order

1. **trustlink-integration `1.1.2`** — repair/reprocess endpoints + event timeline.
   - Production goes `1.1.0 → 1.1.2`: **NO SQL** — first boot creates the events table with
     the correct CHECK, and `REPAIRED` / `REPROCESS_QUEUED` were already declared in the
     1.1.1 enum, so nothing new to reconcile.
     (`swift-message-events-resubmit-queued-check.sql` stays dev-only.)
2. **online-banking `1.2.5`** — deploy + restart, then §4 SQL + grants.
   - OB against a trustlink older than 1.1.2: an approved repair/reprocess fails upstream
     with a misleading "message could not be found", is recorded `FAILED`, and must be
     re-raised. Money-safe but confusing — keep the order.
   - ⚠ **Rolling deploy** (carried from 1.2.3/1.2.4): an old node keeps dispatching batches
     with its old grouping until replaced — the serialization/parallelism guarantees only
     fully hold once the last old node is gone. The batch dispatch `FencedLock` has no lease,
     so a hard-killed node mid-cycle stalls batch dispatch cluster-wide ~60 s (money-safe;
     rows park in PROCESSING).

## 3. Boot (online-banking)

- [ ] `ddl-auto` creates `invoices`, `stp_message_action_requests` and the attachment tables;
      `participants` gains the invoice-discounting columns — the only two NOT NULL adds are
      booleans carrying `@ColumnDefault("false")`, safe on a populated table. The enum
      reconciler rebuilds every CHECK (**no enum SQL anywhere in OB — do not hand-write it**).
- [ ] Permission seeding adds the 7 new permissions (3 × `INVOICE_DISCOUNTING_*`,
      4 × STP repair/reprocess). **Credit Officer / Credit Supervisor seed complete** (new
      roles); the pre-existing Operations roles do NOT self-update — hence §4.

## 4. SQL — after first boot on 1.2.5, every environment

Run in this order (all idempotent; the grant scripts silently insert nothing if run before
first boot seeds the permission rows — hence *after* boot):

- [ ] `docs/db/stp-message-action-pending-unique.sql` — **mandatory** (1.2.3/1.2.4 item).
      One in-flight action request per SWIFT message; ddl-auto cannot create partial indexes.
- [ ] `docs/db/invoice-discounting-constraints.sql` — **§4 and §5 ONLY** (the two partial
      unique indexes: active invoice-number uniqueness — the only real defence against the
      concurrent duplicate-submission race — and the credentials username index). The enum
      sections are superseded by the reconciler; **do not run them** (their value lists are
      stale and would strip live values).
- [ ] `docs/db/stp-resubmit-role-grants.sql` — resubmit grants to the Operations roles
      (1.2.3/1.2.4 item, still owed everywhere).
- [ ] `docs/db/stp-repair-reprocess-role-grants.sql` — **new.** Reprocess-initiate to
      Operations Officer; reprocess-approve + BOTH repair halves to Operations Supervisor.
      **Without this, R4 is unreachable for the roles it was built for.**
- [ ] If the **1.2.2-owed items** were never completed on the target environment
      (`STP_MESSAGES_VIEW` / `RTGS_HOLIDAYS_VIEW` grants, holiday-calendar seed), run those
      first — the STP screens hang off them.
- [ ] **Dev/QA only** (no-ops or not applicable on a fresh prod schema):
      `invoice-status-rename-rowfix.sql`, `invoice-discounting-rename-bank-columns.sql`,
      `stp-permission-descriptions.sql`, and the dev-only `STP_MESSAGE_REPAIR_INITIATE`
      officer-purge in the footer of the repair/reprocess grants script.

## 5. Config check (config-server, per environment)

All new keys have code defaults — the app boots without them — but verify:

- [ ] `service-config.qa-invoice-disbursement-run-now-enabled` — **must be unset/false in
      production** (gates the QA disbursement run-now endpoint; off = 404 even for
      ROLE_ADMIN). Confirm no prod profile sets it.
- [ ] `service-config.invoice-review-notification-recipients` / `-cc-recipients` — default
      EMPTY: fine while dark; **must be populated at §7 go-live** or the credit team is never
      told an invoice awaits review.
- [ ] Optional overrides, defaults fine: `invoice-disbursement-max-attempts` (5),
      `overdraft-facility-limit-currency` (USD),
      `app.job.schedule.invoice-disbursement` (cron, default `0 */5 8-17 ? * MON-FRI`).

## 6. Go-live: cash requests on USD bank accounts (the business ask)

- [ ] Admin → **Client Features** (`/admin/client-features`) → enable **USD cash requests**
      for the **Corporate** client type (and Individual only if the business names it).
      Takes effect immediately, no restart.
- [ ] Smoke: a corporate with a full-access USD/FCA bank account sees it as a cash-request
      source; wallets and read-only custodial behaviour unchanged; toggling off returns
      custodial-only at once.

## 7. Invoice discounting go-live gate — NOT part of this deploy

The feature stays dark until ALL of the following are done. **Enabling it earlier exposes
confirmed money-path defects.**

1. **bankers-realm**: merge the local `feature/invoice-discounting` branch (4 commits — it is
   on no remote; also fix its pom, which regressed to `1.3.3-SNAPSHOT` with a core pin that
   predates the `OVERDRAFT_LIMIT` enum its own code references), catch up with BR develop,
   release + deploy. Without it, supplier-limit save and disbursement fail.
2. **Review findings — remaining after the 2026-08-18 fixes** (items 1–7 of the original
   list are FIXED in code: disbursement lock + committed claim + per-invoice transactions,
   unknown-outcome parking, retry-cap holes, initiate mass-assignment, initiator-permission
   gate, XSS/email escaping, supplier/debtor config audit):
   - **Repayment leg**: `MATURED` / `OVERDUE` / `COMPLETED` are unreachable — a disbursed
     invoice consumes facility headroom forever. Needs the repayment/maturity flow (or an
     explicit ops decision) before real facilities are opened.
   - **BR-side trace-number idempotency** (residual of the idempotency fix): OB now refuses
     to retry an attempt whose outcome is unknown (it parks in ERROR for manual reconcile),
     which closes the double-pay path — but the friendlier long-term shape is BR deduping the
     settlement transfer on the trace number so an ambiguous attempt can be safely re-driven.
     Belongs with the BR merge work in §7.1.
3. **Operational setup**: create the six `INVOICE_DISCOUNTING_*` SystemSettings via the
   admin screen (min tenor, discount/fee rates, max amount, max age, recourse terms — until
   then code falls back to "no cap / no pricing"); populate the §5 recipient lists; assign
   the Credit Officer / Credit Supervisor roles to the credit team; enable per-client
   supplier/debtor records with limits.
4. Only then: Admin → Client Features → enable **Invoice discounting** for the agreed client
   type(s). The gate covers SUBMISSION only — once real invoices exist, switching it off
   stops new submissions but in-flight invoices keep flowing (by design).

## 8. Post-deploy verification

- [ ] **STP resubmit smoke** (two users): officer raises with a reason; supervisor approves
      with 2FA; message re-queues under `{base}R{n}` with the SAME UETR; journey shows both
      names.
- [ ] **STP reprocess smoke**: officer raises on a FAILED inbound; supervisor approves;
      journey shows `REPROCESS_QUEUED`; reference and UETR unchanged.
- [ ] **STP repair smoke** (two SUPERVISORS): supervisor A proposes beneficiary corrections
      on a FAILED inbound; supervisor B approves with 2FA (A must be refused as checker);
      journey shows `REPAIRED` with the field changes; reference and UETR unchanged.
- [ ] **Invoice discounting is dark**: no client nav entry; a direct
      `POST /api/client/invoice-discounting/initiate` is refused; the disbursement job logs
      show empty runs.
- [ ] **Batch dispatch**: a bulk-debit batch's children dispatch across multiple
      `batch-processor-*` threads within one poller cycle; an INDIVIDUAL single-source batch
      stays on one thread.
- [ ] Intra-day RTGS reports still arrive on a normal business day.

## 9. Known issues shipped as-is (review findings, follow-up tickets)

Carried from 1.2.3/1.2.4:

- A TrustLink outage on the first business day after a holiday narrows the intra-day report
  window (the daily recon extract has everything).
- The STP maker-checker guarantee assumes the back-office participant stays `BASIC` auth.
- Two makers raising the same STP action in the same instant: the loser is refused by the
  partial unique index but sees a generic error rather than "already pending".

New in 1.2.5 (all behind the dark invoice flag unless noted):

- The remaining §7.2 invoice-discounting findings (repayment leg; BR-side idempotency) —
  dark until fixed, by decision of §7.
- **Deliberate behavior, not a bug:** a disbursement attempt that gets NO answer from BR
  (timeout, node death mid-call) parks the invoice in terminal ERROR for manual
  reconciliation — the one-call BR chain may have paid the supplier with the response lost,
  so an automatic retry risks paying twice. After verifying at BR that no money moved, the
  client resubmits (terminal ERROR frees the invoice number). A definitive BR failure
  response still retries up to the attempt cap.
- Invoice exposure sums use the ORIGINAL invoice amount, not the bank's reduced
  approved/disbursed amount (conservative direction, but limits bind earlier than expected).
- A terminal-ERROR invoice frees its invoice number for resubmission while a sanctioned BR
  facility may still exist for the failed attempt.
- Assorted UI polish on the new pages (hard-wired queue badge, un-humanised status badge in
  one block, cache-frozen SVG `src=` in the shared confirmation-modal fragment — the SVGs
  need a rebuild-and-rename if ever changed).

## 10. Rollback

- **trustlink `1.1.2 → 1.1.0`**: safe — event rows and the new endpoints are inert on 1.1.0.
- **OB `1.2.5 → 1.2.2`: NOT clean once 1.2.5 has booted.** First boot seeds permission and
  role rows the 1.2.2 build cannot map (`@Enumerated(STRING)`, EAGER-loaded on login):
  sign-in for any user holding a new permission and the Roles admin screen throw
  `No enum constant SystemPermission...`. Before starting the 1.2.2 build, run
  `docs/db/release-1.2.5-rollback.sql` — it removes the seeded 1.2.3+ permissions (grants
  first), the two Credit roles, unresolved `queued_actions` in the new Action values, and
  any `client_feature_settings` rows for features 1.2.2 does not know.
  ⚠ `audit_logs` rows carrying the ~38 new AuditAction values are append-only and CANNOT be
  removed — audit-viewer pages containing them break on 1.2.2. A clean rollback is only
  possible before the new features have been exercised; after that, roll FORWARD.
- The §4 indexes are inert on 1.2.2; the USD feature toggle is per-type data the older build
  ignores; batch dispatch returns to fully-parallel pre-1.2.3 behaviour (the deadlock
  exposure returns with it).
