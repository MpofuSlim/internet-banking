package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;

import java.util.List;

public interface SafTransactionService extends JpaCrudService<SafTransaction> {

	List<SafTransaction> getTransactions(TranStatus status, int limit);

	/** Atomically claims a SAF row for reversal ({@code from} → {@code to}); returns 1 if this node won
	 *  the row, 0 if another node/cycle already claimed it. See
	 *  {@link zw.co.innbucks.online.banking.repository.SafTransactionRepository#claimForReversal}. */
	int claimForReversal(String id, TranStatus from, TranStatus to);

	/** How many rows of this kind the transaction has, in any state. Nothing in the database stops a second
	 *  one — see {@link zw.co.innbucks.online.banking.repository.SafTransactionRepository#countByTransactionAndType}. */
	long countFor(String transactionId, SafType type);

	@Async
	void updateAsync(SafTransaction safTransaction);

}
