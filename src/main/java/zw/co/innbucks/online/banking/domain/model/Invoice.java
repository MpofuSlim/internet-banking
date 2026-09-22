package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
				@Index(name = "invoices_debtor_participant_id_index", columnList = "debtorParticipantId"),
				@Index(name = "invoices_status_index", columnList = "status"),
				@Index(name = "invoices_created_index", columnList = "created"),
				@Index(name = "invoices_deleted_index", columnList = "deleted"),
				@Index(name = "invoices_invoice_number_index", columnList = "invoiceNumber")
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

	// --- Debtor (linked Participant) — id + name denormalized at initiation time.
	//     Other debtor details live on the Participant — fetch on demand. ---
	@Column(nullable = false)
	private String debtorParticipantId;
	@Column(nullable = false)
	private String debtorName;

	// --- Status & Workflow ---
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private InvoiceStatus status;
	private String reference;

	// --- Client Approval ---
	// text, not the varchar(255) default — converter-joined lists overflow 255 chars (see ServiceRequest)
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> approvedBy = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> rejectedBy = new ArrayList<>();
	private String rejectedReason;

	// --- Debtor (anchor) confirmation — the debtor's own users who confirmed the invoice, prepended like
	//     approvedBy. A decline lands in rejectedBy/rejectedReason with the debtor named, so the supplier's
	//     page tells a refusal by its own approvers apart from one by the debtor. ---
	// Marks a rejectedBy entry / rejectedReason as the DEBTOR's decision. The supplier's copy of the
	// invoice (InvoiceMapper.mapForSupplier) recognises it to swap the person for the company.
	public static final String DEBTOR_DECISION_PREFIX = "Debtor: ";
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> debtorConfirmedBy = new ArrayList<>();

	// When the supplier's OWN approval chain finished and the invoice left the supplier's hands
	// (the debtor leg opened). Neither the anchor nor the bank may see an invoice before this: an
	// invoice still with its maker's approvers is the supplier's internal business. Nullable — rows
	// raised before the debtor leg existed carry none, so the visibility rule also admits the
	// post-supplier statuses by name (see InvoiceRepository.LEFT_SUPPLIER).
	private LocalDateTime supplierApprovedAt;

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

	// --- External integration (loan / discounting reference returned by the integrated system) ---
	private String externalReference;
	private String externalStatus;
	// BR overdraft/loan account opened by the application stage — disbursement transfer source.
	// Together with externalReference (applicationId) + externalStatus (stage), this is the
	// resume state that lets a failed disbursement retry skip already-completed BR stages.
	private String loanAccount;
	@Column(nullable = false)
	@ColumnDefault("0")
	private int disbursementAttempts;
	// TRUE when the last attempt's outcome is UNKNOWN — BR may already have paid the supplier. Kept
	// as a real column rather than inferred from responseDescription text, because it is the flag
	// that stands between a retry and paying twice, and a reworded message must never silently
	// downgrade a double-pay risk into an ordinary failure. Cleared when a retry is authorised.
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean disbursementOutcomeUnknown;
	// Pricing SNAPSHOT, taken from the supplier's configured rates at submission. The record must keep
	// what the customer was quoted: a later change to the supplier's rates must not silently restate
	// what an in-flight invoice appeared to cost. feeRate was the only one of the six missing — the
	// other five existed from the first build and were never written by anything.
	private BigDecimal discountRate;
	private BigDecimal feeRate;
	private BigDecimal discountAmount;
	private BigDecimal netAmount;
	private BigDecimal feeAmount;
	private Integer tenorDays;

	// --- Disbursement audit (set when funds are credited to the supplier's settlement account) ---
	private LocalDateTime disbursedAt;
	// What actually reached the settlement account: the per-application balance BR returned at sanction
	// (the amount less the upfront charge BR deducted) — NOT the gross amount, since the charge is applied
	// at payout (D4/D8, 2026-09-16).
	private BigDecimal disbursedAmount;
	private String disbursementReference;
	// Read back from the sanction: the limit BR approved on the application, the charge it deducted
	// (v3 — the bank's OWN figure) and the account balance it left — the "Sanctioned / Charge deducted /
	// Transferred" rows on the details pages. bankChargeAmount is null on a v2 read-back, where the
	// charge can only be inferred as applied − balance.
	private BigDecimal bankApprovedLimit;
	private BigDecimal bankChargeAmount;
	private BigDecimal bankAvailableBalance;
	// The net BR said it would pay (v3 NetDisbursementAmount). Persisted so a RETRY after a failed
	// transfer can hand it back: the integration resumes past the sanction and pays whatever net it
	// is given, falling back to the balance — which v3 returns as 0.00, so without this every retry
	// was refused as "bank balance differs from the quoted charge" (found live 2026-09-22).
	private BigDecimal bankNetDisbursementAmount;

	/**
	 * The net the bank pays: its own figure when returned, else the limit it approved less the charge it
	 * deducted (how BR arrives at it — covers an invoice read back before the net was persisted), else
	 * null. Deliberately NOT the account balance: v3 reports it as 0.00 on a live sanction.
	 * <p>
	 * ApprovedLimit is THIS application's sanctioned amount, not the facility: application 2026000226
	 * (2026-09-22) returned 2,000.00 for a 2,000 invoice on a 60,000 facility, and the 17 Sep sample
	 * 750,000 for a 750,000 application. Were it ever the facility, BR-int's expected-net guard would
	 * refuse the transfer rather than pay it — the derivation can mislead a display, never a payment.
	 */
	public BigDecimal resolveBankNet() {
		if (bankNetDisbursementAmount != null) {
			return bankNetDisbursementAmount;
		}
		return bankApprovedLimit != null && bankChargeAmount != null
				? bankApprovedLimit.subtract(bankChargeAmount) : null;
	}

	/** The bank's charge: its own figure when returned, else inferred from what it left of the amount. */
	public BigDecimal resolveBankCharge() {
		if (bankChargeAmount != null) {
			return bankChargeAmount;
		}
		return bankAvailableBalance != null ? resolveDisbursementAmount().subtract(bankAvailableBalance) : null;
	}

	// --- Recourse terms ---
	// Snapshot of the recourse wording taken ONCE, when client authorization completes
	// (final approver). The final approver's accepted text is the binding version — the
	// INVOICE_DISCOUNTING_RECOURSE_TERMS setting can change later without rewriting history.
	@Column(columnDefinition = "TEXT")
	private String recourseTerms;

	// --- Response ---
	private String responseCode;
	private String responseDescription;

	@Column(columnDefinition = "TEXT")
	private String narration;

	@jakarta.persistence.Transient
	private String attachmentSessionId;

	// Upload-first sessions for the supporting documents (1..5); bound to the invoice at initiate, never persisted.
	@jakarta.persistence.Transient
	private List<String> attachmentSessionIds;

	// Acceptance flag carried from the submission request; enforced at initiate, never persisted.
	@jakarta.persistence.Transient
	private boolean recourseTermsAccepted;

	/** Amount actually advanced: BO's approved figure when lower, otherwise the invoice amount. */
	public BigDecimal resolveDisbursementAmount() {
		if (approvedAmount != null && approvedAmount.compareTo(amount) < 0) {
			return approvedAmount;
		}
		return amount;
	}
}
