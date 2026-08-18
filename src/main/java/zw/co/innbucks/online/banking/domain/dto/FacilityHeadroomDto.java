package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FacilityHeadroomDto {

	/** Supplier limit set by the bank, null = no limit configured. */
	private BigDecimal supplierLimit;

	/** Facility expiry — invoices may not be due after this date. Null = no expiry set. */
	private LocalDate limitExpiry;

	/** Sum of outstanding invoices (not in REJECTED / CANCELLED / COMPLETED / ERROR). */
	private BigDecimal outstanding;

	/** supplierLimit - outstanding (or null if no limit). */
	private BigDecimal available;

	/** Drives the headroom card colour + copy. Derived in the service. */
	private State state;

	public enum State {
		/** Available > 20% of supplier limit. Neutral card. */
		HEALTHY,
		/** Available ≤ 20% of supplier limit, still positive. Soft-warning card. */
		WARNING,
		/** Available negative (outstanding exceeds limit). Soft-danger card. */
		EXCEEDED
	}
}
