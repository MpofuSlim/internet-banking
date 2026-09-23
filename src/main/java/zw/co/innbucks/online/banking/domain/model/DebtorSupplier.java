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
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

import java.math.BigDecimal;

/**
 * One supplier on a debtor's (anchor's) approved supplier list — the anchor-led side of invoice
 * discounting.
 *
 * The anchor hands the bank a list of suppliers it will accept invoices from, each with the rate the
 * anchor negotiated. Credit captures that list here, against the DEBTOR corporate, and it does two jobs:
 * it GATES submission (a supplier may only discount an invoice against an anchor that lists them — the
 * debtor picker on the submission form shows nothing else) and it PRE-FILLS the supplier's own pricing
 * when credit later sets that supplier up (the suggested rates are a starting point; the rate that is
 * actually charged is the one on the supplier's {@link InvoiceDiscountingFacility}, which credit may set
 * differently).
 *
 * Both sides are participant ids rather than JPA associations on purpose: the row is read on the
 * submission hot path (one exists-check per invoice) and nothing there needs either participant loaded.
 *
 * Removal is a soft delete, so the same pair may be listed again later without colliding with the row
 * that used to exist. A partial unique index on the live pair backstops the service's pre-check
 * ({@code docs/db/idc-schema-indexes.sql}).
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "idc_debtor_suppliers",
		indexes = {
				@Index(name = "idc_debtor_suppliers_debtor_index", columnList = "debtorParticipantId"),
				@Index(name = "idc_debtor_suppliers_supplier_index", columnList = "supplierParticipantId")
		})
@Where(clause = "deleted is null")
public class DebtorSupplier extends AbstractEntity {

	/** The anchor the list belongs to. */
	@Column(nullable = false)
	private String debtorParticipantId;

	/** The corporate the anchor will accept invoices from. Need not be set up as a supplier yet. */
	@Column(nullable = false)
	private String supplierParticipantId;

	// The anchor's suggested pricing for this supplier. Optional: an anchor may list a supplier without
	// pricing them, in which case credit sets the rates unaided at supplier setup. Same (9,4) as the
	// facility's own rates, so a suggestion can never carry more precision than the price it seeds.
	@Column(precision = 9, scale = 4)
	private BigDecimal suggestedDiscountRate;

	@Column(precision = 9, scale = 4)
	private BigDecimal suggestedFeeRate;

	/** The back office user who captured the entry — belt and braces beside the audit record. */
	private String capturedBy;
	private String capturedByName;
}
