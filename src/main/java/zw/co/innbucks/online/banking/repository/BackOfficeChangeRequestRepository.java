package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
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

	/**
	 * The pending CREATES, for the capture-time username guard. A create targets no record yet, so it
	 * sits outside the one-in-flight index and the only key it has is the username inside its payload.
	 */
	List<BackOfficeChangeRequest> findAllByOperationInAndStatus(Collection<BackOfficeOperation> operations,
	                                                            BackOfficeChangeRequestStatus status);

	/**
	 * Counts requests left in a status since a moment, keyed on {@code processed} — the timestamp the
	 * DECISION was recorded — and never on {@code created}.
	 *
	 * <p>The difference matters for the failure count. A request captured last week and approved this
	 * morning failed THIS MORNING; keyed on capture time it would be born already outside the window
	 * and the failure would never be announced at all.
	 */
	long countByStatusAndProcessedAfter(BackOfficeChangeRequestStatus status, LocalDateTime processedAfter);

	/**
	 * The filter every back-office queue read shares, as ONE null-tolerant predicate. Status, client,
	 * free text and the date window compose in any combination rather than multiplying into a finder
	 * per shape — which is how this repository ended up with four near-identical list queries before.
	 *
	 * <p>A compile-time constant so the scoped and unscoped queries below cannot drift apart: a search
	 * field added to one and not the other would mean a department-scoped checker and an unscoped one
	 * searching the same words and getting different answers.
	 *
	 * <p>⚠️ EVERY CAST here is load-bearing, NOT decoration. PostgreSQL cannot type a null bind on its
	 * own: untyped, the search term resolves to bytea ("function lower(bytea) does not exist") and a
	 * bare "param IS NULL" on the dates fails outright ("could not determine data type of parameter").
	 * Either one 500s the queue on the EMPTY search box and no dates — which is exactly how the screen
	 * opens. H2 tolerates the untyped nulls, so no unit test in this repo can catch a cast being tidied
	 * away; only the running app on Postgres can.
	 *
	 * <p>The window is half-open on the upper bound: callers pass the START of the day AFTER {@code to},
	 * so a request captured at 23:59 on the last day of the range is still inside it. A closed
	 * {@code <=} on a date-at-midnight silently drops the final day.
	 *
	 * <p>WHAT IS SEARCHED is a decision, not an oversight. Names, the queue labels, and the words a
	 * human wrote about a decision — the reason it was rejected, why it would not apply. Deliberately
	 * NOT the ids (a request id or target id means nothing to the person typing), and deliberately NOT
	 * {@code payload} or {@code beforeSnapshot}: those are MASKED before anybody sees them, and a
	 * viewer who could find a request by typing a value the masking hides would have been shown it.
	 */
	String QUEUE_FILTER = "(:status IS NULL OR r.status = :status) "
			+ "AND (:clientId IS NULL OR r.clientId = :clientId) "
			+ "AND (:search IS NULL "
			+ "OR LOWER(r.clientName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) "
			+ "OR LOWER(r.displayName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) "
			+ "OR LOWER(r.initiatorName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) "
			+ "OR LOWER(r.approvedBy) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) "
			+ "OR LOWER(r.rejectedBy) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) "
			+ "OR LOWER(r.rejectedReason) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')) "
			+ "OR LOWER(r.failureMessage) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))) "
			+ "AND (CAST(:from AS LocalDateTime) IS NULL OR r.created >= :from) "
			+ "AND (CAST(:to AS LocalDateTime) IS NULL OR r.created < :to)";

	/**
	 * The queue for a checker with NO department scope — every request, filtered only by what the
	 * officer asked for. Ordering comes from the {@link Pageable}, so the one query serves both the
	 * open queue (oldest first, a fairness rule) and history (newest first).
	 */
	@Query("SELECT r FROM BackOfficeChangeRequest r WHERE " + QUEUE_FILTER)
	Page<BackOfficeChangeRequest> searchQueue(@Param("status") BackOfficeChangeRequestStatus status,
	                                          @Param("clientId") String clientId,
	                                          @Param("search") String search,
	                                          @Param("from") LocalDateTime from,
	                                          @Param("to") LocalDateTime to,
	                                          Pageable pageable);

	/**
	 * The same filter, plus the department rule: the checker's own department's work PLUS requests
	 * carrying no department at all.
	 *
	 * <p>Written as an explicit OR rather than a derived {@code GroupIdIn}: SQL {@code IN} never
	 * matches NULL, so it would quietly drop exactly the department-less rows this is meant to keep —
	 * a maker with no department is never refused by segregation, so hiding their work would leave it
	 * visible to nobody at all and strand it there.
	 */
	@Query("SELECT r FROM BackOfficeChangeRequest r WHERE "
			+ "(r.groupId IS NULL OR r.groupId = :groupId) AND " + QUEUE_FILTER)
	Page<BackOfficeChangeRequest> searchQueueForGroup(@Param("groupId") String groupId,
	                                                  @Param("status") BackOfficeChangeRequestStatus status,
	                                                  @Param("clientId") String clientId,
	                                                  @Param("search") String search,
	                                                  @Param("from") LocalDateTime from,
	                                                  @Param("to") LocalDateTime to,
	                                                  Pageable pageable);

	/**
	 * Counts EXACTLY what {@link #searchQueueForGroup} lists at a status with no other filter. Kept as
	 * a mirrored pair on purpose — a badge whose number disagrees with the queue it opens is worse
	 * than no badge.
	 */
	@Query("SELECT count(r) FROM BackOfficeChangeRequest r WHERE r.status = :status "
			+ "AND (r.groupId IS NULL OR r.groupId = :groupId)")
	long countQueueForGroup(@Param("status") BackOfficeChangeRequestStatus status,
	                        @Param("groupId") String groupId);

	/**
	 * Everything still unresolved for ONE client — what the client's own page has to say about
	 * changes that are not in its fields yet: still waiting for a checker, or approved and never
	 * applied. Every other state is settled and belongs to the queue's history.
	 *
	 * <p>The two states are written into the query rather than passed in. They are not a caller's
	 * choice — {@code PENDING_AUTHORIZATION} is the only approval-eligible state and {@code FAILED}
	 * the only not-applied one — and only one of them takes the window.
	 *
	 * <p>⚠️ The FAILED half is WINDOWED on {@code processed}, exactly as
	 * {@link #countByStatusAndProcessedAfter} is, and for the same reason: {@code FAILED} is terminal,
	 * nothing ever clears it, and re-capturing writes a NEW row — so an unwindowed list left a failure
	 * on a client's header for ever, long after the maker had captured it again and it had applied.
	 * The badge and the queue's attention chip now answer the SAME question over the SAME period,
	 * which is the only way the two can never tell different stories. A WAITING request is not
	 * windowed: it is live work, and however long it has sat there it is still true.
	 *
	 * <p>{@code :failedSince} is computed by the caller and is never null, so no {@code CAST} is
	 * needed here — see {@link #QUEUE_FILTER} for the null binds that do need one.
	 *
	 * <p>Newest first, unlike the checker queue: this is not a work list to be worked oldest-first,
	 * it is an answer to "what is outstanding on this client", and the most recent capture is the one
	 * an officer looking at the record is most likely to be about to repeat.
	 *
	 * <p>Deliberately NOT department-scoped. The reader here is whoever may open the client, not a
	 * checker deciding their own department's work, and a change that is waiting or that failed to
	 * apply is a fact about the record in front of them either way.
	 */
	@Query("SELECT r FROM BackOfficeChangeRequest r WHERE r.clientId = :clientId AND ("
			+ "r.status = zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION "
			+ "OR (r.status = zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus.FAILED "
			+ "AND r.processed > :failedSince)) ORDER BY r.created DESC")
	List<BackOfficeChangeRequest> findOutstandingForClient(@Param("clientId") String clientId,
	                                                       @Param("failedSince") LocalDateTime failedSince);

	/**
	 * Bulk onboarding: records a file's per-row outcome while it is being applied, touching nothing else,
	 * so a file interrupted part-way (a restart) still says which rows landed.
	 */
	@org.springframework.data.jpa.repository.Modifying
	@org.springframework.data.jpa.repository.Query(
			"update BackOfficeChangeRequest r set r.outcome = :outcome where r.id = :id")
	int updateOutcome(@org.springframework.data.repository.query.Param("id") String id,
	                  @org.springframework.data.repository.query.Param("outcome") String outcome);
}
