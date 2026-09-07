# Release Runbook — 1.2.9 (production goes 1.2.8 → 1.2.9)

Production has run **1.2.8 since early September 2026** (confirmed 2026-09-03). Legacy `-RELEASE`
flow · **No Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update` on boot plus the
enum-CHECK reconciler. Per house rule this runbook does not open DB connections; all SQL is handed to
whoever owns the database and every script prints its own verify query.

**Companion deploy — veengu-integration FIRST.** 1.2.9 builds against the same **core `1.4.5`**
and talks to the same **trustlink-integration `1.1.2`** and **bankers-realm-integration** as 1.2.8.
But it changes how wallet-to-wallet transfers are sent to **veengu-integration**: as
`TRANSFER`+`INTERNAL` instead of the old `PAYMENT`+`NONE` remap. Every RELEASED veengu build
(latest tag `1.1.8`) only routes that shape on its integration rail, which production does not
enable for this channel — so on 1.1.8 the call falls through to "Invalid request" and **every
wallet-to-wallet transfer (business wallet direct transfers, standing-order occurrences, batch
entries paid from a wallet) fails with "Transfer failed"**. The fix (veengu commit `852551a`,
"route transfer/internal to the wallet-to-wallet handler on both rails") is on veengu `develop`,
being cut as **veengu-integration 1.1.9** (in progress 2026-09-07). **Deploy order: veengu 1.1.9
FIRST, then online-banking 1.2.9** — on every environment, dev included. veengu 1.1.9 accepts BOTH
shapes, so it can go out ahead of OB by any margin; OB must never go out ahead of it. Wallet
transfers are LIVE in production (`WALLET_TRANSFER` seeds ON). Fallback if veengu slips: drop
commit `ff495dfc` from `release/1.2.9` before tagging. (Invoice discounting's BankersRealm chain is unchanged and dark in
production, so the BR side is not on the critical path.)

## 0. Pre-deploy check — the 1.2.8 line

- [ ] **veengu-integration 1.1.9 or later is running on the target environment** (its CHANGELOG
      entry "route transfer/internal to the wallet-to-wallet handler on both rails" is in a
      released section). Do not start the OB deploy until this is true.
- [ ] Confirm `release-1.2.8-runbook.md` §2 ran on the target (`widen-string-list-columns.sql` — every
      listed column reads `text`). It was never confirmed for production; the varchar(255) ceiling
      on `approved_by`/`rejected_by`/`notification_emails` is still live until it runs. Idempotent,
      run it now if in doubt.
- [ ] **Config server (REQUIRED, or the app does not boot):** remove
      `app.job.schedule.invoice-disbursement` from every environment's online-banking config. The
      invoice payout job now reads `app.job.schedule.invoice-disbursement-delay` (milliseconds,
      default `300000`). A cron string left on the old key is harmless on its own, but if anyone
      copied it onto the NEW key the `fixedDelayString` parse fails and the context never starts.
      Verify the new key is either absent (default 5 min) or a plain number.
- [ ] **Config server (decide per environment):** `service-config.onboarding-maker-checker-enabled`.
      Defaults **false** — every back-office client change applies immediately, exactly as on
      1.2.8. Set `true` only once that environment has named its checkers (§3). Boot-bound, no
      `@RefreshScope`: a change needs a restart.
- [ ] **Config server (decide per environment):** `service-config.max-user-pending-actions` (default
      5). It now also counts a maker's open client-change captures; a real onboarding is six-plus
      captures, so with the approval step ON a maker hits "maximum pending actions" mid-onboarding.
      Irrelevant while the flag is off. Can instead be set at runtime as the
      `MAX_USER_PENDING_ACTIONS` System Setting after deploy (§4).
- [ ] **Config server:** `service-config.invoice-review-notification-recipients` per environment.
      The payout job now runs 24/7, so an attempt cap can burn overnight and this list is the only
      thing that tells credit. Can instead be set at runtime as the
      `INVOICE_REVIEW_NOTIFICATION_RECIPIENTS` / `INVOICE_REVIEW_NOTIFICATION_CC_RECIPIENTS`
      System Settings after deploy (the key is `<RecipientList>_RECIPIENTS` — a row under any
      other name is accepted by the screen and read by nothing).

## 1. What's in 1.2.9

- **Client dual control — back-office onboarding and maintenance maker-checker (SHIPS OFF; permission
  rewiring is LIVE on boot regardless).** Every back-office client mutation (client users, account
  links, approval tiers, company details/status, user details/mandate/status, user delete, profile
  access, convert-to-individual, individual onboard/delete) now answers to NEW permissions
  `ONBOARDING_INITIATE` / `CLIENT_MAINTAIN_INITIATE` instead of the old `*_MANAGE` grants, whether
  or not the approval step is switched on. **§2 grant SQL MUST run in the same restart window**, or
  the officers who do this daily get Access denied on screens they had yesterday and only
  `ROLE_ADMIN` can act. **While the switch is OFF the operation's ORIGINAL permission is still
  required to apply the change** (`BackOfficeOperation.legacyPermission`, checked in `submit()`):
  the grant script hands the capture authority to every role holding ANY of the six old manage
  permissions, and without this rule a System Support officer could rewrite a client's approval
  tiers single-handed the day after the deploy — something 1.2.8 refused. So keep the old
  `*_MANAGE` grants in place; they are still doing work. New table `back_office_change_requests` (created by ddl-auto). New
  `Action`s `CLIENT_ONBOARDING` / `CLIENT_MAINTENANCE`, new `AuditAction`s — no SQL (reconciler /
  no CHECK on audit_logs).
- **Runtime business rules on System Settings (LIVE, behaviour-preserving).** Beneficiary cap,
  statement window, pending-action cap, standing-order mandate caps, department segregation, RTGS/TT
  notification switches, approver-name visibility, airtime catalogue and all 18 recipient-list rows
  are read from System Settings with the config-server value as fallback. **No row = today's
  value.** Nothing to seed. Values and addresses are validated on save.
- **Invoice discounting (feature is DARK in prod — `ClientFeature.INVOICE_DISCOUNTING` OFF/OFF —
  but the schema, permissions and role seed changes land on boot).**
  - Per-supplier rates: new nullable columns `participants.discounting_discount_rate` /
    `discounting_fee_rate`; the global `INVOICE_DISCOUNTING_DEFAULT_*_RATE` settings are no longer
    read. §2 backfill script copies the old global values onto every enabled supplier (no-op where
    there are none — production today).
  - `INVOICE_DISCOUNTING_LIMITS_MANAGE` (new, seeded to NO role): sizing a facility now needs it;
    until granted only `ROLE_ADMIN` can set a limit.
  - `INVOICE_DISCOUNTING_EXPORT` (new): seeded onto Credit Supervisor for FRESH environments; an
    existing seeded role never receives it — §2 grant script.
  - Disbursement recovery: new NOT NULL `invoices.disbursement_outcome_unknown` (carries
    `@ColumnDefault(false)`, safe on a populated table), retry-from-ERROR action, review timeline,
    date-windowed list + CSV export, 24/7 `fixedDelay` payout job (§0 config key).
- **Batch stuck-at-AUTH_APPROVED fix (LIVE, no action).** Queued background transaction saves are
  now status-guarded and dropped with a loud log if the row moved; the failed-wallet sweeper writes
  only the reversal row; batch summary buckets partition every child; the reporter settles
  answered-but-PROCESSING non-ZIPIT children. Fixes the 2026-08-28 6,000-entry payroll incident.
- **Wallet-to-wallet transfers sent to Veengu as transfer/internal (LIVE — needs the veengu
  companion deploy described at the top, or drop `ff495dfc` from the release branch).**
- **Individual login-user email drift (LIVE + §2 data repair).** Editing an individual's Basic
  information email now also updates the login user. Rows that drifted before need the one-time
  repair script.
- **Back-office emails de-linked (LIVE, no action).** STP and client-change notices name the screen
  instead of carrying a clickable link.

## 2. SQL — per environment

Order matters. Everything is idempotent and prints its own verify query.

**In the restart window (REQUIRED):**

- [ ] `docs/db/client-dual-control-role-grants.sql` — AFTER the first boot of 1.2.9 (boot seeds
      the five permission rows; the JOIN inserts nothing before that). Three steps: makers on
      System Support, checkers on System Support Supervisor, read-only view on Auditor + both.
      Pre-flight expects **five** permission rows. Until it runs the client screens are
      admin-only.
- [ ] `docs/db/back-office-change-request-pending-unique.sql` — partial unique index on
      `(target_id, operation) WHERE status = 'PENDING_AUTHORIZATION'`. ddl-auto cannot create a
      partial index; without it two makers can queue conflicting captures for one record. Verify
      the index exists live — H2 never exercises it.
- [ ] `docs/db/individual-user-email-drift-fix.sql` — run section A (detect) first and REVIEW the
      list; fix direction is `users.email := participants.email`. Production run owed since the
      code fix landed on develop.

**After first boot, before the feature is used (required on any env with the role/feature):**

- [ ] `docs/db/invoice-discounting-per-supplier-rates.sql` — copies the two global rate settings
      onto every enabled supplier. **Production has no enabled supplier today** (feature dark) so
      this is a verified no-op there; REQUIRED on dev/UAT where ABC Holdings is a supplier.
- [ ] `docs/db/invoice-discounting-export-role-grant.sql` — Credit Supervisor →
      `INVOICE_DISCOUNTING_EXPORT`.
- [ ] `docs/db/invoice-discounting-limits-role-grant.sql` — ONLY once credit names who sizes
      facilities (or grant from Admin → Roles). Deliberately not seeded.

**NOT at deploy time (rollback-safety):**

- [ ] `docs/db/invoice-discounting-retire-global-rate-settings.sql` — deletes the two dead global
      rate rows. Run a week after the release is confirmed, never in the window: the 1.2.8 build
      reads those rows, so deleting them makes a JAR rollback one-way for pricing. Disabling the
      rows from Admin → System Settings is the reversible alternative.

**DEV ONLY — before the first boot of 1.2.9 on the shared dev database:**

- [ ] `docs/db/dev-park-onboarding-permissions.sql` **STEP 3 (restore)**. Dev's three
      `ONBOARDING_*` permission rows were soft-deleted on 2026-09-05 so `develop` could boot.
      Permission seeding reads through `deleted is null`, so booting 1.2.9 against them as-is
      INSERTS a second row per name (there is no unique constraint on `permissions.name`), and the
      later restore would leave two live rows per permission. Restore first, then boot, then run
      the grant script as normal.
- [ ] `docs/db/dev-backfill-change-request-initiator-name.sql` — pre-column dev rows only. Prod
      never has such rows.
- [ ] The stray `ONBOARDING_REQUEST_COMPLETED` audit rows that 500'd dev's Audit Trail heal
      themselves: 1.2.9 carries the enum value.

## 3. Deploy + boot

- [ ] Deploy online-banking `1.2.9`, restart.
- [ ] Boot creates: table `back_office_change_requests` (+ six indexes), columns
      `participants.discounting_discount_rate`, `participants.discounting_fee_rate`,
      `invoices.fee_rate`, `invoices.disbursement_outcome_unknown` (default false); seeds seven new
      `SystemPermission` rows; seeds `ONBOARDING_INITIATE`/`CLIENT_MAINTAIN_INITIATE` onto System
      Support and `*_APPROVE` onto System Support Supervisor ONLY where those roles are created
      fresh (existing roles never update — §2 grant script is the real path); enum CHECKs
      reconcile (**no enum SQL — never hand-write it in this repo**).
- [ ] Watch the boot log for `fixedDelayString` / `invoice-disbursement` parse errors (§0 key).
- [ ] Then run §2 "restart window" scripts.

## 4. Post-deploy verification

- [ ] **Permission rewiring (the one that bites):** a System Support user (not admin) can add a
      client user, link an account and edit company details; a System Support Supervisor can
      open Back Office → Client Approvals (empty while the flag is off). Anyone with only the old
      `CORPORATE_USERS_MANAGE` and none of the new grants is refused — expected.
- [ ] **Flag OFF path:** with `onboarding-maker-checker-enabled` false, adding a client user
      creates the user immediately and sends the credentials email, exactly as on 1.2.8. No row
      appears in Client Approvals.
- [ ] **Flag ON (only where enabled):** the capture returns "sent for approval" with no email; the
      maker cannot approve it; a supervisor approves with 2FA and the user + credentials email
      appear then. A second capture of the same username while the first waits is refused.
- [ ] **System Settings:** Admin → System Settings opens; create `MAX_BENEFICIARIES_PER_CLIENT`
      = 100 (owed from the settings release); saving a non-numeric value is refused naming the
      setting; a beneficiary add at a client past the old cap succeeds after the row exists.
- [ ] **Batch fix smoke:** upload a small INTERNAL batch with one invalid-account entry; the batch
      page's Successful / Failed / Pending counts sum to the total and the batch closes.
- [ ] **Wallet-to-wallet (the companion-deploy check):** a business-wallet direct transfer
      (200x to 200x) COMPLETES; the veengu log shows the request arriving as TRANSFER/INTERNAL
      and reaching the wallet-to-wallet handler, not "Invalid request". A "Transfer failed" here
      means veengu is still on 1.1.8 or older — stop and deploy it.
- [ ] **Invoice discounting (dev/UAT only):** Invoices list loads on its default filter (the
      Postgres null-bind casts — H2 cannot catch a regression here); a Credit Officer sees no
      Save on a corporate's Invoice Discounting tab; a limit save without rates is refused.
- [ ] **Email drift:** edit an individual's Basic information email; a password reset for that
      individual goes to the new address.

## 5. Rollback (1.2.9 → 1.2.8)

- **Before starting 1.2.8 again, run `docs/db/release-1.2.9-rollback.sql`.** It removes the
  seven new `SystemPermission` rows and their grants — 1.2.8's enum lacks them and **role seeding
  at boot fails on an unknown constant** (`No enum constant
  SystemPermission.ONBOARDING_INITIATE`, exactly what parked dev on 2026-09-05). The old
  `*_MANAGE` grants were never removed, so the screens answer again as soon as 1.2.8 is up.
- Then redeploy 1.2.8. The new table and columns are additive and inert on the old build; leave
  them. veengu can stay on its newer build — it accepts both wallet-transfer shapes.
- Audit rows written by the new actions are append-only; the 1.2.8 Audit Trail page errors on a
  page containing them, so a clean rollback exists only before those actions were used.
- Do NOT have run `invoice-discounting-retire-global-rate-settings.sql` (§2) — that is the one
  irreversible step, which is why it is deferred.
- System Settings rows created after deploy for the new keys are ignored by 1.2.8 (it never reads
  them); the config-server values apply again.
