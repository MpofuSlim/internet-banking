# Go-Live Runbook — ZIPIT

**Turning ZIPIT ON in an environment.** The code shipped dark in **1.1.6** (2026-07-12) behind the
`ZIPIT_ENABLED` system setting, seeded **disabled**. Going live is a **flag flip** — but the fixes it now
depends on are NOT in 1.1.6, so read §0 first.

## 0. What changed on 2026-07-14 — ZIPIT NOW REQUIRES A NEW RELEASE OF ALL THREE SERVICES

The first end-to-end QA of ZIPIT found and fixed seven real defects. **Every money path is now proven live**
— single transfer, bulk debit, declined credit → automatic refund, and reconciliation — but **the 1.1.6 build
in production DOES NOT CONTAIN THESE FIXES.** Flipping the flag on 1.1.6 as it stands would ship a broken
feature. Release, in this order (online-banking calls the other two at runtime):

| # | Service | Must carry |
|---|---|---|
| 1 | **bankers-realm-integration** | `1.4.0` — carries `c3d4cc2` (duplicate guard keyed on the whole request, not the reference alone) AND `4038722` (reversal marking fixed across the ledger tables + a duplicate now answers `094`, not `006`). ⚠️ **Release this even if ZIPIT never ships:** without `c3d4cc2` the reference-only claim reaches production and **every child of a bulk-debited batch is refused as a duplicate — the debit succeeds and nobody is paid.** |
| 2 | **zimswitch-integration** | `e61839e` — the RRN is minted from OUR reference. Before this, an orchestrated ZIPIT sent bankers-realm's core-banking reference (`1622629:1540984`, with a colon) to the switch as the RRN; the switch rejected it (500 on the send, 400 on its reversal). **This is why a single ZIPIT could never settle.** ⚠️ zimswitch has NO feature flag. |
| 3 | **online-banking** | `1.1.7` — a transfer that never left us is no longer shown as "processing"; an in-flight transfer no longer reads "Request failed" (which invited a customer to pay twice); a declined ZIPIT settles as COMPLETED with its code, like every other rail, instead of ERROR; failed transfers now reach the daily recon extract; the RRN is shown to the customer and carried in the extract. |

No new deploy SQL. The three 1.1.6 scripts (§1a) are already applied.

⚠️ **"Never received" is now `025`.** The reconciliation poller fails a send the switch never received only on
`025`; a `004` is asked again. Deploy zimswitch-integration's `025` change **first or together with**
online-banking: against a zimswitch that still answers `004`, a never-received send polls to the attempt cap
(§4, ~48 h) and is parked for back office instead of failing.

**Flag:** `ZIPIT_ENABLED` — Admin → System Settings. Runtime toggle, **no restart**. Absent or off ⇒ ZIPIT is
invisible (no sidebar link, `/transfer/zipit` redirects to the dashboard, ZIPIT is dropped from batch and
standing-order type lists, and a forged POST is refused server-side).

**What "on" enables:** client single transfer, saved ZIPIT beneficiaries, ZIPIT standing orders, and ZIPIT
batch payments. Bank-account sources only — wallet sources are blocked at the server, not just hidden.

---

## 1. Prerequisites — all must be green before the flip

### 1a. Online-banking database

Already run as part of the 1.1.6 deploy; **verify, don't re-run blindly** (all three are idempotent).

- [ ] `docs/db/zipit-enabled-setting.sql` — the `ZIPIT_ENABLED` row **exists** and is currently `false`.
      ⚠️ A **missing row** reads as `false` and looks identical to "off" — so confirm the row is actually
      there, or you will flip a setting that does not exist and wonder why nothing changed.
- [ ] `docs/db/zipit-beneficiary-account-name-nullable.sql` — ZIPIT beneficiaries carry no account name.
- [ ] `docs/db/zipit-standing-order-beneficiary-name-nullable.sql` — same for standing orders. Without it,
      **submitting a ZIPIT standing order is a 500** (ddl-auto never drops a NOT NULL).

No script is needed for `transactions.reconciliation_attempts` (`@ColumnDefault("0")`) or for enum CHECK
constraints (`EnumCheckConstraintReconciler` rebuilds them at boot).

### 1b. Bank eligibility (auth-profile database)

- [ ] Run `docs/db/zipit-bank-eligibility.sql` — it is **read-only** and lists the banks this environment will
      offer for ZIPIT. Expect a healthy list (dev shows **27**, including the mobile-money participants).
      **An empty list means the ZIPIT bank picker is empty and the feature is unusable** — stop, and go back to
      the business. Never invent a bin list.

### 1c. Upstream services

