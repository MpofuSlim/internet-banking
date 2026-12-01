# Audit Trail

**Last Updated:** December 2026

A permanent, queryable record of who did what, when, and from where.

## For back office users

**Admin → Audit Trail** (`/admin/audit`) — search by date range, category, action or result, or type
a user, resource id or IP into the search box. Open any record to see the full picture, including
what changed. **Export CSV** takes what you are looking at away as a spreadsheet.

**Dashboard** (`/admin/audit/dashboard`) — today at a glance: sign-ins, failed sign-ins, payments
started, approvals granted, the busiest actions, who is failing to sign in, and how activity spreads
across the day.

Two permissions, deliberately separate:

| Permission | Grants |
|------------|--------|
| `AUDIT_VIEW` | Search and open records on screen |
| `AUDIT_EXPORT` | Take a copy out of the system as CSV |

`AUDIT_VIEW` is held by **Auditor**, **System Support** and **System Support Supervisor**.
**`AUDIT_EXPORT` is held by nobody by default** — assign it from Admin → Roles when someone needs it.

**Searching the audit trail is itself audited.** Whoever searches, opens or exports a record leaves a
record of their own (`AUDIT_LOG_SEARCHED` / `VIEWED` / `EXPORTED`). The people watching everyone else
are not exempt.

### What became of a failed payment's money

Some payments take money before they fail: a transfer between a bank account and a wallet whose second
step fails after the first has taken the money, and an entry of a batch that was debited in one go. Type
the payment's id into the search box and its records read in order — started, approved, failed — and
then one or more of these:

| Record | What it means | What to do |
|--------|---------------|------------|
| `TRANSACTION_REFUND_QUEUED`, result SUCCESS | The system will return the money itself. The refund is waiting to be sent | Nothing. Expect a "completed" or a "failed" for the same payment, normally within a few minutes |
| `TRANSACTION_REFUND_QUEUED`, result FAILURE | The system tried to queue the refund and could not write it down | Read the reason. It says whether something else will queue it, and when the refund is owed by hand |
| `TRANSACTION_REFUND_COMPLETED` | The money was returned. The record carries the bank's or the wallet platform's own reference | Nothing |
| `TRANSACTION_REFUND_FAILED` | The refund ended and the system did not see the money go back | Read the reason. It says whose records to check before refunding by hand |
| `TRANSACTION_REFUND_NOT_AUTOMATIC` | Nothing returns this money without a person | Read the reason. It says what to check before refunding by hand |

When reading them:

- **The reason says "owed" only where the second step is known not to have happened**: the other side
  answered with a code that is listed as meaning so, a back-office officer established it, or the
  second step was never sent. Everywhere else it says whose records to check first — the wallet
  platform's, or the bank's — because a refund made on top of a payment that did arrive pays the
  customer twice.
- **A "failed" never says a refund is owed.** It says what the bank or the wallet platform answered and
  whose records to check, because an earlier attempt may have gone through with its answer lost.
- **The decision is the system's.** Each record carries `decidedBy: system` in its details. It shows a
  user only when that person's own action is what led to it (an approver whose approval sent the
  payment, an officer settling it on Unconfirmed Payments); written by a job, it shows the client and
  no user.
- **A "queued" with nothing after it** means the refund is still waiting (its payment is held, or the
  bank or wallet platform has not been reachable) or that the service stopped while it was being sent.
  The reversal row itself, named in the record as `refundRowId`, says which.
- **The refund's first record can sit a moment BEFORE the payment's "failed".** The refund is arranged
  as the refusal arrives, and the payment's own outcome is saved straight after it.

**Batch entries.** An entry of a batch debited in one go from a bank account — an internal transfer or
a credit to a wallet — that the bank or the wallet platform refuses, or that is turned away before it is
sent, gets one of these records whether batch refunds are switched on or off
(`service-config.bulk-entry-refund-enabled`). Switched off, the record is always "not automatic".

