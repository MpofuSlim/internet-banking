package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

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

	/** BR client identifier from InvoiceDiscountingFacility.bankClientId. */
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

	// --- Sanction-time charge (BR v2 procs, BR-2 answered 2026-09-16) ---
	/** ONE flat percent of the sanctioned amount, deducted by BR at sanction (p_ReceivableSanction
	 *  @UpfrontPecent). Decimals accepted; 0 = no deduction. Derived from the pricing snapshot the
	 *  supplier was quoted, so what was shown IS what is charged. */
	private BigDecimal upfrontChargePercent;
	/** What we expect BR to hand back as the per-application balance after the charge (amount less
	 *  amount x percent, 2 dp). The integration transfers the balance BR returns and refuses the
	 *  transfer when it differs from this by more than 0.01 — the guard that what the supplier was
	 *  shown equals what is paid. */
	private BigDecimal expectedNet;

	// --- Read back from the sanction result set (v3, BR sample 2026-09-17) ---
	private String sanctionStatus;
	// the ACCOUNT's balance after the sanction — read-back only; a v2 integration's transfer figure
	private BigDecimal availableBalance;
	private BigDecimal approvedLimit;
	// THIS application's figures: what BR deducted and what it transferred
	private BigDecimal chargeAmount;
	private BigDecimal netDisbursementAmount;
}
