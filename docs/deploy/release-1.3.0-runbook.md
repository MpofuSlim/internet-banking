# Release Runbook — 1.3.0 (production goes 1.2.9 → 1.3.0)

Production has run **1.2.9 since the weekend of 5–6 September 2026** (confirmed 2026-09-08).
Legacy `-RELEASE` flow · **No Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update`
on boot plus the enum-CHECK reconciler. Per house rule this runbook does not open DB connections;
all SQL is handed to whoever owns the database.

**A hotfix, not the develop line.** 1.3.0 is two commits cherry-picked from `develop` onto the
1.2.9 tag: the spreadsheet-damaged account guard and the actuator health fix. Everything else on
`develop` (invoice discounting Round 3 — anchor supplier lists, the debtor confirmation leg, the
payout window, the register) stays there and is NOT in this build. Nothing in this release changes
the schema, seeds a permission, adds a config key that must be set, or needs a script.

**Single-service deploy.** 1.3.0 builds against the same **core `1.4.5`** and talks to the same
**trustlink-integration**, **bankers-realm-integration** and **veengu-integration** as 1.2.9 — no
companion service deploy. The one companion change is in **config-vault** (already on `main`,
commit `e7a297c`): `online-banking.yaml` now publishes only `health,info` on the management port
`6095` with `show-details: never`. It is harmless on 1.2.9 (health stays behind the login page,
exactly as today) and needed on 1.3.0 for the portal to go green — management keys are not
refresh-scoped, so the restart in §3 is what picks it up.

## 0. Pre-deploy check — the 1.2.9 line

1.2.9 went to production WITHOUT its runbook SQL; the grant script was run on 2026-09-08 after
retail was refused, and the rest was never confirmed. Everything below is idempotent — run it now
if in doubt, in any order.

- [ ] `docs/db/client-dual-control-role-grants.sql` — confirmed run 2026-09-08. Re-run the verify
      query at the bottom of the script; expect the five permission rows granted.
- [ ] `docs/db/back-office-change-request-pending-unique.sql` — partial unique index on
      `(target_id, operation) WHERE status = 'PENDING_AUTHORIZATION'`. Unverified on production.
      Irrelevant while `onboarding-maker-checker-enabled` is false, REQUIRED before it is turned on.
- [ ] `docs/db/individual-user-email-drift-fix.sql` — run section A (detect) first and REVIEW the
      list; fix direction is `users.email := participants.email`. Unverified on production.
- [ ] `docs/db/widen-string-list-columns.sql` (from 1.2.8) — every listed column reads `text`.
      Unverified on production since 1.2.8.
- [ ] Config server: `app.job.schedule.invoice-disbursement` (the DEAD cron key) is absent from
      every online-banking file, and `app.job.schedule.invoice-disbursement-delay`, if present, is a
      plain number of milliseconds. Confirmed absent in config-vault `main` on 2026-09-21; check the
      running environment's overrides if any live outside the vault.
- [ ] veengu-integration is on **1.1.9 or later** (the 1.2.9 companion). A business-wallet direct
      transfer completing is the proof.
- [ ] **`docs/db/account-numbers-stored-damage-check.sql` (READ-ONLY, this release's one check).**
      The guard judges new input as it arrives; what is already STORED is the day-one risk. Query 1
      lists active beneficiaries and standing orders whose account the guard will REFUSE (a stray
      character, or no digit) — a beneficiary hit is a client whose transfers to it are refused
      until they archive and re-add it; a standing-order hit is an order that will be PAUSED (with an
      email to its initiator) the next time it is due. Zero rows = nothing to do; every sample file
      and rail in use is digits-only, so zero is expected. Query 2 is informational (values the
      guard repairs silently).

## 1. What's in 1.3.0

- **Spreadsheet-damaged account numbers are repaired or refused before approval (LIVE on day
  one, every client).** A batch file whose account column was saved as a number arrives as
  `11992257670.00` or `9.14E+12`; until now it uploaded, was approved, was debited, and the
  receiving bank bounced the credit days later (Nedbank return `NDORP26238A00182`, 26 Aug 2026).
  Now, at every entry point that takes an account from a file or a form — batch upload (beneficiary
  column on every batch type, source column on multi-source rows), the transfer form, the
  Beneficiaries page and standing-order setup — `AccountNumbers.normalize` repairs what is
  unambiguous (a trailing `.00`, visible and invisible spacing, a leading `'` text marker) and
  `AccountNumbers.defect` refuses what cannot be repaired (scientific notation has already lost
  digits; `287.5` is an amount; any other stray character). A refused batch names the row and tells
  the client to format the column as Text and re-enter the account; nothing is submitted for
  approval. The repaired number is what the approver sees. Payments (ZIMRA assessment numbers,
  airtime) are excluded — they are not accounts.
