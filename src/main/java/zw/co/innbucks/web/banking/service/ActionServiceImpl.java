package zw.co.innbucks.web.banking.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.enums.Action;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;
import zw.co.innbucks.web.banking.repository.QueuedActionRepository;

import java.util.List;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ActionServiceImpl extends AbstractJpaCrudService<QueuedAction> implements ActionService {

	final QueuedActionRepository repository;

	@Override
	public List<QueuedAction> getPendingQueuedActions(String userId, Action action) {

		return repository.findAllByCreatedByAndAction(userId, action);
	}

	@Override
	public void updateAsync(QueuedAction queuedAction) {

		put(queuedAction);
	}

	@Override
	public JpaCrudRepository<QueuedAction> getRepository() {

		return repository;
	}
}
