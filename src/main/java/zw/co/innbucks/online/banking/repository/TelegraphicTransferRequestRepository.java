package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface TelegraphicTransferRequestRepository extends JpaCrudRepository<TelegraphicTransferRequest> {

	Optional<TelegraphicTransferRequest> findFirstByTransactionId(String transactionId);

	/** Bulk companion for report/list paths — one query instead of one per transaction. */
	List<TelegraphicTransferRequest> findByTransactionIdIn(Collection<String> transactionIds);
}
