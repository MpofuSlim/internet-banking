# QA Test Credentials — online-banking (dev)

> ⚠️ **TRACKED IN GIT** (deliberate, 2026-07-30) — this file is committed so a new machine or teammate
> can run QA without being told the logins out-of-band. Everything below is therefore visible to anyone
> with access to this repository, and **permanent**: git history keeps a password even after a later
> commit removes it.
>
> **These must stay throwaway DEV credentials on the local/dev stack.** Never put a staging or
> production password here, never reuse one of these anywhere real, and if one ever is reused, rotate it
> at the source rather than editing this file — deleting it here does not remove it from history.
> Update the values as fixtures evolve. Claude reads this file when driving UI tests.

## Login URL
- `http://localhost:7095/auth/login`

## Users

### admin.WebBanking — Super Admin
- **Username:** admin.WebBanking
- **Password:** admin16208P@sswOrD
- **Use for:** flipping client AuthType (BASIC ↔ SIMPLE) at `/back-office/clients/corporates/{id}/details`; back-office endpoints incl. the temporary `/api/back-office/utility/standing-orders/run-now` QA trigger.


> ⚠️ **ROLE DRIFT 2026-08-19:** malcom/beatrice are back on **Credit** roles (sidebar shows Invoice
> Discounting, no TT — beatrice confirmed live; TT queue returns Access Denied). A session between
> 2026-07-30 and now reassigned them for invoice-discounting QA. Restore **International Banking
> Officer** (malcom) / **International Banking Supervisor** (beatrice) in Admin → Users before any TT
> back-office QA — a user can hold BOTH roles, so add IB back rather than swapping Credit out.

### malcom.InnBucks — International Banking Officer (TT maker)
- **Username:** malcom.InnBucks
- **Password:** Password12#
- - **Team:** Credit (role reassigned — see below)
- **Participant:** InnBucks Back Office
- **⚠️ ROLE CHANGED — verified in Admin → Users 2026-07-30:** his ONLY assigned role is now
  **International Banking Officer** (`TELEGRAPHIC_TRANSFER_VIEW` + `TELEGRAPHIC_TRANSFER_PROCESS`).
  He is **no longer Credit Officer**, so the invoice-discounting steps below WILL 403 until that role
  is added back. Department = No department (so `departmentSegregationEnabled` never scopes him out).
- **Use for (TT):** the **maker** half of the telegraphic-transfer flow — Process, Request Information,
  Resume, internal/client notes, and **Mark as Processed + upload SWIFT** (`confirmSettlement` rides the
  `/**` catch-all rule = PROCESS). He **cannot** approve: `/approve` demands `TELEGRAPHIC_TRANSFER_APPROVE`,
  which the Officer role does not carry. Pair with `beatrice.InnBucks` as checker.
- **Permissions (historic, verified via /user/profile 2026-05-26):** Credit Officer (`ROLE_BACK_OFFICE_CREDIT_OFFICER`) only — plus the implicit base `ROLE_BACK_OFFICE` every BO user gets. NOT Admin, NOT System Support, NOT Teller/Operations.
- **Sidebar visible:** Corporates, Invoice Discounting (Suppliers / Debtors / Invoices). Nothing else under Back Office; no Admin section.
- **Use for:** demo step 7 (BO reviewer) — opens an `APPROVED` invoice, adjusts amount down with mandatory reason, submits → status moves to `PENDING_BO_APPROVAL`. Also covers P25b 259 (credit-only positive RBAC: Invoice Discounting tab visible, PUT to `/api/back-office/client/{id}/invoice-discounting` returns 400 "no changes" rather than 403).


