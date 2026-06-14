package zw.co.innbucks.online.banking.service.impl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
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
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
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

	@PersistenceContext
	EntityManager entityManager;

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

		// A plain locking query is NOT enough here: callers have usually already loaded this
		// action into the persistence context (getActionByResource before authorize), and a
		// JPA locking query that returns an already-managed entity acquires the DB lock but
		// does NOT refresh its state — the second of two racing approvers would wait on
		// FOR UPDATE and then still decide on the pre-lock snapshot. refresh(PESSIMISTIC_WRITE)
		// does both: takes the row lock AND re-hydrates the entity (collections reload lazily
		// after it) from committed state, so the loser of the race proceeds on what the winner
		// committed instead of failing on the @Version conflict.
		return repository.findById(actionId)
				.map(action -> {
					entityManager.refresh(action, LockModeType.PESSIMISTIC_WRITE);
					return action;
				});
	}

	@Override
	public void persistEvent(QueuedActionEvent event) {

		// em.persist, NOT repository.save: save() on an entity with a generated id delegates to
		// em.merge for anything it considers non-new, and merge persists a COPY — the caller's
		// reference would stay an unmanaged orphan whose later mutations (approval state,
		// response description) silently never flush. persist registers THIS instance, so the
		// approval flow keeps mutating the same managed object.
		entityManager.persist(event);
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
