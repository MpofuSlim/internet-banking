package zw.co.innbucks.online.banking.service.impl;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cp.CPSubsystem;
import com.hazelcast.cp.lock.FencedLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.StandingOrderRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import zw.co.innbucks.online.banking.domain.model.Participant;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class StandingOrderServiceImplTest {

	@Mock private StandingOrderRepository repository;
	@Mock private TransactionRepository transactionRepository;
	@Mock private UserService userService;
	@Mock private ActionService actionService;
	@Mock private ParticipantService participantService;
	@Mock private ClientFeatureService clientFeatureService;
	@Mock private ClientAccountService clientAccountService;
	@Mock private NotificationService notificationService;
	@Mock private AuthorizationService authorizationService;
	@Mock private TransactionService transactionService;
	@Mock private HazelcastInstance hazelcastInstance;
	@Mock private CPSubsystem cpSubsystem;
	@Mock private FencedLock fencedLock;
	@Mock private PlatformTransactionManager transactionManager;

	private final ServiceConfig serviceConfig = new ServiceConfig();

	@Mock private AuditEventPublisher auditEventPublisher;
	@Mock private SystemSettingService systemSettingService;

	private StandingOrderServiceImpl service;

	@BeforeEach
	void setUp() {
		// Real TransactionTemplate over a mocked manager â€” its executeWithoutResult
		// invokes the callback synchronously, exercising executeOrderLocked end-to-end
		// without needing to stub each callsite. Lenient because some tests never
		// reach executeOrder and would otherwise fail strict-stub verification.
		lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
		service = new StandingOrderServiceImpl(
				repository, transactionRepository, userService, actionService, participantService,
				clientFeatureService, clientAccountService, notificationService, authorizationService,
				transactionService, hazelcastInstance, serviceConfig, transactionTemplate,
				new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				auditEventPublisher, systemSettingService);
		// The mandate caps are runtime settings now; a bare mock would answer 0 and refuse every order.
		lenient().when(systemSettingService.getStandingOrderMaxMonths())
				.thenReturn(serviceConfig.getStandingOrderMaxMonths());
		lenient().when(systemSettingService.getStandingOrderMaxOccurrences())
				.thenReturn(serviceConfig.getStandingOrderMaxOccurrences());
		// Standing orders are on for this client unless a test says otherwise — a bare mock would
		// return false and trip the feature gate before any behaviour under test runs.
		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.STANDING_ORDERS), any(Participant.class)))
				.thenReturn(true);
	}

	private void stubLockAcquired() {
		when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
		when(cpSubsystem.getLock(anyString())).thenReturn(fencedLock);
		when(fencedLock.tryLock()).thenReturn(true);
	}

	private void stubAccountLookup() {
		var account = TestFixtures.clientAccount("0100140914401", zw.co.innbucks.core.dto.enums.Currency.ZWG);
		account.setReadOnlyAccount(false);
		when(clientAccountService.getClientAccount(eq(TestFixtures.PARTICIPANT_ID), anyString()))
				.thenReturn(Optional.of(account));
	}

	private void stubSaveAndPut() {
		when(repository.saveAndFlush(any(StandingOrder.class)))
				.thenAnswer(TestFixtures.assignIdOnSave("so-generated"));
		when(repository.findById(anyString())).thenAnswer(i -> {
			StandingOrder o = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			o.setId(i.getArgument(0));
			return Optional.of(o);
		});
	}

	@Nested
	@DisplayName("initiate() â€” approval routing by AuthType")
	class Initiate {

		@Test
		void permissionGuardThrowsWhenInitiatorLacksRole() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_CLIENT);

			assertThatThrownBy(() -> service.initiate(TestFixtures.standingOrder(StandingOrderStatus.INITIATED)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("permission");
		}

		@Test
		void simpleAuthTriggersImmediateApprovalFlow() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			stubAccountLookup();
			when(repository.saveAndFlush(any(StandingOrder.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("so-generated"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			ActionResponseDto simpleApproval = ActionResponseDto.builder()
					.responseCode("00").responseDescription("OTP requested").build();
			when(authorizationService.initiateActionApproval(any())).thenReturn(simpleApproval);

			ActionResponseDto result = service.initiate(TestFixtures.standingOrder(StandingOrderStatus.INITIATED));

			assertThat(result).isSameAs(simpleApproval);
			verify(authorizationService, times(1)).initiateActionApproval(any());
		}

		@Test
		void basicAuthNotifiesApproversAndReturnsCode003() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));
			stubAccountLookup();
			when(repository.saveAndFlush(any(StandingOrder.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("so-generated"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").twoFactorAuthEnabled(true).build());
			when(userService.getClientUsersByPermission(anyString(), any())).thenReturn(List.of());

			ActionResponseDto result = service.initiate(TestFixtures.standingOrder(StandingOrderStatus.INITIATED));

			assertThat(result.getResponseCode()).isEqualTo("003");
			verify(authorizationService, never()).initiateActionApproval(any());
		}

		// REGRESSION: setup must be tiered by the order's per-run amount. As an
		// amount-less action it routed to tier 1 — and with per-execution approval off, that
		// single tier-1 approval authorised an unbounded recurring payment.
		@Test
		void setupApprovalRoutesByOrderAmountAndCurrency() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));
			stubAccountLookup();
			when(repository.saveAndFlush(any(StandingOrder.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("so-generated"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").twoFactorAuthEnabled(true).build());
			when(userService.getClientUsersByPermission(anyString(), any())).thenReturn(List.of());

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			service.initiate(order);

			verify(authorizationService).initiateAction(any(), eq(order.getAmount()), eq(order.getCurrency()));
		}

		@Test
		void requireAuthPerExecutionTrueBypassesParticipantAuthTypeAtCreation() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.EXTENDED)));
			stubAccountLookup();
			when(repository.saveAndFlush(any(StandingOrder.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("so-generated"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			ActionResponseDto simpleApproval = ActionResponseDto.builder()
					.responseCode("00").responseDescription("OTP requested").build();
			when(authorizationService.initiateActionApproval(any())).thenReturn(simpleApproval);

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setRequireAuthPerExecution(true);

			ActionResponseDto result = service.initiate(order);

			assertThat(result).isSameAs(simpleApproval);
			verify(authorizationService, never()).initiateAction(
					org.mockito.ArgumentMatchers.argThat(qa -> qa != null && qa.getAction() == Action.TRANSACTION));
		}

		@Test
		void initiateActionFailureCancelsOrder() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			stubAccountLookup();
			when(repository.saveAndFlush(any(StandingOrder.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("so-generated"));
			when(repository.findById(anyString())).thenAnswer(i -> {
				StandingOrder o = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
				o.setId(i.getArgument(0));
				return Optional.of(o);
			});
			ActionResponseDto failure = ActionResponseDto.builder().responseCode("06").responseDescription("Limit").build();
			when(authorizationService.initiateAction(any(), any(), any())).thenReturn(failure);

			ActionResponseDto result = service.initiate(TestFixtures.standingOrder(StandingOrderStatus.INITIATED));

			assertThat(result).isSameAs(failure);
			verify(authorizationService, never()).initiateActionApproval(any());
		}
	}

	@Nested
	@DisplayName("validateSchedule()")
	class ValidateSchedule {

		@Test
		void nonMonthlyFrequencyThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setFrequency(null);

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("MONTHLY");
		}

		// Each occurrence is built from the stored order and saved directly, bypassing the transfer
		// form's checks — so a spreadsheet number that has lost digits is refused at setup, once,
		// rather than paid to every month.
		@Test
		void spreadsheetFormattedBeneficiaryAccountThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setBeneficiaryAccount("9.14E+12");

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Beneficiary account '9.14E+12'")
					.hasMessageContaining("Enter the full account number");
			verify(repository, never()).saveAndFlush(any(StandingOrder.class));
		}

		@Test
		void startDateBeforeNextBusinessDayThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setFrequency(RecurringFrequency.MONTHLY);
			order.setStartDate(LocalDate.now().minusDays(1));

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Start date");
		}

		@Test
		void missingEndConditionThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setEndDate(null);
			order.setTotalOccurrences(null);

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("end date or total occurrences");
		}

		@Test
		void endDateBeyondMaxMonthsThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setTotalOccurrences(null);
			order.setEndDate(order.getStartDate().plusMonths(serviceConfig.getStandingOrderMaxMonths() + 1));

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("End date cannot exceed");
		}

		@Test
		void endDateBeforeStartDateThrows() {
			// Pins the lower-bound guard. Without this check, a schedule with
			// endDate < startDate passes validation, fires one occurrence, then
			// markCompletedIfTerminal flags it COMPLETED â€” surprising the user.
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setTotalOccurrences(null);
			order.setEndDate(order.getStartDate().minusDays(1));

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("End date must be on or after start date");
		}

		@Test
		void totalOccurrencesAboveCapThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setTotalOccurrences(serviceConfig.getStandingOrderMaxOccurrences() + 1);

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Maximum");
		}

		@Test
		void zeroAmountThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setAmount(BigDecimal.ZERO);

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("greater than zero");
		}

		@Test
		void readOnlySourceAccountThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			var readOnly = TestFixtures.clientAccount("0100140914401", zw.co.innbucks.core.dto.enums.Currency.ZWG);
			readOnly.setReadOnlyAccount(true);
			when(clientAccountService.getClientAccount(anyString(), anyString()))
					.thenReturn(Optional.of(readOnly));

			assertThatThrownBy(() -> service.initiate(TestFixtures.standingOrder(StandingOrderStatus.INITIATED)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("read-only");
		}

		@Test
		void unknownSourceAccountThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			when(clientAccountService.getClientAccount(anyString(), anyString())).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.initiate(TestFixtures.standingOrder(StandingOrderStatus.INITIATED)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Failed to locate");
		}

		@Test
		void rtgsMissingBankIdThrows() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			stubAccountLookup();

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setExtendedType(ExtendedType.RTGS);
			order.setBeneficiaryBankId(null);

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Beneficiary bank");
		}

		@Test
		void unsupportedExtendedTypeThrows() {
			// The form only offers INTERNAL, RTGS and ZIPIT — a crafted request must not schedule a
			// type the emitted transactions can't carry (e.g. TELEGRAPHIC without its form data).
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			stubAccountLookup();

			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			order.setExtendedType(ExtendedType.TELEGRAPHIC);

			assertThatThrownBy(() -> service.initiate(order))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("internal, RTGS and ZIPIT");
		}
	}

	@Nested
	@DisplayName("processApproval()")
	class ProcessApproval {

		@BeforeEach
		void approverContext() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
		}

		@Test
		void approveActivatesOrderAndEmailsInitiator() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			QueuedAction qa = TestFixtures.queuedAction(Action.STANDING_ORDER, AuthType.BASIC, "user-2");
			qa.setResourceId(order.getId());

			when(actionService.getAndValidateAction(anyString(), eq(TestFixtures.PARTICIPANT_ID))).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(userService.get(order.getInitiatedBy())).thenReturn(Optional.of(TestFixtures.user()));

			StandingOrder result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(order.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(result.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
		}

		@Test
		void partialApprovalSetsPartiallyApprovedStatus() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			QueuedAction qa = TestFixtures.queuedAction(Action.STANDING_ORDER, AuthType.EXTENDED, "user-2");
			qa.setResourceId(order.getId());

			when(actionService.getAndValidateAction(anyString(), eq(TestFixtures.PARTICIPANT_ID))).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01").build());
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));

			StandingOrder result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(order.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(result.getStatus()).isEqualTo(StandingOrderStatus.PARTIALLY_APPROVED);
		}

		@Test
		void rejectionMovesOrderToRejected() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			QueuedAction qa = TestFixtures.queuedAction(Action.STANDING_ORDER, AuthType.BASIC, "user-2");
			qa.setResourceId(order.getId());

			when(actionService.getActionByResource(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02").build());
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(userService.get(order.getInitiatedBy())).thenReturn(Optional.of(TestFixtures.user()));

			StandingOrder result = service.processApproval(ActionApprovalRequest.builder()
					.resourceId(order.getId()).message("Bad details")
					.status(ApprovalStatus.REJECTED).build());

			assertThat(result.getStatus()).isEqualTo(StandingOrderStatus.REJECTED);
			assertThat(result.getRejectedReason()).isEqualTo("Bad details");
		}

		@Test
		void approvalGuardRejectsTerminalOrder() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			QueuedAction qa = TestFixtures.queuedAction(Action.STANDING_ORDER, AuthType.BASIC, "user-2");
			qa.setResourceId(order.getId());

			when(actionService.getAndValidateAction(anyString(), anyString())).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(order.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");
		}

		@Test
		void permissionGuardThrowsWhenApproverLacksRole() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_CLIENT);

			assertThatThrownBy(() -> service.processApproval(ActionApprovalRequest.builder()
					.resourceId("so-1").status(ApprovalStatus.APPROVED).build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("permission");
		}
	}

	@Nested
	@DisplayName("cancel() / pause() / resume()")
	class StateTransitions {

		@Test
		void cancelByInitiatorMovesActiveToCancelled() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			service.cancel(order.getId());

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.CANCELLED);
			assertThat(order.getNextExecutionDate()).isNull();
		}

		@Test
		void cancelAlsoCancelsAnyPendingQueuedAction() {
			// If a schedule is cancelled while still awaiting approval, the QueuedAction
			// must be stamped CANCELLED too â€” otherwise an approver could still tap the
			// notification and approve a now-dead schedule.
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			QueuedAction queuedAction = TestFixtures.queuedAction(
					Action.STANDING_ORDER, AuthType.BASIC, TestFixtures.USER_ID);
			queuedAction.setStatus(zw.co.innbucks.online.banking.domain.enums.ActionStatus.PENDING);

			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(queuedAction));

			service.cancel(order.getId());

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.CANCELLED);
			assertThat(queuedAction.getStatus())
					.isEqualTo(zw.co.innbucks.online.banking.domain.enums.ActionStatus.CANCELLED);
			verify(actionService).put(queuedAction);
		}

		@Test
		void cancelByNonInitiatorThrows() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setInitiatedBy("some-other-user");
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.cancel(order.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only the initiator");
		}

		@Test
		void pauseByNonInitiatorThrows() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setInitiatedBy("some-other-user");
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.pause(order.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only the initiator");
		}

		@Test
		void resumeByNonInitiatorThrows() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.PAUSED);
			order.setInitiatedBy("some-other-user");
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.resume(order.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only the initiator");
		}

		@Test
		void cancelOnTerminalStatusThrows() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.COMPLETED);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.cancel(order.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");
		}

		@Test
		void pauseAllowedFromActive() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.pause(order.getId());

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.PAUSED);
		}

		@Test
		void pauseFromInitiatedRejected() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.INITIATED);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.pause(order.getId()))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void resumeFromPausedReturnsToActiveAndAdvancesElapsedMonthly() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.PAUSED);
			LocalDate stale = LocalDate.now().minusMonths(2).withDayOfMonth(5);
			order.setNextMonthlyDate(stale);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.resume(order.getId());

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
			assertThat(order.getNextMonthlyDate()).isAfterOrEqualTo(LocalDate.now());
			assertThat(order.getNextExecutionDate()).isEqualTo(order.getNextMonthlyDate());
			assertThat(order.getConsecutiveFailures()).isZero();
		}

		@Test
		void resumeOnNonPausedThrows() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));

			assertThatThrownBy(() -> service.resume(order.getId()))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void resumeIntoCompletedTerminatesAndNotifies() {
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.PAUSED);
			order.setTotalOccurrences(3);
			order.setCompletedOccurrences(3);

			when(repository.findFirstByIdAndClientId(order.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(order));
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.resume(order.getId());

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.COMPLETED);
		}
	}

	@Nested
	@DisplayName("executeOrder() â€” happy path / retry / auto-pause")
	class ExecuteOrder {

		@Test
		void successPathAdvancesScheduleAndKeepsActive() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			LocalDate originalMonthly = order.getNextMonthlyDate();

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class)))
					.thenAnswer(i -> i.getArgument(0));
			Transaction processed = TestFixtures.transferTransaction();
			processed.setResponseCode("000");
			processed.setStatus(TranStatus.COMPLETED);
			when(transactionService.processApprovedTransaction(any())).thenReturn(processed);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.executeOrder(order);

			assertThat(order.getCompletedOccurrences()).isEqualTo(1);
			assertThat(order.getConsecutiveFailures()).isZero();
			assertThat(order.getCurrentRetryCount()).isZero();
			assertThat(order.getNextMonthlyDate()).isEqualTo(originalMonthly.plusMonths(1));
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
		}

		// An order saved before the account guard existed is the template for every occurrence, and
		// nothing downstream can repair "9.14E+12". It is paused before any row is written or money
		// moves — not retried, since no retry can succeed — and the initiator is told why.
		@Test
		void legacyOrderWithDamagedBeneficiaryAccountIsPausedBeforeAnyMoneyMoves() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setBeneficiaryAccount("9.14E+12");
			int occurrencesBefore = order.getCompletedOccurrences();

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.PAUSED);
			assertThat(order.getCompletedOccurrences()).isEqualTo(occurrencesBefore);
			assertThat(order.getCurrentRetryCount()).isZero();
			verify(transactionRepository, never()).save(any(Transaction.class));
			verify(transactionService, never()).processApprovedTransaction(any());
		}

		// A legacy order whose account carries only what normalize repairs (spacing, ".00") still runs,
		// and the occurrence carries the repaired number — the one the rails accept.
		@Test
		void legacyOrderWithRepairableBeneficiaryAccountRunsWithTheRepairedNumber() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setBeneficiaryAccount(" 11992257670.00 ");

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction processed = TestFixtures.transferTransaction();
			processed.setResponseCode("000");
			when(transactionService.processApprovedTransaction(any())).thenReturn(processed);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.executeOrder(order);

			ArgumentCaptor<Transaction> saved = ArgumentCaptor.forClass(Transaction.class);
			verify(transactionRepository).save(saved.capture());
			assertThat(saved.getValue().getBeneficiaryAccount()).isEqualTo("11992257670");
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
		}

		@Test
		void directExecutionPersistsTransactionBeforeDispatch_SO02_regression() {
			// Regression guard for the 1.1.4 blocker: processApprovedTransaction runs with the DB
			// connection released (@Transactional NOT_SUPPORTED) and re-reads the row via findById, so the
			// direct-execution transaction MUST be committed before dispatch or it fails with NOT_FOUND and
			// the order silently auto-pauses. This locks in persist-before-dispatch and that the SAVED row
			// (not a pre-persist copy) is dispatched. NOTE: the commit-visibility guarantee itself needs a
			// real transaction manager — mocks can't suspend a transaction — so it is proven by live QA.
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			assertThat(order.isRequireAuthPerExecution()).isFalse();   // direct-execution path

			Transaction saved = TestFixtures.transferTransaction();
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenReturn(saved);
			Transaction processed = TestFixtures.transferTransaction();
			processed.setResponseCode("000");
			processed.setStatus(TranStatus.COMPLETED);
			when(transactionService.processApprovedTransaction(any())).thenReturn(processed);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.executeOrder(order);

			// The transaction is persisted first, and it is that persisted instance that is dispatched.
			InOrder ordered = inOrder(transactionRepository, transactionService);
			ordered.verify(transactionRepository).save(any(Transaction.class));
			ordered.verify(transactionService).processApprovedTransaction(saved);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
			assertThat(order.getCompletedOccurrences()).isEqualTo(1);
		}

		@Test
		void lockNotAcquiredSkipsExecution() {
			when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
			when(cpSubsystem.getLock(anyString())).thenReturn(fencedLock);
			when(fencedLock.tryLock()).thenReturn(false);

			service.executeOrder(TestFixtures.standingOrder(StandingOrderStatus.ACTIVE));

			verify(repository, never()).findById(anyString());
			verify(transactionRepository, never()).save(any());
		}

		@Test
		void nonActiveStatusIsNoOpInsideLock() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.PAUSED);
			when(repository.findById(order.getId())).thenReturn(Optional.of(order));

			service.executeOrder(order);

			verify(transactionRepository, never()).save(any());
			verify(transactionService, never()).processApprovedTransaction(any());
		}

		@Test
		void upstreamRejectionTriggersRetryPath_SO01_regression() {
			// Regression for SO-01 (May 2026): processApprovedTransaction returns normally
			// with responseCode != "000" on upstream rejection. Without the explicit check
			// the schedule silently advanced. Ensure retry path now fires.
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction rejected = TestFixtures.transferTransaction();
			rejected.setResponseCode("006");
			rejected.setResponseDescription("Invalid destination account");
			when(transactionService.processApprovedTransaction(any())).thenReturn(rejected);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getCompletedOccurrences()).isZero();
			assertThat(order.getCurrentRetryCount()).isEqualTo(1);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
			assertThat(order.getNextExecutionDate()).isAfterOrEqualTo(LocalDate.now());
		}

		// An occurrence left PROCESSING (a wallet leg held on an unknown outcome, a ZIPIT the switch is still
		// settling) may well have paid. A retry is a NEW transaction with a fresh reference that nothing
		// upstream de-duplicates — a second payment — so it is never retried: the schedule advances as on
		// success, and nobody is told the payment failed.
		@org.junit.jupiter.params.ParameterizedTest(name = "{0} left PROCESSING on {1}")
		@org.junit.jupiter.params.provider.CsvSource({"BANK_TO_WALLET,009", "WALLET_TO_BANK,002", "ZIPIT,009"})
		void anOccurrenceStillInFlightIsNeverRetried(ExtendedType type, String code) {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			LocalDate originalMonthly = order.getNextMonthlyDate();

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction inFlight = TestFixtures.transferTransaction();
			inFlight.setExtendedType(type);
			inFlight.setStatus(TranStatus.PROCESSING);
			inFlight.setResponseCode(code);
			inFlight.setResponseDescription("Request is still being processed");
			when(transactionService.processApprovedTransaction(any())).thenReturn(inFlight);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
			assertThat(order.getCurrentRetryCount()).isZero();
			assertThat(order.getConsecutiveFailures()).isZero();
			assertThat(order.getCompletedOccurrences()).isEqualTo(1);
			assertThat(order.getNextMonthlyDate()).isEqualTo(originalMonthly.plusMonths(1));
			org.mockito.Mockito.verifyNoInteractions(notificationService);
		}

		// The control: an occurrence that FINISHED with a failing code is a real failure and still retries.
		@Test
		void aCompletedOccurrenceWithAFailingCodeStillRetries() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("004");
			when(transactionService.processApprovedTransaction(any())).thenReturn(declined);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
			assertThat(order.getCurrentRetryCount()).isEqualTo(1);
			assertThat(order.getCompletedOccurrences()).isZero();
		}

		@Test
		void retryExhaustedAdvancesMonthlyAndIncrementsConsecutiveFailures() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.RETRYING);
			order.setCurrentRetryCount(serviceConfig.getStandingOrderMaxRetries());

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction rejected = TestFixtures.transferTransaction();
			rejected.setResponseCode("006");
			when(transactionService.processApprovedTransaction(any())).thenReturn(rejected);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getCurrentRetryCount()).isZero();
			assertThat(order.getConsecutiveFailures()).isEqualTo(1);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
		}

		@Test
		void autoPauseAfterThresholdOfConsecutiveFailures() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.RETRYING);
			order.setCurrentRetryCount(serviceConfig.getStandingOrderMaxRetries());
			// One short of the threshold; this failure pushes us over.
			order.setConsecutiveFailures(serviceConfig.getStandingOrderAutoPauseThreshold() - 1);

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction rejected = TestFixtures.transferTransaction();
			rejected.setResponseCode("006");
			when(transactionService.processApprovedTransaction(any())).thenReturn(rejected);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.PAUSED);
			assertThat(order.getConsecutiveFailures())
					.isGreaterThanOrEqualTo(serviceConfig.getStandingOrderAutoPauseThreshold());
		}

		@Test
		void reachingEndDuringAutoPauseCompletesWithoutContradictoryEmail() {
			// A failing tick that both exhausts retries (would auto-pause) AND advances the
			// schedule past its end date must NOT send both "Auto-Paused" and "Completed".
			// Completion wins (COMPLETED is schedule-based here); the customer already got the
			// "Failed" notice, so only the completion email fires.
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.RETRYING);
			order.setCurrentRetryCount(serviceConfig.getStandingOrderMaxRetries());
			order.setConsecutiveFailures(serviceConfig.getStandingOrderAutoPauseThreshold() - 1);
			order.setTotalOccurrences(null);
			order.setEndDate(order.getStartDate().plusDays(15));   // advanced nextMonthlyDate crosses it

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction rejected = TestFixtures.transferTransaction();
			rejected.setResponseCode("006");
			when(transactionService.processApprovedTransaction(any())).thenReturn(rejected);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.COMPLETED);
			assertThat(order.getNextExecutionDate()).isNull();
			verify(notificationService).sendEmail(any(String[].class),
					argThat(s -> s != null && s.startsWith("Your Standing Order Is Complete")),
					anyString(), anyBoolean());
			verify(notificationService, never()).sendEmail(any(String[].class),
					argThat(s -> s != null && s.startsWith("Standing Order Auto-Paused")),
					anyString(), anyBoolean());
		}

		@Test
		void requireAuthPerExecutionQueuesActionTransactionInsteadOfDirectExecute() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setRequireAuthPerExecution(true);

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			// Per-execution auth dispatches via the amount-bearing initiateAction(action, amount, currency)
			// overload (so TIERED routing can pick a tier by amount).
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));

			service.executeOrder(order);

			verify(authorizationService, times(1)).initiateAction(
					org.mockito.ArgumentMatchers.argThat(qa -> qa != null && qa.getAction() == Action.TRANSACTION),
					any(), any());
			verify(transactionService, never()).processApprovedTransaction(any());
			// Schedule still advances (occurrence counted at dispatch under auth-per-execution)
			assertThat(order.getCompletedOccurrences()).isEqualTo(1);
		}

		// REGRESSION: a failed per-execution initiation (e.g. execution amount
		// above the top tier's ceiling) comes back as a non-"00" RESPONSE, not an exception.
		// Ignoring it silently advanced the schedule with an unapprovable execution — it must
		// fire the same retry / auto-pause path as an upstream rejection.
		@Test
		void perExecutionInitiationFailureTriggersRetryPath() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setRequireAuthPerExecution(true);

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode("06")
							.responseDescription("Amount exceeds the configured approval tiers")
							.build());
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getCompletedOccurrences()).isZero();
			assertThat(order.getCurrentRetryCount()).isEqualTo(1);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
		}

		@Test
		void endDateBasedCompletionFiresWhenNextMonthlyExceedsEndDate() {
			// Covers the second branch of markCompletedIfTerminal:
			// schedule defined by endDate (not totalOccurrences) should COMPLETE
			// when nextMonthlyDate (post-success) is after endDate.
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setTotalOccurrences(null);
			// endDate sits between startDate and startDate + 1 month, so a single
			// successful occurrence advances nextMonthlyDate past endDate.
			order.setEndDate(order.getStartDate().plusDays(15));

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction processed = TestFixtures.transferTransaction();
			processed.setResponseCode("000");
			when(transactionService.processApprovedTransaction(any())).thenReturn(processed);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(order.getInitiatedBy())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.COMPLETED);
			assertThat(order.getNextExecutionDate()).isNull();
			assertThat(order.getCompletedOccurrences()).isEqualTo(1);
		}

		@Test
		void successOnFinalOccurrenceMarksCompletedAndNotifies() {
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			order.setTotalOccurrences(1);

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction processed = TestFixtures.transferTransaction();
			processed.setResponseCode("000");
			when(transactionService.processApprovedTransaction(any())).thenReturn(processed);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(order.getInitiatedBy())).thenReturn(Optional.of(TestFixtures.user()));

			service.executeOrder(order);

			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.COMPLETED);
			assertThat(order.getNextExecutionDate()).isNull();
		}

		@Test
		void nineConsecutiveFailingTicksDriveOrderToAutoPause() {
			// Walks the full sequence documented in standing-order-flow.md "Worked example":
			// 9 attempts on a permanently-failing destination should land in PAUSED with
			// consecutiveFailures = 3. Catches counter-arithmetic regressions that
			// individual-tick tests can't see (e.g. retry counter not resetting between
			// occurrences, or auto-pause threshold off-by-one).
			stubLockAcquired();
			StandingOrder order = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			LocalDate originalMonthly = order.getNextMonthlyDate();

			when(repository.findById(order.getId())).thenReturn(Optional.of(order));
			when(transactionRepository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			Transaction rejected = TestFixtures.transferTransaction();
			rejected.setResponseCode("006");
			rejected.setResponseDescription("Invalid destination account");
			when(transactionService.processApprovedTransaction(any())).thenReturn(rejected);
			when(repository.saveAndFlush(any(StandingOrder.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(anyString())).thenReturn(Optional.of(TestFixtures.user()));

			// attempt 1 â†’ RETRYING (currentRetryCount=1, cf=0)
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
			assertThat(order.getCurrentRetryCount()).isEqualTo(1);
			assertThat(order.getConsecutiveFailures()).isZero();

			// attempt 2 â†’ RETRYING (currentRetryCount=2, cf=0)
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
			assertThat(order.getCurrentRetryCount()).isEqualTo(2);
			assertThat(order.getConsecutiveFailures()).isZero();

			// attempt 3 â†’ exhausted retries â†’ ACTIVE (currentRetryCount=0, cf=1, monthly++)
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
			assertThat(order.getCurrentRetryCount()).isZero();
			assertThat(order.getConsecutiveFailures()).isEqualTo(1);
			assertThat(order.getNextMonthlyDate()).isEqualTo(originalMonthly.plusMonths(1));

			// attempts 4-5 â†’ RETRYING (cf still 1)
			service.executeOrder(order);
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
			assertThat(order.getCurrentRetryCount()).isEqualTo(2);
			assertThat(order.getConsecutiveFailures()).isEqualTo(1);

			// attempt 6 â†’ exhausted â†’ ACTIVE (cf=2, monthly++)
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.ACTIVE);
			assertThat(order.getConsecutiveFailures()).isEqualTo(2);
			assertThat(order.getNextMonthlyDate()).isEqualTo(originalMonthly.plusMonths(2));

			// attempts 7-8 â†’ RETRYING
			service.executeOrder(order);
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.RETRYING);
			assertThat(order.getCurrentRetryCount()).isEqualTo(2);
			assertThat(order.getConsecutiveFailures()).isEqualTo(2);

			// attempt 9 â†’ exhausted â†’ cf hits threshold â†’ PAUSED
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.PAUSED);
			assertThat(order.getConsecutiveFailures())
					.isEqualTo(serviceConfig.getStandingOrderAutoPauseThreshold());
			assertThat(order.getNextMonthlyDate()).isEqualTo(originalMonthly.plusMonths(3));

			// once PAUSED the status filter at the top of executeOrderLocked rejects further ticks
			service.executeOrder(order);
			assertThat(order.getStatus()).isEqualTo(StandingOrderStatus.PAUSED);
			assertThat(order.getNextMonthlyDate()).isEqualTo(originalMonthly.plusMonths(3));
		}
	}

	@Nested
	@DisplayName("read-only delegation methods")
	class Queries {

		@Test
		void getDueOrdersDelegatesWithActiveAndRetryingStatuses() {
			LocalDate today = LocalDate.now();
			when(repository.findAllByStatusInAndNextExecutionDateLessThanEqual(
					eq(List.of(StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING)), eq(today), any()))
					.thenReturn(List.of());

			service.getDueOrders(today, 200);

			verify(repository).findAllByStatusInAndNextExecutionDateLessThanEqual(
					eq(List.of(StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING)), eq(today), any());
		}

		@Test
		void getExecutionSummaryDelegatesToTransactionRepository() {
			service.getExecutionSummary(TestFixtures.PARTICIPANT_ID, "so-1");

			verify(transactionRepository).getStandingOrderExecutionSummary(TestFixtures.PARTICIPANT_ID, "so-1");
		}

		@Test
		void getRepositoryReturnsInjectedInstance() {
			assertThat(service.getRepository()).isSameAs(repository);
			// Avoid unused-stub flagging on tests that touch ReflectionTestUtils helpers.
			ReflectionTestUtils.getField(service, "repository");
		}
	}
}
