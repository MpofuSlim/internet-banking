package zw.co.innbucks.online.banking.domain.dto;

import java.math.BigDecimal;

public interface TransactionSummary {

	String getType();

	String getCurrency();

	BigDecimal getTotalAmount();

	Long getCount();

	String getImttWaiverReason();
}
