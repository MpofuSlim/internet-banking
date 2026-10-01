package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A corporate's invoice-discounting facility: whether it may discount (supplier) or be discounted against
 * (debtor), the limits and pricing credit set, and the bank's identifiers for it. Kept off
 * {@code participants} because only a handful of corporates ever carry one.
 * <p>
 * One row per participant that has ever been configured; <b>no row ≡ everything off</b>.
 * {@code participantId} is a plain id rather than a JPA association, like {@link DebtorSupplier}: the
 * enablement checks run on hot paths that never need the participant loaded, and an inverse lazy
 * {@code @OneToOne} is not lazy in Hibernate. A partial unique index on the live participant backstops
 * the one-row rule ({@code docs/db/idc-schema-indexes.sql}).
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "idc_facilities",
		indexes = {
				@Index(name = "idc_facilities_participant_index", columnList = "participant_id"),
				@Index(name = "idc_facilities_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class InvoiceDiscountingFacility extends AbstractEntity {

	@Column(name = "participant_id", nullable = false)
	private String participantId;

	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean supplierEnabled = false;

	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean debtorEnabled = false;

	// --- Supplier side ---
	@Column(precision = 19, scale = 2)
	private BigDecimal supplierLimit;

	// Facility expiry sent to the bank (p_AddRDLimitClients @ExpiryDate); it also caps the invoice due
	// dates the supplier may discount. Limit currency is serviceConfig.overdraftFacilityLimitCurrency.
	private LocalDate supplierLimitExpiry;

	// The supplier's OWN pricing, set by credit when it sizes the facility — percent p.a. and flat
	// percent. There is NO global fallback: an unpriced supplier's invoices cannot be priced. Nullable
	// on purpose — "a supplier must have rates" is a business rule the config save enforces. Four
	// decimals of headroom; the screen currently captures two.
	@Column(precision = 9, scale = 4)
	private BigDecimal discountRate;

	@Column(precision = 9, scale = 4)
	private BigDecimal feeRate;

	// --- Debtor side ---
	@Column(precision = 19, scale = 2)
	private BigDecimal debtorLimit;

	// --- The bank's receivable-discounting facility (BankersRealm) ---
	// Bank client identifier (e.g. "012216"); required before a supplier limit can sync to the bank.
	private String bankClientId;
	// The supplier's OD (facility) account at the bank: the disbursement raises the application on it
	// and transfers the payout out of it. Required once supplier-enabled.
	private String bankFacilityAccount;
	// Returned by p_AddRDLimitClients on first sync; sent back on later updates so the bank amends the
	// same facility (NewRecord=2) instead of creating another.
	private String bankLimitId;
	private String bankLimitRefNo;

	/** The all-off facility a participant with no row has. Never persisted by a read. */
	public static InvoiceDiscountingFacility none(String participantId) {
		return InvoiceDiscountingFacility.builder().participantId(participantId).build();
	}
}