**Not recorded:** a batch entry that ended in an error with no answer at all, and entries of RTGS and
ZIPIT batches. Nothing decides anything about those; they are in the
batch's Failed Payments file, as before. The rare "settled elsewhere meanwhile — reconcile by hand"
alarms (a second step answered after someone else had already settled the payment) are still in the
system log only.

## For developers

### Recording something new

Publish through `AuditEventPublisher`. Never touch `AuditLog` or the repository directly.

```java
auditEventPublisher.publishSuccess(AuditAction.TERMS_ACCEPTED, "User", userId, null);

// no resource at all (a sign-in, a search) — action only:
auditEventPublisher.publishSuccess(AuditAction.USER_LOGGED_IN);

// with detail, and a state change:
auditEventPublisher.publishChange(AuditAction.BENEFICIARY_UPDATED, "Beneficiary", id, before, after);
```

Three guarantees you can rely on:

1. **Audit never breaks a business flow.** Every publish is wrapped; a failure is logged and
   swallowed. A payment must not fail because we could not describe it.
2. **The event is self-contained.** The publisher copies the user, IP, session and user agent into
   the event on YOUR thread. The listener runs on `ob-audit-*` and cannot see thread-locals.
3. **The session id in a record is a SHA-256 FINGERPRINT, never the live id.** An Auditor with
   `AUDIT_VIEW` reads *other people's* records — a raw `JSESSIONID` sitting in one is a session-takeover
   primitive handed to the very screen we built for oversight. The fingerprint still correlates a
   person's actions within a session, which is all the trail needs. It is applied at **one choke point**
   in the publisher, and it fingerprints **caller-supplied ids too** (a listener that already knows the
   session id is no exception). Do not route around it by writing the id in `details`.

### Rules that are easy to get wrong

- **Never call `AuditDiffUtil.diff` from the listener thread.** Diff on the caller's thread, while the
  entity's Hibernate session is still open. `publishChange` already does.
- **`details` must hold plain values** — never a lazily-loaded entity.
- **SUCCESS inside a transaction waits for the commit; FAILURE and DENIED are written immediately.**
  The throw that follows a failure is usually what rolls the transaction back, and an after-commit
  record would never be written at all.
- **Approvals are already audited, centrally,** in `ApprovalDelegator` — every approvable resource
  dispatches through it. Do NOT publish approve/verify/reject from a service.
- **A new approvable `Action` needs a mapping in `ApprovalAuditActions`,** or its approvals are never
  recorded. `ApprovalAuditActionsTest` fails the build if you forget.
- **The sanitizer masks by field name** (`AuditSanitizer`), case-insensitively, on a **substring** match
  of the key — and it **recurses into nested maps and lists**, so a masked field stays masked inside a
  before/after diff. **The key always survives; only the value is replaced.** Name your detail keys
  accordingly — `sourceAccount` masks, `src` does not.

  | Treatment | Key contains | Result |
  |-----------|--------------|--------|
  | **Last four kept** — enough to identify, not to reuse | `account`, `accountnumber`, `card`, `cardnumber`, `pan`, `phone`, `phonenumber`, `mobile`, `msisdn`, `wallet`, `iban` | `****5023` (a value of ≤4 chars becomes `****`) |
  | **Replaced entirely** | `password`, `pin`, `token`, `cleartoken`, `secret`, `otp`, `authcode`, `apikey`, `authorization` | `****` |

  Never hand it a real credential anyway — the mask is the last line of defence, not the first.

### Refund records

`audit/RefundAudit` builds the `TRANSACTION_REFUND_*` events described above. All are about the PAYMENT
— resource `Transaction`, the payment's own id — so one search reads a payment through to whether its
money came back. They are published where the decision is made:

