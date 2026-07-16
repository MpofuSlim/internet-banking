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
	currency,
	amount,
	beneficiary_bank,
	beneficiary_account,
	beneficiary_name,
	swift_code,
	purpose,
	charge_type,
	payment_basis,
	payment_type,
	narration,
	status,
	system_reference
}
