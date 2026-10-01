# Release Runbook — 1.3.2 (production goes 1.2.9 → 1.3.2)

Production has run **1.2.9 since the weekend of 5–6 September 2026**. **1.3.0 and 1.3.1 were cut but
never deployed**. 1.3.2 contains both, so this runbook carries their steps. Do NOT also run
`release-1.3.0-runbook.md` or `release-1.3.1-runbook.md`.
Legacy `-RELEASE` flow · **No Flyway/Liquibase**: schema moves via Hibernate `ddl-auto=update` on boot
plus the enum-CHECK reconciler. Per house rule this runbook opens no DB connections; all SQL is handed
to whoever owns the database.

**The develop line, not a hotfix.** 1.3.2 is cut from `develop` and brings invoice discounting Round 3
(anchor-led model, the business sign-off pack v2 was returned all OK on 2026-09-30) plus the move onto
the `idc_` tables. **Invoice discounting ships DARK**: nothing reaches a client until ops switches
`INVOICE_DISCOUNTING` on in Admin → Client Features (§6).

**Two services, in order.** **bankers-realm-integration `1.4.5` FIRST** (tag `5fa2f65`; it carries the
v3 sanction read-back and the overdraft transfer), then online-banking `1.3.2-RELEASE`. Same core
`1.4.5`, same trustlink / veengu / utility-aggregator as 1.2.9.

## 0. Pre-deploy checks: the 1.2.9 → 1.3.1 line (carried, all idempotent)

- [ ] `docs/db/client-dual-control-role-grants.sql`: confirmed run 2026-09-08; re-run its verify query.
- [ ] `docs/db/back-office-change-request-pending-unique.sql`: unverified on prod. REQUIRED before
      `onboarding-maker-checker-enabled` is turned on.
- [ ] `docs/db/individual-user-email-drift-fix.sql`: section A (detect) first, review, then fix.
- [ ] `docs/db/widen-string-list-columns.sql` (1.2.8): every listed column reads `text`. Unverified.
- [ ] veengu-integration is on **1.1.9 or later**.
- [ ] **`docs/db/account-numbers-stored-damage-check.sql` (READ-ONLY, from 1.3.0).** Query 1 lists
      active beneficiaries / standing orders the account guard will REFUSE. Zero rows expected.
- 1.2.9's `invoice-discounting-per-supplier-rates.sql` and `invoice-discounting-retire-global-rate-settings.sql`
  no longer exist: the move onto the `idc_*` tables (§3) supersedes them. If prod never ran them, do not
  look for them.

## 1. Pre-deploy checks: invoice discounting (new in 1.3.2)

- [ ] ⛔ **`docs/db/idc-schema-precheck.sql` on PRODUCTION, BEFORE the deploy.** Every "must be 0" row
      MUST read 0. If one does not, STOP and do not deploy: the build does not migrate old invoice data,
      and a copy step has to be written first. (Dev/UAT: non-zero is expected; that data is discarded.)
- [ ] **Core banking (Dickson / BR team):** the v3 `p_ReceivableSanction` (returns ChargeAmount +
      NetDisbursementAmount) and the RD procedures are deployed on the **PRODUCTION** BR database. Only
      the test database (`BRNET_INNBUCKS_TEST`) has been proven.
- [ ] **config-vault, bankers-realm-integration prod profile:** `overdraftFacilityProductId` is what BR
      expects in production (`ID001` per the v2 procedures; the code default is `OD001`). Confirm with BR.
- [ ] **Config server, online-banking prod profile:** the dead cron key
      `app.job.schedule.invoice-disbursement` is removed; any `app.job.schedule.invoice-disbursement-delay`
      is a plain number of milliseconds. A cron string on the `-delay` key stops the app booting.
- [ ] **Retail Banking** has opened the facility (overdraft) account at BR for each supplier credit
      intends to enable at go-live, against that supplier's BR client ID.

## 2. What's in 1.3.2

