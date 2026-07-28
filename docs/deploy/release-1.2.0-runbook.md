# Release Runbook — 1.2.0

Branch: **`release/1.2.0`** (cut from `develop`) · legacy `-RELEASE` flow (no git-versioning extension) · **No
Flyway/Liquibase** — schema moves via Hibernate `ddl-auto=update` on boot plus the enum-CHECK reconciler. Per
house rule this runbook does **not** open DB connections; all SQL is handed to whoever owns the database.

Depends on **core `1.3.4`** — unchanged. No core release is needed.

Companion document: **[client-feature-toggle-migration-runbook.md](client-feature-toggle-migration-runbook.md)** —
the detail behind the retired feature flags (§0, §4, §7). Read it alongside this one; where the two differ, this
runbook is authoritative for the 1.2.0 deploy.

`mvn clean verify` green on `release/1.2.0` (develop merged in, 2026-07-28): **1281 tests, 0 failures, 0 errors**,
all JaCoCo floors met.

> ✅ **Production is on `1.1.9`.** 1.1.9 shipped no manual SQL, so everything below is the `1.1.9 → 1.2.0`
> delta only.
>
> 🌑 **This is a DARK deploy for both new features.**
>
> - **Individual (retail) banking ships inert.** The permission grants that make it reachable are **NOT run in
>   this deploy** — see §3. Until they are, the whole individual surface is invisible to every back-office user
>   except `ROLE_ADMIN`. §6 is the separate go-live checklist for when the business is ready.
> - **Telegraphic transfers stay dark.** TT is off in production and exercised only in UAT. This release carries
>   TT round-2 work (source of funds, IB reference numbering, the post-approval settlement stage), but none of it
>   reaches a customer while `TELEGRAPHIC_TRANSFER_ENABLED` is off. **Nothing in this deploy turns it on, and
>   this runbook carries no TT go-live steps** — see §6a for the one UAT-only item.
>
> What IS live on deploy: the client feature matrix (seeded so corporates keep everything), the wallet-sourced
> batch fix, the two attachment security fixes, and the ZIPIT single reference.

---

## What's in the 1.1.9 → 1.2.0 jump

- **Individual (retail) banking** — a personal client type alongside corporates: back-office onboarding, its own
  client screens, and the everyday banking an individual expects. **This is the release — and it ships dark.**
  The permission grants that make it reachable are deferred to §6.
- **Client feature matrix** — back office switches a capability on or off per client type (and, for some, per
  client) from a new admin screen, with no redeploy. **Live on deploy**, seeded so that corporates keep
  everything they have today.
- **Corporate → individual conversion, and permanent individual deletion** — both back-office only, both
  guarded, both audited. Reachable only with the new individual permissions.
- **ZIPIT single reference end-to-end** — one reference now spans the whole transfer, so the reference the
  customer sees is the one the receiving bank records. **⚠️ Ordering dependency with zimswitch-integration —
  see §0 and §8.** Only bites where ZIPIT is live.
- **Bulk wallet-to-bank batches** — a batch paying bank accounts out of a wallet source now goes through
  instead of failing with "user is not registered". **Live on deploy, money path.**
- **Two attachment security fixes** — a customer can no longer delete a document the bank provided, nor attach
  a document to a payment that is not theirs. Live on deploy, no configuration.
- TT round-2 (dark), back-office user-management UX, and the individual/corporate screen parity pass.

---

## 0. Pre-flight — before the deploy window

- [ ] **Individual banking stays dark — the §3 grants are NOT part of this deploy.** Decided before the window.
      Whoever runs the SQL must know that `individual-banking.sql` is **partially** run here: STEPS 1, 5 and 6
      only. Running STEPS 2–3 by working straight through the file turns the feature on and closes the clean
      rollback window (§7).
- [ ] **zimswitch-integration is deployed FIRST if ZIPIT is live here.** Online-banking 1.2.0 mints the ZIPIT
      reference and expects zimswitch to use it verbatim as the switch RRN. Deploy online-banking first and
      in-flight ZIPIT sends can carry a reference the switch does not echo back the way reconciliation expects.
      **If ZIPIT is off in this environment, this does not apply.**
