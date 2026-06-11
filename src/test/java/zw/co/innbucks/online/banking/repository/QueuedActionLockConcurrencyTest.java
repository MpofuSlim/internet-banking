package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.impl.ActionServiceImpl;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real two-thread proof of BOTH halves of the approval-lock contract on
 * {@link ActionService#lockForApproval}:
 *  1. mutual exclusion — the PESSIMISTIC_WRITE lock serialises concurrent approvals of the
 *     same action, so two approvers can't both be mid-decision at once;
 *  2. read-after-lock freshness — the caller usually pre-loaded the action into its
 *     persistence context, and a plain locking query would hand that STALE managed instance
 *     back (JPA acquires the lock without re-reading). lockForApproval refreshes in place,
 *     so the second approver decides on what the first one committed.
 *
 * Runs on the shared in-mem H2 (MODE=PostgreSQL) from application-test.yaml; replace=NONE so
 * threads hit the SAME database over real, separate connections+transactions. PostgreSQL is
 * the production target — H2's FOR UPDATE blocking is a faithful-enough stand-in.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ActionServiceImpl.class)
class QueuedActionLockConcurrencyTest {

	@Autowired private QueuedActionRepository repository;
	@Autowired private ActionService actionService;
	@Autowired private PlatformTransactionManager txManager;

	private String persistPendingAction() {
		return new TransactionTemplate(txManager).execute(s -> {
			QueuedAction qa = QueuedAction.builder()
					.createdBy("initiator").action(Action.TRANSACTION).status(ActionStatus.PENDING)
					.authType(AuthType.TIERED).clientId("client-1").resourceId("tx-" + System.nanoTime())
					.requiredTier(1).build();
			return repository.saveAndFlush(qa).getId();
		});
	}

	// NOT_SUPPORTED: opt out of @DataJpaTest's ambient (rolled-back) transaction so each thread can
	// run its own committed transaction against the shared DB.
	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void pessimisticLockSerialisesConcurrentApproversOfSameAction() throws Exception {

		String actionId = persistPendingAction();

		AtomicInteger inside = new AtomicInteger();
		AtomicInteger maxInside = new AtomicInteger();
		CyclicBarrier startTogether = new CyclicBarrier(2);

		Runnable approver = () -> new TransactionTemplate(txManager).executeWithoutResult(s -> {
			await(startTogether);
			QueuedAction locked = actionService.lockForApproval(actionId).orElseThrow();   // FOR UPDATE
			// Critical section: if the lock works, only one thread is ever in here at a time.
			int concurrent = inside.incrementAndGet();
			maxInside.accumulateAndGet(concurrent, Math::max);
			sleep(200);   // widen the window so an unlocked race WOULD overlap
			inside.decrementAndGet();
			locked.setStatus(ActionStatus.PARTIALLY_APPROVED);   // a write keeps the row locked to commit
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

	// REGRESSION: the racing loser must decide on the winner's COMMITTED state.
	// Before the fix, lockForApproval ran a locking query that returned the loser's pre-loaded
	// (stale) managed instance — the lock was acquired but the entity still showed PENDING, and
	// only the @Version conflict (an opaque 500 for the user) prevented a double-advance.
	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void lockForApprovalRefreshesStateCommittedByARacingApprover() throws Exception {

		String actionId = persistPendingAction();

		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			new TransactionTemplate(txManager).executeWithoutResult(s -> {
				// 1. The "loser" pre-loads the action (exactly what getActionByResource does
				//    before authorizeAction) — it is now a managed instance in this PC.
				QueuedAction preLoaded = repository.findById(actionId).orElseThrow();
				assertThat(preLoaded.getStatus()).isEqualTo(ActionStatus.PENDING);

				// 2. The "winner" locks, records its approval, and commits in its own tx.
				Future<?> winner = pool.submit(() ->
						new TransactionTemplate(txManager).executeWithoutResult(x -> {
							QueuedAction locked = actionService.lockForApproval(actionId).orElseThrow();
							locked.setStatus(ActionStatus.PARTIALLY_APPROVED);
							repository.saveAndFlush(locked);
						}));
				get(winner);

				// 3. The loser now takes the lock: it must see the winner's committed status on
				//    the SAME managed instance, not its own pre-lock snapshot.
				QueuedAction locked = actionService.lockForApproval(actionId).orElseThrow();
				assertThat(locked).isSameAs(preLoaded);
				assertThat(locked.getStatus())
						.as("lock must deliver read-after-lock: the winner's committed state")
						.isEqualTo(ActionStatus.PARTIALLY_APPROVED);
			});
		} finally {
			pool.shutdownNow();
		}
	}

	// REGRESSION (live QA 2026-06-11): a 1-of-1 TIERED approval came back 01 PARTIALLY_APPROVED.
	// authorizeAction added the TRANSIENT event to the collection and saved the parent — but the
	// parent save goes through em.merge, and merge persists a COPY of a transient child. The
	// engine then mutated the unmanaged original (COMPLETED state never flushed) and counted the
	// copy (state null) — quorum 0. Mirrors authorizeAction's sequence INCLUDING the fix:
	// persistEvent makes the event managed BEFORE the merge, preserving instance identity.
	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void freshlyPersistedCompletedApprovalCountsTowardTheQuorum() {

		String actionId = persistPendingAction();

		Long inTxCount = new TransactionTemplate(txManager).execute(s -> {
			// caller pre-load (TransactionServiceImpl.getActionByResource path)
			QueuedAction preLoaded = repository.findFirstByIdAndClientId(actionId, "client-1").orElseThrow();
			// authorizeAction: lock + refresh
			QueuedAction qa = actionService.lockForApproval(preLoaded.getId()).orElseThrow();
			// buildApprovalEvent + persist-before-merge + add + parent save
			zw.co.innbucks.online.banking.domain.model.QueuedActionEvent event =
					zw.co.innbucks.online.banking.domain.model.QueuedActionEvent.builder()
							.status(zw.co.innbucks.online.banking.domain.enums.ApprovalStatus.APPROVED)
							.createdBy("approver-1").tierLevel(1).build();
			actionService.persistEvent(event);
			qa.getActionEvents().add(event);
			qa = actionService.put(qa);
			// processTieredApproval: mark completed, count, persist decision
			event.setState(zw.co.innbucks.online.banking.domain.enums.ApprovalState.COMPLETED);
			long count = qa.countCompletedApprovals();
			qa.setStatus(count >= 1 ? ActionStatus.APPROVED : ActionStatus.PARTIALLY_APPROVED);
			actionService.put(qa);
			return count;
		});

		// what the tier context / progress panel reads after commit
		QueuedAction reloaded = new TransactionTemplate(txManager).execute(s ->
				repository.findFirstByIdAndClientId(actionId, "client-1")
						.map(a -> { a.getActionEvents().size(); return a; })
						.orElseThrow());

		assertThat(inTxCount)
				.as("the engine's in-transaction quorum count must see the fresh COMPLETED approval")
				.isEqualTo(1);
		assertThat(reloaded.countCompletedApprovals())
				.as("the event's COMPLETED state must survive to the database")
				.isEqualTo(1);
		assertThat(reloaded.getStatus()).isEqualTo(ActionStatus.APPROVED);
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static void get(Future<?> future) {
		try {
			future.get(15, TimeUnit.SECONDS);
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
