# Go-Live Runbook — Back-Office ZIMRA Tax

**Finance register the bank's own ZIMRA tax accounts and pay the bank's domestic tax from the back
office**, replacing the bank's corporate login. Ships in the next online-banking release together with
the client ZIMRA wording changes (portal reminder, held-payment sentence). Client ZIMRA is already LIVE,
so the client half is a live-path change.

**Nothing switches on by itself.** No seeded role carries the two new permissions (deliberately — no
seeded role is "finance", and riding along with Teller or Operations would let the front counter debit
the bank's accounts to ZIMRA). Until an admin grants them, only `ROLE_ADMIN` sees the screens.

| Permission | Lets the holder |
|---|---|
| `ZIMRA_TAX_PAY_INITIATE` | register the bank's TIN and tax accounts (self-confirmed with 2FA); capture a bank tax payment |
| `ZIMRA_TAX_PAY_APPROVE` | approve or reject a captured bank tax payment |

Screens: **Payments → ZIMRA Tax Accounts** (`/back-office/zimra/registration`), **Payments → ZIMRA
Domestic Tax** (`/back-office/zimra/domestic`); payments land in **Transactions** (the back-office
Transaction History) and open on the shared detail page `/back-office/transactions/{id}`.

---

## 1. Deploy

- **No deploy SQL.** New enum values (`Action.BANK_TAX_PAYMENT`, the two permissions) are reconciled at
  boot by `EnumCheckConstraintReconciler`; no new columns.
- No config-server change, no feature flag.

## 2. Before granting anyone (per environment)

1. Run `docs/db/bank-tax-readiness-check.sql` (READ-ONLY) and check every `EXPECT`:
   - exactly ONE back-office participant;
   - its `auth_type` is **BASIC, EXTENDED or TIERED — never SIMPLE** (under SIMPLE a maker's capture
     approves itself, so a payment would need no second person);
   - `two_factor_auth_enabled` — with it off, registration and approval run without a one-time code.
2. Fix anything that fails **before** step 3.

## 3. Grant (Admin → Roles)

- Create or pick a finance role for the makers → add `ZIMRA_TAX_PAY_INITIATE`.
- A separate finance role for the checkers → add `ZIMRA_TAX_PAY_APPROVE`.
- **Never both on one person** — the engine refuses a maker approving their own payment, but one person
  holding both is still a control gap. Readiness check §6 lists anyone who does.

## 4. First use (finance, in production)

1. Maker: **Payments → ZIMRA Tax Accounts → Register with ZIMRA** — enter the bank's TIN, look up and
   add each paying account (a 6-character GL may name its posting branch), confirm with the code.
2. **Finance sign in to the ZIMRA portal (website) and select InnBucks as the bank's tax bank.** Until
   they do, ZIMRA refuses the payment (shown with the current generic error).
3. Maker captures a small payment; checker approves; confirm the receipt and the Transaction History row.
4. Re-run the readiness check (§2–§6 now show the registration and the grants).
5. Once finance are paying from the back office, **delete the bank's corporate profile** (business
   decision) — its accounts stay registered to the corporate until then.

## 5. Staging end-to-end (what local QA could NOT prove — it ran against a stub)

- [ ] **Core-banking look-up of a GL account** (6 characters): the stub ASSUMED a GL answers with no
      customer and no branch. Confirm the real answer renders, and that the optional branch posts there.
- [ ] Look-up of a normal bank account (name, currency, type, branch shown).
- [ ] SIGN_UP with the bank's real TIN: accepted; and if obtainable, a decline and an unknown outcome.
- [ ] A real bank tax payment through utility-aggregator → ZIMRA, approved by a second person; receipt
      and approval-needed / rejected emails reach finance (no links in them).
- [ ] A payment before InnBucks is selected on the ZIMRA portal → current generic error, nothing debited.
- [ ] Permissions: a teller sees no Payments menu and is refused both tax pages; a checker cannot register.
- [ ] A held bank tax payment (unknown outcome) follows the existing held-utility path (enquiry job);
      if `feature/held-payment-expiry` is on the same build, it expires as that branch describes.

## 6. Live client smoke test (client ZIMRA is live)

- [ ] A corporate initiator opens **ZIMRA Tax Accounts**: the registered view carries the quiet line
      "InnBucks must be selected as your tax bank on the ZIMRA portal (website)."
- [ ] Updating the registration ends with "Registration saved" + the portal sentence (screen and toast).
- [ ] **ZIMRA Domestic Tax** shows the same quiet line under the TIN; the Summary reads e.g. "USD 2.50"
      (no "$").
- [ ] An existing payment's detail page renders; a held one shows "Your payment is still being
      processed, so there is no need to pay again…" as its Response Description, not an alert.

## 7. Rollback

Revoke the two permissions from every role (screens disappear; in-flight approvals stay queued). A
registration already accepted by ZIMRA is not undone by a rollback — re-register from the corporate if
the back office is withdrawn.
