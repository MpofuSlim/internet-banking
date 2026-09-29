# Release Runbook — 1.3.1 (production goes 1.2.9 → 1.3.1)

Production has run **1.2.9 since the weekend of 5–6 September 2026**. **1.3.0 was cut on 2026-09-21
but never deployed** — 1.3.1 contains all of 1.3.0, so this runbook carries 1.3.0's checks too
(`release-1.3.0-runbook.md` §0/§3/§4 are folded in below; do not run both).
Legacy `-RELEASE` flow · **No Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update` on boot
plus the enum-CHECK reconciler. Per house rule this runbook opens no DB connections; all SQL is handed
to whoever owns the database.

**A hotfix line, not the develop line.** 1.3.1 = tag 1.3.0 + two commits cherry-picked from `develop`:
ZIMRA client self-registration and the modal-scroll fix. Invoice discounting (Round 3 and the `idc_`
table move) is still in UAT and is NOT in this build.

**Single-service deploy.** Same **core `1.4.5`**, same trustlink / bankers-realm / veengu /
utility-aggregator as 1.2.9. The one companion change is config-vault `e7a297c` (from 1.3.0, already
on `main`) — see §3.

## 0. Pre-deploy checks — the 1.2.9 line (carried from 1.3.0, all idempotent)

- [ ] `docs/db/client-dual-control-role-grants.sql` — confirmed run 2026-09-08; re-run its verify query.
- [ ] `docs/db/back-office-change-request-pending-unique.sql` — unverified on prod. REQUIRED before
      `onboarding-maker-checker-enabled` is turned on.
- [ ] `docs/db/individual-user-email-drift-fix.sql` — section A (detect) first, review, then fix.
- [ ] `docs/db/widen-string-list-columns.sql` (1.2.8) — every listed column reads `text`. Unverified.
      ⚠️ The new `zimra_registration_requests` table is created with `text` list columns already; this
      script is about the OLD tables.
- [ ] Config server: the dead cron key `app.job.schedule.invoice-disbursement` is absent; any
      `app.job.schedule.invoice-disbursement-delay` is a plain number of milliseconds.
- [ ] veengu-integration is on **1.1.9 or later**.
- [ ] **`docs/db/account-numbers-stored-damage-check.sql` (READ-ONLY, from 1.3.0).** Query 1 lists
      active beneficiaries / standing orders the account guard will REFUSE (a beneficiary hit blocks
      that client's transfers to it until re-added; a standing-order hit PAUSES the order, with an
      email, next time it is due). Zero rows expected. Query 2 is informational.

## 1. What's in 1.3.1

From 1.3.0 (see `release-1.3.0-runbook.md` §1 for detail):
- **Spreadsheet-damaged account numbers are repaired or refused before approval** — LIVE on day one,
  every client, every account-taking entry point.
- **Spring Boot Admin sees Online Banking's health again** — health/info open on the management port,
  every other actuator endpoint denied.

New in 1.3.1:
- **ZIMRA client self-registration — ships DARK.** A corporate's initiator nominates its own TIN
  (verified with ZIMRA) and the accounts that may pay domestic tax, under Payments → ZIMRA Tax
  Accounts; self-service (forced SIMPLE, confirmed by the capturer, OTP if the company runs 2FA). Domestic
  tax is enforced at capture AND dispatch to a nominated account + the registered TIN. The back-office
  ZIMRA Registration tab and its permission `CORPORATE_ZIMRA_VIEW` are **removed**; BO reads the TIN on
  the Details tab and the nominated flag in the overview's accounts table.
  **Nothing is visible to clients** until ops switches `ZIMRA_DOMESTIC_TAX` (and `ZIMRA_CUSTOMS_DUTY`)
  on in Admin → Client Features — **that switch IS go-live**, to be flipped only once ZIMRA confirms
  their side is ready. Deploying 1.3.1 does not make ZIMRA live.
- **Pop-up forms keep their buttons on short or zoomed screens** — modal bodies scroll inside the
  pop-up (CSS only).

## 2. SQL — per environment

- [ ] ⛔ **`docs/db/retire-corporate-zimra-view-permission.sql` BEFORE the 1.3.1 build boots, in EVERY
      environment.** Without it the app **will not start** ("No enum constant … CORPORATE_ZIMRA_VIEW"
      from the role seeder). Safe to run while 1.2.9 is still serving — 1.2.9 simply loses the BO ZIMRA
      tab a few minutes early. Idempotent. Verify: `SELECT name FROM permissions WHERE name =
      'CORPORATE_ZIMRA_VIEW';` → zero rows.
      Multi-node: run it once, then roll the nodes; no 1.3.1 node may start before it has run.
- Nothing else. The new `zimra_registration_requests` table and its indexes are created by ddl-auto;
  new enum values (`Action.ZIMRA_REGISTRATION`, audit actions, `ZimraRegistrationStatus`) need no SQL
  (`EnumCheckConstraintReconciler`).

**Owed to operations, outside the window (from 1.3.0):** reconcile the whole 26 Aug batch behind
Nedbank return `NDORP26238A00182`.

## 3. Deploy + boot

- [ ] §2's purge has run and verified zero rows.
- [ ] Config-vault `main` (`e7a297c` or later) is what the config server serves.
- [ ] Deploy online-banking `1.3.1-RELEASE`, restart. Boot creates `zimra_registration_requests`.
- [ ] Management port (6095): `GET /actuator/health` → `200 {"status":"UP"}` with no login;
      `GET /actuator/env` → `403`/`401`, never a login redirect, never a body.
- [ ] Spring Boot Admin shows every instance green (still `Unauthorized` = old JAR/config; connection
      error = port 6095 firewall, separate ticket).

## 4. Post-deploy verification

**Account guard (from 1.3.0)** — batch with `.00` accounts uploads clean; `9.14E+12` refused naming the
row; same on a multi-source SOURCE column; transfer form and Beneficiaries repair `.00`, refuse `287.5`.

**ZIMRA (with the feature still OFF):**
- [ ] A corporate client sees no ZIMRA Tax Accounts entry; `/payment/zimra/registration` redirects home
      with a "not available" toast.
- [ ] Back office: a corporate's client page has no ZIMRA Registration tab; the Details tab shows the
      registered TIN / taxpayer name (blank where never registered); the overview's accounts table
      has a "ZIMRA tax" column marking accounts registered under the old flow.
- [ ] Every back-office role that used to open the old tab (System Support, System Support Supervisor,
      Auditor) can still sign in and open a corporate client.

**Modal fix:** at browser zoom 150% on a laptop, open Upload New Batch — the Cancel/Upload buttons stay
on screen and the form scrolls inside the pop-up.

**Regression:** one RTGS, one internal, one wallet transfer, one airtime purchase; a ZIMRA payment
only where the feature is already on in that environment.

## 5. ZIMRA go-live (LATER — not part of the deploy)

When ZIMRA confirms their side:
1. Admin → Client Features: ZIMRA Domestic Tax ON for Corporate (OFF for Individual); Customs Duty as
   agreed.
2. A pilot corporate's initiator registers its TIN + one account; confirm SIGN_UP `000` and the pill on
   Accounts; pay a small domestic tax from the nominated account.
3. Open question still with ZIMRA: does SIGN_UP REPLACE the registered account set or ADD to it? The
   build assumes replace — confirm before a client removes an account.
Kill switch = the same Client Features toggle, no restart.

## 6. Rollback

- **1.3.1 → 1.3.0 or 1.2.9:** redeploy the older build. No rollback SQL: the older build re-seeds
  `CORPORATE_ZIMRA_VIEW` at boot (the role grants are not restored — re-grant the BO tab by hand if it
  is needed before rolling forward again). `zimra_registration_requests` is left behind, unread.
- Nominations confirmed under 1.3.1 are ordinary `client_accounts.zimra_tax_account` flags + the
  participant TIN, which the old BO tab reads unchanged.
- What a full rollback to 1.2.9 loses: the account guard (damaged numbers reach the rails again) and
  portal health. Prefer 1.3.0 if only ZIMRA is the problem.