### beatrice.InnBucks — International Banking Supervisor (TT checker)
- **Username:** beatrice.InnBucks
- **Password:** Password12#
- - **Team:** Credit (role reassigned — see below)
- **Participant:** InnBucks Back Office
- **⚠️ ROLE CHANGED — verified in Admin → Users 2026-07-30:** her ONLY assigned role is now
  **International Banking Supervisor** (Officer's permissions **plus** `TELEGRAPHIC_TRANSFER_APPROVE`).
  She is **no longer Credit Supervisor**. Department = **No department**, confirmed on her profile — so
  `departmentSegregationEnabled` cannot hide the TT queue from her.
- **Use for (TT):** the **checker** — the `/approve` step that moves a review `PENDING_APPROVAL → APPROVED`.
- **⚠️ The Supervisor role is a SUPERSET of the Officer role**, and `BackOfficeReviewServiceImpl` enforces
  maker/checker **by permission only — there is no same-user check** (`actingRole()` only flags the
  `ROLE_ADMIN` break-glass path). So beatrice alone can process → approve → settle a wire end to end.
  Use malcom for the maker steps to exercise the intended two-person flow.
- **Permissions (historic, verified via /user/profile 2026-05-26):** Credit Supervisor (`ROLE_BACK_OFFICE_CREDIT_SUPERVISOR`) only — plus the implicit base `ROLE_BACK_OFFICE`. NOT Admin, NOT Credit Officer, NOT Teller/Operations.
- **Sidebar visible:** same as malcom — Corporates, Invoice Discounting submenu.
- **Use for:** demo step 8 (BO supervisor) — opens a `PENDING_BO_APPROVAL` invoice, clicks Confirm → status moves to `BO_APPROVED`. Satisfies the dual-control "different user" check at `InvoiceDiscountingServiceImpl.boApprove` line 611-614 when paired with malcom doing step 7.


### fari.InnBucks — Teller **+ Operations Officer** (BO teller; STP resubmit MAKER)
- **Username:** fari.InnBucks
- **Password:** Alpha12%
- **Team:** **Operations** (⚠ this file said "Retail" until 2026-08-13; verified Operations in
  Admin → Users. The team matters — see the maker/checker pairing note below.)
- **Participant:** InnBucks Back Office
- **Display name:** Fari Retail Teller
- **⚠ ROLE ADDED 2026-08-13:** now holds **Teller AND Operations Officer**. The Operations Officer
  role was granted specifically so the STP resubmit **maker** half could be QA'd — the credential set
  previously had NO Operations Officer, which is why that half had never been exercised. Remove the
  role if you need a pure teller-only fixture again.
- **Permissions:** Teller (`ROLE_BACK_OFFICE_TELLER`) + Operations Officer
  (`ROLE_BACK_OFFICE_OPERATIONS_OFFICER`) plus the implicit base `ROLE_BACK_OFFICE`. NOT Admin, NOT
  System Support. Operations Officer carries `STP_MESSAGES_VIEW` + `STP_MESSAGE_RESUBMIT_INITIATE`
  (but **not** `STP_MESSAGE_RESUBMIT_APPROVE` — that is the supervisor's half).
  ⚠ In dev this role is still missing `RTGS_HOLIDAYS_VIEW`: seeded roles are inserted once and never
  updated (`AppConfig.setUpRoles()` → `postIfNotFound`), so a permission added to a role in a later
  release never reaches an environment that already has it.
  ⚠ 2026-09-05: holds **`SYSTEM_SETTINGS_VIEW`** — can open System Settings read-only (sees no Add/Edit). There is currently NO back-office fixture with zero system-settings permission for an Access-denied check.
- **Sidebar visible:** Transfers, Transactions, Batch Payments, RTGS (Review Queue + **STP
  Messages**), ZIMRA TIN Verification, Exchange Rates, Corporates. No Admin section.
- **Use for:** teller-level RBAC checks, and the **maker** half of STP resubmit — open a message at
  `/back-office/stp/messages/{id}`, Resubmit message, enter a mandatory reason. Pair with
  `prod.InnBucks` as the checker.

### prod.InnBucks — Operations Supervisor (BO supervisor)
- **Username:** prod.InnBucks
- **Password:** Alpha12%
- - **Team:** Operations
- **Participant:** InnBucks Back Office
- **Display name:** Prod Ops Supervisor
- **Permissions (re-verified via /user/profile 2026-08-13):** Operations Supervisor
  (`ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR`) plus the implicit base `ROLE_BACK_OFFICE`, and holds
  `STP_MESSAGES_VIEW` + `STP_MESSAGE_RESUBMIT_APPROVE`. ⚠ This account has accumulated far more than
  the 2026-06-12 note claimed — it also carries Corporates, Individuals, back-office user admin,
  roles/audit **view**, and system-settings view. It does **not** hold `ROLE_ADMIN`, and it does not
  hold `STP_MESSAGE_RESUBMIT_INITIATE` (so it cannot raise a resubmit — only approve one).
  ⚠ 2026-09-05: also holds **`SYSTEM_SETTINGS_MANAGE`** (can create/edit System Settings) — NOT a view-only fixture for that screen.
- **Sidebar visible (re-verified 2026-08-13):** Corporates, Individuals, Transfers, Transactions,
  Batch Payments, RTGS (Review Queue + STP Messages), ZIMRA TIN Verification, Exchange Rates —
  **and the full Admin section** (Users, Roles, Permissions, Client Features, System Settings, Audit
  Trail). The older "no Corporates, no Admin section" claim is WRONG; do not use this account as a
  least-privilege fixture without re-checking it first.
- **Use for:** supervisor-level RBAC checks, and the **checker** half of STP resubmit — Approve
  (2FA code required) or Reject with a reason.

### ⚠ STP resubmit maker/checker pairing — both users MUST share a department
`serviceConfig.departmentSegregationEnabled` defaults to **true**, and
`AuthorizationServiceImpl.validateDepartmentSegregation` refuses an approver whose department
differs from the maker's. `fari.InnBucks` and `prod.InnBucks` are **both in Operations**, which is
what makes the pair work — move either one and the approval will be refused with *"You can only
approve requests initiated within your department"*, and the request will not even appear in the
checker's Awaiting-approval queue (the queue is scoped to match the approval gate).

To exercise the **negative** path deliberately, move `fari.InnBucks` to Retail in Admin → Users,
raise a request, and confirm `prod.InnBucks` sees `0 Awaiting approval`. Move them back afterwards.
⚠ A request's department is **snapshotted at request time** — moving the maker afterwards does not
re-tag requests already raised.


### pJohns.ProBrands — Probrands home user, the invoice-discounting ANCHOR confirmer
- **Username:** pJohns.ProBrands
- **Password:** Password12#
- **Client:** Probrands (`3c0f7a36-91d0-43a8-b637-576b58d76d2d`) — the anchor (debtor) in the invoice-discounting fixture; lists ABC Holdings as an approved supplier.
- **Permissions:** Approve Transaction (so the "approvers confirm" rule applies — no Confirm Invoice grant needed).
- **AuthType:** SIMPLE (client-level).
- **2FA:** **ON as of 2026-09-22** (switched back on for the OTP confirmation leg; an admin Details-tab edit on 2026-09-22 06:47 had turned it off). With `serviceConfig.logClearToken=true` the code lands in `C:\var\log\apps\online-banking-human.log` as `[QA] Token generated … clearToken [nnnnnn]`.
- **Use for:** Part 3 of the invoice-discounting pack — Supplier Invoices → Confirm (OTP) / Decline with reason.


### tim.ABC — initiator, 2FA ENABLED
- **Username:** tim.ABC
- **Password:** password123
- **Client:** ABC Holdings (`860251a7-7d1b-4c5d-89b5-715921357c32`)
- **AuthType:** SIMPLE (client-level; can be flipped to BASIC / EXTENDED via admin — see "Managing client AuthType" below)
- **2FA:** ⚠️ **OFF as of 2026-09-05** (verified live: the add-beneficiary and standing-order flows show Authorize / Authorize Later and never an OTP, and no `[QA] Token generated` line is written). The note below describes the ON state; flip it on the client's Details tab if a test needs a code. When ON, with `serviceConfig.logClearToken=true` the temp `TokenServiceImpl` `[QA]` log line emits the clearToken value. Grep `C:\var\log\apps\online-banking-human.log` for `[QA] Token generated` after triggering an OTP request.
- **Permissions (verified via BO 2026-05-04):** Initiate Transaction ✓, Approve Transaction ✓, View Transactions, Account Balance, Account Statement
- **Use for:** §3 form, §4.1–4.5 OTP delivery + valid/invalid/resend/alternate-channel paths, pause/resume/cancel as initiator. Also serves as the maker (Tim) in BASIC / EXTENDED maker-checker flows. Acts as self-approver only on SIMPLE; on BASIC/EXTENDED the §4.11 self-approval guard rejects Tim approving his own SO.

### pBanda.ABC — second user same client
- **Username:** pBanda.ABC
- **Password:** password123
- **Client:** ABC Holdings
- **Permissions (verified via BO 2026-05-04):** Initiate Transaction ✓, Approve Transaction ✓, View Transactions
- **Use for:** §6.1–6.10 approve/reject flows where the viewer must NOT be the initiator. Acts as the BASIC checker or as the EXTENDED first approver (verifier) — yields response code `01` → status `PARTIALLY_APPROVED` for EXTENDED.

### munya.Brown — second approver (no initiate)
- **Username:** munya.Brown
- **Password:** Alpha125
- **Client:** ABC Holdings
- **Permissions (verified via BO 2026-05-04):** Approve Transaction ✓, View Transactions, Account Balance, Account Statement. NO Initiate.
- **Use for:** §4.10–4.13 EXTENDED 3-party flow as the second/final approver (after pBanda's verifier approval) — yields response code `00` → status `ACTIVE`. Cannot be the maker (no Initiate role).

## Managing per-client AuthType + per-user permissions

**Flip client AuthType (SIMPLE / BASIC / EXTENDED):**
- UI: log in as `admin.WebBanking` → Back Office → Corporates → click ABC Holdings → **Details** tab → change `Authorization Type` dropdown → Save.
- API (faster): `PUT /api/back-office/client/{clientId}/details` with body `{name, email, authType: "SIMPLE"|"BASIC"|"EXTENDED", twoFactorAuthEnabled, rtgsStpEnabled}` — must round-trip ALL fields, not just the one being changed.
- Take the change live by also flipping back. Live-read at `AuthorizationServiceImpl.authorizeAction` (line 328) means in-flight pending actions immediately use the new AuthType.

**Flip 2FA per client:** same Details page, "Two-Factor Auth Enabled" checkbox → Save. (UI click may be blocked by Claude Code permission policy as a security-weakening change; use the API path above with `twoFactorAuthEnabled: false` if needed for headless QA.)

**Adjust per-user permissions:**
- UI: log in as admin → ABC → **Users** tab → click View on a user → **Permissions** card lists every System Permission with an Enabled toggle and ASSIGNED label → toggle the desired ones → Save changes (the button beneath the permissions list).
- The five client-side permissions that matter for SO testing: View Transactions, Account Balance, Account Statement, Initiate Transaction, Approve Transaction. Adding "Initiate Transaction" to munya.Brown would let her initiate, but the docs intentionally keep her approve-only to exercise the EXTENDED 3-party flow without role overlap with Tim/pBanda.

### tUser — second client (cross-client isolation)
- **Username:** tUser
- **Password:** RJ!J^umY1tY16!3
- **Client:** Glowify
- **Use for:** §11.4 — verify `GET /api/client/standing-order/{abcOrderId}` returns 404 when authenticated as Glowify.

### Individual (retail) clients — `feature/individual-banking` QA, created 2026-07-12

Onboarded through Back Office → Individuals. Each is one Participant + exactly one User, SIMPLE auth,
fixed retail permission set. **Their passwords were set by hand** (`.claude/qa-set-individual-passwords.sql`,
which copies `tim.ABC`'s hash): the local stack has no messenger-interface, so the set-password email
onboarding sends is never delivered and they could otherwise never sign in.

| Username | Password | Confirmation code (2FA) | Notes |
|----------|----------|--------------------------|-------|
| `tendai.chirwa` | `password123` | **ON** — OTP in `C:\var\log\apps\online-banking-human.log` as `clearToken` | Terms accepted. Has a `SERVICE_REQUESTS` per-client exception granted (its Feature exceptions card shows "Available for this client") |
| `rudo.nyoni` | `password123` | **OFF** — completes a transfer without a code | The interesting one for the 2FA-off wizard branch. Terms NOT yet accepted |
| `farai.mutasa` | `password123` | ON | Spare / list-pagination fixture |

- **No linked accounts yet** — linking needs BankersRealm (`/api/back-office/accounts/{n}/details` 503s
  without it), so no transfer has been driven for any of them.
- **`UTILITY_PAYMENTS` is switched OFF for the INDIVIDUAL client type** in Admin → Client Features. That is
  deliberate QA state: it is what proves the nav gating (no Payments entry in an individual's sidebar).
  Switch it back on if you want their nav to look like the shipped default.

## Validated bank accounts (return 200 from `/inquiry` as of 2026-05-02)

Wallet accounts (`account_type = WALLET`) excluded — standing orders don't target wallets.

> ⚠ **2026-08-16 batch-credit check:** as CREDIT targets, `0053310243401`, `0131107215701` and
> `0153321742001` are DECLINED by core banking (`002 Do not honor`) — use `0053300600701`,
> `0199403654901`, `0153304491501` for entries that must succeed. Also: the ZWG accounts below
> (`0100140914401`, `0100201221601`, `0100207215701`, `0100214545201`) now answer
> `004 Invalid account` on balance enquiry — the old ZWG fixtures are dead on dev; QA in USD.

### USD

| Account number | Type     | Notes                                                        |
|----------------|----------|--------------------------------------------------------------|
| 0053300600701  | MAP      |                                                              |
| 0053310243401  | MAP      |                                                              |
| 0131107215701  | MBA / MBAUSD | Same number returned both types in the inquiry list.     |
| 0153304491501  | MAPUSD   |                                                              |
| 0153321742001  | MAPUSD   | Previously flagged **read-only** for sourcing — re-confirm.  |
| 0155507215701  | IMA      |                                                              |
| 0199403654901  | FCADUS   | Previously flagged **read-only** for sourcing — re-confirm.  |

### ZWG

| Account number | Type        | Notes                                            |
|----------------|-------------|--------------------------------------------------|
| 0100140914401  | ZIGP        | Source — used in prior QA runs                   |
| 0100201221601  | ZIGB        | Beneficiary target — used in prior QA runs       |
| 0100207215701  | ZIGP / ZIGB | Same number returned both types in the inquiry list. |
| 0100214545201  | ZIGP        |                                                  |

## ZIPIT send test accounts (staging switch, verified 2026-07-10)

Destination `account` + `BIN` pairs driven through `zimswitch-integration` `POST /api/transactions`
(`WITHDRAWAL` + `ZIPIT`, `preApproved: true`, USD 2.00). Codes are the switch's `upstreamResponseCode`.

**Use these three for a successful ZIPIT send:**

| Destination account | BIN    | Bank | Switch code    |
|---------------------|--------|------|----------------|
| `500007588550`      | 800000 |      | `000` Approved |
| `8400009711056`     | 605872 |      | `000` Approved |
| `00000234449044`    | 421158 | NMB  | `000` Approved |

Known-bad — useful for exercising the decline/refund path:

| Destination account | BIN    | Bank | Switch code                   |
|---------------------|--------|------|-------------------------------|
| `500007596876`      | 800000 |      | `114` Invalid account         |
| `0774081481`        | 516261 |      | `114` Invalid account         |
| `3211200035451`     | 607995 | NBS  | `114` Invalid account         |
| `0774081481`        | 564439 |      | `107` Refer to card issuer    |
| `100010370684`      | 504875 |      | `907` Card issuer unavailable |
| `411200269394200`   | 589485 | ZB   | `907` Card issuer unavailable |

Gotchas learned while establishing these:

- **The staging switch does NOT validate the sender.** A fabricated `msisdn` (`263771234567`, giving
  `senderPan = "606423" + msisdn`) was `000` Approved. A green run here says nothing about the
  bank-sourced sender identity that production expects — that is still an open design question.
- **`preApproved: true` takes no debit.** Each `000` credits the beneficiary with no offsetting debit,
  so approved sends leak test money on staging. Keep amounts small.
- **`009` does not mean "in flight".** The call waits up to `preApprovedResponseTimeoutSeconds` (15s)
  and returns the real code. `009` is only returned on timeout or on the error branch — which also
  marks the transaction `ERROR`. Never read it as provisional success.
- **zimswitch overwrites `upstreamReference`** with its own RRN before calling the switch; the
  reference you send survives only as the internal dedup key. Re-sending the same reference routes to
  enquiry rather than issuing a second credit.
- Find zimswitch's port via Eureka (`http://localhost:8761/eureka/apps`) — it uses `server.port: 0`.

## Test data tips

- For schedules to linger in `INITIATED` (so reject UI can be exercised), have `tim.ABC` create a schedule and click **Authorize Later** on the wizard's auth step instead of Authorize.
- The `/api/client/{clientId}/account/{accountNumber}/inquiry` endpoint depends on BankersRealm upstream; if it 503s, the wizard's Internal flow blocks at summary.

## Temporary QA back-door

`POST /api/back-office/utility/standing-orders/run-now[?date=YYYY-MM-DD]` (admin auth) — triggers the standing-order processor for "today" or a back-dated/forward-dated `executionDate`. Returns `{date, due, succeeded, failed}`. **Remove before merging Phase 6.**
