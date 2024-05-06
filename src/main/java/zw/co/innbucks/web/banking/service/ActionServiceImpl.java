package zw.co.innbucks.web.banking.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.enums.Action;
import zw.co.innbucks.web.banking.domain.enums.ActionStatus;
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
	public List<QueuedAction> getQueuedActionsByStatus(String userId, Action action, ActionStatus status) {

		return repository.findAllByCreatedByAndActionAndStatus(userId, action, status);
	}

	@Override
	public JpaCrudRepository<QueuedAction> getRepository() {

		return repository;
	}
}
