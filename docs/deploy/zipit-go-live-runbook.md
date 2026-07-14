# Go-Live Runbook — ZIPIT

**Turning ZIPIT ON in an environment.** The code has been in production since **1.1.6** (deployed 2026-07-12),
dark, behind the `ZIPIT_ENABLED` system setting seeded **disabled**. There is nothing left to build and nothing
to deploy — going live is a **flag flip**, and this runbook is the set of gates that must be green before you
flip it.

> ⚠️ **The single most important fact: ZIPIT has never run end-to-end against a live switch.** The one
> `000 Approved` we have ever seen was zimswitch's `preApproved` credit-only path driven directly — **not** the
> path a real client transfer takes. §2 is therefore not a formality. Do not skip it.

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

- [ ] **Sender PAN for bank-sourced sends.** We send `"606423" + sourceAccount`. That shape is our decision,
      **not a switch-confirmed contract**, and **staging cannot validate it** — a completely fabricated msisdn
      was `000 Approved` there. This is the one gap that can pass every test we can run and still fail in
      production. Get it confirmed.
- [ ] **What `907` ("card issuer unavailable") means, and whether it is final.** It is missing from
      `reversalFinalResponseCodes` (`[000, 00, 302, 902, 100]`), so a transaction that ends on `907` retries its
      reversal up to `maxReversalAttempts` = 25 times.

---

## 2. Controlled-window QA — before ZIPIT is opened to clients

Drive everything **through the UI**, as a real client. Verify money movement in the **bankers-realm log and the
account balance** — never from the online-banking UI status alone.

- [ ] **Single transfer, happy path.** A real ZIPIT send settles: debit taken once, credit delivered, `000`,
      transaction `COMPLETED`, and the switch's RRN lands in `upstream_reference`.
- [ ] **Declined credit → the debit is reversed.** Use a known-declining destination (6 of the 9 switch test
      destinations decline, so this is easy to produce). **Confirm the refund in the BR log and the balance.**
      The CHANGELOG already promises clients *"a failed transfer is reversed for you"* — this is where that
      promise is either true or it isn't. If it doesn't fire, real money strands in the ZimSwitch suspense GL;
      bankers-realm never self-reverses.
- [ ] **Reconciliation poller.** Force a row to `PROCESSING` (a timeout, or `009`). Confirm it is re-enquired,
      `reconciliation_attempts` increments in the DB, an ENQUIRY returning `000` settles it to `COMPLETED`
      **with the RRN**, and the row stops being polled at the cap.
- [ ] **Bulk debit — the priority. It is new, it is on the money path, and it has never run.**
      Upload a ZIPIT batch with *"Debit source account once for total batch amount"* ON, approve, then check:
      - exactly **ONE** debit on the source account, for the batch total — not one per entry;
      - **every child went upstream under a DISTINCT reference.** ← the money-losing failure mode. **Verify in
        the log, not the UI.** Downstreams dedup on the reference we send, so a shared one makes every child
        after the first look like a retry and **only one beneficiary in the basket is ever paid**;
      - the daily recon extract carries both `system_reference` and `bulk_debit_reference` per row;
      - multi-source batches still force per-entry debit.
- [ ] **Negatives.** A wallet source is refused server-side (not merely hidden). With the flag off, the sidebar
      link is gone, `/transfer/zipit` redirects, and a forged POST is refused.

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
