package zw.co.innbucks.online.banking.domain.enums;

/**
 * Lifecycle of a back office change request. COMPLETED/FAILED describe the EXECUTION that follows
 * approval, not the approval itself — a FAILED request's approval still stands (the queued action is
 * consumed); the maker captures a fresh request once the problem is understood.
 *
 * <p>Its own enum rather than {@code TranStatus}: half of that enum's values are bulk-debit states
 * with no meaning here, and its COMPLETED does not mean "the post-approval handler ran".
 */
public enum BackOfficeChangeRequestStatus {

	PENDING_AUTHORIZATION,
	APPROVED,
	REJECTED,
	CANCELLED,
	COMPLETED,
	FAILED,
}