- **Spring Boot Admin sees Online Banking's health again.** Since 1.1.4 `/actuator/health` on the
  management port fell through to form login, so the portal showed every instance as
  `Unauthorized`. `SecurityConfig` now permits health and info (by `EndpointRequest`, so it follows
  the configured management port and base path) and DENIES every other actuator endpoint outright
  — never "authenticated", because a signed-in client is an authenticated caller. Pinned by
  `SecurityConfigCoverageTest`. Widening `exposure.include` in config-vault does not widen access.

NOT in 1.3.0 (on `develop`, ships in a later release, all dark in production): invoice discounting
Round 3 and its scripts (`invoice-discounting-confirm-invoice-permission.sql`, and the `idc-schema-*.sql`
set that replaced `invoice-discounting-debtor-suppliers.sql` when the feature moved to its own tables).

## 2. SQL — per environment

**None for 1.3.0.** No new table, column, enum value, permission or setting. The §0 debt is the
only SQL on the list.

**Owed to operations, outside the deploy window:** reconcile the WHOLE 26 Aug batch behind the
Nedbank return — every entry the network answered, not the one that came back. The rails' answer
per entry is in trustlink `swift_messages` (join on the outgoing reference); the diagnostic script
written for it was deleted, so it has to be rewritten from the batch's `debit_reference`.

## 3. Deploy + boot

- [ ] Confirm config-vault `main` (commit `e7a297c` or later) is what the config server serves.
- [ ] Deploy online-banking `1.3.0`, restart. Boot creates nothing; ddl-auto is a no-op; enum
      CHECKs reconcile to the same values.
- [ ] From a host inside the network, on the MANAGEMENT port (6095 by default):
      `GET /actuator/health` answers `200 {"status":"UP"}` with no login;
      `GET /actuator/env` (and `/actuator`, `/actuator/heapdump`) answers `403`/`401`, never a
      login page redirect and never a body.
- [ ] Spring Boot Admin (monitor.innbucks.co.zw) shows every online-banking instance green
      within its poll interval. Still `Unauthorized` = the old JAR or the old config is still
      being served; still red with a connection error = port 6095 is not reachable from the
      portal host (firewall — a separate ticket, not this release).

## 4. Post-deploy verification

- [ ] **Batch repair:** upload a small INTERNAL batch whose account column was saved as a number
      in Excel (accounts ending `.00`). The upload succeeds; the approval page and the batch entries
      show the accounts WITHOUT `.00`; the batch completes and the credit lands.
- [ ] **Batch refusal:** upload a file with one account as `9.14E+12`. The upload is refused,
      the message under the file field names the row and says to format the column as Text; nothing
      appears under pending approvals; choosing a new file clears the message.
- [ ] **Multi-source file:** the same two checks on the SOURCE column.
- [ ] **Transfer form:** paste an account with a leading/trailing space and a `.00` — the transfer
      goes through to approval with the clean number. Type `287.5` — refused with a clear message.
- [ ] **Beneficiaries:** add a beneficiary with `.00` on the account — saved clean; `9.14E+12` —
      refused. **Standing order:** set one up with a clean account — accepted as before.
- [ ] **Unchanged flows (regression):** one RTGS single transfer, one ZIPIT transfer (where ON),
      one telegraphic transfer capture (where ON — IBAN/alphanumeric beneficiary accounts are NOT
      passed through the guard; a TT refused as "invalid account" is a defect, stop and report), one
      wallet transfer, one ZIMRA payment — all behave exactly as on 1.2.9.
- [ ] **Health:** §3's two curls, after the app has been up for a few minutes (health also
      reports DB/Hazelcast components internally; `show-details: never` hides them from the wire).

## 5. Rollback (1.3.0 → 1.2.9)

- Redeploy 1.2.9. **No rollback SQL** — 1.3.0 wrote nothing new to the schema or the seed
  tables, and batches/transactions it accepted are ordinary rows the 1.2.9 build reads unchanged.
- The config-vault management keys can stay: on 1.2.9 health simply goes back behind the login
  page (the portal shows `Unauthorized` again, as it did before).
- What you lose by rolling back: damaged account numbers reach the rails again. If a rollback
  is needed for the actuator side only, prefer reverting the config-vault commit and keeping 1.3.0.