| Record | Published by | When |
|--------|--------------|------|
| `_QUEUED` (SUCCESS) | `SafTransactionServiceImpl.post` | A reversal row is written `PENDING`. Every refund row is written there, whoever asked for it, so queueing a refund cannot be done without recording it |
| `_QUEUED` (FAILURE) | `TransactionServiceImpl.refundCouldNotBeQueued`, `TransactionProcessor.queueRefundOfAnEntryNeverSent` | The row could NOT be written. A failed attempt, not "not automatic": where the failed-transfers job is the net, it queues the same refund seconds later |
| `_NOT_AUTOMATIC` | `TransactionServiceImpl.refundIsNotAutomatic` (and two places in `TransactionProcessor`) | Money is out and nothing will give it back: an answer nobody listed, a give-back that is switched off, a row written off at birth. Beside the ERROR line that says the same in the log, where there is one |
| `_COMPLETED` / `_FAILED` | `TransactionProcessor.processPendingReversals` | The job leaves a row ended. Nothing while the row still waits |

Rules that keep them true:

- **Write "owed" only where the second leg is KNOWN not to have happened.** Three things count as
  knowing: the other side's answer is on the list that means so (`reverse-debit-only-response-codes`,
  `reverse-wallet-debit-response-codes`, `bulk-entry-refund-response-codes`), back office established
  it by hand, the wallet platform's own enquiry answered that the transfer did not happen
  (`WalletLegVerdict`), or the leg was never sent **while `NeverLeftProof` holds**. After any other answer — and
  for an unsent leg while a request may be sent more than once — write what to check
  (`bankRefundIsBackOffices`, `walletRefundAfterARefusal`, `bulkPayoutRefundIsBackOffices`). The hand
  settle's own record follows the same rule: `refundQueued`, `owedManualRefund` or
  `refundToCheckFirst`, and the screen's wording follows that (`HeldWalletTransferDto`).
- **A record never says a row exists that does not.** `_QUEUED` is a SUCCESS, so the publisher holds it
  until the row's transaction commits (`RefundRecordsWaitForTheCommitTest` runs that against Spring's
  own transaction machinery).
