package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecurringPaymentExecutionSummary {

	private long       totalExecutions;
	private BigDecimal totalAmount;
	private long       successfulExecutions;
	private BigDecimal successfulAmount;
	private long       failedExecutions;
	private BigDecimal failedAmount;
	private long       pendingExecutions;
	private BigDecimal pendingAmount;
}
