package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mirror of bankers-realm-integration's InvoiceDiscountingDetails — the context payload
 * carried in TransactionDto.additionalData under the INVOICE_DISCOUNTING_DETAILS key.
 * Field names are the wire contract; keep both sides in sync.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class OverdraftFacilityDetailsDto {

	/** BR client identifier from Participant.bankClientId. */
	private String clientId;

	// --- Limit upsert ---
	/** Present means BR updates the existing facility (NewRecord=2) instead of creating one. */
	private String limitId;
	private String limitRefNo;

	// --- Disbursement chain resume state ---
	private String applicationId;
	private String loanAccountId;
	private boolean sanctioned;

	/** ISO date (yyyy-MM-dd) — facility/OD expiry; the invoice due date for disbursements. */
	private String expiryDate;
	private String reviewDate;
}
