# Invoice Discounting Flow

Corporate suppliers sell unpaid invoices to the bank for early cash. The supplier is the
borrower: the advance is an overdraft on the supplier's BankersRealm facility, recourse
terms make the supplier liable if the debtor never pays, and the debtor's payment at
maturity is what clears the overdraft.

## Roles

| Role | Does |
|---|---|
| Supplier (corporate client, `invoiceDiscountingSupplierEnabled`) | Submits invoices, accepts recourse terms, receives funds |
| Debtor (corporate participant, `invoiceDiscountingDebtorEnabled`) | Owes the invoice; pays at maturity. Never receives credit |
| Client approvers | Authorize the submission per the corporate's AuthType (SIMPLE/BASIC/EXTENDED), re-accepting recourse terms |
| BO credit team (`BACK_OFFICE_CREDIT_OFFICER` / `_SUPERVISOR`, ADMIN) | Manages limits + BR client IDs on the corporate's Invoice Discounting tab |
| BO reviewer + confirmer (two different users) | Maker-checker on the bank side; reviewer may adjust the amount downward |

## Status lifecycle

```
INITIATED → PARTIALLY_APPROVED → APPROVED → PENDING_BANK_APPROVAL → BANK_APPROVED
                                  (ON_HOLD ⇄ from any BO review state)
BANK_APPROVED → SUBMITTED → DISBURSED            (disbursement job)
SUBMITTED   → ERROR                            (after max attempts)

Terminal: REJECTED, CANCELLED, COMPLETED, ERROR — terminal-status invoice numbers can be
reused (resubmit flow). MATURED / OVERDUE / COMPLETED transitions are phase 2 (repayment
lifecycle — not yet driven by anything).
```

## Limits — two different things

- **Supplier limit** (`Participant.discountingSupplierLimit`) — the real overdraft facility.
  Saving it on the Invoice Discounting tab is **BR-first**: `p_AddRDLimitClients` runs in
  BankersRealm BEFORE the local save; a BR failure (or missing BR Client ID) rejects the
  whole save. The returned `LimitID`/`RefNo` persist on the Participant so later changes
  amend the same facility (`NewRecord=2`). Enforced again at invoice initiate (outstanding +
  new amount ≤ limit) and re-validated at BO confirm.
- **Debtor limit** (`discountingDebtorLimit`) — internal risk cap on the bank's total
  exposure to one debtor across ALL suppliers. App-side only; nothing in BR represents it.

## Submission (client)

4-step wizard (Details / Schedule / Summary / Authorization). Server-side gates at
`InvoiceDiscountingServiceImpl.initiate`, in order: supporting document staged (F1
upload-first atomic flow), recourse terms accepted, supplier enabled, debtor valid +
not self, settlement account owned + currency match, amount > 0, per-invoice cap
(`INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT`), date sanity + max age
(`INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS`) + min tenor, duplicate (status-aware, backed
by partial unique index), supplier limit, debtor limit. Invoice + attachment commit in one
transaction — an invoice can never exist without its document.

**Recourse terms**: wording lives in SystemSetting `INVOICE_DISCOUNTING_RECOURSE_TERMS`
(built-in fallback — never silently absent). Initiator accepts on the Summary step; every
approver re-accepts in the authorization modal; the text the FINAL approver accepted is
snapshotted to `invoices.recourse_terms` — the binding version, shown on client + BO
details.

## Client approval (the company's own approvers)

An invoice is an approvable action like any other: `Action.INVOICE_DISCOUNTING`, queued by
`AuthorizationService.initiateAction` and decided through **`ApprovalDelegator`**
(`processClientApproval` → `ApprovalFlowHooks`). The number of approvers required follows the
participant's `AuthType` — SIMPLE (direct), BASIC (one checker), EXTENDED (verifier then
approver → `PARTIALLY_APPROVED` in between), TIERED (amount-banded).

Three things are load-bearing and easy to get wrong — all three were live defects at some point:

- **Pass the amount.** `initiate` MUST call the amount-aware
  `initiateAction(action, amount, currency)`. An invoice carries a value, so it is not one of the
  amount-less actions; with the no-amount overload a **TIERED** participant cannot resolve a tier
  and *every* invoice is refused on submit and parked in `ERROR`.
- **Go through `ApprovalDelegator`.** It is the ONE place approvals are audited. A hand-rolled
  approve/reject flow leaves no record at all — on the one resource that ends with the bank lending
  money. `Action.INVOICE_DISCOUNTING` is mapped in `audit/ApprovalAuditActions.java`; a build guard
  (`ApprovalAuditActionsTest`) fails if that mapping goes missing.
