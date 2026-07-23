package zw.co.innbucks.online.banking.domain.enums;

public enum AttachmentCategory {
	INVOICE,
	BILL_OF_ENTRY,
	TELEGRAPHIC_TRANSFER_SUPPORTING,
	TELEGRAPHIC_TRANSFER_RESPONSE,
	// Back-office-uploaded SWIFT/MT103 settlement proof, shared with the client. Same access gate as the
	// other TT categories (TELEGRAPHIC_TRANSFER_VIEW) — never reuse it as free-form metadata.
	TELEGRAPHIC_TRANSFER_SWIFT,
	POP,
	BO_INFO_REQUEST_DOC,
	KYC_DOC,
	GENERIC
}
