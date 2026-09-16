package zw.co.innbucks.online.banking.domain.enums;

public enum InvoiceStatus {
	INITIATED,
	PARTIALLY_APPROVED,
	// The supplier's own approvers are done and the DEBTOR (anchor) is confirming the invoice under its
	// own approval rules — before the bank's review, which only starts at APPROVED. Non-terminal: it
	// counts toward both supplier and debtor exposure like every other in-flight state.
	PENDING_DEBTOR_APPROVAL,
	APPROVED,
	ON_HOLD,
	PENDING_BANK_APPROVAL,
	BANK_APPROVED,
	SUBMITTED,
	DISBURSED,
	MATURED,
	COMPLETED,
	OVERDUE,
	REJECTED,
	CANCELLED,
	ERROR
}
