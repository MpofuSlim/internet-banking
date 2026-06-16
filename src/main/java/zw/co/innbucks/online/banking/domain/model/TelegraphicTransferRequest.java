package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.ChargeType;
import zw.co.innbucks.online.banking.domain.enums.PaymentType;

/**
 * TT form data the shared Transaction cannot carry — one-to-one with a TELEGRAPHIC
 * Transaction, saved through its own repository. PURE form data by design: no workflow
 * actors/timestamps here (the Back-Office Review event trail owns those) and no fields
 * Transaction already has (amount, beneficiary name/account, bank name/SWIFT — TT reuses
 * those columns exactly as RTGS does).
 *
 * The beneficiary address is STRUCTURED (country + town mandatory, two optional 70-char
 * lines) — ISO 20022/CBPR+ rejects unstructured addresses from Nov 2026; never collapse
 * these into one free-text column.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "telegraphic_transfer_requests",
		indexes = {
				@Index(name = "idx_telegraphic_transfer_request_transaction_id", columnList = "transaction_id", unique = true),
				@Index(name = "idx_telegraphic_transfer_request_deleted", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class TelegraphicTransferRequest extends AbstractEntity {

	@Column(name = "transaction_id", nullable = false, unique = true, length = 36)
	private String transactionId;

	// Owning side of the Transaction <-> request one-to-one, joined on the Transaction PK
	// (order-safe). Read-only: the transaction_id column is written via the transactionId field
	// above; this exists so Transaction can map the inverse with mappedBy.
	@OneToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "transaction_id", referencedColumnName = "id", insertable = false, updatable = false)
	private Transaction transaction;

	// Beneficiary structured address
	@Column(name = "beneficiary_country", nullable = false, length = 2)
	private String beneficiaryCountry;
	@Column(name = "beneficiary_town", nullable = false, length = 100)
	private String beneficiaryTown;
	@Column(name = "beneficiary_address_line1", length = 70)
	private String beneficiaryAddressLine1;
	@Column(name = "beneficiary_address_line2", length = 70)
	private String beneficiaryAddressLine2;
	@Column(name = "branch_code", length = 50)
	private String branchCode;
	@Column(name = "sort_code", length = 50)
	private String sortCode;

	// Payment details
	@Column(name = "purpose_of_payment", nullable = false, length = 500)
	private String purposeOfPayment;
	@Column(name = "purpose_code", length = 35)
	private String purposeCode;
	@Enumerated(EnumType.STRING)
	@Column(name = "charge_type", nullable = false, length = 10)
	private ChargeType chargeType;
	@Enumerated(EnumType.STRING)
	@Column(name = "payment_type", nullable = false, length = 10)
	private PaymentType paymentType;
	@Column(name = "invoice_no", length = 100)
	private String invoiceNo;
	@Column(name = "bill_of_entry_no", length = 100)
	private String billOfEntryNo;
	@Column(name = "delivery_period_days")
	private Integer deliveryPeriodDays;
	@Column(name = "destination_currency", nullable = false, length = 10)
	private String destinationCurrency;

	// Beneficiary bank country (name + SWIFT live on Transaction, as with RTGS)
	@Column(name = "beneficiary_bank_country", length = 100)
	private String beneficiaryBankCountry;

	// Intermediary bank (denormalized from the directory — no FK)
	@Column(name = "has_intermediary_bank", nullable = false)
	private boolean hasIntermediaryBank;
	@Column(name = "intermediary_bank_name")
	private String intermediaryBankName;
	@Column(name = "intermediary_bank_swift_code", length = 11)
	private String intermediaryBankSwiftCode;
	@Column(name = "intermediary_bank_iban", length = 50)
	private String intermediaryBankIban;
	@Column(name = "intermediary_bank_country", length = 100)
	private String intermediaryBankCountry;
}
