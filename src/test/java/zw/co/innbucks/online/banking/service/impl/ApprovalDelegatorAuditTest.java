package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Approvals are audited once, in the delegator, for every approvable resource. These tests pin that
 * down with a stub resource — the specific service does not matter, which is the whole point.
 */
@ExtendWith(MockitoExtension.class)
class ApprovalDelegatorAuditTest {

	@Mock
	private ActionService actionService;

	@Mock
	private AuthorizationService authorizationService;

	@Mock
	private AuditEventPublisher auditEventPublisher;

	private ApprovalDelegator delegator;

	@BeforeEach
	void setUp() {

		delegator = new ApprovalDelegator(actionService, authorizationService, auditEventPublisher);
	}

	private QueuedAction queuedAction(Action action) {

		QueuedAction queued = QueuedAction.builder()
				.action(action)
				.resourceId("resource-1")
				.clientId("client-1")
				.build();
		queued.setId("action-1");
		return queued;
	}

	private ActionApprovalRequest request(ApprovalStatus status) {

		return ActionApprovalRequest.builder()
				.actionId("action-1")
				.resourceId("resource-1")
				.status(status)
				.message("not this month")
				.build();
	}

	/** Minimal hooks — the delegator's audit behaviour is what is under test, not the resource's. */
	private ApprovalDelegator.Hooks<String, String> hooks(Action action, boolean eligible) {

		return new DelegatingHooks(action, eligible);
	}

	/** Each hook simply names itself, so a test can assert which arm the delegator took. */
	private class DelegatingHooks implements ApprovalDelegator.Hooks<String, String> {

		private final Action  action;
		private final boolean eligible;

		DelegatingHooks(Action action, boolean eligible) {
			this.action = action;
			this.eligible = eligible;
		}

		@Override
		public Optional<QueuedAction> resolveAction(ActionApprovalRequest request) {
			return Optional.of(queuedAction(action));
		}

		@Override
		public Optional<String> loadResource(QueuedAction queued, ActionApprovalRequest request) {
			return Optional.of("resource");
		}

		@Override
		public boolean isEligible(String resource) {
			return eligible;
		}

		@Override
		public String actionNotFound(ActionApprovalRequest request) {
			return "actionNotFound";
		}

		@Override
		public String resourceNotFound(QueuedAction queued) {
			return "resourceNotFound";
		}

		@Override
		public String notEligible(String resource) {
			return "notEligible";
		}

		@Override
		public String approved(String resource, ActionApprovalRequest request, ActionResponseDto response) {
			return "approved";
		}

		@Override
		public String partiallyApproved(String resource, ActionResponseDto response) {
			return "partiallyApproved";
		}

		@Override
		public String rejected(String resource, ActionApprovalRequest request, ActionResponseDto response) {
			return "rejected";
		}

		@Override
		public String unhandled(ActionResponseDto response) {
			return "unhandled";
		}
	}

	private void authorizeReturns(String responseCode) {

		when(authorizationService.authorizeAction(any(), any()))
				.thenReturn(ActionResponseDto.builder()
						.responseCode(responseCode)
						.responseDescription("described")
						.build());
	}

	private AuditEvent published() {

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("an approved transaction records TRANSACTION_APPROVED against the same resource type the "
			+ "owning service writes — one spelling, or a search by type misses half the records")
	void recordsApproval() {

		authorizeReturns(ResponseCodes.SUCCESS);

		String result = delegator.process(request(ApprovalStatus.APPROVED), hooks(Action.TRANSACTION, true));

		assertThat(result).isEqualTo("approved");
		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_APPROVED);
		assertThat(event.getResourceType()).isEqualTo("Transaction");
		assertThat(event.getResourceId()).isEqualTo("resource-1");
		assertThat(event.getDetails()).containsEntry("actionId", "action-1");
	}

