package zw.co.innbucks.online.banking.domain.enums;

/**
 * Column order of the back-office TT CSV report (Apache Commons CSV header source).
 * Mirrors the RTGS report's column names and order for the shared fields so the two
 * reports feel the same, then appends the TT-specific columns.
 */
public enum TelegraphicTransferReportCsvHeader {
	date_submitted,
	client_name,
	source_account,
	// Two distinct currencies: what leaves the source account vs what the beneficiary receives — the
	// wire may pay a currency the account does not hold (Round 2: International Banking need both).
	funding_currency,
	payment_currency,
	amount,
	// Which side of the wire the amount fixes: deducted from the source account, or received by the
	// beneficiary (the client chooses on the form; the amount is denominated accordingly).
	amount_basis,
	beneficiary_bank,
	beneficiary_account,
	beneficiary_name,
	beneficiary_country,
	swift_code,
	source_of_funds,
	purpose,
	charge_type,
	payment_basis,
	payment_type,
	narration,
	status,
	system_reference
}
