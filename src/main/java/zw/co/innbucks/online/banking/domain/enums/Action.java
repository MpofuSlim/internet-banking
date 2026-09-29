package zw.co.innbucks.online.banking.domain.enums;

public enum Action {
	AUTH,
	TRANSACTION,
	BATCH_PAYMENT,
	SERVICE_REQUEST,
	ADD_CLIENT_ACCOUNT,
	REMOVE_CLIENT_ACCOUNT,
	ADD_BENEFICIARY,
	STANDING_ORDER,
	SERVICE_REQUEST_BATCH,
	STP_MESSAGE_RESUBMIT,
	INVOICE_DISCOUNTING,
	STP_MESSAGE_REPAIR,
	STP_MESSAGE_REPROCESS,
	CLIENT_ONBOARDING,
	CLIENT_MAINTENANCE,
	/** A corporate nominating its own ZIMRA TIN and tax-paying accounts. Self-service: the engine forces it
	 *  to SIMPLE whatever the participant's AuthType, and only the initiator may confirm it. */
	ZIMRA_REGISTRATION
}