From 1.3.0 / 1.3.1 (detail in those runbooks' §1):
- Spreadsheet-damaged account numbers are repaired or refused before approval: **LIVE on day one**.
- Spring Boot Admin sees Online Banking's health again.
- ZIMRA client self-registration: **ships DARK** (go-live = the ZIMRA Client Features toggles).
- Pop-up forms keep their buttons on short or zoomed screens.

New in 1.3.2, invoice discounting (all DARK until §6):
- **Anchor-led model.** Credit captures each anchor's approved-supplier list; a supplier can only be
  enabled, and only submit, against an anchor that lists it.
- **Debtor confirmation leg.** After the supplier's own approvers, the anchor confirms or declines the
  invoice (Approve Transaction or the new Confirm Invoice permission) before the bank sees it.
- **The bank's two approvals.** An officer reviews (view-only: approve / hold / reject) and a different
  supervisor approves; the same person cannot do both.
- **Payout.** Job-driven, weekdays 08:00–17:00, never on an RTGS holiday. BR sanctions, deducts its
  charge, and the net is transferred from the supplier's facility account to its settlement account.
  Failures after 5 attempts go to Needs Attention with a Retry card.
- **Emails.** Every existing invoice email reviewed and aligned. New: set-up alerts to the client's
  approvers and the bank when a supplier/anchor is enabled or disabled, a limit / expiry / rate changes,
  or a supplier is added to or removed from an anchor's list. Daily payout register at 07:00.
- **Storage.** Invoices, approved-supplier lists and per-client facility settings move to their own
  `idc_invoices` / `idc_debtor_suppliers` / `idc_facilities` tables, created on boot.

## 3. SQL, per environment

Before the boot:
- [ ] ⛔ **`docs/db/retire-corporate-zimra-view-permission.sql` BEFORE the 1.3.2 build boots, in EVERY
      environment** (from 1.3.1). Without it the app **will not start** ("No enum constant …
      CORPORATE_ZIMRA_VIEW"). Verify: `SELECT name FROM permissions WHERE name = 'CORPORATE_ZIMRA_VIEW';`
      returns zero rows. Multi-node: no 1.3.2 node may start before it has run.
- [ ] `docs/db/retired-credit-permissions-purge.sql`: removes the pre-granular
      `ROLE_BACK_OFFICE_CREDIT_*` rows. Idempotent; a no-op where they are already gone.
- [ ] `docs/db/credentials-username-partial-unique.sql`: idempotent; rebuilds only if the index is
      missing its WHERE clause. ⛔ Never replace it with a `lower(username)` unique index.

After the FIRST boot of 1.3.2 (the boot creates the `idc_*` tables and the new permission rows):
- [ ] `docs/db/idc-schema-indexes.sql`: the three partial unique indexes on the `idc_*` tables.
      Errors harmlessly if run before the boot; run it again after.
- [ ] `docs/db/invoice-discounting-export-role-grant.sql`: Credit Supervisor gets the CSV export.
      Expected to be a no-op on production (1.2.9 already seeded the role with it); run it anyway.
- [ ] `docs/db/invoice-discounting-confirm-invoice-permission.sql`: no-op on an environment seeding the
      permission for the first time (production); run it anyway, it is idempotent.
- [ ] **`INVOICE_DISCOUNTING_LIMITS_MANAGE` to a named holder.** No seeded role carries it (by design).
      Until someone is granted it, **only `ROLE_ADMIN` can set a discounting limit.** Grant it from
      Admin → Roles to the role credit names, or run `docs/db/invoice-discounting-limits-role-grant.sql`.
      ⬜ Credit to confirm who.

Later, NOT in the window:
- [ ] `docs/db/idc-schema-drop-legacy.sql`: only once rollback is off the table on that environment.
      A rollback JAR 500s on every invoice page after it has run.
- Dev / UAT only: `docs/db/idc-carry-bank-limit-ids.sql` BEFORE the drop script, so re-captured
  suppliers are not refused by BR as a duplicate limit. Not needed on production (precheck reads 0).

No SQL for new enum values (`EnumCheckConstraintReconciler`).

## 4. System Settings (Admin → System Settings), per environment

All three lists take **both** addresses, `businessbank@innbucks.co.zw` and
`creditoperations@innbucks.co.zw` (business sign-off F1, 2026-09-30):
- [ ] `INVOICE_REVIEW_NOTIFICATION_RECIPIENTS`: invoices awaiting the bank's review, failed payouts,
      debtor-confirmation refusals.
- [ ] `INVOICE_DISBURSEMENT_REGISTER_RECIPIENTS`: the 07:00 daily payout register.
- [ ] `INVOICE_FACILITY_NOTIFICATION_RECIPIENTS`: set-up changes and approved-supplier links (new).
- [ ] ⬜ `INVOICE_DISCOUNTING_MIN_TENOR_DAYS`: minimum days from today to the due date (code default
      7). Business to confirm the figure (30 was raised on 2026-09-30).

## 5. Deploy + boot

- [ ] §1 all green, §3 "before the boot" done and verified.
- [ ] Deploy bankers-realm-integration `1.4.5`, restart, health green.
- [ ] Deploy online-banking `1.3.2-RELEASE`, restart. Boot creates `idc_invoices`,
      `idc_debtor_suppliers`, `idc_facilities`, `zimra_registration_requests`.
- [ ] Management port (6095): `GET /actuator/health` returns `200 {"status":"UP"}` with no login;
      `GET /actuator/env` returns `403`/`401`, never a body.
- [ ] Run §3 "after the first boot".

**Post-deploy verification (feature still OFF):**
- [ ] A corporate client sees no Invoice Discounting menu; its pages redirect home with a toast.
- [ ] A Credit Officer and a Credit Supervisor can open Invoice Discounting → Invoices (empty list,
      no 500: the list query's null-bind casts only fail on PostgreSQL).
- [ ] The holder of `LIMITS_MANAGE` can open a corporate's Invoice Discounting tab.
- [ ] Account guard + ZIMRA checks from `release-1.3.1-runbook.md` §4.
- [ ] Regression: one RTGS, one internal, one wallet transfer, one airtime purchase.

## 6. Invoice discounting go-live (LATER, not part of the deploy)

1. Admin → Client Features: Invoice Discounting ON for Corporate (OFF for Individual). Kill switch =
   the same toggle, no restart; it stops SUBMISSION only, and in-flight invoices keep flowing.
2. Credit enables the anchor, captures its approved-supplier list, then enables each supplier (client
   ID, facility account, limit, expiry, rates). Each save emails the company's approvers and the bank
   list. Check the anchor has at least one user who can confirm.
3. **Prove ONE production payout end to end** with a small invoice before announcing: sanction, charge
   and net as quoted, money seen in the settlement account, register email next morning.

## 7. Rollback

- **1.3.2 → 1.3.1 / 1.2.9:** redeploy the older build. BEFORE `idc-schema-drop-legacy.sql` has run this
  is clean: the old build reads its old (empty) tables and never sees `idc_*`. Invoice data captured
  under 1.3.2 is left in `idc_*`, unread. AFTER the drop script, invoice pages 500 on the old build.
- A supplier limit synced to BR under 1.3.2 stays at BR; a rollback does not remove it.
- ZIMRA rollback notes: `release-1.3.1-runbook.md` §6.
