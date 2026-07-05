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

	// Fundable amount: the sum of ONLY the children still in PENDING_BULK_DEBIT — i.e. the entries the
	// bulk-debit job will actually disburse. Distinct from totalAmount (every child, incl. rejected/failed)
	// and from pendingAmount (a broader 4-status bucket). The debit must charge this, not the full total,
	// or per-entry rejected/failed children strand surplus in bulk suspense (reversals are disabled).
	private BigDecimal bulkDebitAmount;

}
