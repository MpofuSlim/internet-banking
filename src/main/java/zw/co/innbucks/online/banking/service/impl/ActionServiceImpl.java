package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.QueuedActionRepository;
import zw.co.innbucks.online.banking.service.ActionService;

import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ActionServiceImpl extends AbstractJpaCrudService<QueuedAction> implements ActionService {

	final QueuedActionRepository repository;

	@Override
	@SneakyThrows
	public QueuedAction getAndValidateAction(String actionId, String clientId) {

		Optional<QueuedAction> queuedActionOptional = repository.findFirstByIdAndClientId(actionId, clientId);

		if (queuedActionOptional.isPresent()) {
			return queuedActionOptional.get();
		}

		log.warn("Failed to locate requested action with id: {}", actionId);
		throw new ValidationException(TokenServiceImpl.INVALID_TOKEN_ERROR);

	}

	@Override
	public List<QueuedAction> getQueuedActionsByStatus(String userId, Action action, ActionStatus status) {

		return repository.findAllByCreatedByAndActionAndStatus(userId, action, status);
	}

	@Override
	public Optional<QueuedAction> getActionByResource(String resourceId, String clientId) {

		return repository.findFirstByResourceIdAndClientId(resourceId, clientId);
	}

	@Override
	public Optional<QueuedAction> lockForApproval(String actionId) {

		return repository.lockById(actionId);
	}

	@Override
	public void clearPendingAuthActions(String userId) {

		repository.deleteAllByCreatedByAndActionAndStatus(userId, Action.AUTH, ActionStatus.PENDING);
	}

	@Override
	public JpaCrudRepository<QueuedAction> getRepository() {

		return repository;
	}
}
