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
	NOTE                     // free-text note, no state change
}
