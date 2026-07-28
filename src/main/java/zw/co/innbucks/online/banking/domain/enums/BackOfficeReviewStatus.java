package zw.co.innbucks.online.banking.domain.enums;

/**
 * Workflow state of a back-office review. SETTLED and REJECTED are terminal — a
 * resubmission is a new resource and a new review; the subsystem never reopens one.
 *
 * APPROVED is NOT terminal for a telegraphic transfer: it means International Banking authorised the
 * wire, but the money only moves when they settle it off-system (forex, SWIFT, core banking) and come
 * back to CONFIRM it. That confirmation is the SETTLED step — only then does the client see "Completed"
 * and receive the SWIFT message. Without the extra stage the client was told "Completed" the moment the
 * supervisor approved, hours before the funds actually left (Round 2 UAT).
 */
public enum BackOfficeReviewStatus {
	PENDING_PROCESSING,      // awaiting the processor (maker)
	PENDING_APPROVAL,        // processor done; awaiting the approver (checker)
	PENDING_CLIENT_ACTION,   // parked — client info requested / on hold
	APPROVED,                // authorised — awaiting off-system settlement + SWIFT confirmation
	SETTLED,                 // terminal — settled, SWIFT message shared, client told "Completed"
	REJECTED;                // terminal — rejected at any stage

	public boolean isTerminal() {
		return this == SETTLED || this == REJECTED;
	}
}
