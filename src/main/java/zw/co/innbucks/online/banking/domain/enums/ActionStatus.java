package zw.co.innbucks.online.banking.domain.enums;

public enum ActionStatus {

	PENDING,
	EXPIRED,
	REJECTED,
	APPROVED,
	// Some but not all required approvals collected (EXTENDED second approver pending, or a
	// TIERED quorum still filling). The action stays open for further approvals.
	PARTIALLY_APPROVED,
	CANCELLED
}
