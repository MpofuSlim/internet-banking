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
	/** The debtor's (anchor's) confirmation of an invoice a supplier raised against it — queued against the
	 *  DEBTOR participant once the supplier's own approval leg completes, decided under the debtor's AuthType. */
	INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION,
	STP_MESSAGE_REPAIR,
	STP_MESSAGE_REPROCESS,
	CLIENT_ONBOARDING,
	CLIENT_MAINTENANCE,
	/** A corporate nominating its own ZIMRA TIN and tax-paying accounts. Self-service: the engine forces it
	 *  to SIMPLE whatever the participant's AuthType, and only the initiator may confirm it. */
	ZIMRA_REGISTRATION,
	/** The bank paying its OWN ZIMRA domestic tax from the back office. A Transaction like any other, but
	 *  under its own action so the engine answers to ZIMRA_TAX_PAY_INITIATE / _APPROVE instead of the
	 *  transfer pair every teller holds. Chosen inside TransactionServiceImpl.initiate, never by a caller. */
	BANK_TAX_PAYMENT
}