- [ ] ⚠️ **CAPTURE THE THREE RETIRED FLAG VALUES — the deploy DELETES them.** This release retires
      `ZIPIT_ENABLED`, `TELEGRAPHIC_TRANSFER_ENABLED` and `MULTI_PROFILE_ACCESS_ENABLED` onto the feature matrix;
      a one-time boot migration removes the rows. Once they are gone there is no record of what this environment
      ran with, and a faithful rollback (§7) needs it. Run this **before** the deploy and keep the output:
      ```sql
      SELECT setting_key, enabled FROM system_settings
      WHERE setting_key IN ('ZIPIT_ENABLED', 'TELEGRAPHIC_TRANSFER_ENABLED',
                            'MULTI_PROFILE_ACCESS_ENABLED', 'AUDIT_ENABLED');
      ```
      ⚠️ A flag row can be **missing** rather than merely off, and a missing key reads as false — so absent and
      disabled behave identically, but only one of them can be restored from memory.
      `AUDIT_ENABLED` is **not** retired; record it and confirm it is unchanged after.
- [ ] **Know what the migration will do with each captured value.** The boot migration is **value-preserving for
      ZIPIT and multi-profile access** — it copies the flag onto both type cells, so a capability that is live
      today stays live and one that is off stays off. **Telegraphic transfers are the deliberate exception:
      forced OFF whatever the flag said**, because TT is unfinished and ships dark in this release.

      | Flag captured above | What the deploy does |
      |---|---|
      | `MULTI_PROFILE_ACCESS_ENABLED` = **on** (production) | Both type cells come up **ON**. The profile switcher keeps working through the deploy — no manual step, no window. |
      | `ZIPIT_ENABLED` = **off** (production) | Cells stay **OFF**. The migration never turns a money rail on. |
      | `TELEGRAPHIC_TRANSFER_ENABLED` = anything | Cells forced **OFF**. Ops enables TT later, per environment. |

      ⚠️ This is the step to check if the profile switcher goes missing after deploy: the migration runs **only
      while the flag row still exists**, so it happens on the migrating boot and never again.
- [ ] **Single instance first.** §3 STEP 5 creates two partial unique indexes on the new feature-matrix table.
      The boot-time seed that fills that table is a check-then-insert running on *every* node, so two nodes
      starting together can each insert the same cell. Start **one** node, run STEP 5, then scale out. See §4.
- [ ] **App DB user has `ALTER TABLE` rights** — the enum-CHECK reconciler rebuilds every string-enum CHECK at
      boot (`permissions.name` among them, which is what lets the two new permissions seed).
- [ ] Config-server keys reviewed (§1) — **none is boot-fatal**, all have code defaults.
- [ ] ⚠️ **Confirm static-asset content versioning is ON in config-server for this environment.** This release
      changes `helper.js`, `transfers.js`, `transaction-details.js` and several back-office scripts, and
      **renames two** (`corporate-beneficiaries.js` → `client-beneficiaries.js`, `corporate-standing-orders.js`
      → `client-standing-orders.js`). Assets are served with a long cache, so a client running last release's
      cached JS against this release's templates is a broken page **that a reload does not fix**.
      ✅ **Both halves verified — no action expected, just confirm it still holds.**
      - **Templates:** all **440** asset references use Thymeleaf `@{}` (zero plain `href`/`src`, zero relative
        paths), so every URL is hash-stamped.
      - **Config:** `config-vault/online-banking.yaml` sets
        `spring.web.resources.chain.strategy.content.enabled: true` with `paths: /**` and
        `cache.cacheControl.maxAge: 365d`, and **no prod/staging file overrides `spring.web`** — so the base
        applies in production.

      **Prove it after boot** (§5) rather than trusting the config: open any page, View Source, and confirm
      script/link URLs carry a hash — `/js/controllers/utils/helper-<hash>.js`, not `/js/…/helper.js`. A bare
      filename means the chain is off, and with a 365-day cache **every** returning client would run last
      release's JavaScript. If it is ever off, fix it before the deploy — after, the stale copy is already
      pinned in browsers.

