package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.TtRequest;

import java.util.Optional;

@Repository
public interface TtRequestRepository extends JpaCrudRepository<TtRequest> {

	Optional<TtRequest> findFirstByTransactionId(String transactionId);
}
