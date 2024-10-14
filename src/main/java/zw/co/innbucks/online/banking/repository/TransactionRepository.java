package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.time.LocalDateTime;
import java.util.List;

public interface TransactionRepository extends JpaCrudRepository<Transaction> {

	List<Transaction> findAllByClientId(String clientId);

	List<Transaction> findAllByTypeAndExtendedTypeAndResponseCodeAndProcessedBetween(TranType type,
	                                                                                 ExtendedType extendedType,
	                                                                                 String responseCode,
	                                                                                 LocalDateTime startDateTime,
	                                                                                 LocalDateTime endDateTime);
}