---

## 1. Config-server keys

| Key (`service-config.*`) | Default | Production value |
|---|---|---|
| `log-clear-token` | `false` | **MUST be `false`** — gates 2FA tokens being logged in clear text. |
| `qa-standing-order-run-now-enabled` | `false` | **MUST be `false`/absent in prod.** |
| `telegraphic-transfer-reference-seed` | `0` | **UAT only for now.** The last number already used in International Banking's own register; the first system-issued reference is seed + 1. Left at 0, numbering restarts at `…INNTT01`. Not needed while TT is dark, but set it before TT ever goes live. |
| `telegraphic-transfer-reference-pad-width` | `2` | Keep. Minimum digits; the number grows naturally past 99. |

No key is **new-and-required** for this deploy. Nothing else changed.

---

## 2. Deploy — no PRE-BOOT SQL

**There is no pre-boot SQL in this release.** Everything the schema needs happens on boot:

| Change | How it lands |
|---|---|
| `client_feature_settings`, `number_sequences` | New tables — `ddl-auto` creates them, NOT NULL columns and all. No ALTER trap. |
| `telegraphic_transfer_requests.source_of_funds` | New column, deliberately **nullable** — a nullable enum ADD is safe against a table that already holds rows. |
| New enum values (`BackOfficeReviewStatus.SETTLED`, `ReviewEventType.SETTLED`, `AttachmentCategory.TELEGRAPHIC_TRANSFER_SWIFT`, `TelegraphicTransferDocumentType.SWIFT_MESSAGE`, `SourceOfFunds.*`, new `AuditAction`s, `SystemPermission.INDIVIDUALS_*`) | `EnumCheckConstraintReconciler` rebuilds each column's CHECK at boot, widen-only (enum ∪ values already on disk), before the permission seed. **No hand-written ALTER — this repo is the exception to the global rule.** |
| The two new permission **rows** | Seeded on boot by `AppConfig.setUpPermissions`. |
| **The three retired feature flags** | Deleted on boot by `ClientFeatureService.retireLegacyFeatureFlags`, after the matrix seed. One-time and idempotent. Capture their values first — §0. |

Deploy and start the build. **Confirm in the boot log:**

- `Started OnlineBankingApplication`
- `Enum CHECK reconciler: rebuilt N enum constraint(s)`, with no `reconcile skipped` WARN on `permissions`
- `Client features: seeded N missing cell(s) from their declared defaults` — expect **30** on first boot
  (15 features × 2 client types), **0** on every boot after
- `Retired legacy feature flags: removed N SystemSetting row(s) …` — **on the migrating boot only.** N is however
  many of the three rows existed; 0 rows and no line at all is also correct if none were ever created here.
- no `permissions_name_check` violation

---

## 3. POST-BOOT SQL — `docs/db/individual-banking.sql`

Run against the **online-banking** database once the build is up. Idempotent; the script documents each step.

> ⛔ **Run STEPS 1, 5 and 6 ONLY. Do NOT run STEPS 2, 3 or 4 in this deploy.**
>
> STEPS 2–3 are the individual-banking on-switch. The app seeds the permission *rows* itself, but
> **`AppConfig.setUpRoles` inserts a seeded role once and never touches it again** — deliberately, so that a
> permission set an operator edited at runtime survives restarts. On any environment where the roles already
> exist (i.e. everything except a brand-new database), `INDIVIDUALS_VIEW` / `INDIVIDUALS_MANAGE` therefore reach
> **nobody but `ROLE_ADMIN`**, and the feature is dark by simply leaving them alone.
>
> This is not an oversight to be tidied up by whoever runs the SQL: **the Individuals menu being invisible to
> every back-office user is the intended outcome of this deploy.** They move to §6 when the business is ready.

