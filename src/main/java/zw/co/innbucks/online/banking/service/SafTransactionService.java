package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;

import java.util.List;

public interface SafTransactionService extends JpaCrudService<SafTransaction> {

	List<SafTransaction> getTransactions(TranStatus status, int limit);

	@Async
	void updateAsync(SafTransaction safTransaction);

}
