# Approval "stuck on partially approved" — Hotfix Deploy Runbook

Operational runbook for deploying the **approval-lockout hotfix** to an environment already
running the 1.1.x line. Read it end-to-end first. There is one **pre-deploy** database step
(indexes), the **build deploy**, then **post-deploy** data cleanup + a re-approval drive to clear
the existing backlog. No step force-completes a payment — finalisation always goes through the app.

## The problem this fixes

Some dual-approval requests sit on **PARTIALLY_APPROVED** ("Request partially approved and pending
final authorization") even though both authorisers approved. Root cause:

- An approval event is persisted **before** its gate finishes. If that gate is interrupted, the
  event commits as a **"poison" event** — `status = 'APPROVED'` but `state = NULL`. Two ways this
  happened: a **failed 2FA check** (a checked exception that commits under jakarta `@Transactional`),
  and the pre-fix **merge-orphan save** (the `COMPLETED` stamp landed on an unmanaged copy and never
  flushed — the dominant cause for the straddle-the-deploy backlog; that save bug is already fixed).
- The release also made the engine count **only** `COMPLETED` approvals (a 2FA-bypass fix). Correct —
  but the "you already approved" guard still treated a poison event as a prior decision, so it
  **permanently locked that approver out**. Their approval never counted *and* they couldn't retry →
  the request can never reach its quorum.

**The fix** (`AuthorizationServiceImpl.findUserPriorEvent`): an interrupted attempt (event not
`COMPLETED`) no longer counts as a prior decision, so the locked-out approver can approve again. No
*new* poison events are being created (the merge-orphan save is already fixed); the backlog is mostly
requests whose first approval landed just before the deploy.

## What's in this hotfix

| Change | What it does |
|--------|--------------|
| `AuthorizationServiceImpl.findUserPriorEvent` | Only a `COMPLETED` event blocks re-approval. Unsticks the lockout for every approvable type (transfers, batches, service requests, beneficiaries, standing orders) — it's the shared engine. |
| `@Index` on `QueuedActionEvent(actionId)` and `QueuedAction(resourceId, clientId)` | Closes two unindexed hot paths (events loaded per action on every approval; `getActionByResource` on every approval + detail load). |

## Database scripts

| Script | What it does | When |
|--------|--------------|------|
| `docs/db/approval-indexes.sql` | Builds the two indexes **`CONCURRENTLY`** (no write lock). Names match the entity annotations, so `ddl-auto` won't rebuild them at boot. | **Before** the new build boots |
| `docs/db/post-deploy/1-service-requests.sql` … `5-standing-orders.sql` | **Recommended post-deploy path — one file per type, run service requests first.** Each is self-contained: section **A** worklist (stuck records + locked-out approver), **B** display-cleanup preview, **C** apply, **D** verify. Easier to run and review one type at a time. | After deploy |
| `docs/db/stuck-approvals-diagnostic.sql` | Read-only. All-types-at-once worklist + per-type count (the broad view; the per-type files above are the run-it path). | After deploy |
| `docs/db/poisoned-approver-display-cleanup.sql` | All-types-at-once version of the display cleanup (the per-type files do the same scoped to one table). Display-only; preview-first; idempotent. | After deploy |
| `docs/db/service-request-approval-diagnostic.sql` | Read-only deep-dive for a single request (auth type, every event's `status`/`state`, quorum). | As needed, to investigate one record |

> ⚠️ `CREATE INDEX CONCURRENTLY` cannot run inside a transaction block — run those statements with
> autocommit on / transaction-wrapping off.

## Ordered steps

**Prerequisite:** the build has passed test + sign-off. Take a DB backup/snapshot per standard policy.

1. **Pre-deploy — build the indexes.** Run `docs/db/approval-indexes.sql` against the target DB
   (autocommit on). Confirm the final check shows `is_valid = true` for both indexes. Safe on a live
   DB; no write-blocking lock.

2. **Deploy the build** (the fix + the `@Index` annotations). On boot, `ddl-auto` finds the indexes
   already present and leaves them alone. From this point no new poison events can lock an approver out.

3. **Post-deploy — work each type, one file at a time, service requests first.** Run
   `docs/db/post-deploy/1-service-requests.sql`, then `2-transactions`, `3-batches`,
   `4-beneficiaries`, `5-standing-orders`. Within each file:
   - **A (worklist, read-only)** — the stuck records of that type and the `locked_out_approver`
     (who to contact). Keep this list.
   - **B (preview, read-only)** — eyeball `current_approved_by` vs `new_approved_by`. The poisoned
     name should drop; genuine names unchanged. If `new = current`, that name didn't match
     `getFullName()` (the fail-safe) — it simply won't be touched.
   - **C (apply)** — wrap the single `UPDATE` in `BEGIN; … COMMIT;`. Check the row count against B,
     then `COMMIT` (or `ROLLBACK`). Idempotent; safe to re-run.
   - **D (verify)** — re-run B; expect **zero rows**.

   (The all-types-at-once equivalents — `stuck-approvals-diagnostic.sql` and
   `poisoned-approver-display-cleanup.sql` — are still there if you prefer a single pass.)

4. **Clear the backlog — re-approval.** Using each file's section A list, the named locked-out
   approver (or any other eligible approver who isn't the initiator and hasn't already completed an
   approval) opens the record in the app and approves. That records a real `COMPLETED` approval, meets
   the quorum, and **the app runs the actual processing** (e.g. the service-request confirmation +
   notifications). This is the only path that finalises — a DB status flip would mark a payment done
   that never ran.

5. **Confirm clear.** Re-run section A of each file; the worklist shrinks to empty as records are
   re-approved.

## What we deliberately do NOT do

- **No DB force-complete.** Setting a request to APPROVED/COMPLETED in SQL skips the real processing
  (the money/notification work only the app does) and would leave both approvers with completed events,
  wedging the record. Finalisation is always a real approval through the app.
- **No promoting poison events to `COMPLETED` in SQL.** For a straddler that already received a clean
  approval, that just yields a quorum-met record stuck at PARTIALLY_APPROVED with the processing never
  run. Re-approval is the safe universal path.

## Verification

- Indexes: `approval-indexes.sql` final `SELECT` shows both `is_valid = true`.
- Cleanup: STEP 1 preview returns zero rows after STEP 2.
- Fix: a request from the diagnostic, once its locked-out approver re-approves, moves to COMPLETED
  ("Request has been approved and submitted for processing") and notifications fire.

## Rollback

- **Code fix** — low risk (it only loosens the "already acted" guard to ignore non-`COMPLETED`
  events). Reverting re-introduces the lockout; nothing to undo in data.
- **Indexes** — additive; drop with `DROP INDEX CONCURRENTLY` if ever needed.
- **`approved_by` cleanup** — display-only. Names removed return naturally when the approver
  re-approves; otherwise restore the column from the pre-run backup.

## Durable follow-ups (not in this hotfix)

- Verify EXTENDED's 2FA **before** persisting the approval event (TIERED already does), to stop poison
  events at the source for 2FA-on clients.
- Derive "Approved By" from `COMPLETED` events instead of the stored `approved_by` string, so the
  display can never drift from what actually counts — across all approvable types.
