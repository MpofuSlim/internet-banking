package zw.co.innbucks.online.banking.domain.enums;

/**
 * Lifecycle of an STP action request. COMPLETED/FAILED describe the TRUSTLINK call made after
 * approval — a FAILED request's approval still stands (the queued action is consumed); the maker
 * raises a fresh request once the upstream problem is understood.
 */
public enum StpMessageActionStatus {
	PENDING_AUTHORIZATION,
	APPROVED,
	REJECTED,
	CANCELLED,
	COMPLETED,
	FAILED,
}
