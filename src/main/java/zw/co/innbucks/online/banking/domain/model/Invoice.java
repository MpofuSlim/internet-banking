package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "invoices",
		indexes = {
				@Index(name = "invoices_client_id_index", columnList = "clientId"),
				@Index(name = "invoices_anchor_id_index", columnList = "anchorId"),
				@Index(name = "invoices_status_index", columnList = "status"),
				@Index(name = "invoices_created_index", columnList = "created"),
				@Index(name = "invoices_deleted_index", columnList = "deleted")
		},
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_invoice_number_anchor_client",
						columnNames = {"invoiceNumber", "anchorId", "clientId"})
		})
@Where(clause = "deleted is null")
public class Invoice extends AbstractEntity {

	// --- Ownership ---
	private String clientId;
	private String initiatedBy;
	private String initiatorName;

	// --- Invoice Details ---
	@Column(nullable = false)
	private String invoiceNumber;
	@Column(nullable = false)
	private BigDecimal amount;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Currency currency;
	@Column(nullable = false)
	private LocalDate issueDate;
	@Column(nullable = false)
	private LocalDate dueDate;

	// --- Settlement ---
	@Column(nullable = false)
	private String settlementAccount;

	// --- Issuer (Supplier) Details — issuerName denormalized from Participant at initiation time ---
	@Column(nullable = false)
	private String issuerName;
	private String issuerAddress;
	private String issuerContactEmail;
	private String issuerContactPhone;
	private String issuerRegistrationNumber;

	// --- Debtor (Anchor) — denormalized from Anchor entity at initiation time ---
	@Column(nullable = false)
	private String anchorId;
	@Column(nullable = false)
	private String anchorName;
	private String anchorRegistrationNumber;
	private String anchorAddress;
	private String anchorContactEmail;

	// --- Status & Workflow ---
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private InvoiceStatus status;
	private String reference;

	// --- Client Approval ---
	@Convert(converter = StringListConverter.class)
	private List<String> approvedBy = new ArrayList<>();
	@Convert(converter = StringListConverter.class)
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
	@Column(columnDefinition = "TEXT")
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
	@Column(columnDefinition = "TEXT")
	private String narration;
	private String documentPath;
	private String documentName;
}
