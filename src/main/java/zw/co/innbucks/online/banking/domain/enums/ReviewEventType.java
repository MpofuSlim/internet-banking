package zw.co.innbucks.online.banking.domain.enums;

/**
 * One row per action on a review — the event log is both the audit trail and the notes
 * timeline. NOTE is the only type that changes no state.
 */
public enum ReviewEventType {
	OPENED,                  // review created
	PROCESSED,               // processor advanced it
	APPROVED,                // approver approved
	REJECTED,                // rejected
	CLIENT_ACTION_REQUESTED, // parked for the client (TT "Request Info" / ID "Hold")
	RESUMED,                 // un-parked (client responded / BO released)
	SETTLED,                 // post-approval: settled off-system, SWIFT message uploaded, client told
	NOTE,                    // free-text note, no state change

	// --- Invoice discounting: the bank-side legs after the client's approval. All are recorded
	//     through recordEvent (no review state change) — for an invoice the authoritative status
	//     is the Invoice's own; the review row is the timeline container. ---
	HELD,                    // parked by the bank pending more information
	HOLD_RELEASED,           // returned to the review queue
	DISBURSEMENT_FAILED,     // an attempt did not pay the supplier
	DISBURSED,               // funds reached the settlement account
	RETRY_REQUESTED          // an officer re-drove a failed disbursement
}
