# Release Runbook — 1.2.3

Branch: **`release/1.2.3`** (cut from `develop`) · legacy `-RELEASE` flow (no git-versioning extension) · **No
Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update` on boot plus the enum-CHECK reconciler. Per
house rule this runbook does **not** open DB connections; all SQL is handed to whoever owns the database.

**This is a THREE-SERVICE release train.** Depends on **core `1.4.3`** (new — carries the TrustLink resubmit
client) and **trustlink-integration `1.1.1`** (new — carries the resubmit endpoint). Core is a library and has
no deploy of its own; the two services deploy **trustlink-integration FIRST, online-banking SECOND** (§0).

---

## What's in the 1.2.2 → 1.2.3 jump

- **Cash requests on USD bank accounts** — cash requests widened from custodial-only to full-access USD/FCA
  **bank** accounts (wallets excluded), behind the dark `USD_CASH_REQUESTS` client feature. **Ships OFF; the
  business has asked for it to be activated — §4 is the go-live step.** Revert = toggle off, no restart.
- **STP message resubmit, maker-checker** — an operations officer requests, an operations supervisor approves
  with a 2FA code, and only then is TrustLink instructed. Fresh payment reference per attempt (`{base}R{n}`),
  same UETR. **Needs the §2 SQL and §3 role grants to be reachable.**
- **STP work-queue summary + message journey** — count tiles, approval queue, per-message event timeline.
- **Batch payments gentler on core banking** — same-account entries serialized, pre-approval beneficiary
  verdicts kept. Live on deploy, money path, no configuration.
- **Intra-day RTGS reports respect the holiday calendar** — holiday runs suppressed, first report after a
  holiday anchors past it. Live on deploy.
- **ROLE_ADMIN break-glass honoured at the back-office initiate/approve service gates** (transfers, batches,
  STP resubmits). Maker≠checker still enforced. Live on deploy.
- Sign-in pages no longer paint a white strip below the form.

---

## 0. Deploy order

1. **trustlink-integration `1.1.1`** — brings the resubmit endpoint and the message-event timeline.
   - SQL: `trustlink-integration/docs/deploy/swift-message-events-resubmit-queued-check.sql` — **ONLY on an
     environment that booted a pre-release (R2) build (dev)**. A direct `1.1.0 → 1.1.1` deploy (production)
     needs **nothing**; first boot writes the correct CHECK.
2. **online-banking `1.2.3`** — deploy + restart, then §2 SQL, then §3 grants.
   - Deploying OB before trustlink does not corrupt anything — an approved resubmit fails upstream, is recorded
     `FAILED`, and a fresh request must be raised — but it ships a button that cannot succeed. Keep the order.

Core `1.4.3` is compiled in; nothing to deploy.

## 1. Boot (online-banking)

- [ ] `ddl-auto` creates `stp_message_action_requests`; the enum reconciler and permission/role seeding run as
      always. **No pre-boot SQL for this release.**

## 2. SQL — after first boot on 1.2.3, every environment

- [ ] `docs/db/stp-message-action-pending-unique.sql` — **mandatory.** Partial unique index enforcing one
      in-flight resubmit request per SWIFT message; ddl-auto cannot create a partial index. Idempotent.
- [ ] `docs/db/stp-permission-descriptions.sql` — **only where the two STP resubmit permissions were already
      seeded by a pre-release build (dev).** No-op elsewhere. Idempotent.

## 3. Role grants — after first boot on 1.2.3, every environment where the Operations roles pre-exist

- [ ] `docs/db/stp-resubmit-role-grants.sql` — grants `STP_MESSAGE_RESUBMIT_INITIATE` to Operations Officer and
      both resubmit permissions to Operations Supervisor. **Without this the release's headline STP feature is
      unreachable for the roles it was built for** — role seeding never updates an existing role. Idempotent;
      bites live sessions on their next request.
- [ ] If the 1.2.2 role grants for `STP_MESSAGES_VIEW` / `RTGS_HOLIDAYS_VIEW` (owed by the 1.2.2 deploy) have
      not been run on the target environment, run those first — the resubmit screens hang off the STP portal.

## 4. Go-live: cash requests on USD bank accounts (the business ask)

- [ ] Admin → **Client Features** (`/admin/client-features`) → enable **USD cash requests** for the
      **Corporate** client type (and Individual only if the business names it). Takes effect immediately, no
      restart.
- [ ] Smoke: a corporate with a full-access USD/FCA bank account sees it as a cash-request source; wallets and
      read-only custodial behaviour unchanged; toggling off returns custodial-only at once.

## 5. Known issues shipped as-is (review findings, all minor, follow-up tickets)

- A TrustLink outage on the first business day after a holiday narrows the intra-day report window (the held
  day's traffic can miss the intra-day reports; the daily recon extract still has everything).
- The STP maker-checker guarantee assumes the back-office participant stays `BASIC` auth — hardening to refuse
  `SIMPLE` on a back-office participant is a follow-up.
- Two makers raising the same resubmit in the same instant: the loser is refused by the §2 index (data stays
  correct) but sees a generic error rather than the friendly "already pending" message.

## 6. Rollback

- OB `1.2.3 → 1.2.2`: safe. The §2 index and §3 grants are inert on 1.2.2 (table/permissions simply unused);
  the USD feature toggle is per-type data the older build ignores. No schema removal needed.
- trustlink `1.1.1 → 1.1.0`: safe; event rows and the widened CHECK are inert on 1.1.0.
