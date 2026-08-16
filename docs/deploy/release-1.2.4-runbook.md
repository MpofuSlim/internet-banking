# Release Runbook — 1.2.3 + 1.2.4 combined deploy (production goes 1.2.2 → 1.2.4)

Neither 1.2.3 nor 1.2.4 has reached production, so this ONE runbook covers the whole jump —
it **supersedes** the separate `release-1.2.3-runbook.md` (removed; the 1.2.3 tag keeps a copy).
Legacy `-RELEASE` flow · **No Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update`
on boot plus the enum-CHECK reconciler. Per house rule this runbook does **not** open DB
connections; all SQL is handed to whoever owns the database.

**This is a THREE-SERVICE release train.** Depends on **core `1.4.3`** (new — TrustLink resubmit
client; a library, compiled in, no deploy of its own) and **trustlink-integration `1.1.1`**
(new — resubmit endpoint + message-event timeline). Deploy **trustlink-integration FIRST,
online-banking `1.2.4` SECOND**.

`mvn verify` green on `release/1.2.4`: **1446 tests, 0 failures, 0 errors**, all coverage floors met.

---

## What's in the 1.2.2 → 1.2.4 jump

- **Cash requests on USD bank accounts** — widened from custodial-only to full-access USD/FCA
  **bank** accounts (wallets excluded), behind the dark `USD_CASH_REQUESTS` client feature.
  **Ships OFF; the business has asked for it — §4 is the go-live step.** Revert = toggle off.
- **STP message resubmit, maker-checker** — operations officer requests, operations supervisor
  approves with 2FA, only then is TrustLink instructed. Fresh payment reference per attempt
  (`{base}R{n}`), same UETR. **Needs §2 SQL + §3 role grants to be reachable.**
- **STP work-queue summary + message journey** — count tiles, approval queue, per-message
  event timeline (event history itself ships in trustlink 1.1.1).
- **Batch dispatch, both halves (1.2.3 + 1.2.4 together):** entries that debit the SAME customer
  bank account now go out one after another (stops core banking's same-account deadlocks that
  failed good entries), while bulk-debit children and wallet-sourced entries pay out in
  parallel (they never touch a customer bank row at dispatch). Net effect: fewer failures,
  large payouts still fast. Live on deploy, money path, no configuration.
- **Pre-approval batches skip the dispatch-time beneficiary re-inquiry** — halves core-banking
  questions for those batches. Live on deploy.
- **Intra-day RTGS reports respect the holiday calendar** — holiday runs suppressed, first
  report after a holiday anchors past it. Live on deploy.
- **ROLE_ADMIN break-glass honoured at the back-office initiate/approve service gates**
  (transfers, batches, STP resubmits). Maker≠checker still enforced. Live on deploy.
- Sign-in pages no longer paint a white strip below the form.

---

## 0. Deploy order

1. **trustlink-integration `1.1.1`** — resubmit endpoint + message-event timeline.
   - Production goes `1.1.0 → 1.1.1`: **NO SQL** — first boot creates the events table with the
     correct CHECK. (`swift-message-events-resubmit-queued-check.sql` is ONLY for environments
     that booted a pre-release build — dev.)
2. **online-banking `1.2.4`** — deploy + restart, then §2 SQL, then §3 grants.
   - Deploying OB before trustlink does not corrupt anything — an approved resubmit fails
     upstream, is recorded `FAILED`, and a fresh request must be raised — but it ships a button
     that cannot succeed. Keep the order.
   - ⚠ **Rolling deploy:** an old node keeps dispatching batches with its old grouping until
     replaced — the new serialization/parallelism guarantees only fully hold once the last old
     node is gone. Also: the batch dispatch `FencedLock` has no lease, so a hard-killed node
     mid-cycle stalls batch dispatch cluster-wide ~60 s (money-safe; rows park in PROCESSING).

## 1. Boot (online-banking)

- [ ] `ddl-auto` creates `stp_message_action_requests`; the enum reconciler and permission/role
      seeding run as always. **No pre-boot SQL for this release.**

## 2. SQL — after first boot on 1.2.4, every environment

- [ ] `docs/db/stp-message-action-pending-unique.sql` — **mandatory.** Partial unique index
      enforcing one in-flight resubmit request per SWIFT message; ddl-auto cannot create a
      partial index. Idempotent.
- [ ] `docs/db/stp-permission-descriptions.sql` — **only where the two STP resubmit permissions
      were already seeded by a pre-release build (dev).** No-op elsewhere. Idempotent.

## 3. Role grants — after first boot, every environment where the Operations roles pre-exist

- [ ] `docs/db/stp-resubmit-role-grants.sql` — grants `STP_MESSAGE_RESUBMIT_INITIATE` to
      Operations Officer and both resubmit permissions to Operations Supervisor. **Without this
      the STP resubmit feature is unreachable for the roles it was built for** — role seeding
      never updates an existing role. Idempotent; bites live sessions on their next request.
- [ ] If the **1.2.2 role grants** (`STP_MESSAGES_VIEW` / `RTGS_HOLIDAYS_VIEW` for the
      Operations roles) have not been run on the target environment, run those first — the
      resubmit screens hang off the STP portal. Same applies to any other 1.2.2-owed items
      (holiday-calendar seed) if 1.2.2's own deploy list was never completed there.

## 4. Go-live: cash requests on USD bank accounts (the business ask)

- [ ] Admin → **Client Features** (`/admin/client-features`) → enable **USD cash requests** for
      the **Corporate** client type (and Individual only if the business names it). Takes
      effect immediately, no restart.
- [ ] Smoke: a corporate with a full-access USD/FCA bank account sees it as a cash-request
      source; wallets and read-only custodial behaviour unchanged; toggling off returns
      custodial-only at once.

## 5. Post-deploy verification

- [ ] **STP resubmit smoke** (two users): officer raises a resubmit with a reason; supervisor
      approves with 2FA; message re-queues under `{base}R{n}` with the SAME UETR; journey shows
      the resubmit with both names.
- [ ] **Batch dispatch:** a bulk-debit batch's children dispatch across multiple
      `batch-processor-*` threads within one poller cycle in the logs; an INDIVIDUAL
      single-source batch stays on one thread.
- [ ] Intra-day RTGS reports still arrive on a normal business day.

## 6. Known issues shipped as-is (review findings, all minor, follow-up tickets)

- A TrustLink outage on the first business day after a holiday narrows the intra-day report
  window (the held day can miss the intra-day reports; the daily recon extract has everything).
- The STP maker-checker guarantee assumes the back-office participant stays `BASIC` auth —
  hardening to refuse `SIMPLE` on a back-office participant is a follow-up.
- Two makers raising the same resubmit in the same instant: the loser is refused by the §2
  index (data stays correct) but sees a generic error rather than "already pending".

## 7. Rollback

- OB `1.2.4 → 1.2.2`: safe. The §2 index and §3 grants are inert on 1.2.2 (table/permissions
  unused); the USD feature toggle is per-type data the older build ignores; batch dispatch
  returns to fully-parallel pre-1.2.3 behaviour (the deadlock exposure returns with it).
- trustlink `1.1.1 → 1.1.0`: safe; event rows and the resubmit endpoint are inert on 1.1.0.
