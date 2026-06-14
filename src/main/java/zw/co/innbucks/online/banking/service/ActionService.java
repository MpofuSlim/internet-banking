package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;

import java.util.List;
import java.util.Optional;

public interface ActionService extends JpaCrudService<QueuedAction> {

	QueuedAction getAndValidateAction(String actionId, String clientId);

	List<QueuedAction> getQueuedActionsByStatus(String userId, Action action, ActionStatus status);

	Optional<QueuedAction> getActionByResource(String resourceId, String clientId);

	// Re-fetch an action under a pessimistic write lock for the approval flow, so concurrent
	// approvals of the same action serialise (the second waits for the first to commit, then reads
	// its result). Must be called inside the approval transaction.
	Optional<QueuedAction> lockForApproval(String actionId);

	// Make a new approval event MANAGED (em.persist) before it joins the action's collection.
	// Saving the parent goes through em.merge, and merge persists a COPY of a transient child —
	// the caller would keep mutating an unmanaged orphan whose state/description changes
	// silently never flush (a 1-of-1 TIERED quorum then reads 0 completed approvals).
	void persistEvent(QueuedActionEvent event);

	void clearPendingAuthActions(String userId);

}
