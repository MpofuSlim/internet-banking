package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.DisbursementStage;
import zw.co.innbucks.online.banking.domain.enums.InvoiceDecisionParty;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvoiceDto extends BaseDto {

	// --- Ownership ---
	private String clientId;
	private String initiatedBy;
	private String initiatorName;

	// --- Invoice Details ---
	@NotBlank(message = "Invoice number is required")
	@Size(max = 255, message = "Invoice number must not exceed 255 characters")
	private String invoiceNumber;
	@NotNull(message = "Amount is required")
	@Positive(message = "Amount must be greater than zero")
	@Digits(integer = 17, fraction = 2, message = "Amount must have at most 2 decimal places")
	private BigDecimal amount;
	@NotNull(message = "Currency is required")
	private Currency currency;
	@NotNull(message = "Issue date is required")
	private LocalDate issueDate;
	@NotNull(message = "Due date is required")
	private LocalDate dueDate;

	// --- Settlement ---
	@NotBlank(message = "Settlement account is required")
	private String settlementAccount;

	// --- Supplier — name denormalized server-side from current participant ---
	private String supplierName;

	// --- Debtor (linked Participant) ---
	@NotBlank(message = "Debtor is required")
	private String debtorParticipantId;
	private String debtorName;

	// --- Status & Workflow ---
	private InvoiceStatus status;
	// What the CLIENT is told the status is — derived in InvoiceMapper, never persisted. ERROR is
	// the bank's internal recovery state and splits, for the customer, into PROCESSING_PAYOUT
	// (bank-approved, payout being re-driven) vs SUBMISSION_FAILED (the approval action never
	// queued — resubmitting is the fix); every other status passes through unchanged.
	private String clientDisplayStatus;
	private String reference;

	// --- Client Approval ---
	private List<String> approvedBy = new ArrayList<>();
	private List<String> rejectedBy = new ArrayList<>();
	private List<String> debtorConfirmedBy = new ArrayList<>();
	private String rejectedReason;
	private InvoiceDecisionParty rejectedByParty;

	// --- Back Office Review ---
	private String boReviewedBy;
	private String boReviewedByName;
	private String boApprovedBy;
	private String boApprovedByName;
	private String boRejectedBy;
	private String boRejectedByName;
	private String boRejectedReason;
	private BigDecimal approvedAmount;
	private String adjustmentReason;

	// --- Back Office Hold ---
	private String heldBy;
	private String heldByName;
	private String holdReason;

	// --- Bank disbursement (BankersRealm) — the application id and how far the chain got ---
	private String bankApplicationId;
	private DisbursementStage disbursementStage;
	/** BR overdraft/loan account opened by the application stage — the disbursement transfer source. */
	private String loanAccount;
	private int disbursementAttempts;
	/** The last attempt may already have paid the supplier — a retry needs explicit BR verification. */
	private boolean disbursementOutcomeUnknown;
	private BigDecimal discountRate;
	private BigDecimal feeRate;
	private BigDecimal discountAmount;
	private BigDecimal netAmount;
	private BigDecimal feeAmount;
	private Integer tenorDays;

	// --- Disbursement audit ---
	private java.time.LocalDateTime disbursedAt;
	private BigDecimal disbursedAmount;
	private String disbursementReference;
	private BigDecimal bankApprovedLimit;
	private BigDecimal bankChargeAmount;
	private BigDecimal bankAvailableBalance;
	private BigDecimal bankNetDisbursementAmount;

	// --- Response ---
	private String responseCode;
	private String responseDescription;

	// --- Supporting Documents ---
	@Size(max = 1000, message = "Narration must not exceed 1000 characters")
	private String narration;
	private String attachmentSessionId;
	/** Upload-first sessions for the supporting documents (1..5), bound to the invoice at initiate. */
	private List<String> attachmentSessionIds;

	// --- Recourse terms ---
	private boolean recourseTermsAccepted;   // input: initiator's acceptance at submission
	private String  recourseTerms;           // output: binding wording snapshotted at final approval
}
