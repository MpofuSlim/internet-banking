package zw.co.innbucks.online.banking.domain.enums;

/**
 * Whose approvers refused an invoice. The supplier's page must tell a refusal by its own approvers apart
 * from the debtor (anchor) declining it — and must name the debtor COMPANY, never the debtor's staff.
 */
public enum InvoiceDecisionParty {
	/** The supplier's own approvers rejected it before it reached the debtor. */
	SUPPLIER,
	/** The debtor declined to confirm it. */
	DEBTOR
}
