package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionStatus;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StpMessageActionRequestRepository extends JpaCrudRepository<StpMessageActionRequest> {

	/** The one-in-flight-per-message guard: any pending request blocks a new one on the same message. */
	Optional<StpMessageActionRequest> findFirstBySwiftMessageIdAndStatus(String swiftMessageId, StpMessageActionStatus status);

	long countByStatus(StpMessageActionStatus status);

	/** Row-badge decoration for one page of the messages list — one batched lookup, not N. */
	List<StpMessageActionRequest> findAllBySwiftMessageIdInAndStatus(Collection<String> swiftMessageIds,
	                                                          StpMessageActionStatus status);

}
