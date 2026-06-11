package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;

import java.math.BigDecimal;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "approval_tier_limits",
		indexes = {
				@Index(name = "atl_tier_id_index", columnList = "approval_tier_id"),
				@Index(name = "atl_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class ApprovalTierLimit extends AbstractEntity {

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "approval_tier_id", nullable = false)
	private ApprovalTier approvalTier;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Currency     currency;

	// Upper bound (inclusive) for this tier in this currency. The highest tier uses a
	// sentinel value (e.g. 999999999999.99) so every legal amount lands in some tier.
	@Column(nullable = false, precision = 19, scale = 2)
	private BigDecimal   maxAmount;

	// A tier holds at most one limit per currency, so currency is the natural identity
	// inside the parent Set. The inherited equals (AbstractEntity @Data: id/audit fields)
	// is all-null on unsaved limits and would collapse distinct currencies in a HashSet.
	@Override
	public boolean equals(Object o) {
		return o instanceof ApprovalTierLimit other && currency == other.currency;
	}

	@Override
	public int hashCode() {
		return currency == null ? 0 : currency.hashCode();
	}

}
