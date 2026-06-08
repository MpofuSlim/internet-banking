package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real two-thread proof that {@link QueuedActionRepository#lockById} (PESSIMISTIC_WRITE) serialises
 * concurrent approvals of the same action — the DB-level half of the H1 fix. The mock-level
 * AuthorizationServiceImplTest proves the service decides on the locked instance; this proves the
 * lock itself enforces mutual exclusion so two approvers can't both be mid-decision at once.
 *
 * Runs on the shared in-mem H2 (MODE=PostgreSQL) from application-test.yaml; replace=NONE so both
 * threads hit the SAME database over real, separate connections+transactions. PostgreSQL is the
 * production target — H2's FOR UPDATE blocking is a faithful-enough stand-in for this assertion.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class QueuedActionLockConcurrencyTest {

	@Autowired private QueuedActionRepository repository;
	@Autowired private PlatformTransactionManager txManager;

	// NOT_SUPPORTED: opt out of @DataJpaTest's ambient (rolled-back) transaction so each thread can
	// run its own committed transaction against the shared DB.
	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void pessimisticLockSerialisesConcurrentApproversOfSameAction() throws Exception {

		String actionId = new TransactionTemplate(txManager).execute(s -> {
			QueuedAction qa = QueuedAction.builder()
					.createdBy("initiator").action(Action.TRANSACTION).status(ActionStatus.PENDING)
					.authType(AuthType.TIERED).clientId("client-1").resourceId("tx-1")
					.currentTier(1).requiredTier(1).build();
			return repository.saveAndFlush(qa).getId();
		});

		AtomicInteger inside = new AtomicInteger();
		AtomicInteger maxInside = new AtomicInteger();
		CyclicBarrier startTogether = new CyclicBarrier(2);

		Runnable approver = () -> new TransactionTemplate(txManager).executeWithoutResult(s -> {
			await(startTogether);
			QueuedAction locked = repository.lockById(actionId).orElseThrow();   // FOR UPDATE
			// Critical section: if the lock works, only one thread is ever in here at a time.
			int concurrent = inside.incrementAndGet();
			maxInside.accumulateAndGet(concurrent, Math::max);
			sleep(200);   // widen the window so an unlocked race WOULD overlap
			inside.decrementAndGet();
			locked.setStatus(ActionStatus.TIER_1_PARTIAL);   // a write keeps the row locked to commit
			repository.saveAndFlush(locked);
		});

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<?> a = pool.submit(approver);
			Future<?> b = pool.submit(approver);
			a.get(15, TimeUnit.SECONDS);
			b.get(15, TimeUnit.SECONDS);
		} finally {
			pool.shutdownNow();
		}

		assertThat(maxInside.get())
				.as("pessimistic lock must serialise the approval critical section (never 2 at once)")
				.isEqualTo(1);
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static void sleep(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
