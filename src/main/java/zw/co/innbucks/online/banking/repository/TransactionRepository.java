package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.util.List;

public interface TransactionRepository extends JpaCrudRepository<Transaction> {

	List<Transaction> findAllByClientId(String clientId);
}
