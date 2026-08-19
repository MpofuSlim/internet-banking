package zw.co.innbucks.online.banking.domain.enums;

/**
 * Column order of the STP messages CSV export (Apache Commons CSV header source).
 * One column per {@code SwiftMessageSummaryDto} field the portal works with — the export is the
 * screen's result set on disk, so it must carry everything the list and the detail hero identify a
 * payment by, including the resubmit count a double-payment check turns on.
 */
public enum StpMessageReportCsvHeader {
	date_received,
	direction,
	message_type,
	payment_reference,
	// "Tracking ID (UETR)" in the UI — constant across resubmits, so it is the column that groups a
	// payment's sends while payment_reference tells them apart.
	tracking_id_uetr,
	currency,
	amount,
	value_date,
	sender_account,
	sender_name,
	sender_bank_bic,
	beneficiary_account,
	beneficiary_name,
	beneficiary_bank_bic,
	status,
	resubmit_count,
	response_code,
	response_description
}
