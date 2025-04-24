package zw.co.innbucks.online.banking.domain.dto;

import java.math.BigDecimal;

public interface BatchTransactionSummary {

	long getTotalEntries();
	BigDecimal getTotalAmount();
	long getFailedEntries();
	BigDecimal getFailedAmount();
	long getSuccessfulEntries();
	BigDecimal getSuccessfulAmount();
	long getPendingEntries();
	BigDecimal getPendingAmount();

}
