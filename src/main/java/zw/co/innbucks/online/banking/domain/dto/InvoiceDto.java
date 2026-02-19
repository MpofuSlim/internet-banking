package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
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
	private String invoiceNumber;
	@NotNull(message = "Amount is required")
	@Positive(message = "Amount must be greater than zero")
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

	// --- Issuer (Supplier) Details ---
	@NotBlank(message = "Issuer name is required")
	private String issuerName;
	private String issuerAddress;
	private String issuerContactEmail;
	private String issuerContactPhone;
	private String issuerRegistrationNumber;

	// --- Debtor (Anchor) ---
	@NotBlank(message = "Anchor is required")
	private String anchorId;
	private String anchorName;
	private String anchorRegistrationNumber;
	private String anchorAddress;
	private String anchorContactEmail;

	// --- Status & Workflow ---
	private InvoiceStatus status;
	private String reference;

	// --- Client Approval ---
	private List<String> approvedBy = new ArrayList<>();
	private List<String> rejectedBy = new ArrayList<>();
	private String rejectedReason;

	// --- Back Office Review ---
	private String boReviewedBy;
	private String boReviewedByName;
	private String boApprovedBy;
	private String boApprovedByName;
	private String boRejectedBy;
	private String boRejectedByName;
	private String boRejectedReason;
	private boolean anchorVerified;
	private BigDecimal approvedAmount;
	private String adjustmentReason;

	// --- Seven Labs Integration ---
	private String externalInvoiceId;
	private String externalDealId;
	private String externalStatus;
	private BigDecimal discountRate;
	private BigDecimal discountAmount;
	private BigDecimal netAmount;
	private BigDecimal feeAmount;
	private Integer tenorDays;

	// --- Response ---
	private String responseCode;
	private String responseDescription;

	// --- Supporting Documents ---
	private String narration;
	private String documentPath;
	private String documentName;
}
