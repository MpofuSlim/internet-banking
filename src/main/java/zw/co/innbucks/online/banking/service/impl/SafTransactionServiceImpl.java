package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.repository.SafTransactionRepository;
import zw.co.innbucks.online.banking.service.SafTransactionService;

import java.util.List;

@Slf4j
@Service
@Transactional
@AllArgsConstructor
public class SafTransactionServiceImpl extends AbstractJpaCrudService<SafTransaction> implements SafTransactionService {

	final SafTransactionRepository repository;

	@Override
	public JpaCrudRepository<SafTransaction> getRepository() {

		return repository;
	}

	@Override
	public List<SafTransaction> getTransactions(TranStatus status, int limit) {

		// Oldest first so reversals are retried in arrival order; one capped page per poll.
		return repository.getAllByStatus(status,
				PageRequest.of(0, limit, Sort.by(Sort.Direction.ASC, "created")));
	}

	@Override
	public int claimForReversal(String id, TranStatus from, TranStatus to) {

		return repository.claimForReversal(id, from, to);
	}

	@Override
	public long countFor(String transactionId, SafType type) {

		return repository.countByTransactionAndType(transactionId, type);
	}

	@Override
	public void updateAsync(SafTransaction safTransaction) {

		put(safTransaction);
	}
}