| Step | What it does | This deploy |
|---|---|---|
| **1** | Sanity check — the two permission rows exist. Expect 2. If 0, the new build has not booted yet. | ✅ run |
| **2** | Grants `INDIVIDUALS_VIEW` to the roles holding `CORPORATE_ACCOUNTS_VIEW`. | ⛔ **skip — §6** |
| **3** | Grants `INDIVIDUALS_MANAGE` to the roles holding `CORPORATE_DETAILS_MANAGE`. | ⛔ **skip — §6** |
| **4** | Verify the grants. | ⛔ **skip — §6** |
| **5** | **Two partial unique indexes on `client_feature_settings`.** JPA cannot express them and they are not optional — see §4. | ✅ **run, before scaling out** |
| **6** | Verify the feature matrix seeded itself: one row per feature per client type. | ✅ run |

STEP 5 is the one that genuinely cannot wait: the feature matrix **is** live on deploy, and the indexes protect
it from a duplicate cell that would make a toggle silently ineffective (§4). It is unrelated to the individual
permissions and safe to run while the feature stays dark.

---

## 4. The feature matrix — what ops must know

The matrix is **live on deploy with no flag**, and it now gates **every** client-facing capability — the everyday
transfer rails included, so it doubles as a per-client-type kill switch for a misbehaving rail. It is seeded to
preserve today's behaviour: **every capability a corporate has today stays on**, and the three features that were
dark stay dark. Individuals are seeded conservatively.

| Feature | Corporate | Individual | Grantable per client? |
|---|---|---|---|
| Batch payments | on | **off** | no |
| Service requests (cash instructions) | on | **off** | yes |
| Cash request batches | on | **off** | yes |
| Telegraphic transfers | **off** | **off** | yes |
| ZIPIT transfers | **off** | **off** | yes |
| RTGS transfers | on | on | yes |
| Internal transfers | on | on | yes |
| Own account transfers | on | on | yes |
| Wallet transfers | on | on | yes |
| Standing orders | on | on | no |
| Airtime | on | on | no |
| ZIMRA customs duty | **off** | **off** | yes |
| ZIMRA domestic tax | **off** | **off** | yes |
| Beneficiaries | on | on | yes |
| Multi-profile access | **off** | **off** | no |

**15 features × 2 client types = 30 seeded cells.** Three of them read differently from the old table above
because they moved here from the retired standalone flags (§0), and they keep the dark seed those flags gave
them:

- **Telegraphic transfers seed OFF for corporates too.** Its intended live audience is corporate-only, but ops
  sets that on the Client Features screen **after** the migration, when International Banking are ready — not
  as a side effect of this deploy.
- **ZIPIT and multi-profile access seed OFF but are then set from their old flag** by the boot migration, so the
  table above is the *seed*, not necessarily what you will see. **Production has multi-profile ON**, so its two
  cells come up **ON** and the profile switcher never stops working. ZIPIT is off in production and stays off.
  No manual re-enable step — but confirm it in §5 rather than assuming.
- **Airtime and the two ZIMRA products** were one "utility payments" feature and are now three switches.
  **Airtime keeps the ON/ON seed** — it is live and splitting a live capability must not withdraw it.
  **Both ZIMRA products seed OFF for both types**, matching the fact that ZIMRA is not live: the client flows
  are unreleased, and the only thing keeping them out of reach today is that no client has ZIMRA-registered tax
  accounts. That is an incidental gate — a single back-office account registration would otherwise expose an
  unproven payment rail. Ops enables ZIMRA on this screen at go-live, exactly like telegraphic transfers, and
  sets domestic tax corporate-only at that point (individuals file customs, not domestic tax).

Beneficiaries is in the matrix but honours the switch **asymmetrically, on purpose**: the standalone
Beneficiaries page refuses when it is off, while the mid-transfer "save beneficiary" tick is silently skipped —
so switching it off never aborts a payment that was otherwise fine.

