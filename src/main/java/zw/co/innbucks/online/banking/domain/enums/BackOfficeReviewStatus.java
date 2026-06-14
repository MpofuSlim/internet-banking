package zw.co.innbucks.online.banking.domain.enums;

/**
 * Workflow state of a back-office review. APPROVED and REJECTED are terminal — a
 * resubmission is a new resource and a new review; the subsystem never reopens one.
 */
public enum BackOfficeReviewStatus {
	PENDING_PROCESSING,      // awaiting the processor (maker)
	PENDING_APPROVAL,        // processor done; awaiting the approver (checker)
	PENDING_CLIENT_ACTION,   // parked — client info requested / on hold
	APPROVED,                // terminal — both steps passed
	REJECTED;                // terminal — rejected at any stage

	public boolean isTerminal() {
		return this == APPROVED || this == REJECTED;
	}
}
