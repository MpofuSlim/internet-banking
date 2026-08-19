# Release Runbook — 1.2.7 (production goes 1.2.6 → 1.2.7)

Production has run **1.2.6 since 2026-08-18 night**, so this runbook covers only the
1.2.6 → 1.2.7 delta. Legacy `-RELEASE` flow · **No Flyway/Liquibase** — schema moves via
Hibernate `ddl-auto=update` on boot plus the enum-CHECK reconciler. Per house rule this
runbook does **not** open DB connections; all SQL is handed to whoever owns the database.

**Single-service deploy.** 1.2.7 builds against the same **core `1.4.5`** and talks to the
same **trustlink-integration `1.1.2`** that 1.2.6 already runs with — no companion deploys.

Release-gate `mvn verify` on the tag: 1594 tests, 0 failures, coverage floors met.

---

> **One-file option:** `docs/db/release-1.2.7-consolidated.sql` bundles EVERYTHING SQL in
> this runbook (§0 debt + §2 pre-boot TT drop + §3 grants) as one idempotent file — Section A
> runs BEFORE the deploy, Section B AFTER first boot. Prefer it over the individual scripts;
> already-done steps are silently skipped, so it is safe on any environment.

## 0. Pre-deploy check — the 1.2.5-runbook debt

1.2.6 was operationally a no-op (display fixes only), so whatever ops steps accompanied the
1.2.2 → 1.2.6 jump came from `release-1.2.5-runbook.md`. **Before deploying 1.2.7, confirm
they were actually completed on the target environment** — 1.2.7's STP export sits on top of
screens and permissions those steps unlock:

- [ ] §4 SQL of that runbook: `stp-message-action-pending-unique.sql`,
      `invoice-discounting-constraints.sql` (§4+§5 only), `stp-resubmit-role-grants.sql`,
      `stp-repair-reprocess-role-grants.sql`.
- [ ] The 1.2.2-owed items if never done: `STP_MESSAGES_VIEW` / `RTGS_HOLIDAYS_VIEW` grants
      and the RTGS holiday-calendar seed.
- [ ] `service-config.qa-invoice-disbursement-run-now-enabled` unset/false in production.

If any are owed, run them per that runbook first — they are idempotent.

## 1. What's in 1.2.7

- **Pasted-input sanitizer (LIVE on deploy, money-path adjacent).** Every JSON request body
  is cleaned of invisible characters (zero-width, NBSP, BOM…) at the deserialization
  boundary, and beneficiary account numbers additionally lose ALL spacing at transaction
  initiation — fixes the real incident where `" 4827523800762"` (leading space) survived to
  FBC and bounced only after approval. Passwords are deliberately left byte-exact. Proven
  live on dev (Boot picks the Module bean onto the context ObjectMapper). No config.
- **STP messages CSV export (needs §3 grant to be reachable).** Back office exports the
  filtered list; date range mandatory, 50 000-row cap announced in the file, every export
  audited (`STP_MESSAGES_EXPORTED`) with the full filter set. Gated by the NEW
  `STP_MESSAGES_EXPORT` permission — supervisor-level, deliberately not a rider on VIEW.
- **Configurable date-range ceilings (no action needed).** The STP messages, RTGS review and
  telegraphic-transfer screens read their widest date range from optional Admin → System
  Settings rows (`STP_MESSAGES_MAX_RANGE_DAYS`, `RTGS_REVIEW_MAX_RANGE_DAYS`,
  `TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS`); built-in defaults (31/31/92 days) apply until an
  administrator creates one. No restart either way.
- **STP messages UX (LIVE for STP viewers).** Grouped work-queue/today tiles (failed-inbound
  count now windowed, Received/Sent-today tiles), inline approval panel, decided-action
  history on the message journey, Enter-to-filter, per-row reference copy, 255-char
  rejection reasons.
- **Telegraphic transfer round 3 (DARK — behind `ClientFeature.TELEGRAPHIC_TRANSFER`,
  OFF everywhere).** Amount basis (deduct-side vs beneficiary-side, server-validated against
  the labelled currency), two-option Purpose of Payment (goods/services — the
  `purpose_of_payment` column becomes an enum, see §2), redesigned details pages. Stays dark
  pending International Banking's round-3 sign-off; go-live is its own exercise (feature
  flag, IB mailbox/recipients, corporate-only enable).
- **Session-end messaging fix (LIVE).** Signing out in one tab no longer tells other tabs
  the account was "used on another device"; deactivated accounts get an explicit message;
  list pages stop popping raw DataTables alerts on session end.

## 2. Deploy + boot

