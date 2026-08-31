package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;

import java.util.Optional;

public interface BackOfficeChangeRequestRepository extends JpaCrudRepository<BackOfficeChangeRequest> {

	/**
	 * The one-in-flight guard for operations that edit an existing thing: a second pending request for
	 * the same record AND the same operation is refused, so two makers cannot queue conflicting edits
	 * for one checker to untangle.
	 *
	 * <p>Scoped to the operation deliberately. Several operations target the client id itself — details,
	 * status, conversion, individual deletion — so an unqualified key would let a routine details edit
	 * waiting in the queue block an urgent deactivation of the same client, which is the one change
	 * nobody can afford to have queued behind another. A change to the same record by a DIFFERENT
	 * operation is still caught at apply time by the snapshot comparison, which is the check that
	 * actually protects against overwriting somebody else's work.
	 */
	Optional<BackOfficeChangeRequest> findFirstByTargetIdAndOperationAndStatus(
			String targetId, BackOfficeOperation operation, BackOfficeChangeRequestStatus status);

	long countByStatus(BackOfficeChangeRequestStatus status);

	Page<BackOfficeChangeRequest> findAllByStatusOrderByCreatedAsc(BackOfficeChangeRequestStatus status,
	                                                               Pageable pageable);

	/** The queue with no status filter — "everything, newest first", the history view's default. */
	Page<BackOfficeChangeRequest> findAllByOrderByCreatedDesc(Pageable pageable);

	/**
	 * The queue a department-scoped checker may actually act on: their own department's work PLUS
	 * requests carrying no department at all (a maker with no department is never refused by
	 * department segregation, so hiding their work would strand it).
	 *
	 * <p>Written as an explicit OR rather than a derived {@code GroupIdIn}: SQL {@code IN} never
	 * matches NULL, so a derived query would quietly drop exactly the department-less rows this is
	 * meant to keep.
	 */
	@Query("select r from BackOfficeChangeRequest r where r.status = :status "
			+ "and (r.groupId is null or r.groupId = :groupId) order by r.created asc")
	Page<BackOfficeChangeRequest> findQueueForGroup(@Param("status") BackOfficeChangeRequestStatus status,
	                                                @Param("groupId") String groupId, Pageable pageable);

	/**
	 * Counts EXACTLY what {@link #findQueueForGroup} lists. Kept as a mirrored pair on purpose — a
	 * tile whose number disagrees with the queue it opens is worse than no tile.
	 */
	@Query("select count(r) from BackOfficeChangeRequest r where r.status = :status "
			+ "and (r.groupId is null or r.groupId = :groupId)")
	long countQueueForGroup(@Param("status") BackOfficeChangeRequestStatus status,
	                        @Param("groupId") String groupId);

	@Query("select r from BackOfficeChangeRequest r where (r.groupId is null or r.groupId = :groupId) "
			+ "order by r.created desc")
	Page<BackOfficeChangeRequest> findAllForGroup(@Param("groupId") String groupId, Pageable pageable);
}
