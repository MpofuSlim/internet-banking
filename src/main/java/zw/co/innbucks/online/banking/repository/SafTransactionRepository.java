package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;

import java.util.List;

@Repository
public interface SafTransactionRepository extends JpaCrudRepository<SafTransaction> {

	// Bounded: the SAF poller takes one capped page per run instead of loading every matching row
	// into heap at once (volume is unbounded as failed-credit reversals accumulate).
	List<SafTransaction> getAllByStatus(TranStatus status, Pageable pageable);

}