- **Wire the 2FA delivery arm.** `INVOICE_DISCOUNTING` must appear in the `TokenServiceImpl` switch,
  or a 2FA-enabled approver is issued an OTP that is never sent and the invoice is unapprovable.

**Per-approver 2FA** is enforced on the authorization modal, and every approver re-accepts the
recourse terms (rejection does not carry acceptance, so only the approve path is gated).

## Audit trail

Every state change is published through `AuditEventPublisher` (never the entity/repository
directly). Approve / verify / reject are recorded **centrally in `ApprovalDelegator`** — services
must NOT publish those themselves or they double-record. The service owns the rest:
`INVOICE_DISCOUNTING_INITIATED` (success and the refused-by-the-queue failure), `_CANCELLED`,
`_BANK_REVIEWED`, `_BANK_APPROVED`, `_BANK_REJECTED`, `_HELD`, `_HOLD_RELEASED`, `_DISBURSED`,
`_DISBURSEMENT_FAILED`.

Disbursement runs on a scheduled-job thread where there is no logged-in user for the publisher to
capture, so those records name the client (`participantId`) explicitly — otherwise the one record of
money leaving the bank would belong to nobody. Every failed attempt is recorded, not just the last,
and carries `abandoned` so "we will retry" reads differently from "we have given up".

## Bank review (back office)

Reviewer **Approve** (optional downward `approvedAmount` + reason) → different user
**Confirm** (limits re-validated; reviewer ≠ confirmer enforced). Hold/Release and Reject
(reason required) available per status gates. Confirm sets `BANK_APPROVED` and returns
instantly — no BR call on the click path.

## Disbursement (automatic — InvoiceDisbursementProcessor)

See `docs/guides/scheduled-jobs.md` §10. Every ~5 min (business hours) the job sends ONE
request per eligible invoice through the existing `BankersRealmClient.postTransaction`
envelope (`LOAN`/`DISBURSEMENT` + `INVOICE_DISCOUNTING_DETAILS`). bankers-realm-integration
runs the chain server-side: `p_AddEditRDApplication` (amount = min(approvedAmount, amount))
→ `p_ReceivableSanction` → internal transfer loan-account → settlement account. OD expiry =
invoice due date. Retries resume at the first incomplete BR stage via persisted ids
(`externalReference`/`loanAccount`/`externalStatus`); `invoiceDisbursementMaxAttempts`
(default 5) then `ERROR`. Success → `DISBURSED` + initiator email restating recourse
liability.

## Configuration

| Where | Keys |
|---|---|
| SystemSettings (runtime, BO UI) | `INVOICE_DISCOUNTING_MIN_TENOR_DAYS`, `_DEFAULT_DISCOUNT_RATE`, `_DEFAULT_FEE_RATE`, `_MAX_INVOICE_AMOUNT`, `_MAX_INVOICE_AGE_DAYS`, `_RECOURSE_TERMS` |
| online-banking `service-config` | `invoiceReviewNotificationRecipients`/`Cc`, `invoiceDisbursementMaxAttempts`, `invoiceDiscountingLimitCurrency`, `app.job.schedule.invoice-disbursement` |
| bankers-realm-integration `service-config` | `invoiceDiscountingProductId` (OD001), `PurposeCodeId`, `BusinessLineId`, `CreditOfficerId`, `LimitTypeId` (R), `DpDefinitionId` (L), `AppStatusId` (APPL), `EffectiveRate`, `TransferTranCode` (073), `DefaultExpiryYears` |

## Deploy

Run `docs/db/invoice-discounting-constraints.sql` once per environment BEFORE traffic
(enum CHECK constraints, partial unique indexes, column pre-creates). Grant the credit
roles to real users post-deploy — only ADMIN can reach the tab otherwise.

On a database that predates the BO→BANK status rename, also run
`docs/db/invoice-status-rename-rowfix.sql` (old `BO_APPROVED` / `PENDING_BO_APPROVAL` rows cannot
map to the renamed enum and the back-office list 500s on the first SELECT that touches them).

⚠️ This branch carries develop, so booting it is **also a multi-profile-access (CR-04) deploy**:
`docs/db/multi-profile-access.sql` **STEP 1 must run BEFORE the app starts**.

## Not built yet

- Repayment lifecycle (MATURED / OVERDUE / COMPLETED + debtor overdue notification)
- S3 storage backend for attachments (filesystem = single-node; Phase D before multi-instance prod)
- BR mapping codes (purpose / business line / credit officer) — sample values in config until the BR team provides real ones