> ⚠️ **STEP 5's partial indexes are not housekeeping.** `seedMissingCells()` is a check-then-insert that runs on
> **every** node at **every** boot. Two nodes starting together can each insert the same cell. A duplicate is
> corrosive rather than loud: the update path writes whichever row it finds first while resolution may read the
> other, so **a toggle appears to save and silently does nothing.** Partial indexes are required because NULLs
> are distinct in Postgres — a plain `UNIQUE(feature, participant_type, participant_id)` would not stop
> duplicate type rules.
>
> If either index fails to create, duplicates already exist. The script carries the query to find them.

Switching a feature off hides it from the client's menu **and** refuses a request sent directly at the API.
Standing orders a client already has **keep running** when the feature goes off — only new ones are blocked, so
cancel or pause existing orders if they must stop. Every toggle is recorded in the audit trail.

---

## 5. Post-deploy smoke

The 1272 automated tests cover the logic. Smoke targets what they cannot: the real DB, the real ALTERs, live
BankersRealm/Veengu, rendered UI, and multi-node behaviour. **QA as the least-privileged role that should have
access** — `ROLE_ADMIN` bypasses the permission you are trying to test.

**P0 — Deploy gate**
- [ ] App boots; enum reconciler logged its rebuild with no `reconcile skipped` on `permissions`.
- [ ] Feature matrix seeded **30** cells; STEP 6 shows one row per feature per client type, and corporates on for
      everything except the three that ship dark (telegraphic, ZIPIT, multi-profile).
- [ ] **The three retired flags are gone from Admin → System Settings**, which now lists only `AUDIT_ENABLED` and
      the config blobs. `AUDIT_ENABLED` itself is unchanged from the value recorded in §0.
- [ ] **Telegraphic transfers are still dark** — Client Features shows the toggle off for both client types, no TT
      entry in the client sidebar, and `/transfer/telegraphic` redirects home with a message.
- [ ] **ZIPIT and multi-profile access match §0's capture.** Client Features must show multi-profile **ON** for
      corporates in production. Sign in as a user with access to more than one company and confirm the **profile
      switcher is still in the topbar and still switches** — this is the one live client-facing capability the
      migration touches, and the migration cannot be re-run once the flag row is gone.
- [ ] **Static assets are being served hash-stamped** (§0). View Source on any client page: script and stylesheet
      URLs must carry a hash. A bare `/js/controllers/utils/helper.js` means every returning client will run
      last release's cached JavaScript against this release's pages.
- [ ] Existing corporate clients are unchanged: sidebar, transfers, batches, service requests all as before.
- [ ] No cleartext 2FA token in the logs.

**P0 — Dark gate: individual banking must be unreachable**

Sign in as a **System Support** user (not `ROLE_ADMIN` — admin bypasses the permission and will see the feature):
- [ ] **No Individuals entry** in the back-office navigation.
- [ ] `/back-office/clients/individuals` returns **403**, not a rendered page.
- [ ] `POST /api/back-office/individual` returns **403** — the onboarding endpoint is closed.
- [ ] `SELECT count(*) FROM role_permissions rp JOIN permissions p ON p.id = rp.permissions_id
      WHERE p.name IN ('INDIVIDUALS_VIEW','INDIVIDUALS_MANAGE');` returns **0**. If it does not, §3 STEPS 2–3
      were run by mistake — the feature is live and the clean rollback window (§7) has closed.

> If any of these fails, stop and treat it as an unplanned go-live: work §6's checklist before anyone onboards a
> client, because the guards and the audit trail have not been smoke-tested in this environment.

**P1 — Individual banking:** deferred with the feature. The full checklist lives in **§6** and runs at go-live,
not in this window.

**P2 — Money path (regression — unchanged from 1.1.9, but this is the blast radius)**
- [ ] One real internal transfer and one real RTGS transfer settle COMPLETED.
- [ ] An internal batch with bulk debit settles as it did in 1.1.9.
- [ ] **A wallet-sourced batch paying bank accounts now goes through** — this is the fix; confirm every
      beneficiary is paid, including a multi-source batch and a back-office upload.
