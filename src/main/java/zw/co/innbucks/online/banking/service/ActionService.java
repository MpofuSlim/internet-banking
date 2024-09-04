package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.util.List;
import java.util.Optional;

public interface ActionService extends JpaCrudService<QueuedAction> {

	QueuedAction getAndValidateAction(String actionId, String clientId);

	List<QueuedAction> getQueuedActionsByStatus(String userId, Action action, ActionStatus status);

	Optional<QueuedAction> getActionByResource(String resourceId, String clientId);

	void clearPendingAuthActions(String userId);

}