	/**
	 * The approval must be recorded BEFORE the hook runs its downstream work. Live QA produced a trail
	 * reading "transfer failed, then someone approved it" because the hook dispatches the payment (and
	 * records its own failure) while the approval was still waiting to be published behind it.
	 */
	@Test
	@DisplayName("the approval is recorded BEFORE the hook dispatches — not after the outcome it caused")
	void recordsTheApprovalBeforeTheHookRuns() {

		authorizeReturns(ResponseCodes.SUCCESS);
		var order = inOrder(auditEventPublisher);
		var hookRan = new java.util.concurrent.atomic.AtomicBoolean(false);

		var hooks = new DelegatingHooks(Action.TRANSACTION, true) {
			@Override
			public String approved(String resource, ActionApprovalRequest request, ActionResponseDto response) {
				// By the time the hook runs, the decision must already be published.
				verify(auditEventPublisher).publish(any(AuditEvent.class));
				hookRan.set(true);
				return "approved";
			}
		};

		delegator.process(request(ApprovalStatus.APPROVED), hooks);

		assertThat(hookRan).isTrue();
		order.verify(auditEventPublisher).publish(any(AuditEvent.class));
	}

	@Test
	@DisplayName("a hook that blows up mid-dispatch does not erase the approval — it still happened")
	void theApprovalSurvivesAFailingHook() {

		authorizeReturns(ResponseCodes.SUCCESS);

		var hooks = new DelegatingHooks(Action.TRANSACTION, true) {
			@Override
			public String approved(String resource, ActionApprovalRequest request, ActionResponseDto response) {
				throw new IllegalStateException("core banking is down");
			}
		};

		assertThatThrownBy(() -> delegator.process(request(ApprovalStatus.APPROVED), hooks))
				.isInstanceOf(IllegalStateException.class);

		assertThat(published().getAction()).isEqualTo(AuditAction.TRANSACTION_APPROVED);
	}

	@Test
	@DisplayName("one approver short records TRANSACTION_VERIFIED, not APPROVED")
	void recordsPartialApprovalAsVerified() {

		authorizeReturns(ResponseCodes.PARTIALLY_APPROVED);

		delegator.process(request(ApprovalStatus.APPROVED), hooks(Action.TRANSACTION, true));

		assertThat(published().getAction()).isEqualTo(AuditAction.TRANSACTION_VERIFIED);
	}

	@Test
	@DisplayName("a rejection records the reason the approver gave")
	void recordsRejectionWithReason() {

		authorizeReturns(ResponseCodes.REJECTED);

		delegator.process(request(ApprovalStatus.REJECTED), hooks(Action.TRANSACTION, true));

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REJECTED);
		assertThat(event.getDetails()).containsEntry("reason", "not this month");
	}

	@Test
	@DisplayName("every approvable resource is audited by the same code — a batch approval needs no batch-specific wiring")
	void auditsEveryResourceType() {

		authorizeReturns(ResponseCodes.SUCCESS);

		delegator.process(request(ApprovalStatus.APPROVED), hooks(Action.BATCH_PAYMENT, true));

		assertThat(published().getAction()).isEqualTo(AuditAction.BATCH_APPROVED);
	}

	@Test
	@DisplayName("a beneficiary approval maps to its own audit action")
	void auditsBeneficiaryApproval() {

		authorizeReturns(ResponseCodes.SUCCESS);

		delegator.process(request(ApprovalStatus.APPROVED), hooks(Action.ADD_BENEFICIARY, true));

		assertThat(published().getAction()).isEqualTo(AuditAction.BENEFICIARY_APPROVED);
	}

	@Test
	@DisplayName("a decision that arrives too late is recorded as DENIED — this is how an approver race shows up")
	void recordsIneligibleDecisionAsDenied() {

		String result = delegator.process(request(ApprovalStatus.APPROVED), hooks(Action.TRANSACTION, false));

		assertThat(result).isEqualTo("notEligible");
		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_APPROVED);
		assertThat(event.getResult()).isEqualTo(AuditResult.DENIED);
		assertThat(event.getFailureReason()).contains("no longer eligible");
	}

	@Test
	@DisplayName("a refused REJECTION is named as a rejection attempt, not an approval attempt")
	void namesTheRefusedAttemptCorrectly() {

		delegator.process(request(ApprovalStatus.REJECTED), hooks(Action.TRANSACTION, false));

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_REJECTED);
		assertThat(event.getResult()).isEqualTo(AuditResult.DENIED);
	}

	@Test
	@DisplayName("an authorization outcome that is none of approved/partial/rejected is recorded as denied")
	void recordsUnhandledOutcomeAsDenied() {

		authorizeReturns(ResponseCodes.FORBIDDEN);

		String result = delegator.process(request(ApprovalStatus.APPROVED), hooks(Action.TRANSACTION, true));

		assertThat(result).isEqualTo("unhandled");
		assertThat(published().getResult()).isEqualTo(AuditResult.DENIED);
	}
}
