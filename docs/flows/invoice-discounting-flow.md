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
SUBMITTED   → ERROR                            (after max attempts, or an unknown outcome)
ERROR       → SUBMITTED                        (back-office retry — ERROR is RECOVERABLE)

Terminal: REJECTED, CANCELLED, COMPLETED, ERROR — terminal-status invoice numbers can be
reused (resubmit flow). MATURED / OVERDUE / COMPLETED transitions are phase 2 (repayment
lifecycle — not yet driven by anything).
```

## Limits — two different things

- **Supplier limit** (`InvoiceDiscountingFacility.supplierLimit`) — the real overdraft facility.
  Saving it on the Invoice Discounting tab is **BR-first**: `p_AddRDLimitClients` runs in
  BankersRealm BEFORE the local save; a BR failure (or missing BR Client ID) rejects the
  whole save. The returned `LimitID`/`RefNo` persist on the facility so later changes
  amend the same facility (`NewRecord=2`). Enforced again at invoice initiate (outstanding +
  new amount ≤ limit) and re-validated at BO confirm.
- **Debtor limit** (`InvoiceDiscountingFacility.debtorLimit`) — internal risk cap on the bank's total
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
snapshotted to `idc_invoices.recourse_terms` — the binding version, shown on client + BO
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

See `docs/guides/scheduled-jobs.md` §10. Every ~5 min (**24/7** — nights, weekends and public
holidays included, per credit's UAT answer to I7 "anytime upon approval") the job sends ONE
request per eligible invoice through the existing `BankersRealmClient.postTransaction`
envelope (`LOAN`/`DISBURSEMENT` + `INVOICE_DISCOUNTING_DETAILS`). bankers-realm-integration
runs the chain server-side: `p_AddEditRDApplication` (amount = min(approvedAmount, amount))
→ `p_ReceivableSanction` → internal transfer loan-account → settlement account. OD expiry =
invoice due date. Retries resume at the first incomplete BR stage via persisted ids
(`bankApplicationId`/`loanAccount`/`disbursementStage`); `invoiceDisbursementMaxAttempts`
(default 5) then `ERROR`. Success → `DISBURSED` + initiator email restating recourse
liability.

### When it fails

`ERROR` is **not a dead end** — it is the back office's work queue. Two shapes reach it, and
they are told apart by a real column, `disbursementOutcomeUnknown`, never by message text:

| Shape | `disbursementOutcomeUnknown` | Meaning | Retry needs |
|---|---|---|---|
| Attempt cap spent | `false` | BR answered and said no — it is the authority that no funds moved | a reason |
| Parked | `true` | BR gave NO answer; the transfer may already have paid the supplier | a reason **and** the officer's attestation that they checked BR |

On either terminal outcome the credit team is emailed (`invoiceReviewNotificationRecipients`,
deep link off `serviceConfig.appBaseUrl`) and the invoice appears on the **Needs Attention**
tab. Intermediate retryable attempts are deliberately silent — the job retries on its own and
an inbox of "attempt 2 of 5 failed" is an inbox nobody reads on the day the terminal one lands.

### Retry (back office)

`POST /api/back-office/invoice-discounting/{id}/retry-disbursement` — gated on
`INVOICE_DISCOUNTING_PROCESS`. **Not maker-checker:** the invoice was already dual-controlled
twice (client approvers, then bank reviewer ≠ bank approver), and a retry re-drives that same
authorised payment rather than authorising a new one.

Resets to `SUBMITTED` with `disbursementAttempts = 0`, clears `disbursementOutcomeUnknown`, and
writes `"Retry requested by <name>: <reason>"` into `responseDescription`. ⚠️ That last part is
load-bearing: `processDisbursement` reads `SUBMITTED` + a BLANK `responseDescription` as an
attempt that died mid-call and re-parks it instantly — a retry that leaves it blank looks, to
the very next poll, exactly like the failure it was meant to undo. The reference is NOT rotated.

## Review timeline

Every bank-side step appends to the invoice's `BackOfficeReview` row (`ReviewResourceType.
INVOICE_DISCOUNTING`), opened when the client's final approver signs off. Read at
`GET /api/back-office/invoice-discounting/{id}/review`; rendered on the details page. Events:
`OPENED`, `PROCESSED`, `APPROVED`, `REJECTED`, `HELD`, `HOLD_RELEASED`, `DISBURSEMENT_FAILED`
(one per attempt), `DISBURSED`, `RETRY_REQUESTED`. All `INTERNAL` — the client pages do not
render it.

⚠️ For an invoice the review row is a **timeline container only**: its own `status` is NOT
authoritative (the Invoice's is), and every event is appended with `recordEvent` rather than by
driving the review state machine. Driving it would run a second maker-checker check over the
same two people this service already checks, and an invoice reviewed before the timeline existed
would then be refused at approval. Timeline writes are wrapped and swallowed — a missing
timeline must never fail the money path.

Invoices raised before the timeline was wired have no review row; the endpoint answers 200 with
an empty body and the page shows the empty state.

## Back-office list, filters and export

Tabs (status) + search + an optional date window compose into ONE null-tolerant query
(`InvoiceRepository.searchBackOffice`). The **Needs Attention** tab is `status=ERROR`, and its
badge is driven by the same predicate as the list it opens (`countByStatus(ERROR)`).

`GET /api/back-office/invoice-discounting/export?from&to[&status&search]` returns the same
result set as CSV. The date window is REQUIRED and capped by
`INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS` (default 31); row cap 50 000 with a `#TRUNCATED`
comment row in the file. Gated on `INVOICE_DISCOUNTING_EXPORT` — supervisor-only, because the
file carries client names and settlement accounts out of the system. Every export is audited.

