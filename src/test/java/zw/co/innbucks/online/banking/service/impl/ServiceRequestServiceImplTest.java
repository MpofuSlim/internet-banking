package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.repository.ServiceRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import zw.co.innbucks.online.banking.domain.model.Participant;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Characterization tests for the service-request approval flow — written BEFORE the
 * ApprovalDelegator extraction so the refactor has a behavioural net. They lock in the
 * current contract: soft error responses (synthetic entities carrying response codes),
 * the 00/01/02 decision tails, and the rejection-returns-synthetic-entity quirk.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ServiceRequestServiceImplTest {

	@Mock private ServiceRequestRepository repository;
	@Mock private ServiceConfig serviceConfig;
	@Mock private UserService userService;
	@Mock private ActionService actionService;
	@Mock private ClientAccountService accountService;
	@Mock private ParticipantService participantService;
	@Mock private NotificationService notificationService;
	@Mock private AuthorizationService authorizationService;
	@Mock private FileExportService fileExportService;
	@Mock private ClientFeatureService clientFeatureService;

	@Mock private AuditEventPublisher auditEventPublisher;
	@Mock private SystemSettingService systemSettingService;

	private ServiceRequestServiceImpl service;

	@BeforeEach
	void setUp() {
		// real delegator on purpose — the characterization stays end-to-end through the flow
		service = new ServiceRequestServiceImpl(repository, serviceConfig, userService, actionService,
				accountService, participantService, clientFeatureService, notificationService, authorizationService,
				fileExportService, new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				auditEventPublisher, systemSettingService);
		// Service requests are on for this client unless a test says otherwise — a bare mock would
		// return false and trip the feature gate before any behaviour under test runs.
		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.SERVICE_REQUESTS), any(Participant.class)))
				.thenReturn(true);
	}

	private ServiceRequest serviceRequest(TranStatus status) {
		ServiceRequest sr = ServiceRequest.builder()
				.clientId(TestFixtures.PARTICIPANT_ID)
				.status(status)
				.amount(BigDecimal.TEN)
				.currency(Currency.USD)
				.reference("SR-REF")
				.initiatedBy(TestFixtures.USER_ID)
				.initiatorName("John Smith")
				.approvedBy(new ArrayList<>())
				.rejectedBy(new ArrayList<>())
				.build();
		sr.setId("sr-1");
		return sr;
	}

	private QueuedAction action(ServiceRequest sr) {
		QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST, AuthType.BASIC, "user-2");
		qa.setResourceId(sr.getId());
		return qa;
	}

	@Nested
	@DisplayName("initiate() — cash instruction account gate")
	class InitiateGate {

		private ServiceRequest cashInstruction() {
			return ServiceRequest.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.type(RequestType.CASH_INSTRUCTION)
					.sourceAccount("src")
					.feeAccount("fee")
					.amount(BigDecimal.TEN)
					.build();
		}

		@Test
		void ineligibleSourceAccountIsRefused() {
			// eligibility itself (custodial / USD widening) is pinned in ClientAccountServiceImplTest;
			// here we pin that the gate refuses BEFORE anything is persisted or queued
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));
			ClientAccount source = TestFixtures.clientAccount("1000000001", Currency.USD);
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(source));
			when(accountService.isCashRequestEligible(source)).thenReturn(false);

			ActionResponseDto response = service.initiate(cashInstruction());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("not available for the selected account");
			verify(repository, never()).saveAndFlush(any(ServiceRequest.class));
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void eligibleSourceAccountProceedsToApprovalQueue() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));
			ClientAccount source = TestFixtures.clientAccount("1000000001", Currency.USD);
			ClientAccount fee = TestFixtures.clientAccount("1000000002", Currency.USD);
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(source));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fee));
			when(accountService.isCashRequestEligible(source)).thenReturn(true);
			var saved = new AtomicReference<ServiceRequest>();
			when(repository.saveAndFlush(any(ServiceRequest.class))).thenAnswer(i -> {
				ServiceRequest e = i.getArgument(0);
				if (e.getId() == null) e.setId("sr-new");
				saved.set(e);
				return e;
			});
			// put() re-reads by id before saving (AbstractJpaCrudService.put)
			when(repository.findById("sr-new")).thenAnswer(i -> Optional.ofNullable(saved.get()));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)).thenReturn(List.of());

			ActionResponseDto response = service.initiate(cashInstruction());

			assertThat(response.getResponseCode()).isEqualTo("00");
			assertThat(response.getResourceId()).isEqualTo("sr-new");
			assertThat(saved.get().getStatus()).isEqualTo(TranStatus.INITIATED);
		}
	}

	@Nested
	@DisplayName("processApproval()")
	class ProcessApproval {

		@Test
		void fullApprovalCompletesRequest() {
			ServiceRequest sr = serviceRequest(TranStatus.INITIATED);
			QueuedAction qa = action(sr);

			when(actionService.get(qa.getId())).thenReturn(Optional.of(qa));
			when(repository.findById(sr.getId())).thenReturn(Optional.of(sr));
			when(repository.saveAndFlush(any(ServiceRequest.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(systemSettingService.getRecipients(RecipientList.SERVICE_REQUEST_NOTIFICATION))
					.thenReturn(NotificationRecipients.NONE);
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.empty());
			when(fileExportService.generateServiceRequestConfirmation(anyString(), anyString()))
					.thenReturn(new ByteArrayInputStream(new byte[0]));

			ServiceRequest result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(sr.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(result.getApprovedBy()).isNotEmpty();
		}

		@Test
		void partialApprovalParksRequestPartiallyApproved() {
			ServiceRequest sr = serviceRequest(TranStatus.INITIATED);
			QueuedAction qa = action(sr);

			when(actionService.get(qa.getId())).thenReturn(Optional.of(qa));
			when(repository.findById(sr.getId())).thenReturn(Optional.of(sr));
			when(repository.saveAndFlush(any(ServiceRequest.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01").build());

			ServiceRequest result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(sr.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(result.getStatus()).isEqualTo(TranStatus.PARTIALLY_APPROVED);
			assertThat(result.getResponseCode()).isEqualTo("01");
			assertThat(result.getResponseDescription()).contains("partially approved");
		}

		@Test
		void rejectionPersistsRejectedStateAndEmailsInitiator() {
			ServiceRequest sr = serviceRequest(TranStatus.INITIATED);
			QueuedAction qa = action(sr);

			when(actionService.getActionByResource(sr.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(repository.findById(sr.getId())).thenReturn(Optional.of(sr));
			when(repository.saveAndFlush(any(ServiceRequest.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02")
							.responseDescription("rejected").build());
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.of(TestFixtures.user()));

			ServiceRequest result = service.processApproval(ActionApprovalRequest.builder()
					.resourceId(sr.getId()).message("Wrong details")
					.status(ApprovalStatus.REJECTED).build());

			// the PERSISTED entity carries the rejection; the method returns a synthetic
			// entity echoing the auth response (current contract — locked in on purpose)
			assertThat(sr.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(sr.getRejectedReason()).isEqualTo("Wrong details");
			assertThat(sr.getRejectedBy()).isNotEmpty();
			assertThat(result.getResponseCode()).isEqualTo("02");
			verify(notificationService).sendEmail(any(String[].class), anyString(), anyString(),
					org.mockito.ArgumentMatchers.eq(true));
		}

		@Test
		void batchEntryRejectionRejectsOnlyTheChildAndStaysQuiet() {
			// Per-instruction rejection inside a Batch Cash Requests upload: resourceId = parent batchId,
			// resourceEntryId = the child instruction. The hook loads the child via the batch-scoped
			// lookup, marks ONLY it REJECTED, and sends NO per-child email — the batch-level outcome
			// notifies the initiator (mirrors batch-payment entry rejection).
			ServiceRequest child = serviceRequest(TranStatus.INITIATED);
			child.setBatchId("batch-1");
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, AuthType.BASIC, "approver-2");
			qa.setResourceId("batch-1");

			when(actionService.getActionByResource("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndBatchIdAndClientId(child.getId(), "batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(child));
			// put() re-reads by id before saving (AbstractJpaCrudService.put)
			when(repository.findById(child.getId())).thenReturn(Optional.of(child));
			when(repository.saveAndFlush(any(ServiceRequest.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02")
							.responseDescription("rejected").build());
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.of(TestFixtures.user()));

			service.processApproval(ActionApprovalRequest.builder()
					.resourceId("batch-1").resourceEntryId(child.getId()).message("Bad amount")
					.status(ApprovalStatus.REJECTED).build());

			assertThat(child.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(child.getRejectedReason()).isEqualTo("Bad amount");
			// batch-entry rejection stays quiet — no per-child email even though the initiator has one
			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(),
					org.mockito.ArgumentMatchers.eq(true));
		}

		@Test
		void missingActionReturnsNotFoundResponse() {
			when(actionService.get("missing")).thenReturn(Optional.empty());

			ServiceRequest result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("missing").resourceId("sr-1")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(result.getResponseCode()).isEqualTo("04");
			verify(authorizationService, never()).authorizeAction(any(), any());
		}

		@Test
		void ineligibleStatusReturnsInvalidRequestResponse() {
			ServiceRequest sr = serviceRequest(TranStatus.COMPLETED);
			QueuedAction qa = action(sr);

			when(actionService.get(qa.getId())).thenReturn(Optional.of(qa));
			when(repository.findById(sr.getId())).thenReturn(Optional.of(sr));

			ServiceRequest result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(sr.getId())
					.status(ApprovalStatus.APPROVED).build());

			assertThat(result.getResponseCode()).isEqualTo("06");
			verify(authorizationService, never()).authorizeAction(any(), any());
		}
	}
}
