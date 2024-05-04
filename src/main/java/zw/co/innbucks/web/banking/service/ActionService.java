package zw.co.innbucks.web.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.web.banking.domain.enums.Action;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;

import java.util.List;

public interface ActionService extends JpaCrudService<QueuedAction> {

	List<QueuedAction> getPendingQueuedActions(String userId, Action action);

	@Async
	void updateAsync(QueuedAction queuedAction);

}
