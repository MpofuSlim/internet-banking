package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class AuthorizationServiceImplTest {

	@Mock private TokenService tokenService;
	@Mock private ActionService actionService;
	@Mock private ServiceConfig serviceConfig;
	@Mock private ParticipantService participantService;
	@Mock private UserService userService;
	@Mock private ApprovalTierService approvalTierService;
	@Mock private NotificationService notificationService;

	private AuthorizationServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new AuthorizationServiceImpl(tokenService, actionService, serviceConfig,
				participantService, userService, approvalTierService, notificationService);
	}

	@Nested
	@DisplayName("initiateAction()")
	class Initiate {

		@Test
		void storesAuthTypeFromParticipantForNonAuthActions() {
			when(serviceConfig.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.BASIC)));
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> {
				QueuedAction qa = i.getArgument(0);
				qa.setId("persisted-action");
				return qa;
			});

			QueuedAction input = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, null, TestFixtures.USER_ID);
			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(input.getAuthType()).isEqualTo(AuthType.BASIC);
		}

		@Test
		void unknownParticipantReturnsError() {
			when(serviceConfig.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(anyString())).thenReturn(java.util.Optional.empty());

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.ADD_BENEFICIARY, null, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("06");
		}

		@Test
		void pendingActionLimitExceededThrows() {
			when(serviceConfig.getMaxUserPendingActions()).thenReturn(2);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any()))
					.thenReturn(List.of(
							TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, TestFixtures.USER_ID),
							TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, TestFixtures.USER_ID)));

			assertThatThrownBy(() -> service.initiateAction(
					TestFixtures.queuedAction(Action.ADD_BENEFICIARY, null, TestFixtures.USER_ID)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("limit");
		}

		@Test
		void transactionActionRequiresInitiatorPermission() {
			MockSecurityContext.setUserWithPermissions(); // empty authorities

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.TRANSACTION, null, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}
	}

	@Nested
	@DisplayName("authorizeAction() — AuthType routing")
	class Authorize {

		@Test
		void simpleApprovalVerifiesTokenAndApproves() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.SIMPLE, "some-other-user");
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);

			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
			verify(tokenService).verifyAndValidateActionToken(req);
		}

		@Test
		void basicApprovalBlocksSelfApproval() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.BASIC, TestFixtures.USER_ID);
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
		}

		@Test
		void extendedFirstApprovalYieldsPartiallyApproved() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.EXTENDED, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("approver-1",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);
		}

		@Test
		void extendedSecondApprovalYieldsApproved() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.EXTENDED, "initiator-user");
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			QueuedActionEvent prior = QueuedActionEvent.builder()
					.createdBy("approver-1").status(ApprovalStatus.APPROVED).state(ApprovalState.COMPLETED).build();
			qa.getActionEvents().add(prior);

			MockSecurityContext.setUserWithIdAndPermissions("approver-2",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		@Test
		void rejectionTransitionsToRejected() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.SIMPLE, "some-other-user");
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.REJECTED);
			req.setMessage("Invalid details");

			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("02");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.REJECTED);
			verify(tokenService, never()).verifyAndValidateActionToken(any());
		}

		@Test
		void nonPendingQueuedActionIsRejected() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.SIMPLE, "initiator");
			qa.setStatus(ActionStatus.APPROVED);

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("06");
			verify(actionService, never()).put(any());
		}

		@Test
		void userWithoutApproverPermissionIsRejected() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.SIMPLE, "initiator");
			// Default user only has ROLE_CLIENT + INITIATE, not APPROVE
			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}
	}

	@Nested
	@DisplayName("authorizeAction() — TIERED progression")
	class Tiered {

		private void approver(String userId) {
			MockSecurityContext.setUserWithIdAndPermissions(userId,
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
		}

		private QueuedAction tieredAction(boolean parallel, Integer currentTier, int requiredTier) {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.TIERED, "initiator-user");
			qa.setParallelApproval(parallel);
			qa.setCurrentTier(currentTier);
			qa.setRequiredTier(requiredTier);
			qa.setTwoFactorAuthEnabled(false);   // keep the token flow out of the progression assertions
			return qa;
		}

		private ActionResponseDto approve(QueuedAction qa) {
			return service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);
		}

		// C1 REGRESSION: a sequential tier needing TWO approvals must accept the SECOND one.
		// Before the fix, the post-first status (TIER_1_PARTIAL) wasn't in the approvable set,
		// so the second approval was rejected with "06 Operation not allowed".
		@Test
		void sequentialTierRequiringTwoApprovalsCompletesOnSecondApproval() {
			QueuedAction qa = tieredAction(false, 1, 1);
			qa.getTierQuorumSnapshot().put(1, 2);   // captured at initiation: tier 1 needs 2 approvals
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(approvalTierService.isEligibleApprover(anyString(), anyString(), anyInt())).thenReturn(true);

			approver("approver-1");
			ActionResponseDto first = approve(qa);
			assertThat(first.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.TIER_1_PARTIAL);

			approver("approver-2");
			ActionResponseDto second = approve(qa);
			assertThat(second.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		// Multi-tier sequential: completing tier 1 advances to tier 2 (TIER_1_APPROVED, currentTier=2),
		// and approving tier 2 finalises the action.
		@Test
		void sequentialTwoTierFlowAdvancesThenApproves() {
			QueuedAction qa = tieredAction(false, 1, 2);
			qa.getTierQuorumSnapshot().put(1, 1);   // captured at initiation: 1 approval per tier
			qa.getTierQuorumSnapshot().put(2, 1);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(approvalTierService.isEligibleApprover(anyString(), anyString(), anyInt())).thenReturn(true);

			approver("tier1-approver");
			ActionResponseDto t1 = approve(qa);
			assertThat(t1.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.TIER_1_APPROVED);
			assertThat(qa.getCurrentTier()).isEqualTo(2);

			approver("tier2-approver");
			ActionResponseDto t2 = approve(qa);
			assertThat(t2.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		// Parallel mode: stays PARTIALLY_APPROVED until the cross-tier quorum is met, then APPROVED.
		@Test
		void parallelModeStaysPartialUntilQuorumThenApproves() {
			QueuedAction qa = tieredAction(true, null, 2);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(approvalTierService.isEligibleApproverForAnyTier(anyString(), anyString())).thenReturn(true);
			when(approvalTierService.resolveTierForApprover(anyString(), anyString())).thenReturn(1);
			when(approvalTierService.isParallelComplete(any(QueuedAction.class))).thenReturn(false, true);

			approver("approver-1");
			ActionResponseDto first = approve(qa);
			assertThat(first.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);

			approver("approver-2");
			ActionResponseDto second = approve(qa);
			assertThat(second.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		// The initiator can never approve their own tiered action.
		@Test
		void initiatorCannotApproveOwnTieredAction() {
			QueuedAction qa = tieredAction(false, 1, 1);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(approvalTierService.isEligibleApprover(anyString(), anyString(), anyInt())).thenReturn(true);

			approver("initiator-user");   // same id as qa.createdBy
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
			assertThat(qa.getStatus()).isNotEqualTo(ActionStatus.APPROVED);
		}

		// One vote per user across all tiers — a user who approved tier 1 cannot also approve tier 2.
		@Test
		void userCannotApproveTwiceAcrossTiers() {
			QueuedAction qa = tieredAction(false, 2, 2);
			qa.setStatus(ActionStatus.TIER_1_APPROVED);
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("director").status(ApprovalStatus.APPROVED)
					.state(ApprovalState.COMPLETED).tierLevel(1).build());

			approver("director");
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("already");
			verify(actionService, never()).put(any());
		}

		// Terminal-state guard: an already-APPROVED tiered action is not re-approvable, and the
		// widened guard must NOT have opened terminal states.
		@Test
		void terminalTieredActionIsRejected() {
			QueuedAction qa = tieredAction(false, 1, 1);
			qa.setStatus(ActionStatus.APPROVED);

			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("06");
			verify(actionService, never()).put(any());
		}

		// H3: an in-flight action's quorum comes from its creation-time snapshot, never live config.
		// Even if back office has since lowered the tier to 1 approval, THIS action still needs 2 —
		// and progression must not consult live tier config for an in-flight action at all.
		@Test
		void inFlightQuorumUsesSnapshotNotLiveConfig() {
			QueuedAction qa = tieredAction(false, 1, 1);
			qa.getTierQuorumSnapshot().put(1, 2);   // snapshot at initiation: tier 1 needs 2
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(approvalTierService.isEligibleApprover(anyString(), anyString(), anyInt())).thenReturn(true);

			approver("approver-1");
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.TIER_1_PARTIAL);
			verify(approvalTierService, never()).getRequiredApprovals(anyString(), anyInt());
		}

		// Initiation stamps the per-tier quorum snapshot onto the action (the other half of H3).
		@Test
		void tieredInitiationCapturesQuorumSnapshot() {
			MockSecurityContext.setUserWithIdAndPermissions("initiator-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			when(serviceConfig.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.TIERED)));
			when(approvalTierService.determineRequiredTier(anyString(), any(), any())).thenReturn(2);
			when(approvalTierService.captureQuorumSnapshot(anyString(), eq(2)))
					.thenReturn(java.util.Map.of(1, 1, 2, 2));
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			QueuedAction input = TestFixtures.queuedAction(Action.TRANSACTION, null, "initiator-user");
			service.initiateAction(input, java.math.BigDecimal.valueOf(50_000),
					zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(input.getRequiredTier()).isEqualTo(2);
			assertThat(input.getTierQuorumSnapshot()).containsEntry(1, 1).containsEntry(2, 2);
		}

		// H1: concurrency. The decision is made on the pessimistically-locked, freshly-read action,
		// not the (possibly stale) instance handed in. The caller's instance shows tier 1 untouched,
		// but the locked re-read already carries the first approver's committed event — so this second
		// approval correctly completes the 2-of-2 tier instead of double-counting as the first.
		@Test
		void approvalDecidesOnPessimisticallyLockedState() {
			QueuedAction stale = tieredAction(false, 1, 1);
			stale.getTierQuorumSnapshot().put(1, 2);

			QueuedAction locked = tieredAction(false, 1, 1);
			locked.getTierQuorumSnapshot().put(1, 2);
			locked.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("approver-1").status(ApprovalStatus.APPROVED).tierLevel(1)
					.state(ApprovalState.COMPLETED).build());

			when(actionService.lockForApproval(stale.getId())).thenReturn(java.util.Optional.of(locked));
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(approvalTierService.isEligibleApprover(anyString(), anyString(), anyInt())).thenReturn(true);

			approver("approver-2");
			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(stale.getId(), ApprovalStatus.APPROVED), stale);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(locked.getStatus()).isEqualTo(ActionStatus.APPROVED);   // locked instance progressed
			assertThat(stale.getStatus()).isEqualTo(ActionStatus.PENDING);     // stale param untouched
		}
	}
}