- [ ] If ZIPIT is live: one real ZIPIT send, and **confirm the reference on the transfer is the same one the
      switch recorded** (§8 ordering).
- [ ] Approvals: SIMPLE / BASIC / EXTENDED / TIERED each still authorise, each audited exactly once.

**P3 — Regression sweep**
- [ ] A customer cannot delete a document the bank attached, and cannot attach a document to another client's
      payment. Back office can still delete its own uploads.
- [ ] Multi-profile switching still works, and a revoked mandate still bites on the next request.
- [ ] Dates render `DD MMM YYYY HH:mm`; toasts appear before reload.
- [ ] At **375px and landscape**: the client-features admin screen reflows to cards with no sideways scroll.

---

## 6. Individual banking go-live — LATER, when the business is ready

Not part of this deploy. No redeploy is needed: it is two `INSERT … SELECT` statements and it takes effect on the
affected users' next sign-in.

> ⚠️ **Going live closes the clean rollback window** (§7). Before running the grants, confirm nobody still wants
> the option of dropping back to 1.1.9.

**Prerequisites**
- [ ] Decide **who** should administer individuals. STEP 3 grants `INDIVIDUALS_MANAGE` to every role holding
      `CORPORATE_DETAILS_MANAGE`, which carries the power to **permanently delete a profile** and to **convert a
      corporate**. Both are irreversible. If that is wider than intended, grant per role from Admin → Roles
      instead of running STEP 3 as written.
- [ ] If you maintain **custom** back-office roles, grant `CORPORATE_BENEFICIARIES_VIEW` and
      `CORPORATE_STANDING_ORDERS_VIEW` alongside `INDIVIDUALS_VIEW`. Back office reaches an individual's
      beneficiaries and standing orders through the same screens as a corporate's, and those tables are served
      by APIs gated on the corporate permissions. Every **seeded** role that gets `INDIVIDUALS_VIEW` already
      holds both, so nothing breaks out of the box — a custom `INDIVIDUALS_VIEW`-only role renders those two
      pages with a table that 403s.
- [ ] Confirm the individual feature defaults in §4 are what the business wants. They are seeded, not fixed —
      change them from Admin → Client Features before onboarding anyone, not after.
- [ ] ⚠️ **Turn `Multi-profile access` ON for INDIVIDUAL, or the headline feature is invisible.** "Give an
      individual access to the companies they also bank with" renders behind a server-side gate resolved on the
      **individual being managed**, so with the individual cell off the **Profile Access card never appears** on
      their profile page — no error, no empty state, just a missing card that reads as a build problem. The
      production migration turns multi-profile on for **corporates** (it was on); the individual cell is only
      set here. Multi-profile is type-level, so this is a matrix toggle, not a per-client exception.

**Run**
- [ ] `docs/db/individual-banking.sql` **STEPS 2, 3 and 4** (2 and 3 grant; 4 verifies).

**Smoke — QA as the least-privileged role that should have access, never `ROLE_ADMIN`**
- [ ] A System Support user sees **Individuals**, opens the list, and onboards one: profile and login created
      together, welcome email with the set-password link arrives.
- [ ] Username rules on the form match what the server enforces — a 4-character name is refused **on the form**,
      not after the profile has been created; a name already taken is flagged as you finish typing.
- [ ] The individual's own login works end to end: balances, statement, a real transfer, a beneficiary, a
      standing order. Batch payments and cash requests are **absent** (seeded off for individuals).
- [ ] Back office opens the individual's Accounts, Details, **Beneficiaries**, **Standing Orders** and the audit
      trail link — none of them 403s.
- [ ] **Negative RBAC:** a user without `INDIVIDUALS_VIEW` gets 403 on the pages and the API; a user with VIEW
      but not `INDIVIDUALS_MANAGE` cannot onboard, convert or delete.
- [ ] Onboarding, conversion and deletion each land in the audit trail, with a rejected onboarding recorded too.
- [ ] Conversion and deletion refuse correctly: still-linked accounts, payments in progress, or **any standing
      order that could still collect** — each with its own message naming what to tidy up first.
