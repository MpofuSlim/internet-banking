package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface QueuedActionRepository extends JpaCrudRepository<QueuedAction> {

	List<QueuedAction> findAllByCreatedByAndActionAndStatus(String userId, Action action, ActionStatus status);

	// Approval-flow locking lives in ActionServiceImpl.lockForApproval — EntityManager.refresh
	// with PESSIMISTIC_WRITE, NOT a locking query: a locking query that returns an already-managed
	// entity acquires the row lock without refreshing its state, so a racing approver would decide
	// on a stale snapshot.

	@EntityGraph(attributePaths = "actionEvents")
	Optional<QueuedAction> findFirstByIdAndClientId(String id, String clientId);

	@EntityGraph(attributePaths = "actionEvents")
	Optional<QueuedAction> findFirstByResourceIdAndClientId(String resourceId, String clientId);

	void deleteAllByCreatedByAndActionAndStatus(String userId, Action action, ActionStatus status);

	/**
	 * How many actions at this profile are still open — the "needs attention" badge on My Profiles.
	 *
	 * Stated as an EXCLUSION of the terminal statuses rather than a list of the open ones on purpose: add a
	 * new intermediate status later (as PARTIALLY_APPROVED once was) and it stays counted, instead of
	 * silently vanishing from every profile's badge until someone notices.
	 */
	long countAllByClientIdAndStatusNotIn(String clientId, Collection<ActionStatus> terminalStatuses);

}