- [ ] **zimswitch-integration** is deployed, booted and discoverable (`server.port: 0` ⇒ find it via Eureka,
      never a fixed port).
- [ ] ⛔ **On `staging`, zimswitch will not boot without `service-config.zimSwitchParticipantId`** —
      `config-vault/zimswitch-integration.yaml` leaves it empty and the staging profile never overrides it, so
      `@NotBlank` fails fast. **prod is fine** (real UUID). Fix it in config-vault and **restart** —
      `ServiceConfig` has no `@RefreshScope`. **Never "fix" this by deleting the `@NotBlank`.**
- [ ] **bankers-realm can reach core banking.** Without it every ZIPIT debit fails, so nothing below can pass.

### 1d. Answers we still need from the switch team

- [ ] **⚠️ SENDER PAN — the biggest open risk, and local QA CANNOT close it.** For a corporate ZIPIT leaving a
      company bank account, the switch is sent `senderPan = "606423" + the INITIATING EMPLOYEE'S PERSONAL
      MOBILE` — the InnBucks *wallet* BIN, keyed to a person. The `"606423" + sourceAccount` shape we built is
      only a **fallback that almost never fires**, because online-banking always populates the initiator's
      msisdn (`TransactionServiceImpl` ZIPIT enrichment). The sender KYC tags are that employee's name, not the
      company's. **Staging validates none of this — a completely fabricated msisdn was `000 Approved`.** So this
      can pass every test we run and still fail in production. Ask the switch team: (1) what identifies the
      sender on a bank-sourced send — the source account or a mobile? (2) is a 19-char `BIN+account` PAN
      acceptable, or must it be 16? (3) should the sender name be the company or the person?
- [ ] **What `907` ("card issuer unavailable") means, and whether it is final.** It is missing from
      `reversalFinalResponseCodes` (`[000, 00, 302, 902, 100]`), so a transaction that ends on `907` retries its
      reversal up to `maxReversalAttempts` = 25 times.

### 1e. Open findings from the 2026-07-14 QA — understand before flipping

- [x] **Reversal marking fails after a successful refund** (bankers-realm) — ✅ **RESOLVED in `1.4.0`**
      (`4038722`). The original debit lives in exactly one of two ledger tables (`t_Transaction` current-day,
      `t_AccountTrx` after EOD archive); the old all-or-nothing assertion rolled back the good stamp whenever
      the sibling table had no row, leaving `ReversedOn` null and the double-reverse guard off. The invariant
      is now "at least one row marked" (still one transaction, still fails loudly when NEITHER matches), so
      `isAlreadyReversed` genuinely becomes true and a second reversal is refused (`025`). Covered by tests
      including `refusesSecondReversalOfAlreadyReversedOriginal`. Applies to every rail, not just ZIPIT.
- [ ] **Intermittent `DO NOT HONOR` on a basket debit** — one ZIPIT bulk debit was declined, and the identical
      retry succeeded minutes later. That string is bankers-realm's **fallback when core banking returns no
      response code** (`BrServiceImpl:838`), so it is **masking the real reason**. Worth ten minutes.
- [ ] **ZIPIT standing orders have never been driven.** The only feature surface not exercised.

---

## 2. Controlled-window QA — before ZIPIT is opened to clients

Drive everything **through the UI**, as a real client. Verify money movement in the **bankers-realm log and the
account balance** — never from the online-banking UI status alone.

> ✅ **All of §2 was executed and PASSED on dev, 2026-07-14, against the live staging switch** (the results are
> quoted below as the expected outcome). Re-run it in the target environment before opening the feature —
> environments differ, and this is the money path.

- [x] **Single transfer, happy path.** Settles `COMPLETED`/`000`, **exactly one** debit at the bank, and the
      RRN comes back and is displayed. (2026-07-14: `mEi5uWhDj7ql`; the only other BR calls in the window were
      balance enquiries — proof there was no double debit.)
- [x] **Declined credit → the debit is reversed.** Use a known-declining destination (6 of the 9 switch test
      destinations decline, so this is easy to produce). **Confirm the refund in the BR log AND the balance.**
      The CHANGELOG promises clients *"a failed transfer is reversed for you"* — this is where that promise is
      either true or it isn't. (2026-07-14: declined `114` → zimswitch enqueued the debit reversal → BR
      `REVERSAL/TRANSFER/ZIPIT` `000` → **balance identical before and after**. ⚠️ But see §1e — the original is
      not being *marked* reversed.)
