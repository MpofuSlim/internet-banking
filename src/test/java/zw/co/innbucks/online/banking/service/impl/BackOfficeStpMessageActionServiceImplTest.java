package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageActionRequestDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageRepairRequestDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionStatus;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.StpMessageActionRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("BackOfficeStpMessageActionServiceImpl - STP maker-checker actions")
class BackOfficeStpMessageActionServiceImplTest {

	private static final String MESSAGE_ID = "swift-1";
	private static final String REQUEST_ID = "request-1";
	private static final String MAKER_ID   = "maker-user-id";
	private static final String CHECKER_ID = "checker-user-id";

	@Mock private StpMessageActionRequestRepository repository;
	@Mock private TrustlinkClient                   trustlinkClient;
	@Mock private ActionService                     actionService;
	@Mock private AuthorizationService              authorizationService;
	@Mock private AuditEventPublisher               auditEventPublisher;
	@Mock private NotificationService               notificationService;
	@Mock private UserService                       userService;
	@Mock private ServiceConfig                     serviceConfig;
	@Mock private SystemSettingService              systemSettingService;

	@Captor private ArgumentCaptor<QueuedAction>                 queuedActionCaptor;
	@Captor private ArgumentCaptor<AuditEvent>                   auditEventCaptor;
	@Captor private ArgumentCaptor<SwiftMessageActionRequestDto> upstreamPayloadCaptor;

	private BackOfficeStpMessageActionServiceImpl service;

	@BeforeEach
	void setUp() {

		// A REAL delegator over mocked collaborators, so processApproval exercises the actual
		// hook dispatch (including the central approval audit) rather than a mocked skeleton.
		var approvalDelegator = new ApprovalDelegator(actionService, authorizationService, auditEventPublisher);
		service = new BackOfficeStpMessageActionServiceImpl(repository, trustlinkClient, actionService,
				authorizationService, approvalDelegator, auditEventPublisher, notificationService,
				userService, serviceConfig, systemSettingService, new ObjectMapper());

		// The crud base's put() re-reads by id before merging, so findById must hand back whatever
		// was last saved - a stand-in for the row the database would hold.
		final StpMessageActionRequest[] lastSaved = new StpMessageActionRequest[1];
		lenient().when(repository.saveAndFlush(any(StpMessageActionRequest.class))).thenAnswer(inv -> {
			StpMessageActionRequest entity = inv.getArgument(0);
			if (entity.getId() == null) {
				entity.setId(REQUEST_ID);
			}
			lastSaved[0] = entity;
			return entity;
		});
		lenient().when(repository.findById(REQUEST_ID))
				.thenAnswer(inv -> Optional.ofNullable(lastSaved[0]));
	}

	private SwiftMessageDetailDto outboundMessage(String status) {

		var dto = new SwiftMessageDetailDto();
		dto.setId(MESSAGE_ID);
		dto.setDirection("OUTBOUND");
		dto.setStatus(status);
		dto.setPaymentReference("INB123456789");
		dto.setAmount(new BigDecimal("150.00"));
		dto.setCurrency(Currency.USD);
		return dto;
	}

	/**
	 * An unaudited state change on a payment is invisible to the people whose job is to answer
	 * "who did this?" — and every one of these flows publishes several events, so a plain
	 * verify(publish(any())) proves nothing about WHICH one landed.
	 */
	private void assertAudited(AuditAction expected) {

		verify(auditEventPublisher, atLeastOnce()).publish(auditEventCaptor.capture());
		assertTrue(auditEventCaptor.getAllValues().stream().anyMatch(event -> expected == event.getAction()),
				() -> "expected an " + expected + " audit event, got "
						+ auditEventCaptor.getAllValues().stream().map(AuditEvent::getAction).toList());
	}

	private StpMessageActionRequest pendingRequest() {

		var request = StpMessageActionRequest.builder()
				.swiftMessageId(MESSAGE_ID)
				.actionType(StpMessageActionType.RESUBMIT)
				.status(StpMessageActionStatus.PENDING_AUTHORIZATION)
				.paymentReference("INB123456789")
				.amount(new BigDecimal("150.00"))
				.currency("USD")
				.createdBy(MAKER_ID)
				.reason("Confirmed rejected by TrustLink")
				.build();
		// id comes off AbstractEntity, which the builder does not reach
		request.setId(REQUEST_ID);
		return request;
	}

	@Nested
	@DisplayName("requestResubmit")
	class RequestResubmit {

		@BeforeEach
		void authenticateMaker() {
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
		}

		@Test
		@DisplayName("persists the request, queues the amount-aware action and notifies approvers")
		void raisesRequestAndQueuesAction() throws Exception {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outboundMessage("FAILED"));
			when(repository.findFirstBySwiftMessageIdAndStatus(MESSAGE_ID,
					StpMessageActionStatus.PENDING_AUTHORIZATION)).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			var approver = new User();
			approver.setEmail("approver@innbucks.co.zw");
			when(userService.getClientUsersByPermission(any(),
					eq(SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE))).thenReturn(List.of(approver));

