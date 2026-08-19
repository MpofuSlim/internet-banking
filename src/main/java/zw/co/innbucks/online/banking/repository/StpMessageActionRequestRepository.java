package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

	/** The whole approval queue, oldest work first — what the checker's queue panel lists. */
	List<StpMessageActionRequest> findAllByStatusOrderByCreatedAsc(StpMessageActionStatus status);

	/** Every request ever raised on one message, oldest first — the details page's action history. */
	List<StpMessageActionRequest> findAllBySwiftMessageIdOrderByCreatedAsc(String swiftMessageId);

	/**
	 * The approval queue a department-scoped checker may actually act on: their own department's
	 * work, PLUS requests carrying no department at all (a maker with no department is never
	 * refused by validateDepartmentSegregation, so hiding their work would strand it).
	 * <p>
	 * Written as an explicit OR rather than a derived {@code GroupIdIn}: SQL {@code IN} never
	 * matches NULL, so a derived query would quietly drop exactly the department-less rows this
	 * is meant to keep.
	 */
	@Query("select r from StpMessageActionRequest r where r.status = :status "
			+ "and (r.groupId is null or r.groupId = :groupId) order by r.created asc")
	List<StpMessageActionRequest> findQueueForGroup(@Param("status") StpMessageActionStatus status,
	                                                @Param("groupId") String groupId);

	/**
	 * Counts EXACTLY what {@link #findQueueForGroup} lists. Kept as a mirrored pair on purpose —
	 * the tile's number and the queue it opens must never disagree.
	 */
	@Query("select count(r) from StpMessageActionRequest r where r.status = :status "
			+ "and (r.groupId is null or r.groupId = :groupId)")
	long countQueueForGroup(@Param("status") StpMessageActionStatus status,
	                        @Param("groupId") String groupId);

}
