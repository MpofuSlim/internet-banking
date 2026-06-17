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

## Not built yet

- Repayment lifecycle (MATURED / OVERDUE / COMPLETED + debtor overdue notification)
- S3 storage backend for attachments (filesystem = single-node; Phase D before multi-instance prod)
- BR mapping codes (purpose / business line / credit officer) — sample values in config until the BR team provides real ones