			var response = service.requestResubmit(MESSAGE_ID, "Confirmed rejected by TrustLink");

			assertEquals(ResponseCodes.TRAN_PENDING_AUTHORIZATION, response.getResponseCode());

			verify(authorizationService).initiateAction(queuedActionCaptor.capture(),
					eq(new BigDecimal("150.00")), eq(Currency.USD));
			var queued = queuedActionCaptor.getValue();
			assertEquals(Action.STP_MESSAGE_RESUBMIT, queued.getAction());
			assertEquals(REQUEST_ID, queued.getResourceId());
			assertEquals(MAKER_ID, queued.getCreatedBy());

			verify(notificationService).sendEmail(any(String[].class), anyString(), anyString(), eq(true));

			verify(auditEventPublisher).publish(auditEventCaptor.capture());
			assertEquals(AuditAction.STP_MESSAGE_RESUBMIT_REQUESTED, auditEventCaptor.getValue().getAction());
		}

		@Test
		@DisplayName("scopes approver notification to the maker's department when segregation is on")
		void scopesNotificationToDepartment() throws Exception {

			var maker = MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
			maker.setGroupId("ops-team");

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outboundMessage("FAILED"));
			when(repository.findFirstBySwiftMessageIdAndStatus(any(), any())).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
			when(userService.getClientUsersByPermissionAndGroup(any(),
					eq(SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE), eq("ops-team"))).thenReturn(List.of());

			service.requestResubmit(MESSAGE_ID, "Reason");

