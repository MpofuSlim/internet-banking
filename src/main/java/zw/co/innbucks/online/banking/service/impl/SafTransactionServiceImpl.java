package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.audit.RefundAudit;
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
	final AuditEventPublisher      auditEventPublisher;

	@Override
	public JpaCrudRepository<SafTransaction> getRepository() {

		return repository;
	}

	/**
	 * Writes a reversal row and, when the row is one that WAITS to be sent, records the refund as queued against
	 * the payment it refunds. Every refund the system queues starts here, whoever asked for the row (the
	 * dispatch, a hand settle, the wallet enquiry, the failed-transfers job), so this is the one place that
	 * cannot be forgotten. A "queued" is a SUCCESS, which the publisher holds back until the surrounding
	 * transaction commits: a row that is rolled back is never recorded as if it existed. (A row written off at
	 * birth is recorded by whoever decided that — RefundAudit.queued says nothing about it.)
	 *
	 * <p>SUPPORTS, on purpose. This class is transactional as a whole, and a class-level attribute applies to
	 * the methods the class itself declares — so the method this overrides, inherited from core, never opened a
	 * transaction, and the override would. With one of its own the row and its record would share it, and a
	 * failure anywhere under the publisher that marked it rollback-only would take the ROW with it. SUPPORTS
	 * keeps what there was: the caller's transaction when it has one (a settle writes the row WITH its outcome),
	 * none when it has not (the dispatch — the repository commits the row by itself, before anything is said).
	 */
	@Override
	@Transactional(Transactional.TxType.SUPPORTS)
	public SafTransaction post(SafTransaction row) {

		var written = super.post(row);
		auditEventPublisher.publish(RefundAudit.queued(written));
		return written;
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
