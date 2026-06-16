package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;

import java.util.Optional;

@Repository
public interface TelegraphicTransferRequestRepository extends JpaCrudRepository<TelegraphicTransferRequest> {

	Optional<TelegraphicTransferRequest> findFirstByTransactionId(String transactionId);
}