- [ ] At **375px and landscape**: the individual screens reflow to cards with no sideways scroll.

> ⛔ **Tell support that "Deactivate Client" does not sign anyone out.** `Participant.active` is enforced
> nowhere — not at login, not on session revalidation, not on the money path. **Deactivating the login user is
> what actually stops someone.** See §9.

**To withdraw the feature after go-live:** revoke the two permissions from the roles. Individual logins that
already exist keep working — there is no client-side kill switch for the profile itself, only the per-feature
matrix.

---

## 6a. UAT only — carried-over telegraphic transfer reviews

Not applicable to production while TT is dark: there are no TT reviews there. **In UAT, where International
Banking have approved real test transfers, run `docs/db/telegraphic-transfer-settled-migration.sql`.**

`BackOfficeReviewStatus.APPROVED` changed meaning: it used to be terminal (approving marked the transaction
COMPLETED), and now means "authorised, awaiting settlement". Every review left at APPROVED therefore reappears
in the queue as unfinished work — and 1.2.0 lets an APPROVED review be **rejected**, so one click would flip an
already-COMPLETED transfer to REJECTED and email the customer that it was not approved. The script counts the
affected rows, moves only those whose transaction is already COMPLETED to SETTLED, and leaves genuine in-flight
work alone.

---

## 7. Rollback

**Redeploy 1.1.9.** No DB rollback is needed **for the schema** — but one DB step IS required first, below.

✅ **Because individual banking stays dark, the *schema* side of this rollback is clean.** Nothing writes a new
permission grant, no individual profile can be created, and the new audit actions all belong to features nobody
can reach. The rows below are what would close the window **later**, at §6 go-live.

> ⛔ **NOT clean: the three retired feature flags are DELETED, and 1.1.9 cannot re-create them.**
> `retireLegacyFeatureFlags` issues a real `DELETE` (`SystemSetting` has `@Where` but **no `@SQLDelete`**, so it
> is not a soft delete), and 1.1.9 reads each key with `.orElse(false)`. Roll back without restoring them and
> ZIPIT, telegraphic transfers and multi-profile access are **silently dark on 1.1.9, with no row on the System
> Settings screen to switch back on**. Harmless where all three were already off — which is production — but
> it must be a checked step, not an assumption.
>
> **Before 1.1.9 restarts:**
> 1. Re-run `docs/db/zipit-enabled-setting.sql` and `docs/db/telegraphic-transfer-enabled-setting.sql`.
>    Both are idempotent and insert the row **disabled**.
> 2. ⚠️ **`docs/db/multi-profile-access.sql` will NOT do it** — its INSERT is commented out (§4.5 of that file,
>    which only *documents* the statement). Insert `MULTI_PROFILE_ACCESS_ENABLED` by hand, or uncomment and run
>    that block.
> 3. `UPDATE` each row back to the value §0 captured. Without §0's capture there is no record of what it was.
>
> 🪤 **Do not run those three scripts on the way FORWARD.** Re-inserting `TELEGRAPHIC_TRANSFER_ENABLED` re-arms
> the one-time `forceTypeRuleOff` migration, which flips a deliberately-enabled telegraphic cell back OFF on the
> next boot — a feature ops just turned on, silently turning itself off.

| Item | Reversible? |
|---|---|
| **The three retired `system_settings` rows** | ❌ **deleted on boot, never re-created by 1.1.9.** See the box above — restore before 1.1.9 starts. |
| New tables (`client_feature_settings`, `number_sequences`) | ✅ additive; 1.1.9 ignores them |
| New nullable column (`telegraphic_transfer_requests.source_of_funds`) | ✅ additive |
| Enum CHECKs rebuilt by the reconciler | ✅ widen-only + `NOT VALID` — a wider constraint cannot reject 1.1.9's writes |
| **The two new permission rows, once granted to a role** (§3) | ❌ **Blocks rollback.** `Permission.name` is a string enum and 1.1.9's `SystemPermission` has no `INDIVIDUALS_*`. A role carrying one throws on read — and roles load eagerly at login. **To roll back, first delete the two `role_permissions` grants and the two `permissions` rows.** |
| **New `AuditAction` values written to `audit_logs`** | ❌ 1.1.9 cannot read those rows; the audit screen fails on them. The records themselves are not lost — but they are unreadable until 1.2.0 is back. |
| **An individual profile that has been onboarded** | ❌ in practice. `ParticipantType.INDIVIDUAL` exists in 1.1.9, so nothing throws, but 1.1.9 has no individual screens: the profile and its login exist with no way to administer them. |
| **A telegraphic transfer settled under 1.2.0** (UAT only) | ❌ `SETTLED` is not in 1.1.9's enum. Cannot happen while TT is dark. |