## Configuration

| Where | Keys |
|---|---|
| SystemSettings (runtime, BO UI) | `INVOICE_DISCOUNTING_MIN_TENOR_DAYS`, `_MAX_INVOICE_AMOUNT`, `_MAX_INVOICE_AGE_DAYS`, `_RECOURSE_TERMS`, `INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS` (default 31). ⚠️ **Pricing is NOT here** — `_DEFAULT_DISCOUNT_RATE` / `_DEFAULT_FEE_RATE` were removed with no fallback; rates are per supplier on `Participant.discountingDiscountRate` / `discountingFeeRate`, set by credit beside the limit. A global default would silently re-price every supplier nobody had priced. Each of these rows can also be DISABLED rather than deleted — `readEnabledValue` treats disabled, missing and blank identically, so turning a limit off is an ops toggle, not a script. |
| online-banking `service-config` | `invoiceReviewNotificationRecipients`/`Cc`, `invoiceDisbursementMaxAttempts`, `invoiceDiscountingLimitCurrency`, `app.job.schedule.invoice-disbursement-delay` (ms between disbursement runs, 24/7 — the old banking-hours cron key `app.job.schedule.invoice-disbursement` is dead and must be removed from config server) |
| bankers-realm-integration `service-config` | `invoiceDiscountingProductId` (OD001), `PurposeCodeId`, `BusinessLineId`, `CreditOfficerId`, `LimitTypeId` (R), `DpDefinitionId` (L), `AppStatusId` (APPL), `EffectiveRate`, `TransferTranCode` (073), `DefaultExpiryYears` |

## Deploy

Run `docs/db/invoice-discounting-export-role-grant.sql` once per environment AFTER the build
has booted once — role seeding creates a missing role complete but NEVER updates one that
already exists, so an environment whose Credit Supervisor role predates the export permission
never receives it and the Export CSV button 403s for exactly the role it was built for.

**Schema.** Invoice discounting owns three `idc_` tables, created by ddl-auto: `idc_invoices`,
`idc_debtor_suppliers` and `idc_facilities` (one row per configured participant; no row = all
off). Per environment: `docs/db/idc-schema-precheck.sql` BEFORE the deploy that introduced them
(read-only; PROD must read 0 — that build migrates no data), `docs/db/idc-schema-indexes.sql`
AFTER the first boot (the three partial unique indexes ddl-auto cannot express), and
`docs/db/idc-schema-drop-legacy.sql` once rollback is off the table (drops the old `invoices` /
`debtor_suppliers` tables and the `participants` discounting columns). Grant the credit roles to
real users post-deploy — only ADMIN can reach the tab otherwise.

⚠️ This branch carries develop, so booting it is **also a multi-profile-access (CR-04) deploy**:
`docs/db/multi-profile-access.sql` **STEP 1 must run BEFORE the app starts**.

## Not built yet

- Repayment lifecycle (MATURED / OVERDUE / COMPLETED + debtor overdue notification)
- S3 storage backend for attachments (filesystem = single-node; Phase D before multi-instance prod)
- BR mapping codes (purpose / business line / credit officer) — sample values in config until the BR team provides real ones
