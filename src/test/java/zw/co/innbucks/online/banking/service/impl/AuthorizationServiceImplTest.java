package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TokenService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
	@Mock private SystemSettingService systemSettingService;

	private AuthorizationServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new AuthorizationServiceImpl(tokenService, actionService, serviceConfig,
				participantService, userService, approvalTierService, systemSettingService);
	}

	/**
	 * The debtor's (anchor's) confirmation of a supplier's invoice is decided by the company's
	 * transaction approvers (the business's rule: whoever can authorise a payment can confirm) OR by
	 * a holder of the narrower CONFIRM_INVOICE permission, which never reaches the company's own
	 * payments. Nobody else, and never the back office.
	 */
	/**
	 * A corporate's own ZIMRA registration is self-service: forced to SIMPLE whatever the participant's
	 * AuthType, confirmed by its initiator alone (INITIATE, not APPROVE, is the deciding authority) and
	 * never by a colleague, an approver or the back office.
	 */
	@Nested
	@DisplayName("self-service action (ZIMRA registration)")
	class SelfService {

		private void queueAccepts() {
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
		}

		private void stubTokenIssue() {
			AuthToken authToken = org.mockito.Mockito.mock(AuthToken.class);
			when(authToken.getReference()).thenReturn("REF001");
			when(tokenService.generateAndSaveToken(any(), any(), anyInt())).thenReturn(authToken);
		}

		@ParameterizedTest
		@EnumSource(value = AuthType.class, names = {"BASIC", "EXTENDED", "TIERED"})
		void isForcedToSimpleForEveryApprovalTypeAndNeverRoutedThroughTiers(AuthType participantAuthType) {
			queueAccepts();
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(participantAuthType)));

			QueuedAction input = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, null, TestFixtures.USER_ID);
			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(input.getAuthType()).isEqualTo(AuthType.SIMPLE);
			// Forced BEFORE the tiered block: a TIERED corporate's tiers are never even loaded.
			verify(approvalTierService, never()).getTiers(any());
			assertThat(input.getRequiredTier()).isNull();
		}

		@ParameterizedTest
		@org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
		void twoFactorStillFollowsTheParticipant(boolean twoFactorAuthEnabled) {
			queueAccepts();
			var participant = TestFixtures.participant(AuthType.BASIC);
			participant.setTwoFactorAuthEnabled(twoFactorAuthEnabled);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(java.util.Optional.of(participant));

			QueuedAction input = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, null, TestFixtures.USER_ID);
			service.initiateAction(input);

			assertThat(input.isTwoFactorAuthEnabled()).isEqualTo(twoFactorAuthEnabled);
		}

		@Test
		void approveOnlyUserCannotCaptureIt() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			QueuedAction input = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, null, TestFixtures.USER_ID);
			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}

		// Proves the INITIATE-based decision is scoped to the self-service action: the same initiate-only
		// user is still refused the OTP for an ordinary beneficiary, which is decided under APPROVE.
		@Test
		void initiateOnlyUserGetsTheOtpForZimraButNotForABeneficiary() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			stubTokenIssue();

			ActionResponseDto zimra = service.initiateActionApproval(
					TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID));
			ActionResponseDto beneficiary = service.initiateActionApproval(
					TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.SIMPLE, TestFixtures.USER_ID));

			assertThat(zimra.getResponseCode()).isEqualTo("00");
			assertThat(zimra.getReference()).isEqualTo("REF001");
			assertThat(beneficiary.getResponseCode()).isEqualTo("03");
		}

		@Test
		void aColleagueIsRefusedTheOtpForSomeoneElsesCapture() {
			MockSecurityContext.setUserWithIdAndPermissions("colleague",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			ActionResponseDto result = service.initiateActionApproval(
					TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("captured this request");
			verify(tokenService, never()).generateAndSaveToken(any(), any(), anyInt());
		}

		@Test
		void authorizeAdmitsTheInitiatorWithoutTheApprovePermission() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
			verify(tokenService).verifyAndValidateActionToken(any());
		}

		@Test
		void authorizeSkipsTheTokenWhenTwoFactorIsOff() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			qa.setTwoFactorAuthEnabled(false);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest request = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			request.setToken(null);
			ActionResponseDto result = service.authorizeAction(request, qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			verify(tokenService, never()).verifyAndValidateActionToken(any());
		}

		@Test
		void authorizeRefusesAColleagueAndAnApproveOnlyUser() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);

			MockSecurityContext.setUserWithIdAndPermissions("colleague",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			ActionResponseDto colleague = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
			ActionResponseDto approver = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(colleague.getResponseCode()).isEqualTo("03");
			assertThat(approver.getResponseCode()).isEqualTo("03");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PENDING);
			verify(actionService, never()).persistEvent(any());
		}

		@Test
		void backOfficeCannotConfirmOnTheClientsBehalf() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_ADMIN);
			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, "client-user");

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}
	}

	@Nested
	@DisplayName("debtor confirmation permission")
	class DebtorConfirmation {

		/** The business's rule: whoever can authorise the company's payments can confirm an invoice. */
		@Test
		void transactionApproverConfirmsAnInvoice() {
			QueuedAction qa = TestFixtures.queuedAction(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION,
					AuthType.BASIC, "supplier-initiator");
			MockSecurityContext.setUserWithIdAndPermissions("anchor-signatory",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		/** A viewer who can neither approve payments nor confirm invoices is refused. */
		@Test
		void aUserWithNeitherPermissionCannotConfirmAnInvoice() {
			QueuedAction qa = TestFixtures.queuedAction(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION,
					AuthType.BASIC, "supplier-initiator");
			MockSecurityContext.setUserWithIdAndPermissions("anchor-viewer",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
			verify(actionService, never()).persistEvent(any());
		}

		@Test
		void confirmInvoiceHolderConfirmsUnderTheDebtorsOwnRules() {
			QueuedAction qa = TestFixtures.queuedAction(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION,
					AuthType.BASIC, "supplier-initiator");
			MockSecurityContext.setUserWithIdAndPermissions("anchor-confirmer",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		/** A back office officer confirming on the anchor's behalf would collapse the debtor and bank legs. */
		@Test
		void backOfficeCannotConfirmOnTheDebtorsBehalf() {
			QueuedAction qa = TestFixtures.queuedAction(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION,
					AuthType.BASIC, "supplier-initiator");
			MockSecurityContext.setUserWithIdAndPermissions("credit-officer",
					SystemPermission.ROLE_ADMIN, SystemPermission.INVOICE_DISCOUNTING_APPROVE);

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}

		/** Token issue is gated the same way as the decision, so the OTP never reaches the wrong holder. */
		@Test
		void tokenIssueNeedsTheSamePermission() {
			QueuedAction qa = TestFixtures.queuedAction(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION,
					AuthType.BASIC, "supplier-initiator");
			MockSecurityContext.setUserWithIdAndPermissions("anchor-viewer",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(tokenService, never()).generateAndSaveToken(any(), any(), anyInt());
		}

		/**
		 * The leg is queued in the supplier's FINAL approver's session, who need not hold
		 * INITIATE_TRANSACTION. System-initiated skips the initiator gate; the action must not be in
		 * the gated list either, or the flag is the only thing keeping the hand-off working.
		 */
		@Test
		void systemInitiatedConfirmationQueuesWithoutTheInitiatorPermission() {
			MockSecurityContext.setUserWithIdAndPermissions("approve-only-signatory",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get("debtor-1"))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.BASIC)));
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			QueuedAction input = QueuedAction.builder()
					.action(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION)
					.status(ActionStatus.PENDING)
					.resourceId("invoice-1")
					.clientId("debtor-1")
					.createdBy("supplier-initiator")
					.systemInitiated(true)
					.build();

			ActionResponseDto result = service.initiateAction(input,
					new java.math.BigDecimal("100.00"), zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(result.getResponseCode()).isEqualTo("00");
			// the DEBTOR's rules, snapshotted from the debtor participant
			assertThat(input.getAuthType()).isEqualTo(AuthType.BASIC);
		}
	}

	@Nested
	@DisplayName("initiateAction()")
	class Initiate {

		@Test
		void storesAuthTypeFromParticipantForNonAuthActions() {
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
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

		// P1-5: a standing-order per-execution emission runs on the scheduler thread with no
		// SecurityContext. With systemInitiated set it must SKIP the interactive initiator-permission
		// gate and proceed — otherwise every due per-execution-auth order is FORBIDDEN and auto-pauses.
		@Test
		void systemInitiatedTransactionBypassesInitiatorGateWithNoUser() {
			MockSecurityContext.clear();   // simulate the scheduler thread — no authenticated user
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.BASIC)));
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> {
				QueuedAction qa = i.getArgument(0);
				qa.setId("persisted-action");
				return qa;
			});

			QueuedAction input = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, TestFixtures.USER_ID);
			input.setSystemInitiated(true);

			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		// Control: the same TRANSACTION on a request thread with no initiator permission is still
		// FORBIDDEN — the systemInitiated bypass must not weaken the interactive gate.
		@Test
		void interactiveTransactionWithoutInitiatorPermissionIsForbidden() {
			MockSecurityContext.clear();   // no authenticated user, and systemInitiated left false

			QueuedAction input = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, TestFixtures.USER_ID);

			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("03");   // ResponseCodes.FORBIDDEN
			verify(actionService, never()).post(any());
		}

		// An invoice submission ends in the bank lending money — the highest-stakes client action in
		// the app — so it answers to the same initiator gate as a transfer: a view-only or
		// approver-only client user must be refused on a direct POST.
		@Test
		void invoiceDiscountingWithoutInitiatorPermissionIsForbidden() {
			MockSecurityContext.clear();   // no initiator permission on the thread

			QueuedAction input = TestFixtures.queuedAction(
					Action.INVOICE_DISCOUNTING, AuthType.BASIC, TestFixtures.USER_ID);

			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("03");   // ResponseCodes.FORBIDDEN
			verify(actionService, never()).post(any());
		}

		@Test
		void unknownParticipantReturnsError() {
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(anyString())).thenReturn(java.util.Optional.empty());

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.ADD_BENEFICIARY, null, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("06");
		}

		@Test
		void pendingActionLimitExceededThrows() {
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(2);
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

		@Test
		void serviceRequestBatchActionRequiresInitiatorPermission() {
			MockSecurityContext.setUserWithPermissions(); // empty authorities — CLIENT role without initiate

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, null, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}

		@Test
		void serviceRequestActionRequiresInitiatorPermission() {
			MockSecurityContext.setUserWithPermissions(); // empty authorities — CLIENT role without initiate

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.SERVICE_REQUEST, null, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}
	}

	/**
	 * The bank's own ZIMRA tax. Two things ride the engine: the PAYMENT (its own action, so the transfer
	 * pair every teller holds reaches none of it) and the back-office arm of the self-service
	 * REGISTRATION (captured and confirmed by the same finance officer, nobody else).
	 */
	@Nested
	@DisplayName("bank tax (payment action + back office registration)")
	class BankTax {

		private void queueAccepts() {
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.BASIC)));
		}

		private void stubTokenIssue() {
			AuthToken authToken = org.mockito.Mockito.mock(AuthToken.class);
			when(authToken.getReference()).thenReturn("REF001");
			when(tokenService.generateAndSaveToken(any(), any(), anyInt())).thenReturn(authToken);
		}

		// ----- payment -----

		@Test
		void transferInitiateHolderCannotQueueABankTaxPayment() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_INITIATE);

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, null, TestFixtures.USER_ID),
					java.math.BigDecimal.TEN, zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}

		@Test
		void taxInitiateHolderQueuesABankTaxPayment() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE);
			queueAccepts();

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, null, TestFixtures.USER_ID),
					java.math.BigDecimal.TEN, zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		@Test
		void taxInitiateHolderCannotQueueAnOrdinaryTransfer() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE);

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.TRANSACTION, null, TestFixtures.USER_ID),
					java.math.BigDecimal.TEN, zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}

		@Test
		void transferApproveHolderIsRefusedTheCodeAndTheDecision() {
			QueuedAction qa = TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.BASIC, "maker");
			MockSecurityContext.setUserWithIdAndPermissions("supervisor", SystemPermission.TRANSFER_APPROVE);

			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(code.getResponseCode()).isEqualTo("03");
			assertThat(decision.getResponseCode()).isEqualTo("03");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PENDING);
			verify(tokenService, never()).generateAndSaveToken(any(), any(), anyInt());
			verify(actionService, never()).persistEvent(any());
		}

		@Test
		void aClientApproverIsRefusedTheCodeAndTheDecision() {
			QueuedAction qa = TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.BASIC, "maker");
			MockSecurityContext.setUserWithIdAndPermissions("client-approver",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			// The client approver passes the engine's generic "holds an approve permission" test, so
			// the code CAN be minted for them; the action's own arm is what refuses the decision.
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(decision.getResponseCode()).isEqualTo("03");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PENDING);
			verify(actionService, never()).persistEvent(any());
		}

		@Test
		void taxApproveHolderDecidesSomeoneElsesPayment() {
			QueuedAction qa = TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.BASIC, "maker");
			MockSecurityContext.setUserWithIdAndPermissions("checker", SystemPermission.ZIMRA_TAX_PAY_APPROVE);
			stubTokenIssue();
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(code.getResponseCode()).isEqualTo("00");
			assertThat(decision.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		@Test
		void theMakerCannotApproveTheirOwnPaymentEvenHoldingBothPermissions() {
			QueuedAction qa = TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.BASIC, TestFixtures.USER_ID);
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ZIMRA_TAX_PAY_INITIATE, SystemPermission.ZIMRA_TAX_PAY_APPROVE);

			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(code.getResponseCode()).isEqualTo("03");
			assertThat(decision.getResponseCode()).isNotEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PENDING);
		}

		@Test
		void taxApproveHolderCannotDecideAnOrdinaryTransfer() {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "teller");
			MockSecurityContext.setUserWithIdAndPermissions("checker", SystemPermission.ZIMRA_TAX_PAY_APPROVE);

			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(code.getResponseCode()).isEqualTo("03");
			assertThat(decision.getResponseCode()).isEqualTo("03");
		}

		@Test
		void aCheckerInAnotherDepartmentIsRefused() {
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
			QueuedAction qa = TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.BASIC, "maker");
			qa.setGroupId("dept-finance");
			MockSecurityContext.setUserWithIdAndPermissions("checker", SystemPermission.ZIMRA_TAX_PAY_APPROVE)
					.setGroupId("dept-operations");

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("department");
		}

		/** Back office staff hold no client tier seat; without the exemption a TIERED bank profile could never approve one. */
		@Test
		void aTieredBackOfficeProfileStillLetsTheCheckerDecide() {
			QueuedAction qa = TestFixtures.queuedAction(Action.BANK_TAX_PAYMENT, AuthType.TIERED, "maker");
			qa.setRequiredTier(1);
			MockSecurityContext.setUserWithIdAndPermissions("checker", SystemPermission.ZIMRA_TAX_PAY_APPROVE);
			stubTokenIssue();

			ActionResponseDto code = service.initiateActionApproval(qa);

			assertThat(code.getResponseCode()).isEqualTo("00");
			org.mockito.Mockito.verifyNoInteractions(approvalTierService);
		}

		// ----- registration, back office arm -----

		@Test
		void aBackOfficeUserWithoutThePermissionCannotCaptureARegistration() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_INITIATE, SystemPermission.ZIMRA_PROCESS);

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, null, TestFixtures.USER_ID));

			assertThat(result.getResponseCode()).isEqualTo("03");
			verify(actionService, never()).post(any());
		}

		@ParameterizedTest
		@org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
		void theFinanceOfficerCapturesAndConfirmsTheirOwnRegistration(boolean segregationOn) {
			org.mockito.Mockito.lenient().when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(segregationOn);
			MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE)
					.setGroupId("dept-finance");
			queueAccepts();
			stubTokenIssue();
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, null, TestFixtures.USER_ID);
			ActionResponseDto queued = service.initiateAction(qa);
			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(queued.getResponseCode()).isEqualTo("00");
			assertThat(qa.getAuthType()).isEqualTo(AuthType.SIMPLE);
			assertThat(qa.getGroupId()).isEqualTo("dept-finance");
			assertThat(code.getResponseCode()).isEqualTo("00");
			assertThat(decision.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		@Test
		void aSecondFinanceOfficerCannotConfirmSomeoneElsesRegistration() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, "maker");
			MockSecurityContext.setUserWithIdAndPermissions("colleague", SystemPermission.ZIMRA_TAX_PAY_INITIATE);

			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(code.getResponseCode()).isEqualTo("03");
			assertThat(code.getResponseDescription()).contains("captured this request");
			assertThat(decision.getResponseCode()).isEqualTo("03");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PENDING);
		}

		@Test
		void theTaxApproverHasNoSayOverARegistration() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE);

			ActionResponseDto code = service.initiateActionApproval(qa);
			ActionResponseDto decision = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(code.getResponseCode()).isEqualTo("03");
			assertThat(decision.getResponseCode()).isEqualTo("03");
		}
	}

	@Nested
	@DisplayName("back office granular permission checks")
	class BackOfficePermissions {

		@Test
		void transferApproveHolderMayAuthorizeBackOfficeTransaction() {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("supervisor-1", SystemPermission.TRANSFER_APPROVE);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		@Test
		void batchApproveDoesNotAuthorizeTransactions() {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("supervisor-1", SystemPermission.BATCH_APPROVE);

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
		}

		@Test
		void transferInitiateNoLongerGrantsApproval() {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("officer-1", SystemPermission.TRANSFER_INITIATE);

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}

		@Test
		void anyApproveHolderMayDecideRegardlessOfInitiatorStream() {
			// Stream segregation (teller vs operations) was deliberately dropped — team-scoped
			// approval is a planned follow-up. Any TRANSFER_APPROVE holder decides.
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "teller-initiator");
			MockSecurityContext.setUserWithIdAndPermissions("ops-supervisor", SystemPermission.TRANSFER_APPROVE);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		/**
		 * The client change requests carry no amount — onboarding a client is not a payment — and a
		 * back office participant set to TIERED resolves an amount-less action's tier ONLY from the
		 * engine's amount-less list. Left off it, every capture is refused on submit with "Approval
		 * tier could not be determined", and the whole gate is unusable at that bank the moment
		 * somebody switches the back office profile to tiered approval.
		 */
		@ParameterizedTest(name = "{0} can be captured at a tiered back office participant")
		@EnumSource(value = Action.class, names = {"CLIENT_ONBOARDING", "CLIENT_MAINTENANCE"})
		void clientChangeCaptureSucceedsAtTieredBackOfficeParticipant(Action action) {
			MockSecurityContext.setUserWithIdAndPermissions(TestFixtures.USER_ID,
					SystemPermission.ONBOARDING_INITIATE, SystemPermission.CLIENT_MAINTAIN_INITIATE);
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.TIERED)));
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> {
				QueuedAction qa = i.getArgument(0);
				qa.setId("persisted-action");
				return qa;
			});

			QueuedAction input = TestFixtures.queuedAction(action, null, TestFixtures.USER_ID);
			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		/**
		 * Back office staff hold no seat in a client's approval tiers, so without both actions being
		 * marked back-office-approved a tiered participant would leave every captured change
		 * permanently undecidable — approved by nobody who is eligible.
		 */
		@ParameterizedTest(name = "{0} may be approved by a back office holder at a tiered participant")
		@EnumSource(value = Action.class, names = {"CLIENT_ONBOARDING", "CLIENT_MAINTENANCE"})
		void clientChangeApprovalIsExemptFromClientTierMembership(Action action) {
			QueuedAction qa = TestFixtures.queuedAction(action, AuthType.TIERED, "maker-user");
			qa.setRequiredTier(1);
			qa.setTwoFactorAuthEnabled(false);
			qa.getTierQuorumSnapshot().put(1, 1);
			MockSecurityContext.setUserWithIdAndPermissions("checker-1",
					SystemPermission.ONBOARDING_APPROVE, SystemPermission.CLIENT_MAINTAIN_APPROVE);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			// The client's own tier membership is never consulted — back office staff hold no seat in it.
			verify(approvalTierService, never()).isEligibleApprover(anyString(), anyString(), anyInt());
		}

		/**
		 * The ENGINE, not the URL rules, must refuse a maker who does not hold the capture authority.
		 * The action has to appear in the list that gates the initiator check, or that check is skipped
		 * entirely and the SecurityConfig matchers become the only thing standing between any signed-in
		 * back office user and capturing a change to a client.
		 */
		@ParameterizedTest(name = "{0} is refused by the engine without the capture authority")
		@EnumSource(value = Action.class, names = {"CLIENT_ONBOARDING", "CLIENT_MAINTENANCE"})
		void clientChangeCaptureIsRefusedWithoutTheCaptureAuthority(Action action) {
			// A back office viewer: signed in, holds a back office authority, holds no capture right.
			MockSecurityContext.setUserWithIdAndPermissions("viewer-1", SystemPermission.CORPORATES_VIEW);

			QueuedAction input = TestFixtures.queuedAction(action, null, "viewer-1");
			ActionResponseDto result = service.initiateAction(input);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
			verify(actionService, never()).post(any());
		}

		/**
		 * The two halves must stay separately grantable: a capture authority that also approved would
		 * let one officer both raise and decide a change, which is the whole thing this gate prevents.
		 */
		@Test
		void captureAuthorityDoesNotGrantApproval() {
			QueuedAction qa = TestFixtures.queuedAction(Action.CLIENT_MAINTENANCE, AuthType.BASIC, "maker-user");
			MockSecurityContext.setUserWithIdAndPermissions("officer-1", SystemPermission.CLIENT_MAINTAIN_INITIATE);

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
		}

		/** Onboarding and maintenance are separate domains; neither approve permission covers the other. */
		@Test
		void onboardingApproveDoesNotDecideMaintenance() {
			QueuedAction qa = TestFixtures.queuedAction(Action.CLIENT_MAINTENANCE, AuthType.BASIC, "maker-user");
			MockSecurityContext.setUserWithIdAndPermissions("checker-1", SystemPermission.ONBOARDING_APPROVE);

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}

		@Test
		void selfApprovalStillBlockedForBackOfficeApprover() {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "supervisor-1");
			MockSecurityContext.setUserWithIdAndPermissions("supervisor-1", SystemPermission.TRANSFER_APPROVE);

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("initiate and authorize");
		}

		/**
		 * ROLE_ADMIN is the house break-glass and rides EVERY back-office matcher in SecurityConfig.
		 * When this service ignored it, an admin was admitted at the URL and refused a layer later
		 * with a bare "User unauthorized for requested action" — after filling in the form. Observed
		 * live on the STP resubmit screen; transfers and batches had the identical divergence.
		 */
		@ParameterizedTest(name = "ROLE_ADMIN may approve {0} without holding its approve permission")
		@EnumSource(value = Action.class,
				names = {"TRANSACTION", "BATCH_PAYMENT", "STP_MESSAGE_RESUBMIT"})
		void adminBreakGlassMayApprove(Action action) {
			QueuedAction qa = TestFixtures.queuedAction(action, AuthType.BASIC, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("admin-1", SystemPermission.ROLE_ADMIN);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		/**
		 * The break-glass widens WHO may act, never the dual-control rule. An admin approving their
		 * own request is still the same person twice — the whole point of maker-checker on a payment.
		 */
		@ParameterizedTest(name = "ROLE_ADMIN still cannot approve its own {0}")
		@EnumSource(value = Action.class,
				names = {"TRANSACTION", "BATCH_PAYMENT", "STP_MESSAGE_RESUBMIT"})
		void adminBreakGlassStillCannotSelfApprove(Action action) {
			QueuedAction qa = TestFixtures.queuedAction(action, AuthType.BASIC, "admin-1");
			MockSecurityContext.setUserWithIdAndPermissions("admin-1", SystemPermission.ROLE_ADMIN);

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}

		/**
		 * The break-glass is scoped to actions that HAVE a back-office route. A null permission in
		 * holdsOrIsAdmin must stay closed, or ROLE_ADMIN would silently become a back-office
		 * approver for client-only actions the switch never meant to open.
		 */
		@Test
		void adminBreakGlassDoesNotOpenClientOnlyActions() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.BASIC, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("admin-1", SystemPermission.ROLE_ADMIN);

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
		}
	}

	@Nested
	@DisplayName("department segregation")
	class DepartmentSegregation {

		private void stubTokenIssue() {
			AuthToken authToken = org.mockito.Mockito.mock(AuthToken.class);
			when(authToken.getReference()).thenReturn("ref-1");
			when(tokenService.generateAndSaveToken(any(), any(), anyInt())).thenReturn(authToken);
		}

		@Test
		void blocksApproverFromADifferentDepartment() {
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);

			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-1");
			qa.setGroupId("dept-retail");
			MockSecurityContext.setUserWithIdAndPermissions("approver-1", SystemPermission.TRANSFER_APPROVE)
					.setGroupId("dept-operations");

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("department");
		}

		@Test
		void allowsApproverInTheSameDepartment() {
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
			stubTokenIssue();

			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-1");
			qa.setGroupId("dept-retail");
			MockSecurityContext.setUserWithIdAndPermissions("approver-1", SystemPermission.TRANSFER_APPROVE)
					.setGroupId("dept-retail");

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		@Test
		void skippedWhenApproverHasNoDepartment() {
			// admin / system support carry no department — break-glass cross-department approval
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
			stubTokenIssue();

			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-1");
			qa.setGroupId("dept-retail");
			MockSecurityContext.setUserWithIdAndPermissions("approver-1", SystemPermission.TRANSFER_APPROVE);
			// approver groupId left null

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
		}

		@Test
		void skippedWhenKillSwitchOff() {
			// flag defaults false on the mock — mismatched departments are allowed through
			stubTokenIssue();

			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-1");
			qa.setGroupId("dept-retail");
			MockSecurityContext.setUserWithIdAndPermissions("approver-1", SystemPermission.TRANSFER_APPROVE)
					.setGroupId("dept-operations");

			ActionResponseDto result = service.initiateActionApproval(qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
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

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
			// The initiator is now rejected at the pre-persist gate — no event is persisted and no
			// state write happens (previously a FAILED event + put landed before the refusal).
			verify(actionService, never()).persistEvent(any());
			verify(actionService, never()).put(any(QueuedAction.class));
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
		void extendedSecondApprovalIgnoresUncompletedPriorEvent() {
			// A prior approval event persisted as APPROVED but with no COMPLETED state — e.g. a bad
			// 2FA token threw a checked ValidationException that committed rather than rolled back —
			// must NOT satisfy the second approver. Otherwise one valid approval completes a
			// two-approver request, bypassing maker-checker / 2FA.
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.EXTENDED, "initiator-user");
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			QueuedActionEvent poisoned = QueuedActionEvent.builder()
					.createdBy("approver-1").status(ApprovalStatus.APPROVED).state(null).build();
			qa.getActionEvents().add(poisoned);

			MockSecurityContext.setUserWithIdAndPermissions("approver-2",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);
		}

		@Test
		void poisonEventFromOwnFailedAttemptDoesNotLockApproverOut() {
			// Live regression: an approver fumbles their 2FA token once. The event is persisted
			// (APPROVED) BEFORE the token check, and the bad-token ValidationException is checked —
			// under jakarta @Transactional it COMMITS, leaving an APPROVED/state=null poison event.
			// On retry the approver MUST NOT be told "you already approved": a failed attempt is not
			// a decision. With one other COMPLETED approval already present, the retry finalises.
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST, AuthType.EXTENDED, "initiator-user");
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("approver-1").status(ApprovalStatus.APPROVED).state(ApprovalState.COMPLETED).build());
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("approver-2").status(ApprovalStatus.APPROVED).state(null).build());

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

		@Test
		void extendedBadTokenLeavesNoPoisonEvent() {
			// THE fix: 2FA is verified BEFORE the approval event is persisted, for EVERY auth type.
			// A bad token must therefore leave NO event behind (no poison) and change no state. Before
			// the fix the event was persisted first and the checked bad-token exception committed it,
			// leaving an APPROVED/state=null poison event.
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.EXTENDED, "initiator-user");
			MockSecurityContext.setUserWithIdAndPermissions("approver-1",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			// doAnswer lets us throw the checked ValidationException from a method that does not
			// declare it (the interface relies on @SneakyThrows), exactly as a bad token does at runtime.
			doAnswer(inv -> { throw new ValidationException("invalid token"); })
					.when(tokenService).verifyAndValidateActionToken(any());

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);

			assertThatThrownBy(() -> service.authorizeAction(req, qa))
					.isInstanceOf(ValidationException.class);

			verify(actionService, never()).persistEvent(any());
			verify(actionService, never()).put(any(QueuedAction.class));
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PENDING);
		}

		@Test
		void simpleInitiatorMayApproveOwnRequest() {
			// SIMPLE is self-service — the initiator approving their own request must NOT be blocked.
			// Guards against the unified maker-checker gate over-reaching into SIMPLE.
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.SIMPLE, TestFixtures.USER_ID);
			MockSecurityContext.setUserWithIdAndPermissions(TestFixtures.USER_ID,
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		@Test
		void serviceRequestBatchIsClientApprovable() {
			// REGRESSION: SERVICE_REQUEST_BATCH was missing from the authorizeAction action switch, so it
			// fell through to the default "unauthorized" branch — meaning NO approver could ever authorize
			// a Batch Cash Requests upload (the whole feature was un-approvable). A client approver who is
			// not the initiator must be allowed through, exactly like SERVICE_REQUEST / BATCH_PAYMENT.
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, AuthType.SIMPLE,
					"some-other-user");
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
		void serviceRequestBatchRejectsNonApprover() {
			// The flip side of the switch fix — the SERVICE_REQUEST_BATCH case still enforces the approver
			// permission (a client without ROLE_CLIENT_APPROVE_TRANSACTION is refused, not waved through).
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, AuthType.SIMPLE,
					"some-other-user");
			// default mock user holds ROLE_CLIENT + INITIATE only, no APPROVE
			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
		}

		@Test
		void authActionInitiatorIsNotBlockedByMakerChecker() {
			// AUTH (device/login authorization) is self-service: the same user authorizes. Even with a
			// non-SIMPLE auth type the AUTH action must be exempt from the maker-checker initiator gate.
			QueuedAction qa = TestFixtures.queuedAction(Action.AUTH, AuthType.EXTENDED, TestFixtures.USER_ID);
			MockSecurityContext.setUserWithIdAndPermissions(TestFixtures.USER_ID,
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		// P2-B: a per-entry (resourceEntryId) APPROVAL is refused for EVERY auth type. It used to skip the
		// event persist yet still fall through to the approve branch, dispatching the one child and flipping
		// the parent APPROVED — orphaning the rest and bricking the batch (only TIERED refused it before).
		// The refusal fires before any 2FA, event persist, or parent mutation. Per-entry REJECT stays valid.
		@ParameterizedTest
		@EnumSource(value = AuthType.class, names = {"SIMPLE", "BASIC", "EXTENDED"})
		void resourceEntryApprovalIsRefusedForAllAuthTypes(AuthType authType) {
			QueuedAction qa = TestFixtures.queuedAction(Action.BATCH_PAYMENT, authType, "initiator-user");
			qa.setResourceEntry(true);
			MockSecurityContext.setUserWithIdAndPermissions("approver-1",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			req.setResourceEntryId("entry-1");

			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("06");   // INVALID_REQUEST — entries are reject-only
			assertThat(qa.getStatus()).isNotEqualTo(ActionStatus.APPROVED);
			verify(tokenService, never()).verifyAndValidateActionToken(any());
			verify(actionService, never()).persistEvent(any());
			verify(actionService, never()).put(any());
		}

		@Test
		void resourceEntryRejectionAllowedWhileParentPartiallyApproved() {
			// REGRESSION: per-instruction rejection of a Batch Cash Requests child was gated to the parent
			// action being PENDING only. Under EXTENDED the first approval flips the parent to
			// PARTIALLY_APPROVED while the child instructions stay INITIATED, so the FINALIZING approver saw
			// the "Reject Instruction" button (gated on the child status) but the reject POST failed with
			// "already PARTIALLY_APPROVED" — forcing all-approve or reject-the-whole-batch. A resource-entry
			// rejection persists no event and never mutates the parent state, so it must be allowed in any
			// non-terminal state.
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, AuthType.EXTENDED,
					"initiator-user");
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			qa.setResourceEntry(true);   // caller stamps this for a per-instruction (batch child) decision
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("approver-1").status(ApprovalStatus.APPROVED).state(ApprovalState.COMPLETED).build());
			MockSecurityContext.setUserWithIdAndPermissions("approver-2",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.REJECTED);
			req.setResourceEntryId("entry-1");
			req.setMessage("Wrong amount");

			ActionResponseDto result = service.authorizeAction(req, qa);

			assertThat(result.getResponseCode()).isEqualTo("02");   // rejected, NOT "06" not-approvable
			// a resource-entry decision must not advance/finalise the parent action or persist an event
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);
			verify(actionService, never()).persistEvent(any());
			verify(tokenService, never()).verifyAndValidateActionToken(any());   // rejection needs no 2FA
		}
	}

	@Nested
	@DisplayName("authorizeAction() — TIERED authority threshold")
	class Tiered {

		private void approver(String userId) {
			MockSecurityContext.setUserWithIdAndPermissions(userId,
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
		}

		private QueuedAction tieredAction(int requiredLevel, int quorum) {
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.TIERED, "initiator-user");
			qa.setRequiredTier(requiredLevel);
			qa.getTierQuorumSnapshot().put(requiredLevel, quorum);
			qa.setTwoFactorAuthEnabled(false);   // keep the token flow out of the progression assertions
			return qa;
		}

		private ActionResponseDto approve(QueuedAction qa) {
			return service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);
		}

		private void stubEligible(boolean eligible) {
			when(approvalTierService.isEligibleApprover(anyString(), anyString(), anyInt()))
					.thenReturn(eligible);
		}

		// Authority threshold: ONE pool, ONE quorum. Approvals accumulate until the required
		// level's quorum is met — whichever qualifying level each approver holds.
		@Test
		void quorumOfTwoIsPartialThenApprovedOnSecondApproval() {
			QueuedAction qa = tieredAction(2, 2);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			stubEligible(true);

			approver("level2-approver");
			ActionResponseDto first = approve(qa);
			assertThat(first.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);

			approver("level3-director");   // higher level — same quorum, their signature counts
			ActionResponseDto second = approve(qa);
			assertThat(second.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		// The threshold gate: a user below the required authority level is refused BEFORE any
		// event is persisted.
		@Test
		void approverBelowTheRequiredLevelIsRefused() {
			QueuedAction qa = tieredAction(2, 1);
			stubEligible(false);

			approver("level1-junior");
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("higher approval level");
			assertThat(qa.getActionEvents()).isEmpty();
			verify(actionService, never()).put(any());
		}

		// The initiator can never approve their own tiered action — and the refused attempt
		// must leave NO persisted trace: a stored APPROVED event would count toward the quorum
		// (maker-checker bypass).
		@Test
		void initiatorCannotApproveOwnTieredAction() {
			QueuedAction qa = tieredAction(1, 1);
			stubEligible(true);

			approver("initiator-user");   // same id as qa.createdBy
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("03");
			assertThat(result.getResponseDescription()).contains("unauthorized");
			assertThat(qa.getStatus()).isNotEqualTo(ActionStatus.APPROVED);
			assertThat(qa.getActionEvents()).isEmpty();
			verify(actionService, never()).put(any());
		}

		// REGRESSION (maker-checker): the maker's refused attempt must not advance the quorum.
		// The APPROVED event used to be persisted BEFORE the initiator check, so on a
		// 2-approval quorum the maker plus ONE real approver completed the action.
		@Test
		void initiatorForbiddenAttemptDoesNotCountTowardQuorum() {
			QueuedAction qa = tieredAction(1, 2);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			stubEligible(true);

			approver("initiator-user");             // maker also holds a qualifying level
			assertThat(approve(qa).getResponseCode()).isEqualTo("03");

			approver("approver-1");
			ActionResponseDto first = approve(qa);

			assertThat(first.getResponseCode()).isEqualTo("01");   // 1 of 2 — must NOT complete
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);
		}

		// REGRESSION (2FA): a failed token check must leave no persisted APPROVED event.
		// verifyAndValidateActionToken throws a CHECKED ValidationException (@SneakyThrows),
		// which jakarta @Transactional COMMITS instead of rolling back — the event used to be
		// flushed first, so it counted toward the quorum forever AND blocked the approver
		// ("already approved") from retrying with the correct token.
		@Test
		void invalidTokenLeavesNoCountingEventAndAllowsRetry() {
			QueuedAction qa = tieredAction(1, 1);
			qa.setTwoFactorAuthEnabled(true);
			stubEligible(true);
			doAnswer(inv -> { throw new ValidationException("Invalid token"); })
					.doAnswer(inv -> null)   // second attempt: token valid
					.when(tokenService).verifyAndValidateActionToken(any());

			approver("approver-1");
			assertThatThrownBy(() -> approve(qa)).isInstanceOf(ValidationException.class);

			assertThat(qa.getActionEvents()).isEmpty();   // nothing persisted to poison the quorum
			verify(actionService, never()).put(any());

			// same approver retries with the correct token and succeeds
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			assertThat(approve(qa).getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
		}

		// One approval per user per action — holding a higher authority level does not grant
		// a second signature.
		@Test
		void userCannotApproveTwice() {
			QueuedAction qa = tieredAction(1, 2);
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("director").status(ApprovalStatus.APPROVED)
					.state(ApprovalState.COMPLETED).tierLevel(3).build());

			approver("director");
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("already");
			verify(actionService, never()).put(any());
		}

		// Terminal-state guard: an already-APPROVED tiered action is not re-approvable.
		@Test
		void terminalTieredActionIsRejected() {
			QueuedAction qa = tieredAction(1, 1);
			qa.setStatus(ActionStatus.APPROVED);

			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("06");
			verify(actionService, never()).put(any());
		}

		// Quorum counting trusts only COMPLETED events: a stored APPROVED event that never
		// finished the gate sequence (state null/FAILED) must not satisfy the quorum.
		@Test
		void nonCompletedEventsDoNotCountTowardQuorum() {
			QueuedAction qa = tieredAction(1, 2);
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("ghost-approver").status(ApprovalStatus.APPROVED)
					.tierLevel(1).build());   // state never set — persisted but never validated
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			stubEligible(true);

			approver("approver-1");
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("01");   // ghost event excluded
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);
		}

		// Rejection by any qualifying approver is terminal, mid-quorum included, and needs no
		// 2FA token (matches the existing EXTENDED behaviour).
		@Test
		void rejectionIsTerminal() {
			QueuedAction qa = tieredAction(2, 2);
			qa.setStatus(ActionStatus.PARTIALLY_APPROVED);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			stubEligible(true);

			approver("level2-approver");
			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.REJECTED), qa);

			assertThat(result.getResponseCode()).isEqualTo("02");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.REJECTED);
			verify(tokenService, never()).verifyAndValidateActionToken(any());
		}

		// Batch-entry approvals are rejected outright under TIERED: entries persist no event,
		// but threshold completion is event-count-based — an entry could never reach the
		// quorum, and the statuses it computed would corrupt the parent batch action.
		@Test
		void resourceEntryApprovalIsRejectedUnderTiered() {
			QueuedAction qa = tieredAction(1, 1);

			ActionApprovalRequest request = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED);
			request.setResourceEntryId("entry-1");

			approver("approver-1");
			ActionResponseDto result = service.authorizeAction(request, qa);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("whole batch");
			assertThat(qa.getActionEvents()).isEmpty();
			verify(actionService, never()).put(any());
		}

		// Account add/remove actions are approved by back office staff holding
		// CORPORATE_ACCOUNTS_MANAGE — they hold no client authority level. They bypass level
		// eligibility (their own permission check still applies) and count toward the quorum
		// like any other approval.
		@Test
		void backOfficeApprovedActionBypassesLevelEligibility() {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_CLIENT_ACCOUNT, AuthType.TIERED, "initiator-user");
			qa.setRequiredTier(1);
			qa.setTwoFactorAuthEnabled(false);
			qa.getTierQuorumSnapshot().put(1, 1);
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			MockSecurityContext.setUserWithIdAndPermissions("bo-support",
					SystemPermission.CORPORATE_ACCOUNTS_MANAGE);

			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED), qa);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.APPROVED);
			verify(approvalTierService, never()).isEligibleApprover(anyString(), anyString(), anyInt());
		}

		// An in-flight action's quorum comes from its creation-time snapshot, never live config
		// — a later back-office edit cannot shrink or auto-complete it.
		@Test
		void inFlightQuorumUsesSnapshotNotLiveConfig() {
			QueuedAction qa = tieredAction(1, 2);   // snapshot at initiation: needs 2
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			stubEligible(true);

			approver("approver-1");
			ActionResponseDto result = approve(qa);

			assertThat(result.getResponseCode()).isEqualTo("01");
			assertThat(qa.getStatus()).isEqualTo(ActionStatus.PARTIALLY_APPROVED);
			verify(approvalTierService, never()).getRequiredApprovals(anyString(), anyInt());
		}

		// Initiation stamps the per-level quorum snapshot onto the action (capture half of the
		// snapshot contract; the decision half is inFlightQuorumUsesSnapshotNotLiveConfig).
		@Test
		void tieredInitiationCapturesQuorumSnapshot() throws Exception {
			MockSecurityContext.setUserWithIdAndPermissions("initiator-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.TIERED)));
			when(approvalTierService.getTiers(anyString())).thenReturn(List.of());
			when(approvalTierService.determineRequiredTier(anyList(), any(), any())).thenReturn(2);
			when(approvalTierService.captureQuorumSnapshot(anyList(), eq(2)))
					.thenReturn(java.util.Map.of(1, 1, 2, 2));
			when(actionService.post(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));

			QueuedAction input = TestFixtures.queuedAction(Action.TRANSACTION, null, "initiator-user");
			service.initiateAction(input, java.math.BigDecimal.valueOf(50_000),
					zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(input.getRequiredTier()).isEqualTo(2);
			assertThat(input.getTierQuorumSnapshot()).containsEntry(2, 2);
			// tiers loaded once and reused for routing + quorum snapshot (not fetched per helper)
			verify(approvalTierService, times(1)).getTiers(anyString());
		}

		// REGRESSION: a level-routing failure (no levels configured, currency not covered,
		// amount above the top level's ceiling) used to escape as a checked ValidationException
		// — which jakarta @Transactional COMMITS — leaving the caller's already-saved resource
		// INITIATED with no queued action (an unapprovable orphan). It must come back as a
		// normal failure response so callers error/cancel their resource.
		@Test
		void tierRoutingFailureReturnsErrorResponseInsteadOfOrphaningTheResource() throws Exception {
			MockSecurityContext.setUserWithIdAndPermissions("initiator-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			when(systemSettingService.getMaxUserPendingActions()).thenReturn(5);
			when(actionService.getQueuedActionsByStatus(anyString(), any(), any())).thenReturn(List.of());
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Optional.of(TestFixtures.participant(AuthType.TIERED)));
			when(approvalTierService.getTiers(anyString())).thenReturn(List.of());
			when(approvalTierService.determineRequiredTier(anyList(), any(), any()))
					.thenThrow(new ValidationException("Approval tiers not configured for this client"));

			ActionResponseDto result = service.initiateAction(
					TestFixtures.queuedAction(Action.TRANSACTION, null, "initiator-user"),
					java.math.BigDecimal.valueOf(50_000), zw.co.innbucks.core.dto.enums.Currency.USD);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("not configured");
			verify(actionService, never()).post(any());
		}

		// Concurrency: the decision is made on the pessimistically-locked, freshly-read action,
		// not the (possibly stale) instance handed in. The caller's instance shows no approvals,
		// but the locked re-read already carries the first approver's committed event — so this
		// second approval correctly completes the 2-approval quorum.
		@Test
		void approvalDecidesOnPessimisticallyLockedState() {
			QueuedAction stale = tieredAction(1, 2);

			QueuedAction locked = tieredAction(1, 2);
			locked.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("approver-1").status(ApprovalStatus.APPROVED).tierLevel(1)
					.state(ApprovalState.COMPLETED).build());

			when(actionService.lockForApproval(stale.getId())).thenReturn(java.util.Optional.of(locked));
			when(actionService.put(any(QueuedAction.class))).thenAnswer(i -> i.getArgument(0));
			stubEligible(true);

			approver("approver-2");
			ActionResponseDto result = service.authorizeAction(
					TestFixtures.approvalRequest(stale.getId(), ApprovalStatus.APPROVED), stale);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(locked.getStatus()).isEqualTo(ActionStatus.APPROVED);   // locked instance progressed
			assertThat(stale.getStatus()).isEqualTo(ActionStatus.PENDING);     // stale param untouched
		}
	}

	@Nested
	@DisplayName("resendActionToken()")
	class ResendToken {

		private QueuedAction qa;
		private AuthToken currentToken;

		private ActionTokenRequestDto request() {
			ActionTokenRequestDto request = new ActionTokenRequestDto();
			request.setActionId("action-1");
			request.setReference("REF001");
			return request;
		}

		private void stubTokens(int resendAttempts, TokenDeliveryChannel channel) {
			qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, TestFixtures.USER_ID);
			currentToken = AuthToken.builder().reference("REF001")
					.resendAttempts(resendAttempts).deliveryChannel(channel).build();
			when(actionService.getAndValidateAction("action-1", TestFixtures.PARTICIPANT_ID)).thenReturn(qa);
			when(tokenService.getAndValidateToken(qa.getId(), "REF001")).thenReturn(currentToken);
			when(serviceConfig.getMaxTokenResendAttempts()).thenReturn(3);
		}

		// Locks in the success code "00" — the resend endpoint historically returned "000"
		// (helper.js accepts both) and now uses the shared constant like every sibling response.
		@Test
		void resendReturnsSuccessAndInvalidatesPreviousToken() {
			stubTokens(0, TokenDeliveryChannel.EMAIL);
			when(tokenService.generateAndSaveToken(qa, TokenDeliveryChannel.EMAIL, 1))
					.thenReturn(AuthToken.builder().reference("REF002")
							.deliveryChannel(TokenDeliveryChannel.EMAIL).build());

			ActionResponseDto result = service.resendActionToken(request(), false);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(result.getReference()).isEqualTo("REF002");
			assertThat(result.getDeliveryChannel()).isEqualTo("email");
			verify(tokenService).invalidateToken(currentToken);
		}

		@Test
		void alternateChannelFlipsEmailToSms() {
			stubTokens(0, TokenDeliveryChannel.EMAIL);
			when(tokenService.generateAndSaveToken(qa, TokenDeliveryChannel.SMS, 1))
					.thenReturn(AuthToken.builder().reference("REF002")
							.deliveryChannel(TokenDeliveryChannel.SMS).build());

			ActionResponseDto result = service.resendActionToken(request(), true);

			assertThat(result.getDeliveryChannel()).isEqualTo("phone via SMS");
			verify(tokenService).generateAndSaveToken(qa, TokenDeliveryChannel.SMS, 1);
		}

		@Test
		void resendBlockedAfterMaxAttempts() {
			stubTokens(3, TokenDeliveryChannel.EMAIL);

			assertThatThrownBy(() -> service.resendActionToken(request(), false))
					.isInstanceOf(ValidationException.class);
			verify(tokenService, never()).generateAndSaveToken(any(), any(), anyInt());
		}
	}
}
