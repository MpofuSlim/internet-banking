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
				@Index(name = "invoices_debtor_id_index", columnList = "debtorId"),
				@Index(name = "invoices_status_index", columnList = "status"),
				@Index(name = "invoices_created_index", columnList = "created"),
				@Index(name = "invoices_deleted_index", columnList = "deleted")
		},
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_invoice_number_debtor_client",
						columnNames = {"invoiceNumber", "debtorId", "clientId"})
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

	// --- Supplier — name denormalized from Participant at initiation time for emails / spoofing prevention.
	//     Other supplier details (address, contact, reg number) live on Participant — fetch on demand. ---
	@Column(nullable = false)
	private String supplierName;

	// --- Debtor — id + name denormalized at initiation time.
	//     Other debtor details (address, contact, reg number) live on Debtor entity — fetch on demand. ---
	@Column(nullable = false)
	private String debtorId;
	@Column(nullable = false)
	private String debtorName;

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
	private BigDecimal approvedAmount;
	@Column(columnDefinition = "TEXT")
	private String adjustmentReason;

	// --- Back Office Hold ---
	private String heldBy;
	private String heldByName;
	@Column(columnDefinition = "TEXT")
	private String holdReason;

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
