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
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.impl.ActionServiceImpl;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduces the reported "stuck on partially approved after BOTH authorisers approved" bug for
 * EXTENDED service-payment requests, end-to-end across TWO separate committed transactions
 * (one per HTTP approval) — the gap the mocked-persistence unit tests never cover.
 *
 * Mirrors authorizeAction + processExtendedApproval's exact persistence sequence:
 * lock+refresh → buildEvent → persistEvent (managed before merge) → add to collection → put →
 * setState(COMPLETED) → put. The second approver evaluates the SAME predicate the service uses
 * (a prior APPROVED + COMPLETED event by a different user) against the freshly-loaded collection.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ActionServiceImpl.class)
class ExtendedTwoApproverPersistenceTest {

	@Autowired private QueuedActionRepository repository;
	@Autowired private ActionService actionService;
	@Autowired private PlatformTransactionManager txManager;

	private String persistPendingExtendedAction() {
		return new TransactionTemplate(txManager).execute(s -> {
			QueuedAction qa = QueuedAction.builder()
					.createdBy("initiator").action(Action.SERVICE_REQUEST).status(ActionStatus.PENDING)
					.authType(AuthType.EXTENDED).clientId("client-1").resourceId("sr-" + System.nanoTime())
					.build();
			return repository.saveAndFlush(qa).getId();
		});
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void secondApproverFinalisesExtendedRequestAcrossTwoTransactions() {

		String actionId = persistPendingExtendedAction();

		// ---- TXN 1: approver-1 approves → partially approved, event1 COMPLETED committed ----
		new TransactionTemplate(txManager).executeWithoutResult(s -> {
			QueuedAction qa = actionService.lockForApproval(actionId).orElseThrow();
			QueuedActionEvent event1 = QueuedActionEvent.builder()
					.status(ApprovalStatus.APPROVED).createdBy("approver-1").build();
			actionService.persistEvent(event1);
			qa.getActionEvents().add(event1);
			qa = actionService.put(qa);
			// processExtendedApproval tail: first approval, no prior → PARTIALLY_APPROVED
			event1.setState(ApprovalState.COMPLETED);
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			actionService.put(qa);
		});

		// ---- TXN 2: approver-2 approves → must read event1 (COMPLETED) and finalise ----
		AtomicBoolean priorCompletedApprovalSeen = new AtomicBoolean();
		new TransactionTemplate(txManager).executeWithoutResult(s -> {
			// resolveParticipantScopedAction (APPROVED path) pre-loads via get(actionId)
			repository.findById(actionId).orElseThrow();
			// authorizeAction: lock + refresh
			QueuedAction qa = actionService.lockForApproval(actionId).orElseThrow();
			QueuedActionEvent event2 = QueuedActionEvent.builder()
					.status(ApprovalStatus.APPROVED).createdBy("approver-2").build();
			actionService.persistEvent(event2);
			qa.getActionEvents().add(event2);
			qa = actionService.put(qa);

			// processExtendedApproval: the EXACT predicate the service evaluates
			boolean isPartiallyApproved = qa.getActionEvents().stream()
					.anyMatch(e -> !e.getCreatedBy().equalsIgnoreCase("approver-2")
							&& ApprovalStatus.APPROVED == e.getStatus()
							&& ApprovalState.COMPLETED == e.getState());
			priorCompletedApprovalSeen.set(isPartiallyApproved);

			event2.setState(ApprovalState.COMPLETED);
			qa.setStatus(isPartiallyApproved ? ActionStatus.APPROVED : ActionStatus.PARTIALLY_APPROVED);
			actionService.put(qa);
		});

		assertThat(priorCompletedApprovalSeen.get())
				.as("second approver must see approver-1's committed APPROVED+COMPLETED event")
				.isTrue();

		QueuedAction reloaded = new TransactionTemplate(txManager).execute(s ->
				repository.findById(actionId)
						.map(a -> { a.getActionEvents().size(); return a; })
						.orElseThrow());

		assertThat(reloaded.countCompletedApprovals())
				.as("both approvals must be COMPLETED in the database")
				.isEqualTo(2);
		assertThat(reloaded.getStatus())
				.as("the action must finalise to APPROVED after the second approval")
				.isEqualTo(ActionStatus.APPROVED);
	}
}
