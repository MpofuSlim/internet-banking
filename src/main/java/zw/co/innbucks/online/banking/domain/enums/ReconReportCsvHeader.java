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
	// The reference the UPSTREAM knows the payment by — the ZimSwitch RRN for a ZIPIT, the provider's
	// reference for a utility payment. It is what the other side traces the money by, so without it recon
	// cannot match our row against theirs. Blank where the payment never left us (internal transfers) or
	// where the upstream never answered.
	upstream_reference,
	response_code,
	response_description
}
