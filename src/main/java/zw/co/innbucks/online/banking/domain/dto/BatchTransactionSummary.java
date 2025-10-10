package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
public class BatchTransactionSummary {

	private long       totalEntries;
	private BigDecimal totalAmount;
	private long       failedEntries;
	private BigDecimal failedAmount;
	private long       successfulEntries;
	private BigDecimal successfulAmount;
	private long       pendingEntries;
	private BigDecimal pendingAmount;
	private long       verifiedEntries;


}