- **A FAILURE is kept at once, whatever becomes of the transaction around it.** So a row that a settle
  writes off at birth (a batch entry's, while entries are not refunded one by one) is recorded by the
  settle AFTER its transaction, never by `post` from inside it (`settleHeldBankToWallet`): a settle that
  is rolled back has decided nothing, and the payment is still held.
- **`post` is `SUPPORTS`, on purpose.** `SafTransactionServiceImpl` is `@Transactional` as a whole, and
  a class-level attribute applies to the methods the class itself declares — the inherited `post` never
  had one, and an override would. Left alone, the row and its record would share a new transaction, and
  anything under the publisher that marked it rollback-only would take the refund's row with it.
  `SafTransactionServiceImplTest` pins the attribute, and `RefundRecordsWaitForTheCommitTest` shows,
  through Spring's own proxy, that writing a row with no transaction open begins none. Inside a settle
  the publish still runs in the SETTLE's transaction, as every in-transaction publish in this
  application does: if the audit switch could not be read there, the settle would roll back (it fails
  closed — the payment stays held).
- **`COMPLETED` on a reversal row means closed, not paid.** Only `000` is a refund made. A row closed on
  one of `service-config.reversal-final-response-codes` is `_FAILED`, and its reason tells back office
  to check — "already reversed" is one of those answers, so it must not say a refund is owed.
- **An `ABORTED` row's reason is the row's own description plus whose records to check** (`abandoned`):
  the bank's, or the wallet platform's for a wallet debit. A description that already ends that way is
  left as it is — read from how it ENDS, never by searching it, because the upstream's own description
  sits inside it.
- **How a refund ended is recorded even if the row's own save fails.** What the upstream answered is
  what happened to the money; a refund that was made must not be left looking as if it never ended.
- **Nothing in `RefundAudit` throws.** It is called from the middle of a dispatch and from the reversals
  job's `finally`; a record that cannot be built is logged and left out.
- **No detail name may contain a fragment the sanitizer masks** (`wallet`, `account`, `pin`, …). The
  kind of refund is the detail `refund` ("bank debit reversal", "wallet debit reversal", "batch entry
  refund from the bulk pool"), and `RefundAuditTest` runs every record through `AuditSanitizer`.
- **A job has no user**, so `RefundAudit` sets the record's participant to the payment's client when
  nobody is signed in — as `recordBatchSettlement` does. With a person on the thread the record stays
  theirs, and the client is in the details either way.

### Switching it off

`AUDIT_ENABLED` is a runtime system setting (Admin → System Settings). Off = nothing is recorded, no
restart, no effect on business flows. The publisher re-reads it every 10 seconds.

**With one exception, on purpose:** `CONFIG_CHANGED` is in `ALWAYS_RECORDED` and is published even when
the switch is off. Otherwise the act of turning the trail off would be the first thing the trail failed
to record — it would simply go quiet, with nothing in it to say who silenced it or when. Add to that set
only for the same reason: a record whose absence would hide the reason for all the other absences.

### Is it actually recording?

Every way an audit trail fails is **silent**. The switch is off; the monthly partitions ran out and
PostgreSQL is rejecting every insert; the database is refusing writes and records are queuing on disk. In
all three the counters read zero — which is exactly what a quiet Sunday looks like.

`/admin/audit/dashboard` leads with a **trail-health strip** that tells the two apart, fed by
`GET /api/admin/audit/health`. That endpoint is deliberately **not cached** (unlike the dashboard's
counts, which are cached for two minutes): whoever switches the trail off and opens the screen to check
must be told the truth on the first read, not after the cache ages out.

It also reports the **partition runway** — how many months of partitions exist from this one on. At zero,
inserts are being rejected right now. When it cannot be determined (a non-partitioned table, or a role
that cannot read `pg_inherits`) it reports **Unknown** and the strip warns. *Unknown is not the same as
fine, and must never be rendered as a green tick.*

## Shape of the data

`audit_logs` is **partitioned monthly by `created`** and **append-only**. Every delete method on
`AuditLogRepository` throws; the entity is `@Immutable`. Records age out by DROPPING a partition, which
never travels through the repository.

Two consequences:

- **Every query MUST be bounded by a date range,** or PostgreSQL scans every partition ever written.
  Search is capped at 30 days and defaults to the last week; the dashboard reads today.
- **Partitions must stay ahead of the calendar.** `AuditPartitionManagementJob` keeps a two-month
  runway (on the 1st of each month, **and on startup**). If it fails, audit inserts eventually get
  REJECTED and the trail silently stops.

**Retention is 6 months** (`service-config.audit-retention-months`, tunable from config-server so
*lengthening* the window never waits for a release — the day someone needs older history is the day they
cannot wait). The job **NAMES** partitions past the window at WARN **and stops**. It deletes nothing: a
scheduled job must not destroy audit history on its own authority, and a dropped partition is a month of
evidence gone irreversibly. A human archives and drops them.

`created` is when the event **happened**, not when the row was written — the listener is async and the
fallback job replays hours later.

## When the database is down

`AuditEventListener` spills failed writes to a JSONL file (`service-config.auditFallbackFile`), and
`AuditFallbackRetryJob` rotates and replays it every 5 minutes. A record survives the outage that
delayed it.

**A poison record is QUARANTINED, not retried.** If the bulk replay fails, the job retries the records
one by one. If the database accepts **none**, it is still unwell and they go back on the fallback file.
If it accepts most and refuses a few, the database is healthy and the fault is in **those** records — so
they are moved aside. Retrying a record the database will never accept would jam the replay of every good
record behind it: the trail would faithfully keep the one broken record and quietly lose everything else.

See [scheduled-jobs.md](scheduled-jobs.md) for the rotate-then-read contract.