**This is why the grants are held back.** The rollback window stays open for as long as individual banking is
dark; it closes at §6, and in practice the moment the first individual is onboarded.

**One thing that is live and cannot be undone by redeploying:** a client feature an operator switches **off**
from the new admin screen stays off — 1.1.9 has no matrix and simply ignores the table, so the capability comes
back on rollback, then goes off again on re-deploy. Note any toggles made before a rollback.

---

## 8. Release steps (legacy `-RELEASE` flow)

1. Cut `release/1.2.0` from `develop`; bump the pom `1.2.0-SNAPSHOT` → **`1.2.0-RELEASE`** (never bare `1.2.0`);
   rename CHANGELOG `[Unreleased]` → `[1.2.0] - YYYY-MM-DD` with a fresh `[Unreleased]` above and the compare
   links updated. Commit `pom.xml` + `CHANGELOG.md` with headline `1.2.0-RELEASE`. **Do NOT merge to `main`
   yet** — exercise on the release branch first (RC validation = §5).
2. **If ZIPIT is live in the target environment, release zimswitch-integration first** (the reference-alignment
   change), then online-banking. Deploying online-banking first can leave in-flight sends carrying a reference
   the switch does not echo back as reconciliation expects.
3. On sign-off: merge `release/1.2.0` → `main`, tag bare **`1.2.0`** on the merge commit, push.
4. Merge `main` back into `develop`; hand-bump the `develop` pom to **`1.2.1-SNAPSHOT`** (or a deliberate minor).

---

## 9. Top risks for the release owner

1. **Someone runs `individual-banking.sql` straight through.** The file reads as one procedure and its own
   comments urge you to run the grants; this deploy wants **STEPS 1, 5 and 6 only**. Doing all six turns
   individual banking on for every System Support user and closes the clean rollback window (§7) — with no
   error to signal it. **Say this explicitly to whoever runs the SQL**, and verify with the P0 dark gate (§5).
2. **STEP 5's partial indexes, and single-instance boot order** (§0, §4). This is the one thing in §3 that
   genuinely cannot wait, and it is easy to skip alongside the deferred steps. Miss it and a feature toggle can
   silently do nothing — the worst kind of failure for a switch whose whole job is withdrawing a capability.
3. **At §6 go-live: deleting an individual and converting a corporate are irreversible**, and both sit one
   click behind `INDIVIDUALS_MANAGE`, which STEP 3 grants to every role holding `CORPORATE_DETAILS_MANAGE`.
   The guards refuse a profile with accounts, payments in progress or live standing orders, but nothing refuses
   a deliberate deletion of a quiet profile. Decide the grant list before running STEP 3, not after.
4. **ZIPIT reference alignment spans two services** (§0, §8) and was not QA'd end to end against the live
   switch. Only bites where ZIPIT is live.
5. **The wallet-sourced batch fix is on the money path and live on deploy** — no flag stands between a client
   and it. Drive one yourself before telling clients it works.
6. **`Participant.active` is enforced nowhere.** "Deactivate Client" sets a flag and nothing reads it — not
   login, not session revalidation, not the money path. It ships on the individual profile page in this
   release. **Deactivating the login user is what actually stops someone.** Do not let support believe
   otherwise, and do not word the UI as if it signs them out.