- [x] **A declined ZIPIT settles as `COMPLETED` with its failing code — NOT as `ERROR`.** Like every other
      rail: the UI paints "TRAN FAILED", the audit trail records a FAILURE, and the batch counters count it as
      failed — all of them read the response CODE, never the status. `ERROR` means an error actually happened
      (we could not reach zimswitch, the call threw, or the switch has no record of the send).
- [x] **Reconciliation poller.** Force a row to `PROCESSING` (a timeout, or `009`). Confirm it is re-enquired,
      `reconciliation_attempts` increments, an ENQUIRY returning `000` settles it to `COMPLETED` **with the
      RRN**, and the row stops being polled at the cap. (2026-07-14: a row stranded by a zimswitch outage was
      enquired, answered "never received" (`004` then; `025` since — a `004` is now asked again) and settled
      definitively as failed. No money moved.)
- [x] **Bulk debit — the money-losing failure mode. Check it EVERY time; the UI looks identical when it is
      wrong.** Upload a ZIPIT batch with *"Debit source account once for total batch amount"* ON, approve, then
      check **in the log, not the UI**:
      - exactly **ONE** debit on the source account, for the batch total — not one per entry;
      - **every child went upstream under a DISTINCT reference.** Downstreams dedup on the reference we send, so
        a shared one makes every child after the first look like a retry and **only one beneficiary in the
        basket is ever paid** — while the screen still shows them all as sent;
      - the daily recon extract carries `system_reference`, `bulk_debit_reference` and `upstream_reference`.
      (2026-07-14: 1 debit of USD 9.00 → 3 children under `OBBP…0049/0050/0051`, 3 DISTINCT switch RRNs, all
      `000`, each carrying the one basket reference as `additionalUpstreamReference`. Three different
      beneficiaries genuinely paid.)
- [x] **INTERNAL bulk debit pays every child too.** Same check on an internal batch — this is where the
      bankers-realm duplicate guard bit: the debit succeeded and **not one beneficiary was paid**, because each
      child reused the basket's reference and was refused as a replay of the debit that funded it. Fixed in
      `c3d4cc2`; re-verified 1 `INTERNAL_BULK_DEBIT` + 2 `BULK_DISBURSEMENT`, zero duplicate rejections.
- [ ] **Negatives.** A wallet source is refused server-side (not merely hidden). With the flag off, the sidebar
      link is gone, `/transfer/zipit` redirects, and a forged POST is refused.
- [ ] **ZIPIT standing orders** — never driven. Confirm one submits and emits an occurrence.

---

## 3. The flip

1. Admin → System Settings → set **`ZIPIT_ENABLED`** to enabled. Takes effect immediately; no restart.
2. Confirm as a client: ZIPIT appears in the sidebar, `/transfer/zipit` loads, and the bank picker is populated.
3. Watch the first live transfers.

---

## 4. What ops must know once ZIPIT is live

**A child that fails after a bulk debit is NOT refunded.** This is known, accepted, and deliberate — bulk debit
reversals are disabled by design, and reversing the basket would unwind the *whole* basket. The money sits in
the ZimSwitch suspense until back office moves it by hand. Because most switch test destinations decline, treat
this as a **normal operating procedure, not a rare incident**: online-banking logs a loud error naming the
child, batch, amount and source, so it is never silent. Watch for it.

**A `PROCESSING` ZIPIT that never settles is parked, not resolved.** After
`serviceConfig.zipitReconciliationMaxAttempts` (default **1440**) the row drops out of the poller and stays
`PROCESSING` — which is still the truth, because money may have moved. Back office settles it by hand.
Sizing: each enquiry stamps `updated` and the poller filters on `updated`, so the real interval between
enquiries is the **2-minute grace window** (`zipitReconciliationGraceMinutes`), not the 60-second cron. 1440
attempts ≈ **48 hours**, deliberately well past the 24-hour escalation so back office is warned long before we
give up on a row.

---

## 5. Rollback

**Flip `ZIPIT_ENABLED` back off.** Immediate, no restart, no deploy. No new ZIPIT row can be created.

⚠️ **What flipping off does NOT undo:** rows already written carry `ExtendedType.ZIPIT`, `BatchType.ZIPIT_TRANSFER`
and `BeneficiaryType.ZIPIT_TRANSFER`. This build reads them fine. But **rolling back to a build older than 1.1.6
is only clean while no ZIPIT row exists** — those enum values don't exist there, and any row carrying one throws
on read. The moment the first ZIPIT transfer is created, that door closes.

In-flight transactions are unaffected by the flag: the reconciliation poller keeps settling `PROCESSING` rows.
The flag gates *initiation*, not *completion* — which is what you want. Turning ZIPIT off does not abandon a
payment that is already on its way.
