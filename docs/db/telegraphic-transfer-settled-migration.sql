-- Telegraphic transfer — APPROVED reviews carried over from 1.1.9 and earlier
--
-- WHEN: run in the deploy window, AFTER the 1.2.0 build has booted once (the CHECK on
-- back_office_reviews.status must already have been widened to include 'SETTLED' — the enum reconciler
-- does that on boot). Run it BEFORE International Banking are let back into the queue.
--
-- WHY THIS IS NEEDED
-- BackOfficeReviewStatus.APPROVED changed meaning in 1.2.0.
--
--   Before: APPROVED was TERMINAL. Approving a telegraphic transfer set its transaction to COMPLETED and
--           the work was finished.
--   Now:    APPROVED means "authorised by International Banking, awaiting settlement". The terminal state
--           is the new SETTLED, reached by confirming settlement and attaching the SWIFT message.
--
-- Nothing in the code reads isTerminal() (it has no callers), so nothing breaks on boot. What changes is
-- what the QUEUE shows: every review left at APPROVED reappears as unfinished work whose transfer is in
-- fact already COMPLETED and paid.
--
-- That is not merely cosmetic. 1.2.0 also allows an APPROVED review to be REJECTED, so that a wire the
-- correspondent refuses can still be turned down. Applied to one of these carried-over rows, a single
-- click sets an already-COMPLETED transaction to REJECTED, stamps a rejection reason and emails the
-- customer that a payment they have already received notice of was not approved. The alternative —
-- confirming settlement — is no better: it demands a SWIFT upload for a wire that was settled long ago.
--
-- The safe reading of a pre-1.2.0 APPROVED row is "this transfer is finished", which is exactly SETTLED.
--
-- No event row is fabricated. The timeline keeps the APPROVED event that genuinely happened; inventing a
-- SETTLED event would attribute an action to an officer who never performed it, which is worse than a
-- timeline that simply stops at the approval.
--
-- Idempotent: safe to re-run (the second run matches nothing).

-- STEP 1 — how many are affected? This is the decision point. On an environment where telegraphic
-- transfers never went live (TELEGRAPHIC_TRANSFER_ENABLED off since 1.1.6), expect 0 and STEP 2 is a
-- no-op. Anywhere International Banking have run UAT, expect their approved transfers here.
SELECT r.id,
       r.reference,
       r.participant_name,
       r.created,
       t.status  AS transaction_status,
       t.processed
FROM back_office_reviews r
         LEFT JOIN transactions t ON t.id = r.resource_id
WHERE r.resource_type = 'TELEGRAPHIC_TRANSFER'
  AND r.status = 'APPROVED'
  AND r.deleted IS NULL
ORDER BY r.created;

-- ⛔ READ THE RESULT BEFORE RUNNING STEP 2.
--
-- Rows whose transaction_status is COMPLETED are the carried-over ones this script is for: approved under
-- the old rules, money gone, nothing left to do. Move them to SETTLED.
--
-- A row whose transaction_status is NOT COMPLETED did not come from the old flow. It was authorised under
-- 1.2.0 and is genuinely waiting for settlement — LEAVE IT ALONE. The WHERE clause below excludes it, but
-- check the output rather than trusting the clause blindly.

-- STEP 2 — close the carried-over reviews. The version bump keeps the optimistic lock honest: a review
-- an officer already has open in a browser tab then fails its next save rather than writing over this.
UPDATE back_office_reviews r
SET status  = 'SETTLED',
    updated = now(),
    version = coalesce(r.version, 0) + 1
FROM transactions t
WHERE t.id = r.resource_id
  AND r.resource_type = 'TELEGRAPHIC_TRANSFER'
  AND r.status = 'APPROVED'
  AND r.deleted IS NULL
  AND t.status = 'COMPLETED';

-- STEP 3 — verify. Expect zero rows: no telegraphic transfer review is left at APPROVED with an already
-- completed transaction.
SELECT count(*) AS carried_over_still_open
FROM back_office_reviews r
         JOIN transactions t ON t.id = r.resource_id
WHERE r.resource_type = 'TELEGRAPHIC_TRANSFER'
  AND r.status = 'APPROVED'
  AND r.deleted IS NULL
  AND t.status = 'COMPLETED';

-- STEP 4 — what remains at APPROVED is real work in flight. Expect only transfers authorised under 1.2.0
-- and genuinely awaiting settlement; each one should have a transaction still at AUTH_APPROVED.
SELECT r.reference, r.participant_name, t.status AS transaction_status, r.created
FROM back_office_reviews r
         LEFT JOIN transactions t ON t.id = r.resource_id
WHERE r.resource_type = 'TELEGRAPHIC_TRANSFER'
  AND r.status = 'APPROVED'
  AND r.deleted IS NULL
ORDER BY r.created;
