package zw.co.innbucks.online.banking.domain.enums;

/**
 * Column order of the invoice discounting CSV export (Apache Commons CSV header source).
 * The export is the back-office list's result set on disk, so it carries what the screen identifies
 * an invoice by PLUS the disbursement facts a reconciliation against Bankers Realm turns on —
 * attempts and the last response, which are the difference between "it failed" and "we do not know".
 */
public enum InvoiceReportCsvHeader {
	created,
	invoice_number,
	supplier,
	debtor,
	amount,
	currency,
	status,
	due_date,
	approved_amount,
	disbursed_amount,
	disbursement_reference,
	disbursed_at,
	disbursement_attempts,
	last_response
}
