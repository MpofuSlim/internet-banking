package zw.co.innbucks.online.banking.domain.enums;

public enum TranStatus {

	ABORTED,
	ERROR,
	PENDING,
	EXPIRED,
	APPROVED,
	REJECTED,
	COMPLETED,
	CANCELLED,
	INITIATED,
	PENDING_VERIFICATION,
	PENDING_BULK_DEBIT,
	PROCESSING_BULK_DEBIT,   // intermediate: a node has atomically claimed the batch for bulk debit
	SCHEDULED,
	SUBMITTED,
	PROCESSING,
	AUTH_APPROVED,
	BULK_DEBIT_FAILED,
	BULK_DEBIT_APPROVED,
	PARTIALLY_APPROVED,

}