			verify(userService).getClientUsersByPermissionAndGroup(any(),
					eq(SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE), eq("ops-team"));
			verify(userService, never()).getClientUsersByPermission(any(), any());
		}

		@Test
		@DisplayName("refuses a second request while one is pending on the same message")
		void refusesDuplicatePending() {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outboundMessage("FAILED"));
			when(repository.findFirstBySwiftMessageIdAndStatus(MESSAGE_ID,
					StpMessageActionStatus.PENDING_AUTHORIZATION)).thenReturn(Optional.of(pendingRequest()));

			assertThrows(ValidationException.class,
					() -> service.requestResubmit(MESSAGE_ID, "Reason"));
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		// The pre-check is check-then-insert, so two makers can both pass it. The partial unique
		// index (docs/db/stp-message-action-pending-unique.sql) is what makes the duplicate
		// impossible; the loser must land on the SAME refusal as someone who merely arrived second,
		// not on a raw database error.
		@Test
		@DisplayName("turns a lost insert race into the same 'already pending' refusal")
		void concurrentInsertLosesGracefully() {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outboundMessage("FAILED"));
			when(repository.findFirstBySwiftMessageIdAndStatus(any(), any())).thenReturn(Optional.empty());
			when(repository.saveAndFlush(any(StpMessageActionRequest.class)))
					.thenThrow(new DataIntegrityViolationException(
							"duplicate key value violates unique constraint "
									+ "\"stp_message_action_requests_pending_unique\""));

			var thrown = assertThrows(ValidationException.class,
					() -> service.requestResubmit(MESSAGE_ID, "Reason"));

			assertTrue(thrown.getMessage().contains("already a pending action"),
					"the loser must see the friendly refusal, not a constraint name");
			verify(authorizationService, never()).initiateAction(any(), any(), any());
			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(), any(Boolean.class));
		}

		@Test
		@DisplayName("refuses ineligible messages before anything is persisted")
		void refusesIneligibleMessage() {

			var inbound = outboundMessage("FAILED");
			inbound.setDirection("INBOUND");
			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inbound);

			assertThrows(ValidationException.class, () -> service.requestResubmit(MESSAGE_ID, "Reason"));
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("refuses a blank reason without calling trustlink")
		void refusesBlankReason() {

			assertThrows(ValidationException.class, () -> service.requestResubmit(MESSAGE_ID, "   "));
			verify(trustlinkClient, never()).getSwiftMessage(any());
		}

		@Test
		@DisplayName("marks the request rejected when the action cannot be queued")
		void marksRejectedWhenActionRefused() throws Exception {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outboundMessage("ERROR"));
			when(repository.findFirstBySwiftMessageIdAndStatus(any(), any())).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action").build());

			var response = service.requestResubmit(MESSAGE_ID, "Reason");

			assertEquals(ResponseCodes.FORBIDDEN, response.getResponseCode());
			var requestCaptor = ArgumentCaptor.forClass(StpMessageActionRequest.class);
			verify(repository, org.mockito.Mockito.atLeast(2)).saveAndFlush(requestCaptor.capture());
			assertEquals(StpMessageActionStatus.REJECTED, requestCaptor.getValue().getStatus());
			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(), eq(true));
		}
	}

	private SwiftMessageDetailDto inboundMessage(String status) {

		var dto = new SwiftMessageDetailDto();
		dto.setId(MESSAGE_ID);
		dto.setDirection("INBOUND");
		dto.setStatus(status);
		dto.setPaymentReference("INBOUND-REF-1");
		dto.setAmount(new BigDecimal("320.00"));
		dto.setCurrency(Currency.USD);
		dto.setBeneficiaryAccount("0000111222");
		dto.setBeneficiaryName("Old Name");
		dto.setPaymentNarration("Old narration");
		dto.setResponseCode("05");
		dto.setResponseDescription("Invalid account");
		return dto;
	}

	@Nested
	@DisplayName("requestRepair")
	class RequestRepair {

		@BeforeEach
		void authenticateMaker() {
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_REPAIR_INITIATE);
		}

		private void stubHappyPath(String status) {
			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage(status));
			when(repository.findFirstBySwiftMessageIdAndStatus(any(), any())).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
		}

		@Test
		@DisplayName("persists the whitelist-filtered proposal, queues the REPAIR action and notifies its approvers")
		void raisesRepairRequest() throws Exception {

			stubHappyPath("FAILED");
			var approver = new User();
			approver.setEmail("supervisor@innbucks.co.zw");
			when(userService.getClientUsersByPermission(any(),
					eq(SystemPermission.STP_MESSAGE_REPAIR_APPROVE))).thenReturn(List.of(approver));

			var response = service.requestRepair(MESSAGE_ID, "Sending bank typo'd the account",
					Map.of("beneficiaryAccount", "0000999888"));

			assertEquals(ResponseCodes.TRAN_PENDING_AUTHORIZATION, response.getResponseCode());

			verify(authorizationService).initiateAction(queuedActionCaptor.capture(),
					eq(new BigDecimal("320.00")), eq(Currency.USD));
			assertEquals(Action.STP_MESSAGE_REPAIR, queuedActionCaptor.getValue().getAction());

			var requestCaptor = ArgumentCaptor.forClass(StpMessageActionRequest.class);
			verify(repository, atLeastOnce()).saveAndFlush(requestCaptor.capture());
			var saved = requestCaptor.getAllValues().get(0);
			assertEquals(StpMessageActionType.REPAIR, saved.getActionType());
			assertEquals("{\"beneficiaryAccount\":\"0000999888\"}", saved.getProposedChanges());

			// The REPAIR approvers are told, not the resubmit ones — separate permission pairs.
			verify(userService).getClientUsersByPermission(any(),
					eq(SystemPermission.STP_MESSAGE_REPAIR_APPROVE));
			assertAudited(AuditAction.STP_MESSAGE_REPAIR_REQUESTED);
		}

		@Test
		@DisplayName("drops values equal to the message's current ones — only real edits reach the checker")
		void dropsNoOpChanges() throws Exception {

			stubHappyPath("FAILED");

			service.requestRepair(MESSAGE_ID, "Fix the name only", Map.of(
					"beneficiaryAccount", "0000111222",   // unchanged
					"beneficiaryName", "New Name",        // the real edit
					"paymentNarration", "Old narration"));// unchanged

			var requestCaptor = ArgumentCaptor.forClass(StpMessageActionRequest.class);
			verify(repository, atLeastOnce()).saveAndFlush(requestCaptor.capture());
			assertEquals("{\"beneficiaryName\":\"New Name\"}",
					requestCaptor.getAllValues().get(0).getProposedChanges());
		}

		@Test
		@DisplayName("refuses a proposal that changes nothing, pointing the maker at reprocess")
		void refusesAllUnchangedProposal() {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage("FAILED"));

			var thrown = assertThrows(ValidationException.class, () -> service.requestRepair(MESSAGE_ID,
					"Reason", Map.of("beneficiaryAccount", "0000111222")));

			assertTrue(thrown.getMessage().contains("reprocess"));
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("refuses any field outside the whitelist wholesale")
		void refusesUnknownField() {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage("FAILED"));

			var thrown = assertThrows(ValidationException.class, () -> service.requestRepair(MESSAGE_ID,
					"Reason", Map.of("amount", "999999.99")));

			assertTrue(thrown.getMessage().contains("amount"));
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("refuses a blank beneficiary account and an over-long narration")
		void refusesInvalidValues() {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage("FAILED"));

			assertThrows(ValidationException.class, () -> service.requestRepair(MESSAGE_ID,
					"Reason", Map.of("beneficiaryAccount", "   ")));
			assertThrows(ValidationException.class, () -> service.requestRepair(MESSAGE_ID,
					"Reason", Map.of("paymentNarration", "x".repeat(141))));
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("accepts an ERROR inbound — the ops procedure is the double-credit control")
		void acceptsErrorInbound() throws Exception {

			stubHappyPath("ERROR");

			var response = service.requestRepair(MESSAGE_ID, "Confirmed the credit did not post",
					Map.of("beneficiaryAccount", "0000999888"));

			assertEquals(ResponseCodes.TRAN_PENDING_AUTHORIZATION, response.getResponseCode());
		}

		@Test
		@DisplayName("refuses outbound and settled messages before anything is persisted")
		void refusesIneligibleMessages() {

			var outbound = inboundMessage("FAILED");
			outbound.setDirection("OUTBOUND");
			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outbound);
			assertThrows(ValidationException.class, () -> service.requestRepair(MESSAGE_ID,
					"Reason", Map.of("beneficiaryAccount", "1")));

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage("SETTLED"));
			assertThrows(ValidationException.class, () -> service.requestRepair(MESSAGE_ID,
					"Reason", Map.of("beneficiaryAccount", "1")));

			verify(repository, never()).saveAndFlush(any());
		}
	}

	@Nested
	@DisplayName("requestReprocess")
	class RequestReprocess {

		@BeforeEach
		void authenticateMaker() {
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.STP_MESSAGE_REPROCESS_INITIATE);
		}

		@Test
		@DisplayName("queues the REPROCESS action unchanged and notifies its approvers")
		void raisesReprocessRequest() throws Exception {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage("FAILED"));
			when(repository.findFirstBySwiftMessageIdAndStatus(any(), any())).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			var approver = new User();
			approver.setEmail("supervisor@innbucks.co.zw");
			when(userService.getClientUsersByPermission(any(),
					eq(SystemPermission.STP_MESSAGE_REPROCESS_APPROVE))).thenReturn(List.of(approver));

			var response = service.requestReprocess(MESSAGE_ID, "Core banking blip confirmed");

			assertEquals(ResponseCodes.TRAN_PENDING_AUTHORIZATION, response.getResponseCode());

			verify(authorizationService).initiateAction(queuedActionCaptor.capture(),
					eq(new BigDecimal("320.00")), eq(Currency.USD));
			assertEquals(Action.STP_MESSAGE_REPROCESS, queuedActionCaptor.getValue().getAction());

			var requestCaptor = ArgumentCaptor.forClass(StpMessageActionRequest.class);
			verify(repository, atLeastOnce()).saveAndFlush(requestCaptor.capture());
			var saved = requestCaptor.getAllValues().get(0);
			assertEquals(StpMessageActionType.REPROCESS, saved.getActionType());
			assertEquals(null, saved.getProposedChanges(), "reprocess never carries a proposal");

			verify(userService).getClientUsersByPermission(any(),
					eq(SystemPermission.STP_MESSAGE_REPROCESS_APPROVE));
			assertAudited(AuditAction.STP_MESSAGE_REPROCESS_REQUESTED);
		}

		@Test
		@DisplayName("refuses ineligible messages — reprocess is a failed-inbound-only lane")
		void refusesIneligibleMessages() {

			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(inboundMessage("PENDING"));
			assertThrows(ValidationException.class, () -> service.requestReprocess(MESSAGE_ID, "Reason"));

			var outbound = inboundMessage("FAILED");
			outbound.setDirection("OUTBOUND");
			when(trustlinkClient.getSwiftMessage(MESSAGE_ID)).thenReturn(outbound);
			assertThrows(ValidationException.class, () -> service.requestReprocess(MESSAGE_ID, "Reason"));

			verify(repository, never()).saveAndFlush(any());
		}
	}

	@Nested
	@DisplayName("processApproval hooks")
	class ProcessApproval {

		private QueuedAction queuedAction() {

			return QueuedAction.builder()
					.action(Action.STP_MESSAGE_RESUBMIT)
					.status(ActionStatus.PENDING)
					.resourceId(REQUEST_ID)
					.clientId(TestFixtures.PARTICIPANT_ID)
					.createdBy(MAKER_ID)
					.build();
		}

		private ActionApprovalRequest approvalRequest() {

			return ActionApprovalRequest.builder()
					.actionId("action-1")
					.reference("token-ref")
					.token("123456")
					.status(ApprovalStatus.APPROVED)
					.build();
		}

		@BeforeEach
		void authenticateChecker() {

			MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID,
					SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE);
			lenient().when(actionService.getAndValidateAction("action-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(queuedAction());
			lenient().when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(pendingRequest()));
			var maker = new User();
			maker.setFirstName("Fari");
			maker.setLastName("Teller");
			maker.setEmail("maker@innbucks.co.zw");
			lenient().when(userService.get(MAKER_ID)).thenReturn(Optional.of(maker));
		}

		@Test
		@DisplayName("approval calls trustlink with maker/checker and completes the request")
		void approvalCompletesRequest() {

			when(authorizationService.authorizeAction(any(), any())).thenReturn(
					ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			var updated = new SwiftMessageDetailDto();
			updated.setPaymentReference("INB123456789R1");
			when(trustlinkClient.resubmitSwiftMessage(eq(MESSAGE_ID), any())).thenReturn(updated);

			var result = service.processApproval(approvalRequest());

			assertEquals(StpMessageActionStatus.COMPLETED, result.getStatus());
			verify(trustlinkClient).resubmitSwiftMessage(eq(MESSAGE_ID), upstreamPayloadCaptor.capture());
			assertEquals("Fari Teller", upstreamPayloadCaptor.getValue().getMaker());
			assertEquals("Confirmed rejected by TrustLink", upstreamPayloadCaptor.getValue().getReason());
			assertAudited(AuditAction.STP_MESSAGE_RESUBMIT_COMPLETED);
		}

		// The decision is committed before the hook runs: a trustlink failure must surface as a
		// FAILED request, never as an exception that could disturb the recorded approval.
		@Test
		@DisplayName("an upstream failure marks the request FAILED and never throws")
		void upstreamFailureMarksFailed() {

			when(authorizationService.authorizeAction(any(), any())).thenReturn(
					ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			when(trustlinkClient.resubmitSwiftMessage(eq(MESSAGE_ID), any()))
					.thenThrow(new RuntimeException("connection refused"));

			var result = assertDoesNotThrow(() -> service.processApproval(approvalRequest()));

			assertEquals(StpMessageActionStatus.FAILED, result.getStatus());
			assertTrue(result.getFailureMessage() != null && !result.getFailureMessage().isBlank());
			assertAudited(AuditAction.STP_MESSAGE_RESUBMIT_FAILED);

			// The other half of the contract: the checker's vote was CONSUMED, not rewound. If an
			// upstream outage silently returned the action to the queue, the same approval could be
			// spent twice on one payment.
			verify(authorizationService).authorizeAction(any(), any());
			assertAudited(AuditAction.STP_MESSAGE_RESUBMIT_APPROVED);
		}

		@Test
		@DisplayName("rejection records the reason and emails the maker")
		void rejectionNotifiesMaker() {

			when(actionService.getActionByResource(REQUEST_ID, TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(queuedAction()));
			when(authorizationService.authorizeAction(any(), any())).thenReturn(
					ActionResponseDto.builder().responseCode(ResponseCodes.REJECTED).build());

			var request = ActionApprovalRequest.builder()
					.resourceId(REQUEST_ID)
					.message("Wrong message — the original settled")
					.status(ApprovalStatus.REJECTED)
					.build();

			var result = service.processApproval(request);

			assertEquals(StpMessageActionStatus.REJECTED, result.getStatus());
			assertEquals("Wrong message — the original settled", result.getFailureMessage());
			verify(notificationService).sendEmail(any(String[].class), anyString(), anyString(), eq(true));
			verify(trustlinkClient, never()).resubmitSwiftMessage(any(), any());
		}

		private StpMessageActionRequest pendingRepairRequest(String proposedChanges) {

			var request = pendingRequest();
			request.setActionType(StpMessageActionType.REPAIR);
			request.setProposedChanges(proposedChanges);
			return request;
		}

		@Test
		@DisplayName("an approved REPAIR sends the stored proposal to trustlink's repair endpoint")
		void repairApprovalCallsRepairEndpoint() {

			when(repository.findById(REQUEST_ID)).thenReturn(
					Optional.of(pendingRepairRequest("{\"beneficiaryAccount\":\"0000999888\"}")));
			when(authorizationService.authorizeAction(any(), any())).thenReturn(
					ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			when(trustlinkClient.repairSwiftMessage(eq(MESSAGE_ID), any()))
					.thenReturn(new SwiftMessageDetailDto());

			var result = service.processApproval(approvalRequest());

			assertEquals(StpMessageActionStatus.COMPLETED, result.getStatus());
			var payloadCaptor = ArgumentCaptor.forClass(SwiftMessageRepairRequestDto.class);
			verify(trustlinkClient).repairSwiftMessage(eq(MESSAGE_ID), payloadCaptor.capture());
			assertEquals(Map.of("beneficiaryAccount", "0000999888"), payloadCaptor.getValue().getChanges());
			assertEquals("Fari Teller", payloadCaptor.getValue().getMaker());
			verify(trustlinkClient, never()).resubmitSwiftMessage(any(), any());
			verify(trustlinkClient, never()).reprocessSwiftMessage(any(), any());
			assertAudited(AuditAction.STP_MESSAGE_REPAIR_COMPLETED);
		}

		// The approval must fail VISIBLY before garbage ever reaches trustlink — a corrupt stored
		// proposal marks the request FAILED, and the checker's committed vote still stands.
		@Test
		@DisplayName("a REPAIR whose stored proposal is unreadable fails without calling trustlink")
		void corruptRepairProposalFailsBeforeUpstream() {

			when(repository.findById(REQUEST_ID)).thenReturn(
					Optional.of(pendingRepairRequest("not-json{")));
			when(authorizationService.authorizeAction(any(), any())).thenReturn(
					ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());

			var result = assertDoesNotThrow(() -> service.processApproval(approvalRequest()));

			assertEquals(StpMessageActionStatus.FAILED, result.getStatus());
			verify(trustlinkClient, never()).repairSwiftMessage(any(), any());
			assertAudited(AuditAction.STP_MESSAGE_REPAIR_FAILED);
		}

		@Test
		@DisplayName("an approved REPROCESS calls trustlink's reprocess endpoint and completes")
		void reprocessApprovalCallsReprocessEndpoint() {

			var request = pendingRequest();
			request.setActionType(StpMessageActionType.REPROCESS);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(request));
			when(authorizationService.authorizeAction(any(), any())).thenReturn(
					ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			when(trustlinkClient.reprocessSwiftMessage(eq(MESSAGE_ID), any()))
					.thenReturn(new SwiftMessageDetailDto());

			var result = service.processApproval(approvalRequest());

			assertEquals(StpMessageActionStatus.COMPLETED, result.getStatus());
			verify(trustlinkClient).reprocessSwiftMessage(eq(MESSAGE_ID), upstreamPayloadCaptor.capture());
			assertEquals("Fari Teller", upstreamPayloadCaptor.getValue().getMaker());
			verify(trustlinkClient, never()).resubmitSwiftMessage(any(), any());
			assertAudited(AuditAction.STP_MESSAGE_REPROCESS_COMPLETED);
		}
	}

	@Nested
	@DisplayName("cancel")
	class Cancel {

		@Test
		@DisplayName("the maker cancels their own pending request and the queued action dies with it")
		void makerCancelsOwnRequest() {

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(pendingRequest()));
			var queued = QueuedAction.builder().status(ActionStatus.PENDING).build();
			when(actionService.getActionByResource(eq(REQUEST_ID), any())).thenReturn(Optional.of(queued));

			var cancelled = service.cancel(REQUEST_ID);

			assertEquals(StpMessageActionStatus.CANCELLED, cancelled.getStatus());
			assertEquals(ActionStatus.CANCELLED, queued.getStatus());
			verify(actionService).put(queued);
		}

		@Test
		@DisplayName("another maker cannot cancel someone else's request")
		void otherUserCannotCancel() {

			MockSecurityContext.setUserWithIdAndPermissions("someone-else",
					SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(pendingRequest()));

			assertThrows(ValidationException.class, () -> service.cancel(REQUEST_ID));
			verify(actionService, never()).put(any());
		}

		// The approver's vote commits BEFORE the seconds-long trustlink call, so the request row
		// still reads PENDING_AUTHORIZATION while the resubmit is already on its way to RBZ.
		// Cancelling on the row alone would flip a committed-APPROVED action to CANCELLED and race
		// the hook's COMPLETED write - the portal would show CANCELLED for a payment that fired.
		@Test
		@DisplayName("refuses to cancel once the approval has been committed")
		void refusesCancelWhileApprovalIsInFlight() {

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(pendingRequest()));
			var queued = QueuedAction.builder().status(ActionStatus.APPROVED).build();
			when(actionService.getActionByResource(eq(REQUEST_ID), any())).thenReturn(Optional.of(queued));

			assertThrows(ValidationException.class, () -> service.cancel(REQUEST_ID));

			assertEquals(ActionStatus.APPROVED, queued.getStatus(), "the committed vote must stand");
			verify(actionService, never()).put(any());
		}

		// A TIERED quorum still filling is genuinely mid-flight but nothing has been dispatched,
		// so the maker keeps the right to withdraw.
		@Test
		@DisplayName("still allows cancel while a tiered approval is only partially collected")
		void allowsCancelWhenPartiallyApproved() {

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(pendingRequest()));
			var queued = QueuedAction.builder().status(ActionStatus.PARTIALLY_APPROVED).build();
			when(actionService.getActionByResource(eq(REQUEST_ID), any())).thenReturn(Optional.of(queued));

			var cancelled = service.cancel(REQUEST_ID);

			assertEquals(StpMessageActionStatus.CANCELLED, cancelled.getStatus());
			assertEquals(ActionStatus.CANCELLED, queued.getStatus());
		}

		@Test
		@DisplayName("publishes the cancellation to the audit trail")
		void publishesCancellationAudit() {

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(pendingRequest()));
			when(actionService.getActionByResource(eq(REQUEST_ID), any()))
					.thenReturn(Optional.of(QueuedAction.builder().status(ActionStatus.PENDING).build()));

			service.cancel(REQUEST_ID);

			verify(auditEventPublisher).publish(auditEventCaptor.capture());
			assertEquals(AuditAction.STP_MESSAGE_RESUBMIT_CANCELLED, auditEventCaptor.getValue().getAction());
		}

		@Test
		@DisplayName("a repair cancellation audits under the REPAIR action family")
		void repairCancellationAuditsRepairAction() {

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.STP_MESSAGE_REPAIR_INITIATE);
			var request = pendingRequest();
			request.setActionType(StpMessageActionType.REPAIR);
			when(repository.findById(REQUEST_ID)).thenReturn(Optional.of(request));
			when(actionService.getActionByResource(eq(REQUEST_ID), any()))
					.thenReturn(Optional.of(QueuedAction.builder().status(ActionStatus.PENDING).build()));

			service.cancel(REQUEST_ID);

			verify(auditEventPublisher).publish(auditEventCaptor.capture());
			assertEquals(AuditAction.STP_MESSAGE_REPAIR_CANCELLED, auditEventCaptor.getValue().getAction());
		}
	}

	@Nested
	@DisplayName("getSummary")
	class GetSummary {

		private SwiftMessagePageDto countOf(long total) {

			var page = new SwiftMessagePageDto();
			page.setTotalElements(total);
			return page;
		}

		/** Stubs one count-only search, matched on the two filters that identify it. */
		private void stubCount(String direction, String status, long total) {

			when(trustlinkClient.searchSwiftMessages(any(), any(), any(), any(),
					direction == null ? isNull() : eq(direction),
					status == null ? isNull() : eq(status),
					any(), any(), any(), any(), any(), any()))
					.thenReturn(countOf(total));
		}

		@Test
		@DisplayName("counts every tile: the three work queues plus the three daily-pulse counts")
		void countsEveryTile() throws ValidationException {

			when(systemSettingService.getStpMessagesMaxRangeDays()).thenReturn(31);
			stubCount("INBOUND", "FAILED,ERROR", 3);
			stubCount("OUTBOUND", "PENDING", 7);
			stubCount(null, "SETTLED", 11);
			stubCount("INBOUND", null, 13);
			stubCount("OUTBOUND", "SUBMITTED", 5);
			when(repository.countByStatus(StpMessageActionStatus.PENDING_AUTHORIZATION)).thenReturn(2L);

			var summary = service.getSummary();

			assertEquals(3, summary.getFailedInbound());
			assertEquals(7, summary.getHeldOutbound());
			assertEquals(11, summary.getSettledToday());
			assertEquals(13, summary.getReceivedToday());
			assertEquals(5, summary.getSentToday());
			assertEquals(2, summary.getAwaitingApproval());
		}

		/**
		 * Failed inbound is bounded by the messages date-range cap: failures that predate the
		 * repair feature will never be actioned from this tile, and an unwindowed count only
		 * ratchets upward into a number ops learns to ignore. The window start is cap-1 days back
		 * (today inclusive) so the tile's click-through preset is always a legal picker range.
		 */
		@Test
		@DisplayName("windows the failed-inbound count to the messages date-range cap")
		void windowsFailedInboundToTheRangeCap() throws ValidationException {

			when(systemSettingService.getStpMessagesMaxRangeDays()).thenReturn(31);

			service.getSummary();

			verify(trustlinkClient).searchSwiftMessages(any(), any(),
					eq(java.time.LocalDate.now().minusDays(30)), any(),
					eq("INBOUND"), eq("FAILED,ERROR"), any(), any(), any(), any(), any(), any());
		}

		/**
		 * The deleted "failed outbound" tile was structurally always zero: outbound only ever
		 * writes SUBMITTED, and FAILED/ERROR come from the inbound settlement path alone. Counting
		 * it again would spend an upstream round trip to render a permanent 0 — and, worse, invite
		 * ops to read that 0 as "nothing was rejected" when trustlink's verdict is never read back.
		 */
		@Test
		@DisplayName("never asks trustlink for an outbound failure count")
		void neverCountsOutboundFailures() throws ValidationException {

			service.getSummary();

			verify(trustlinkClient, never()).searchSwiftMessages(any(), any(), any(), any(),
					eq("OUTBOUND"), eq("FAILED,ERROR"), any(), any(), any(), any(), any(), any());
		}
	}

	/**
	 * The Awaiting-approval tile's click-through. The upstream search cannot be filtered on a LOCAL
	 * pending action, so this queue is the ONLY in-app route from "1 awaiting approval" to the
	 * request itself — without it a checker who misses the notification email cannot find their work.
	 */
	@Nested
	@DisplayName("getPendingRequests")
	class GetPendingRequests {

		@Test
		@DisplayName("lists the pending queue oldest first and never calls trustlink")
		void listsPendingOldestFirst() {

			when(repository.findAllByStatusOrderByCreatedAsc(StpMessageActionStatus.PENDING_AUTHORIZATION))
					.thenReturn(List.of(pendingRequest()));

			var queue = service.getPendingRequests();

			assertEquals(1, queue.size());
			assertEquals(MESSAGE_ID, queue.get(0).getSwiftMessageId());
			// A work queue read must not fan out to the upstream — it is rendered from local snapshots.
			verifyNoInteractions(trustlinkClient);
		}

		@Test
		@DisplayName("asks only for PENDING_AUTHORIZATION, so decided requests never linger in the queue")
		void onlyPendingAuthorization() {

			when(repository.findAllByStatusOrderByCreatedAsc(any())).thenReturn(List.of());

			service.getPendingRequests();

			verify(repository).findAllByStatusOrderByCreatedAsc(StpMessageActionStatus.PENDING_AUTHORIZATION);
		}
	}

	/**
	 * The details page merges this into its journey: the upstream timeline records only
	 * approved-and-succeeded actions, so a rejected, cancelled or upstream-failed request would
	 * otherwise vanish on the deciding reload — the outcomes an investigator most needs to see.
	 */
	@Nested
	@DisplayName("getHistoryForMessage")
	class GetHistoryForMessage {

		@Test
		@DisplayName("lists every request on the message oldest first, decided ones included, from local rows alone")
		void listsAllRequestsOldestFirst() {

			var rejected = pendingRequest();
			rejected.setStatus(StpMessageActionStatus.REJECTED);
			when(repository.findAllBySwiftMessageIdOrderByCreatedAsc(MESSAGE_ID))
					.thenReturn(List.of(rejected));

			var history = service.getHistoryForMessage(MESSAGE_ID);

			assertEquals(1, history.size());
			assertEquals(StpMessageActionStatus.REJECTED, history.get(0).getStatus());
			// History is rendered from local snapshots — no upstream fan-out per page view.
			verifyNoInteractions(trustlinkClient);
		}
	}

	/**
	 * The queue must promise exactly what approval will honour. validateDepartmentSegregation
	 * refuses a checker whose department differs from the maker's, so a queue that ignored
	 * departments would show work the checker is then refused on — the precise failure the queue
	 * was built to remove. These pin the mirror condition for condition; the count is asserted
	 * alongside the list every time, because a tile that disagrees with the list it opens is worse
	 * than no tile.
	 */
	@Nested
	@DisplayName("getPendingRequests / countPending — department segregation")
	class QueueDepartmentScoping {

		@BeforeEach
		void approverInOperations() {

			lenient().when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
		}

		@Test
		@DisplayName("scopes the queue AND the count to the approver's department")
		void scopesToApproverDepartment() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, "group-ops",
					SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE);
			when(repository.findQueueForGroup(StpMessageActionStatus.PENDING_AUTHORIZATION, "group-ops"))
					.thenReturn(List.of(pendingRequest()));
			when(repository.countQueueForGroup(StpMessageActionStatus.PENDING_AUTHORIZATION, "group-ops"))
					.thenReturn(1L);

			assertEquals(1, service.getPendingRequests().size());
			assertEquals(1L, service.countPending());

			// The unscoped reads must not be used — they are what leaked other departments' work.
			verify(repository, never()).findAllByStatusOrderByCreatedAsc(any());
			verify(repository, never()).countByStatus(any());
		}

		@Test
		@DisplayName("does not scope when segregation is switched off")
		void noScopingWhenSegregationOff() {

			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(false);
			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, "group-ops",
					SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE);
			when(repository.findAllByStatusOrderByCreatedAsc(any())).thenReturn(List.of());

			service.getPendingRequests();

			verify(repository).findAllByStatusOrderByCreatedAsc(StpMessageActionStatus.PENDING_AUTHORIZATION);
			verify(repository, never()).findQueueForGroup(any(), any());
		}

		/**
		 * A view-only officer is never refused by segregation, so narrowing their view would hide
		 * outstanding work from someone entitled to see the whole picture.
		 */
		@Test
		@DisplayName("does not scope a viewer who cannot approve")
		void noScopingForViewer() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup(MAKER_ID, "group-ops",
					SystemPermission.STP_MESSAGES_VIEW);
			when(repository.findAllByStatusOrderByCreatedAsc(any())).thenReturn(List.of());

			service.getPendingRequests();

			verify(repository).findAllByStatusOrderByCreatedAsc(StpMessageActionStatus.PENDING_AUTHORIZATION);
			verify(repository, never()).findQueueForGroup(any(), any());
		}

		/** A cross-department approver holds no department, so segregation never refuses them. */
		@Test
		@DisplayName("does not scope an approver with no department")
		void noScopingForDepartmentlessApprover() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, null,
					SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE);
			when(repository.findAllByStatusOrderByCreatedAsc(any())).thenReturn(List.of());

			service.getPendingRequests();

			// No department means segregation can never refuse them, so they see the whole queue —
			// the same conclusion validateDepartmentSegregation reaches on a null approver group.
			verify(repository).findAllByStatusOrderByCreatedAsc(StpMessageActionStatus.PENDING_AUTHORIZATION);
			verify(repository, never()).findQueueForGroup(any(), any());
		}

		/** The queue mixes all three verbs, so ANY verb's APPROVE authority makes the viewer an approver. */
		@Test
		@DisplayName("scopes an approver who holds only the repair approve authority")
		void scopesRepairOnlyApprover() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, "group-ops",
					SystemPermission.STP_MESSAGE_REPAIR_APPROVE);
			when(repository.findQueueForGroup(any(), any())).thenReturn(List.of());

			service.getPendingRequests();

			verify(repository).findQueueForGroup(StpMessageActionStatus.PENDING_AUTHORIZATION, "group-ops");
		}

		/** ROLE_ADMIN counts as approve authority in validateDepartmentSegregation, so it does here. */
		@Test
		@DisplayName("scopes a ROLE_ADMIN who sits in a department, matching the approval gate")
		void scopesAdminWithDepartment() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup("admin-1", "group-ops",
					SystemPermission.ROLE_ADMIN);
			when(repository.findQueueForGroup(any(), any())).thenReturn(List.of());

			service.getPendingRequests();

			verify(repository).findQueueForGroup(StpMessageActionStatus.PENDING_AUTHORIZATION, "group-ops");
		}
	}
}
