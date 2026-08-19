package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.AmountBasis;
import zw.co.innbucks.online.banking.domain.enums.ChargeType;
import zw.co.innbucks.online.banking.domain.enums.PaymentBasis;
import zw.co.innbucks.online.banking.domain.enums.PaymentType;
import zw.co.innbucks.online.banking.domain.enums.PurposeOfPayment;
import zw.co.innbucks.online.banking.domain.enums.SourceOfFunds;

/**
 * TT form data the shared Transaction cannot carry — one-to-one with a TELEGRAPHIC
 * Transaction, saved through its own repository. PURE form data by design: no workflow
 * actors/timestamps here (the Back-Office Review event trail owns those) and no fields
 * Transaction already has (amount, beneficiary name/account, bank name/SWIFT — TT reuses
 * those columns exactly as RTGS does).
 *
 * The beneficiary address is STRUCTURED and every component is mandatory (street, building name,
 * suburb, town, country) — International Banking needs the full address on the SWIFT message, and
 * ISO 20022/CBPR+ rejects unstructured addresses from Nov 2026. Never collapse these into one
 * free-text column. Mandatory-ness is enforced in TransactionServiceImpl, not by nullable=false, so
 * the rule lives in one place.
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

	// Soft FK to the TELEGRAPHIC Transaction — deliberately not a JPA association (see the
	// telegraphicTransferRequest note on Transaction); Transaction carries the inverse as a
	// @Transient loaded on demand.
	@Column(name = "transaction_id", nullable = false, unique = true, length = 36)
	private String transactionId;

	// Beneficiary structured address
	// ISO 20022 / SWIFT CBPR+ structured-address component limits, so the data is ready to push to
	// SWIFT directly in a later release with no truncation: country 2, town 35, street 70, sub-division 35.
	@Column(name = "beneficiary_country", nullable = false, length = 2)
	private String beneficiaryCountry;
	@Column(name = "beneficiary_town", nullable = false, length = 35)
	private String beneficiaryTown;
	@Column(name = "beneficiary_street", length = 70)
	private String beneficiaryStreet;
	// ISO 20022 BldgNm (the building's NAME, max 35) — distinct from BldgNb, the number, which the
	// street line carries. International Banking requires it on every wire.
	@Column(name = "beneficiary_building_name", length = 35)
	private String beneficiaryBuildingName;
	@Column(name = "beneficiary_suburb", length = 35)
	private String beneficiarySuburb;

	/** Human-readable country for display (derived from the stored ISO code; not persisted). */
	public String getBeneficiaryCountryName() {
		return zw.co.innbucks.online.banking.util.CountryUtils.displayName(beneficiaryCountry);
	}
	@Column(name = "branch_code", length = 50)
	private String branchCode;
	@Column(name = "sort_code", length = 50)
	private String sortCode;

	// Payment details
	// Was free text before UAT settled on the fixed goods/services split. TT has never been live, so
	// the column converts to an enum cleanly — pre-existing UAT rows carrying prose must be cleared
	// before boot (Hibernate cannot read a value that is not a constant). Length stays 500 because
	// ddl-auto never narrows the original varchar(500).
	@Enumerated(EnumType.STRING)
	@Column(name = "purpose_of_payment", nullable = false, length = 500)
	private PurposeOfPayment purposeOfPayment;
	@Column(name = "purpose_code", length = 35)
	private String purposeCode;
	@Enumerated(EnumType.STRING)
	@Column(name = "charge_type", nullable = false, length = 10)
	private ChargeType chargeType;
	// The basis decides which references below are mandatory, and which are cleared on save
	// (TransactionServiceImpl.applyPaymentBasis) — a field belonging to the other basis is never persisted.
	// @ColumnDefault is what lets ddl-auto ADD this NOT NULL column to a table that already holds wires:
	// without it Postgres rejects the ALTER and the app will not boot. The app always writes the column,
	// so the default never decides a real payment — but requests captured BEFORE this release have no
	// basis recorded, and land on ADVANCE_PAYMENT. Those that are really credit terms (they carry a Bill
	// of Entry) are corrected by PART B of docs/db/telegraphic-transfer-round1.sql.
	@Enumerated(EnumType.STRING)
	@Column(name = "payment_basis", nullable = false, length = 20)
	@ColumnDefault("'ADVANCE_PAYMENT'")
	private PaymentBasis paymentBasis;
	// Nullable: a sub-choice of ADVANCE_PAYMENT only. Credit terms carry no full/part split.
	// This column WAS NOT NULL. ddl-auto only ever adds or widens — it never drops a NOT NULL — so the
	// database keeps enforcing the old rule and the first credit-terms wire fails to insert until PART A
	// of docs/db/telegraphic-transfer-round1.sql has run. That script is not optional.
	@Enumerated(EnumType.STRING)
	@Column(name = "payment_type", length = 10)
	private PaymentType paymentType;
	@Column(name = "invoice_no", length = 100)
	private String invoiceNo;
	@Column(name = "bill_of_entry_no", length = 100)
	private String billOfEntryNo;
	@Column(name = "delivery_period_days")
	private Integer deliveryPeriodDays;
	@Column(name = "destination_currency", nullable = false, length = 10)
	private String destinationCurrency;

	// Where the FCA funds the wire draws on come from — mandatory for exchange-control reporting.
	// DB-nullable on purpose: a nullable enum column ADDs cleanly to a table that already holds wires,
	// whereas a NOT NULL enum ADD needs a @ColumnDefault and still risks the ALTER. The rule that it is
	// required lives in TransactionServiceImpl.validateTelegraphicTransfer, alongside the other TT rules.
	@Enumerated(EnumType.STRING)
	@Column(name = "source_of_funds", length = 40)
	private SourceOfFunds sourceOfFunds;

	// Which side of the wire the amount fixes: what leaves the source account, or what the
	// beneficiary receives (Transaction.currency is denominated accordingly — see AmountBasis).
	// DB-nullable for the same reason as source_of_funds: a nullable enum column ADDs cleanly to a
	// table that already holds wires; requiredness lives in validateTelegraphicTransfer. Null on
	// wires captured before the field existed — those amounts were always beneficiary-side.
	@Enumerated(EnumType.STRING)
	@Column(name = "amount_basis", length = 40)
	private AmountBasis amountBasis;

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
