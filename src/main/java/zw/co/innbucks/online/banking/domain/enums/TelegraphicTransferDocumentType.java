package zw.co.innbucks.online.banking.domain.enums;

/**
 * What a telegraphic transfer supporting document actually IS, as labelled by the client — so the
 * International Banking reviewer can see at a glance what they have been sent without opening each file.
 *
 * Deliberately NOT folded into {@link AttachmentCategory}: category is load-bearing twice over — it
 * keys the upload-policy lookup (AttachmentPolicies) and the back-office authorization gate (an INVOICE
 * category resolves to INVOICE_DISCOUNTING_VIEW, which an International Banking officer does not hold).
 * Reusing it here would fail every upload and lock reviewers out of their own client's invoice. This is
 * orthogonal, optional metadata; the category stays TELEGRAPHIC_TRANSFER_SUPPORTING.
 */
public enum TelegraphicTransferDocumentType {
	INVOICE,
	BILL_OF_ENTRY,
	RBZ_DECLARATION,
	EXCHANGE_CONTROL_APPROVAL,
	OTHER,
	// Uploaded by International Banking (not the client) at settlement — the SWIFT/MT103 message that
	// proves the wire was sent. Shared with the client as the confirmation of a completed transfer.
	SWIFT_MESSAGE
}
