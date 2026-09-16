package zw.co.innbucks.online.banking.domain.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/**
 * The rate an anchor suggested for a supplier — shown on the SUPPLIER's setup form as the starting
 * point for its own pricing, and named, so credit knows where the pre-filled figure came from.
 */
@Data
@Builder
public class SupplierRateSuggestionDto {

	private String     debtorName;
	private BigDecimal suggestedDiscountRate;
	private BigDecimal suggestedFeeRate;
}
