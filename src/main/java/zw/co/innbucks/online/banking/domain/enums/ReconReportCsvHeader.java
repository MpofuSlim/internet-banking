package zw.co.innbucks.online.banking.domain.enums;

public enum ReconReportCsvHeader {
	date_time,
	type,
	source_account,
	currency,
	amount,
	beneficiary_bank,
	beneficiary_account,
	narration,
	system_reference,
	// The basket debit an entry was funded by, so recon can tie each individual payment back to the single
	// bulk debit on the customer's statement. Blank for anything not debited as part of a basket.
	bulk_debit_reference,
	response_code,
	response_description
}
