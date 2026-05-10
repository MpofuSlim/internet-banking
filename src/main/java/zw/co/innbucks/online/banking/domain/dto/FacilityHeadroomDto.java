package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FacilityHeadroomDto {

	/** Supplier limit set by the bank, null = no limit configured. */
	private BigDecimal supplierLimit;

	/** Sum of outstanding invoices (not in REJECTED / CANCELLED / COMPLETED / ERROR). */
	private BigDecimal outstanding;

	/** supplierLimit - outstanding (or null if no limit). */
	private BigDecimal available;
}
