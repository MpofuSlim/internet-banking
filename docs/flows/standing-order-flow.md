# Standing Order Flow

**Last Updated:** July 2026

This document explains the complete lifecycle of standing orders (recurring monthly payments) in the InnBucks Online Banking system — from a client setting up a schedule, through approval, monthly execution, retry / auto-pause behaviour, and terminal completion.

## Table of Contents

- [Overview](#overview)
- [Schedule Lifecycle (state diagram)](#schedule-lifecycle-state-diagram)
- [Status Definitions](#status-definitions)
- [End-to-End Sequence](#end-to-end-sequence)
- [Per-Execution Flow](#per-execution-flow)
- [Retry / Auto-Pause Mechanism](#retry--auto-pause-mechanism)
- [Date Anchors: nextMonthlyDate vs nextExecutionDate](#date-anchors-nextmonthlydate-vs-nextexecutiondate)
- [Per-Execution Approval (advanced)](#per-execution-approval-advanced)
- [Component Map](#component-map)
- [Email Notifications](#email-notifications)
- [Configuration](#configuration)
- [Known Quirks](#known-quirks)
- [Related Documentation](#related-documentation)

---

## Overview

A **standing order** is a client-configured monthly schedule that spawns a real `Transaction` on a fixed day each month for up to 12 occurrences (or 12 months by end-date), targeting either an internal account or an external bank via RTGS.

**Why it matters:** lets corporate clients pre-authorise recurring payments (rent, salaries, supplier instalments) once, instead of initiating each month manually. The client retains pause/resume/cancel control; the back office can view but not modify (a standing order is a customer mandate).

**Scope (v1):** MONTHLY frequency only, individual transfers (not batches), client-initiated only (no back-office initiation).

**Key traits:**

- Multi-step approval at schedule-creation time (SIMPLE / BASIC / EXTENDED / TIERED — same engine as one-off transfers; TIERED routes by the order's per-run amount).
- Optional per-execution approval — each monthly run can ALSO require a fresh OTP/maker-checker.
- Two-tier retry: 2 retries within an occurrence, then auto-pause after 3 consecutive failed occurrences.
- Caps: 12 occurrences and 12 months, day-of-month capped at 28 to dodge Feb / short-month surprises. **All of these are `serviceConfig` properties, not constants** — see [Configuration](#configuration).
- All date logic uses `Africa/Harare`, regardless of JVM default.

---

## Schedule Lifecycle (state diagram)

```
                                        ┌──────────────┐
                              ┌────────▶│   REJECTED   │ (terminal)
                              │         └──────────────┘
                              │
                              │ approver rejects
   client          AuthType   │
   submits         decides    │
       ▼            ▼         │
   ┌──────────┐    BASIC ─────┴─▶ ┌──────────┐
   │INITIATED │                   │PARTIALLY │ (EXTENDED only,
   └────┬─────┘  EXTENDED ──────▶ │APPROVED  │  1 of 2 approvers in)
        │                         └─────┬────┘
        │ SIMPLE auto-approves         │ second approver
        │ BASIC: single approver in    │ approves
        │ EXTENDED: both approve       ▼
        │                         ┌─────────┐
        └────────────────────────▶│ ACTIVE  │ ◀──────┐
                                  └────┬────┘        │ resume
        client cancels                 │             │
   ┌─────────────────┐                 │ monthly cron│
   │   CANCELLED     │ ◀───────────────┤ fires (job  │
   │   (terminal)    │ (any non-       │  scheduler) │
   └─────────────────┘  terminal       │             │
                        state)         ▼             │
                                  ┌──────────┐       │
              upstream OK         │executing │       │ client pauses
              ▲                   └────┬─────┘       │
              │                        │             │
              │                        │ upstream    │
              │                  ┌─────┴─────┐       │
   advance nextMonthlyDate       │           │       │
   completedOccurrences++        │ success   │ fail  │
              ▲                  ▼           ▼       │
              │            (back to       ┌──────────┐│
              │             ACTIVE)       │RETRYING  ├┘
              │                           └────┬─────┘
              │                                │
              │ retry exhausted (2 retries)    │
              └────────────────────────────────┘
                                                │
                              consecutiveFailures++
                                                │
                                3 consecutive   │
                                failures?       │
                                                ▼
                                         ┌──────────┐
                                         │  PAUSED  │
                                         │  (auto)  │
                                         └──────────┘

                          all occurrences done OR end date reached
                                                │
                                                ▼
                                         ┌──────────┐
                                         │COMPLETED │ (terminal)
                                         └──────────┘
```

---

## Status Definitions

| Status | Description | Next Possible | How reached |
|---|---|---|---|
| `INITIATED` | Created by client, awaiting approval | `ACTIVE`, `PARTIALLY_APPROVED`, `REJECTED`, `CANCELLED` | Initial state |
| `PARTIALLY_APPROVED` | EXTENDED only — one of two approvers has approved | `ACTIVE`, `REJECTED`, `CANCELLED` | First approval under EXTENDED |
| `ACTIVE` | Approved + scheduled — eligible for monthly execution | `RETRYING`, `PAUSED`, `COMPLETED`, `CANCELLED` | Final approval (or auto-approval under SIMPLE) |
| `RETRYING` | An occurrence failed; awaiting next-business-day retry | `ACTIVE` (retry succeeds or exhausted), `PAUSED` (3rd failure), `CANCELLED` | Upstream rejection during execution |
| `PAUSED` | Manually paused by client OR auto-paused after 3 consecutive failed occurrences | `ACTIVE` (resume), `CANCELLED` | Client `pause()` action OR `consecutiveFailures >= 3` |
| `COMPLETED` | All occurrences ran OR end date passed (terminal) | — | `markCompletedIfTerminal` decided yes |
| `CANCELLED` | Client cancelled before terminal (terminal) | — | Client `cancel()` action |
| `REJECTED` | Approver rejected during the approval step (terminal) | — | Approver `reject()` action |
| `ERROR` | Declared on the enum, **never set by the current code** — no path assigns it. Listed so a reader who sees it in `StandingOrderStatus` does not go hunting for the transition that produces it. | — | *(unreachable today)* |

**Source:** `domain/enums/StandingOrderStatus.java`

---

## End-to-End Sequence

Concrete walkthrough: corporate client on `BASIC` AuthType creates a standing order, the second approver authorises, the monthly job dispatches one payment, then runs to completion.

```
Client A (initiator)            Client B (approver)         Scheduler                Core Banking
       │                                  │                       │                        │
       │  POST /api/client/                                       │                        │
       │  standing-order/initiate                                 │                        │
       │ ────────────────────────────▶                             │                        │
       │  ◀── 003 "pending authorization from another user"       │                        │
       │                                                          │                        │
       │   ┌──────────────────────────────────────────────┐       │                        │
       │   │ StandingOrder created, status=INITIATED      │       │                        │
       │   │ QueuedAction(Action.STANDING_ORDER, PENDING) │       │                        │
       │   │ Email approvers (notifyApprovers)            │       │                        │
       │   └──────────────────────────────────────────────┘       │                        │
       │                                                          │                        │
       │              POST /standing-order/initiate/approval      │                        │
       │              ──────────────────────────────────────▶                              │
       │              ◀── OTP sent (action+reference)                                      │
       │                                                                                   │
       │              POST /standing-order/approve {actionId, reference, token}            │
       │              ────────────────────────────────────────────────▶                    │
       │              ◀── status=ACTIVE, approvedBy=[Client B]                             │
       │                                                                                   │
       │   ┌──────────────────────────────────────────────┐       │                        │
       │   │ Email initiator: "Standing Order Is Active"  │       │                        │
       │   └──────────────────────────────────────────────┘       │                        │
       │                                                          │                        │
       │            ... time passes (cron: every 5 min, 07-17 Mon-Fri) ...                 │
       │                                                          │                        │
       │                                            getDueOrders(today, pollerLimit)       │
       │                                                          │ ─────┐                 │
       │                                                          │      │ status IN       │
       │                                                          │      │ (ACTIVE,        │
       │                                                          │      │  RETRYING)      │
       │                                                          │      │ AND nextExec    │
       │                                                          │      │ <= today        │
       │                                                          │      │ LIMIT 200       │
       │                                                          │ ◀────┘                 │
       │                                                          │                        │
       │                                          executeOrder(order) — due orders run IN  │
       │                                          PARALLEL on a 5-thread daemon pool, each │
       │                                          under a Hazelcast lock                   │
       │                                                          │ ────────────────────▶  │
       │                                                          │ buildTransaction       │
       │                                                          │ processApproved        │
       │                                                          │ Transaction            │
       │                                                          │ ◀── responseCode 000   │
       │                                                          │                        │
       │   ┌──────────────────────────────────────────────┐       │                        │
       │   │ completedOccurrences++                       │ ◀─────┤                        │
       │   │ nextMonthlyDate += 1 month                   │       │                        │
       │   │ markCompletedIfTerminal? if YES → COMPLETED  │       │                        │
       │   │   + email "Standing Order Is Complete"       │       │                        │
       │   └──────────────────────────────────────────────┘       │                        │
       │                                                          │                        │
       │   PDF confirmation matches a one-off transfer's PDF —   │                        │
       │   no SO sequence info (deliberate: PDFs are often       │                        │
       │   shared with beneficiaries)                            │                        │
```

---

## Per-Execution Flow

What happens inside one call to `StandingOrderServiceImpl.executeOrderLocked(orderId)` — the hot path the scheduler invokes:

```
                  ┌──────────────────────────────┐
                  │ executeOrderLocked(orderId)  │
                  └─────────────┬────────────────┘
                                │
                  acquire Hazelcast FencedLock("standing-order-{orderId}")
                                │ (skip silently if another instance holds it)
                                ▼
                  ┌──────────────────────────────┐
                  │ Load order from repository   │
                  │ Skip if status not in        │
                  │ {ACTIVE, RETRYING}           │
                  └─────────────┬────────────────┘
                                │
                                ▼
                  ┌──────────────────────────────┐
                  │ buildTransactionFromTemplate │
                  │ → Transaction (status=INITIATED)
                  │   - copies amount, accounts, │
                  │     beneficiary, narration   │
                  │   - inherits initiator + approvers │
                  │   - sets standingOrderId     │
                  └─────────────┬────────────────┘
                                │
                                ▼
                  ┌──────────────────────────────┐
                  │ transactionRepository.save() │
                  └─────────────┬────────────────┘
                                │
                  requireAuthPerExecution? ──── YES ──▶  Queue Action.TRANSACTION
                                │ NO                     (per-monthly maker-checker;
                                │                         occurrence still counted)
                                ▼
                  ┌──────────────────────────────┐
                  │ transactionService           │
                  │ .processApprovedTransaction()│   (synchronous upstream call)
                  └─────────────┬────────────────┘
                                │
                                ▼
                  responseCode == "000"? ──── NO ──▶ throw ValidationException
                                │ YES               ("Invalid destination account ..."
                                │                    or whatever upstream said)
                                ▼                       │
                  ┌──────────────────────────────┐      │
                  │ Success path:                │      │
                  │ completedOccurrences++       │      │
                  │ consecutiveFailures = 0      │      │
                  │ currentRetryCount = 0        │      │
                  │ nextMonthlyDate += 1 month   │      │
                  │ nextExecutionDate =          │      │
                  │   nextMonthlyDate            │      │
                  │ status = ACTIVE              │      │
                  │ markCompletedIfTerminal()    │      │
                  │ if completed:                │      │
                  │   email completion           │      │
                  └──────────────────────────────┘      │
                                                        ▼
                                              ┌──────────────────┐
                                              │ catch Exception  │
                                              │ → see Retry path │
                                              └──────────────────┘
```

---

## Retry / Auto-Pause Mechanism

When an occurrence fails (either by exception OR by upstream `responseCode != "000"`, since the bug fix in May 2026):

```
                     ┌────────────────────────┐
                     │ Exception caught in    │
                     │ executeOrderLocked     │
                     └───────────┬────────────┘
                                 │
        currentRetryCount < standingOrderMaxRetries (=2) ?
                                 │
                          YES ◀──┴──▶ NO  (retries exhausted)
                          │              │
                          ▼              ▼
        ┌───────────────────────┐   ┌─────────────────────────────────┐
        │ currentRetryCount++   │   │ currentRetryCount = 0           │
        │ nextExecutionDate =   │   │ consecutiveFailures++           │
        │   nextBusinessDay     │   │ nextMonthlyDate += 1 month      │
        │ status = RETRYING     │   │ nextExecutionDate =             │
        │ email "Retry          │   │   nextMonthlyDate               │
        │   Scheduled"          │   │ status = ACTIVE                 │
        └───────────────────────┘   │ email "Standing Order Failed"   │
                                    │                                 │
                                    │ consecutiveFailures >= 3 (auto- │
                                    │ pause threshold) ?              │
                                    │      │                          │
                                    │      ▼                          │
                                    │   YES → status = PAUSED         │
                                    │         email "Auto-Paused"     │
                                    │                                 │
                                    │ markCompletedIfTerminal()       │
                                    │ if completed:                   │
                                    │   email completion              │
                                    └─────────────────────────────────┘
```

**These are `serviceConfig` properties, NOT constants** — there is no `MAX_RETRIES` field in `StandingOrderServiceImpl`; every limit is read from `ServiceConfig` at the point of use, so it is tunable per environment without a rebuild:

- `standingOrderMaxRetries` (default **2**) — so 3 attempts per occurrence: initial + 2 retries
- `standingOrderAutoPauseThreshold` (default **3**) — consecutive *failed occurrences* that trigger auto-pause
- `standingOrderMaxOccurrences` (default **12**)
- `standingOrderMaxMonths` (default **12**)

**Worked example:** a schedule with an invalid beneficiary will go through 9 attempts before auto-pausing:

| Attempt | currentRetryCount → | consecutiveFailures → | Status after | nextExecutionDate after |
|---|---|---|---|---|
| 1 | 1 | 0 | RETRYING | nextBusinessDay |
| 2 | 2 | 0 | RETRYING | nextBusinessDay |
| 3 | 0 | 1 | ACTIVE | nextMonthlyDate (+1 month) |
| 4 | 1 | 1 | RETRYING | nextBusinessDay |
| 5 | 2 | 1 | RETRYING | nextBusinessDay |
| 6 | 0 | 2 | ACTIVE | nextMonthlyDate (+1 month) |
| 7 | 1 | 2 | RETRYING | nextBusinessDay |
| 8 | 2 | 2 | RETRYING | nextBusinessDay |
| 9 | 0 | 3 | **PAUSED** | nextMonthlyDate (+1 month) |

---

## Date Anchors: nextMonthlyDate vs nextExecutionDate

The schedule tracks two dates that can temporarily diverge:

- **`nextMonthlyDate`** — the canonical anchor. Always advances by exactly one month per *occurrence* (success or retry-exhausted). Read this when the user asks "when's the next payment?"
- **`nextExecutionDate`** — the date the scheduler will pick the order up. Equal to `nextMonthlyDate` in steady state, but during a retry it temporarily moves to `nextBusinessDay(today)` so the retry fires immediately rather than waiting another month.

The scheduled-job query is `nextExecutionDate <= today AND status IN (ACTIVE, RETRYING)`, so a retrying order with `nextExecutionDate = tomorrow` will be picked up as soon as tomorrow's cron fires. After retries exhaust (success or fail-out), `nextExecutionDate` is reset to `nextMonthlyDate` and the schedule returns to its natural monthly cadence.

**`executionDay`** is computed once at schedule creation: `Math.min(startDate.getDayOfMonth(), standingOrderExecutionDayCap)` — the cap is a config property (default **28**), not a hardcoded literal. It means a schedule started on the 31st will fire on the 28th of every subsequent month (Feb included). This is intentional — no "fall back to last day of month" complexity.

---

## Per-Execution Approval (advanced)

The `requireAuthPerExecution` boolean on every standing order picks **which** approval model the client wants: approve the recurring **mandate** once upfront, or approve **each monthly payment** individually. It is an either/or — you don't pay the cost of both.

### The two modes side-by-side

| Setting | Approval AT CREATION | Approval PER MONTHLY EXECUTION | When to use |
|---|---|---|---|
| `requireAuthPerExecution = false` (default) | **Full** maker-checker per the participant's AuthType (`BASIC` = 1 approver, `EXTENDED` = 2 approvers). One-time. | **None** — the cron tick calls `processApprovedTransaction` directly. | Long-lived, low-risk recurring payments where approvers want to authorise the mandate once and not be paged each month (e.g. fixed-amount subscriptions, predictable rent). |
| `requireAuthPerExecution = true` | **Simplified** — treated as `SIMPLE` regardless of the participant's actual AuthType. Initiator's own OTP only. Schedule goes straight to `ACTIVE`. | **Full** — each monthly run queues an `Action.TRANSACTION` that the client's approvers must authorise (same maker-checker UX as a one-off transfer). | High-value or variable-risk recurring payments (e.g. supplier invoices over a threshold) where approvers want to scrutinise EACH payment, even though the schedule itself was set up legitimately. |

### Where the branch lives

**At creation** — `StandingOrderServiceImpl.initiate(...)`:

```java
AuthType effectiveAuthType = order.isRequireAuthPerExecution()
        ? AuthType.SIMPLE                     // bypass multi-approver gating at creation
        : participant.getAuthType();          // use the real AuthType (BASIC/EXTENDED)

if (effectiveAuthType == AuthType.SIMPLE) {
    return authorizationService.initiateActionApproval(queuedAction);
}
notifyApprovers(order, participant.getName(), queuedAction.getId());
```

**At each monthly execution** — `StandingOrderServiceImpl.executeOrderLocked(...)`:

```java
if (order.isRequireAuthPerExecution()) {
    QueuedAction queuedAction = QueuedAction.builder()
            .action(Action.TRANSACTION)
            .status(ActionStatus.PENDING)
            .resourceId(transaction.getId())
            .clientId(order.getClientId())
            .createdBy(order.getInitiatedBy())
            // The scheduler thread carries NO SecurityContext, so the interactive
            // initiator-permission gate would always FORBID. Flag it as system-initiated.
            .systemInitiated(true)
            .build();

    // Amount-aware overload: the tier comes from THIS execution's amount, not the
    // setup-time tier. A $15k monthly rent payment routes through the $15k tier every
    // month it runs.
    var initResponse = authorizationService.initiateAction(
            queuedAction, transaction.getAmount(), transaction.getCurrency());

    // A queueing failure (e.g. the amount sits above the top tier's ceiling) comes back
    // as a non-"00" response, NOT an exception. Throw, so the catch below fires the
    // retry / auto-pause machinery instead of silently advancing the schedule with an
    // execution nobody can ever approve.
    if (!"00".equalsIgnoreCase(initResponse.getResponseCode())) {
        throw new ValidationException(initResponse.getResponseDescription());
    }
} else {
    Transaction processed = transactionService.processApprovedTransaction(transaction);
    // ... responseCode check + retry path ...
}
```

### Subtleties

1. **`completedOccurrences` is incremented at DISPATCH, not at SETTLEMENT.** Under auth-on, the cron tick queues the action and immediately counts the occurrence as "done" from the schedule's perspective. The real settlement happens later when the Transaction is approved through the standard approval flow — completely decoupled from the schedule's monthly cadence.
2. **Per-execution rejections do NOT trigger schedule retries.** Per the requirements doc: "a rejected spawned payment counts as a completed occurrence; the schedule advances to the next monthly slot". Rejection is treated as a business decision (an approver said no this month), not a system failure that needs retrying.
3. **Live AuthType read applies per execution too.** The per-execution `Action.TRANSACTION` goes through `AuthorizationServiceImpl.authorizeAction`, which reads the participant's CURRENT AuthType — not the snapshot taken when the schedule was created. So if you create an auth-on schedule under SIMPLE and the client is later upgraded to EXTENDED, every future monthly run will require 2 approvers.
4. **Retry / auto-pause DOES apply under auth-on — but only to a failed QUEUEING, never to a rejected payment.** The distinction is the whole subtlety:
   - **Queueing fails** (`initiateAction` returns non-`"00"` — e.g. the execution amount is above the top tier's ceiling, so no tier can route it): `executeOrderLocked` **throws**, and the full retry → consecutiveFailures → auto-pause machinery runs, exactly as under auth-off. This is right: an execution nobody can ever approve is a *system* failure, and a schedule that quietly advanced past it every month would fail silently forever.
   - **The payment is REJECTED by an approver**: no retry. The occurrence was already counted at dispatch, and the schedule has already advanced. An approver saying "not this month" is a *business decision*, not a failure to retry against.

---

## Component Map

```
                          Client (browser)
                                 │
                ┌────────────────┼────────────────┐
                │                │                │
        wizard form        details page     transactions list
        (4-step)           (status, history) (badge per row)
                │                │                │
                ▼                ▼                ▼
        ┌───────────────────────────────────────────────┐
        │ ClientStandingOrderApiController              │
        │   /api/client/standing-order/...              │
        │   - initiate, approve, reject                 │
        │   - pause, resume, cancel                     │
        │   - paginated, by-id, executions, summary     │
        └────────────────────────┬──────────────────────┘
                                 │
                                 ▼
        ┌───────────────────────────────────────────────┐
        │ StandingOrderService (interface)              │
        │ StandingOrderServiceImpl                      │
        │   - validateSchedule(), initiate()            │
        │   - processApproval()                         │
        │   - cancel/pause/resume                       │
        │   - getDueOrders(), executeOrder()            │
        │   - notifyApprovers / notifyInitiator         │
        │   - notifyCompletion (Phase 8)                │
        └─────┬──────────────────┬──────────────────────┘
              │                  │
              │                  ▼
              │       ┌──────────────────────────┐
              │       │ AuthorizationService     │
              │       │   (OTP + maker-checker)  │
              │       └──────────────────────────┘
              │
              ▼
        ┌───────────────────────────────────────────────┐
        │ StandingOrderRepository                       │
        │   findFirstByIdAndClientId                    │
        │   findAllByStatusInAnd                        │
        │     NextExecutionDateLessThanEqual            │
        │   searchClientStandingOrders (LIKE escaped)   │
        └───────────────────────────────────────────────┘

                          Back office (admin)
                                 │
                                 ▼
        ┌───────────────────────────────────────────────┐
        │ Corporate Client → Standing Orders tab        │
        │   /back-office/clients/corporates/{id}/       │
        │     standing-orders                           │
        │   /api/back-office/client/{id}/               │
        │     standing-order/...                        │
        │   READ-ONLY — no cancel/pause/resume          │
        └───────────────────────────────────────────────┘

                          Scheduler
                                 │
                                 ▼
        ┌───────────────────────────────────────────────┐
        │ StandingOrderProcessor (jobs/)                │
        │   @Scheduled cron: 0 */5 7-17 * * MON-FRI     │
        │   getDueOrders(today, standingOrderPollerLimit)│
        │   each due order → executeOrder(order), run   │
        │     IN PARALLEL on a fixed pool of            │
        │     standingOrderProcessorThreads (5) daemon  │
        │     threads; the tick joins on all of them    │
        │     (Hazelcast lock → no double-fire across   │
        │      clustered instances)                     │
        └───────────────────────────────────────────────┘
```

---

## Email Notifications

Sent to the schedule's initiator (not approvers) via `NotificationService`:

| Event | Subject prefix | Trigger |
|---|---|---|
| Approvers needed | "Standing Order Approval Needed" | New SO under BASIC/EXTENDED — sent to all client users with `ROLE_CLIENT_APPROVE_TRANSACTION` |
| Activated | "Your Standing Order Is Active" | Final approval (response code `00`) |
| Rejected | "Your Standing Order Has Been Rejected" | Approver `reject()` |
| Retry scheduled | "Standing Order Retry Scheduled" | Occurrence failed but retry pending (currentRetryCount < 2) |
| Failed (occurrence skipped) | "Standing Order Failed" | Retries exhausted for an occurrence |
| Auto-paused | "Standing Order Auto-Paused" | 3 consecutive failed occurrences |
| Completed | "Your Standing Order Is Complete" | `markCompletedIfTerminal` returns true (any path: success / exhausted retries / resume) |

Templates live in `ServiceUtils.getStandingOrder*EmailNotification(...)` methods. Successful per-execution Transaction confirmations reuse the existing `processApprovedTransaction` PDF email pipeline (since spawned tx have `batchId = null`, they trigger the standard one-off confirmation flow).

---

## Configuration

Every limit below is a **`serviceConfig` property** (`config/ServiceConfig.java`) — none is a Java constant, so all are tunable per environment from the config server.

| Property | Default | Purpose |
|---|---|---|
| `app.job.schedule.standing-orders` | `0 */5 7-17 * * MON-FRI` | Cron — every **5 minutes**, business hours, weekdays. 07:00 start gives ~2h cushion before Trustlink's 09:00 RTGS dispatch window. A 5-minute cadence is ample for a monthly schedule; even a next-business-day retry needs no sub-minute latency. |
| `standingOrderMaxRetries` | 2 | Retries within one failed occurrence |
| `standingOrderAutoPauseThreshold` | 3 | Consecutive failed occurrences that trigger auto-pause |
| `standingOrderMaxOccurrences` | 12 | Cap on `totalOccurrences` |
| `standingOrderMaxMonths` | 12 | Cap on (endDate − startDate) in months |
| `standingOrderExecutionDayCap` | 28 | Cap on day-of-month (`computeExecutionDay`) to dodge Feb / short-month surprises |
| `standingOrderProcessorThreads` | 5 | Size of the daemon pool the due orders execute on, in parallel. Lower than `batchProcessorThreads` — standing-order load is monthly, not bursty. |
| `standingOrderPollerLimit` | 200 | Cap on the `getDueOrders(today, limit)` result per tick. Defends against a `RETRYING` backlog growing without bound; hitting the limit logs a warning and the remainder runs on the next tick. |

QA scaffolds (kept on, gated by config):

| Endpoint | Purpose |
|---|---|
| `POST /api/back-office/utility/standing-orders/run-now?date=...&orderId=...` | Manually trigger the processor for a given execution date and/or single order. Admin-only. Useful for date-shifted UAT. |
| `TokenServiceImpl` clear-token log line | Emits `[QA] Token generated: ... clearToken [xxxxxx]` when `serviceConfig.logClearToken=true` (default false; on in dev). Enables headless OTP-driven UAT. |

---

## Known Quirks

1. **`status = COMPLETED` on a spawned Transaction with `responseCode != "000"`.** Internal/RTGS transfers that fail at upstream are still saved with `status = COMPLETED` and a non-`"000"` response code. The badge looks like success but the response description tells the truth. The standing-order scheduler correctly treats these as failures (May 2026 fix in `executeOrderLocked` — see "Retry / Auto-Pause Mechanism"). One-off transfers and batch SAF retries still display the misleading "COMPLETED" badge — flagged as a separate ticket.
2. **Live AuthType read.** `AuthorizationServiceImpl.authorizeAction` reads the participant's CURRENT `AuthType` (not the snapshot on the queued action). An AuthType tightening (SIMPLE → BASIC after a fraud signal) immediately applies to in-flight pending approvals. Loosening could shortcut stricter requests; mitigated by `ParticipantServiceImpl.updateClientDetails` cancelling pending actions on downgrade (TODO).
3. **Cancellation is initiator-only.** Only the user who created the schedule can cancel it, via `cancel()`. Other approvers cannot cancel (different from one-off transfers). Back office cannot cancel at all.
4. **Pause/resume is initiator-only.** Same as cancellation.
5. **Source-account ownership re-validated on every initiate.** `validateSchedule` calls `clientAccountService.getClientAccount(participantId, sourceAccountId)` to defend against a malicious DTO posting an arbitrary UUID.
6. **`Africa/Harare` timezone** is hardcoded for ALL date logic (today, nextBusinessDay, nextMonthlyDate). Don't trust the JVM default.

---

## Related Documentation

- [`docs/plans/add-standing-orders.md`](../plans/add-standing-orders.md) — implementation plan + history
- [`docs/plans/qa-standing-orders-checklist.md`](../plans/qa-standing-orders-checklist.md) — QA test items
- [`docs/flows/transaction-flow.md`](transaction-flow.md) — Transaction lifecycle (the spawned per-execution Transaction follows this flow)
- [`docs/flows/approval-workflow.md`](approval-workflow.md) — SIMPLE / BASIC / EXTENDED / TIERED maker-checker
- [`docs/guides/scheduled-jobs.md`](../guides/scheduled-jobs.md) — `StandingOrderProcessor` registration + cadence