- [ ] **Dev/UAT ONLY, PRE-BOOT:** run `docs/db/telegraphic-transfer-purpose-enum-migration.sql`
      — drops `telegraphic_transfer_requests` (recreated clean on boot) and soft-deletes the
      old TELEGRAPHIC test wires. Old rows carry free-text purposes the new enum cannot
      hydrate (ONE such row 500s the whole BO TT queue and CSV export), and running it
      pre-boot keeps the reconciler from baking the prose literals into the CHECK forever.
      **Production: NOT APPLICABLE** — TT is dark, the table has no rows; skip it.
- [ ] Deploy online-banking `1.2.7`, restart.
- [ ] Boot: ddl-auto adds the nullable `amount_basis` / TT columns (no NOT NULL adds — no
      `@ColumnDefault` concern); the enum reconciler rebuilds CHECKs (**no enum SQL — never
      hand-write it in this repo**); permission seeding adds `STP_MESSAGES_EXPORT`. The
      pre-existing Operations Supervisor role does NOT self-update — hence §3.

## 3. SQL — after first boot on 1.2.7, every environment

- [ ] `docs/db/stp-messages-export-role-grant.sql` — grants `STP_MESSAGES_EXPORT` to
      **Operations Supervisor** (supervisor only; officers keep on-screen VIEW). Idempotent;
      run AFTER boot (the JOIN silently inserts nothing before the permission row is
      seeded). **Without it the Export CSV button 403s for the role it was built for**
      (only ROLE_ADMIN break-glass works). Bites live sessions on their next request.
- [ ] `docs/db/stp-repair-initiate-officer-grant.sql` — repair became officer-initiate /
      supervisor-approve by ops decision 2026-08-19 (the old dev-only officer PURGE is
      superseded — never run it). Can run any time (the permission row exists since 1.2.5);
      behaviour changes at grant time. Folded into the consolidated file's B4.

## 4. Config

Nothing required. The three range-cap settings are optional Admin → System Settings rows
(NOT config-server keys) with built-in defaults; create them only when a queue needs a
different ceiling. No restart.

## 5. Post-deploy verification

- [ ] **Sanitizer smoke:** initiate any transfer with a leading space typed into the
      destination account; the persisted/displayed account is clean. (Proves the Module
      bean registered — the incident scenario.)
- [ ] **Export smoke (two users):** an operations supervisor picks a date range and exports
      — file downloads, honours the on-screen filters, and an `STP_MESSAGES_EXPORTED` audit
      record shows who/when/filters/rows; an operations OFFICER gets refused (403).
- [ ] **STP screen sanity:** tiles show the two labelled groups; the failed-inbound tile
      count matches the list it opens; a decided (rejected/failed) request still shows on
      the message journey after reload.
- [ ] **Session-end:** sign out in tab A; a click in tab B lands on sign-in with "Please
      sign in…" — NOT the used-on-another-device warning.
- [ ] TT remains dark: no client nav entry; direct initiation refused.

## 6. Known issues shipped as-is (follow-up tickets)

- The STP CSV export pages live upstream data with offsets — a message arriving mid-export
  can duplicate one boundary row (and a deletion can skip one). The file says how many rows
  matched; recon should dedup on reference.
- The range-cap settings accept any positive integer, and the TT/RTGS review downloads are
  bounded ONLY by the range (no row cap, unlike the STP export's 50 000) — a fat-fingered
  `36500` turns them into whole-table sweeps. Only `SYSTEM_SETTINGS_MANAGE` holders can set
  it; a sane ceiling is a follow-up.
- The shared ObjectMapper also edge-trims strings in Feign RESPONSES (assessed benign — no
  consumer depends on exact whitespace).
- Core `Util.sanitizeString` still passes a leading NBSP (CSV path) — fix goes with the
  next core release.

## 7. Rollback (1.2.7 → 1.2.6)

- Before starting the 1.2.6 build, run `docs/db/release-1.2.7-rollback.sql` — removes the
  `STP_MESSAGES_EXPORT` grant + permission row (EAGER-loaded, so a role holding an unknown
  permission breaks sign-in on 1.2.6). That is ALL 1.2.7 seeds.
- ⚠ `audit_logs` rows with `STP_MESSAGES_EXPORTED` are append-only and cannot be removed —
  audit pages containing them error on 1.2.6. Clean rollback exists only before the first
  export; after that, roll FORWARD.
- TT data needs nothing: 1.2.6 reads the purpose column as free text and ignores
  `amount_basis`; dev/UAT wires were recreated by the §2 migration anyway.
- Sanitized values persisted while on 1.2.7 stay sanitized — that is the desired state.
