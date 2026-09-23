package zw.co.innbucks.online.banking.domain.enums;

/**
 * How far BankersRealm's disbursement chain got for an invoice — the resume state that lets a retried
 * disbursement skip the stages the bank already completed. Null until the bank has answered once.
 */
public enum DisbursementStage {
	/** The application is raised at the bank; the sanction has not happened yet. */
	APPLIED,
	/** The bank sanctioned the application; only the transfer to the settlement account remains. */
	SANCTIONED
}
