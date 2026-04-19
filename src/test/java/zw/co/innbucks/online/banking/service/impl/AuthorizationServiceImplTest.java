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
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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

	private AuthorizationServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new AuthorizationServiceImpl(tokenService, actionService, serviceConfig,
				participantService, userService);
	}

	@Nested
	@DisplayName("initiateAction()")
	class Initiate {

		@Test
		void storesAuthTypeFromParticipantForNonAuthActions() {
			when(serviceConfig.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));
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
			when(participantService.get(anyString())).thenReturn(Optional.empty());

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
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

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
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));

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
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.EXTENDED)));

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
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.EXTENDED)));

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
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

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
}
