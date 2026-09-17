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
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "participants",
		indexes = {
				@Index(name = "participant_name_index", columnList = "name"),
				@Index(name = "participant_active_index", columnList = "active"),
				@Index(name = "participant_type_index", columnList = "participantType"),
				@Index(name = "participant_updated_index", columnList = "updated"),
				@Index(name = "participant_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class Participant extends AbstractEntity {

	private String          name;
	private String          email;
	@Enumerated(EnumType.STRING)
	private ParticipantType participantType;
	private boolean         active;
	@Enumerated(EnumType.STRING)
	private AuthType        authType;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean twoFactorAuthEnabled = true;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean rtgsStpEnabled = true;

	private String  tin;
	private String  taxpayerName;

	// @ColumnDefault is required on NOT NULL primitives added to an existing table:
	// without a SQL-level DEFAULT, ddl-auto=update's ALTER TABLE ... ADD COLUMN ... NOT NULL
	// fails on populated rows and the column silently never appears.
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean invoiceDiscountingSupplierEnabled = false;

	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean invoiceDiscountingDebtorEnabled = false;

	private BigDecimal discountingSupplierLimit;

	// Facility expiry sent to BR (p_AddRDLimitClients @ExpiryDate). Nullable date — safe ddl-auto add;
	// when null the BR side applies its default far-future expiry. Limit currency is USD-only for now
	// (serviceConfig.overdraftFacilityLimitCurrency); revisit if multi-currency facilities are needed.
	private LocalDate discountingSupplierLimitExpiry;

	// Pricing credit sets when it sizes the facility (UAT round 1 — I5 "allow it to be set by credit",
	// J3 "when setting the limit, interest rate must be set as well"). Percent p.a. and flat percent,
	// the same units the retired global settings used. There is NO global fallback: these are the only
	// source of a supplier's rates, so an invoice can be priced only for a supplier credit has priced.
	// Nullable on purpose — "a supplier must have rates" is a BUSINESS rule enforced by the service
	// guard, not the schema; a NOT NULL add would have to invent a rate for every existing row.
	private BigDecimal discountingDiscountRate;
	private BigDecimal discountingFeeRate;

	private BigDecimal discountingDebtorLimit;

	// --- Bank receivable-discounting facility (BankersRealm) ---
	// Bank client identifier (e.g. "012216") — captured by credit staff when enabling a supplier;
	// required before a supplier limit can sync to the bank.
	private String bankClientId;
	// The supplier's OD (facility) account at the bank — opened by the bank against the client id when
	// the supplier is enabled, captured here by credit (BR-1, option 3, 2026-09-16). It is what the
	// disbursement procs take as @AccountID: the application is raised on it, sanction credits it, and
	// the payout is transferred FROM it to the settlement account. Required once supplier-enabled.
	private String bankFacilityAccount;
	// Returned by p_AddRDLimitClients on first sync; sent back on later limit updates so the bank
	// amends the same facility (NewRecord=2) instead of creating a new one.
	private String bankLimitId;
	private String bankLimitRefNo;
}
