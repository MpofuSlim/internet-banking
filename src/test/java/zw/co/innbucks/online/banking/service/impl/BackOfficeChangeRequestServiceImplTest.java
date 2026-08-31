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
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeChangeRequestMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.BackOfficeChangeRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeChangeHandler;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The dual-control gate over back office client changes.
 *
 * <p>The assertions worth reading twice are the ones about WHEN the handler runs. A captured change
 * that quietly took effect on submit — or a new user's credentials emailed before anybody approved
 * — is the exact failure this whole gate exists to prevent, and neither would show up as an error.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("BackOfficeChangeRequestServiceImpl - client change dual control")
class BackOfficeChangeRequestServiceImplTest {

	private static final String REQUEST_ID  = "request-1";
	private static final String CLIENT_ID   = "client-1";
	private static final String TARGET_ID   = "user-9";
	private static final String MAKER_ID    = "maker-user-id";
	private static final String CHECKER_ID  = "checker-user-id";
	private static final String AFFECTED_ID = "created-entity-1";

	@Mock private BackOfficeChangeRequestRepository repository;
	@Mock private ActionService                     actionService;
	@Mock private AuthorizationService              authorizationService;
	@Mock private AuditEventPublisher               auditEventPublisher;
	@Mock private NotificationService               notificationService;
	@Mock private UserService                       userService;
	@Mock private ParticipantService                participantService;
	@Mock private ServiceConfig                     serviceConfig;

	@Captor private ArgumentCaptor<QueuedAction> queuedActionCaptor;
	@Captor private ArgumentCaptor<AuditEvent>   auditEventCaptor;

	private RecordingHandler                     handler;
	private BackOfficeChangeRequestServiceImpl   service;

	/**
	 * Stands in for a real handler so the test can see EXACTLY when it ran. The real handlers call
	 * the live client services, so a mock would prove only that a mock was called; what has to be
	 * proved here is that nothing ran at capture time at all.
	 */
	private static final class RecordingHandler implements BackOfficeChangeHandler {

		private final BackOfficeOperation operation;
		private int    executions;
		private int    validations;
		private String snapshot;
		private RuntimeException executeFailure;
		private ValidationException validateFailure;

		private RecordingHandler(BackOfficeOperation operation) {
			this.operation = operation;
		}

		@Override
		public BackOfficeOperation operation() {
			return operation;
		}

		@Override
		public void validate(BackOfficeChangeRequest request) throws ValidationException {
			validations++;
			if (validateFailure != null) {
				throw validateFailure;
			}
		}

		@Override
		public String snapshot(BackOfficeChangeRequest request) {
			return snapshot;
		}

		@Override
		public String execute(BackOfficeChangeRequest request) {
			executions++;
			if (executeFailure != null) {
				throw executeFailure;
			}
			return AFFECTED_ID;
		}
	}

	@BeforeEach
	void setUp() {

		handler = new RecordingHandler(BackOfficeOperation.UPDATE_USER_DETAILS);

		// A REAL delegator over mocked collaborators, so processApproval exercises the actual hook
		// dispatch (including the central approval audit) rather than a mocked skeleton.
		var approvalDelegator = new ApprovalDelegator(actionService, authorizationService, auditEventPublisher);
		service = new BackOfficeChangeRequestServiceImpl(repository, List.of(handler), actionService,
				authorizationService, approvalDelegator, auditEventPublisher, notificationService,
				userService, participantService, new BackOfficeChangeRequestMapper(new ObjectMapper()),
				serviceConfig, new ObjectMapper());

		// The crud base's put() re-reads by id before merging, so findById must hand back whatever was
		// last saved — a stand-in for the row the database would hold.
		final BackOfficeChangeRequest[] lastSaved = new BackOfficeChangeRequest[1];
		lenient().when(repository.saveAndFlush(any(BackOfficeChangeRequest.class))).thenAnswer(inv -> {
			BackOfficeChangeRequest entity = inv.getArgument(0);
			if (entity.getId() == null) {
				entity.setId(REQUEST_ID);
			}
			lastSaved[0] = entity;
			return entity;
		});
		lenient().when(repository.findById(REQUEST_ID)).thenAnswer(inv -> Optional.ofNullable(lastSaved[0]));

		var participant = Participant.builder().name("Acme Corp").build();
		participant.setId(CLIENT_ID);
		lenient().when(participantService.get(CLIENT_ID)).thenReturn(Optional.of(participant));
	}

	/**
	 * An unaudited change to who exists at a client, or what they may authorise, is invisible to the
	 * people whose job is to answer "who did this?" — and every one of these flows publishes several
	 * events, so a plain verify(publish(any())) would prove nothing about WHICH one landed.
	 */
	private void assertAudited(AuditAction expected) {

		verify(auditEventPublisher, atLeastOnce()).publish(auditEventCaptor.capture());
		assertThat(auditEventCaptor.getAllValues())
				.as("expected a %s audit event", expected)
				.anyMatch(event -> expected == event.getAction());
	}

	/** A refusal recorded as a success is a refusal nobody will ever search for. */
	private void assertAuditedWithResult(AuditAction expected, AuditResult result) {

		verify(auditEventPublisher, atLeastOnce()).publish(auditEventCaptor.capture());
		assertThat(auditEventCaptor.getAllValues())
				.as("expected a %s audit event with result %s", expected, result)
				.anyMatch(event -> expected == event.getAction() && result == event.getResult());
	}

	private BackOfficeChangeRequest pendingRequest() {

		var request = BackOfficeChangeRequest.builder()
				.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.clientId(CLIENT_ID)
				.targetId(TARGET_ID)
				.displayName("Jane Doe")
				.clientName("Acme Corp")
				.createdBy(MAKER_ID)
				.payload("{\"firstName\":\"Jane\"}")
				.build();
		request.setId(REQUEST_ID);
		return request;
	}

	private void queueAccepts() {

		when(authorizationService.initiateAction(any(QueuedAction.class)))
				.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
	}

	@Nested
	@DisplayName("submit")
	class Submit {

		@BeforeEach
		void authenticateMaker() {
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.CLIENT_MAINTAIN_INITIATE);
			lenient().when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(true);
		}

		@Test
		@DisplayName("holds the change, queues the action and applies NOTHING")
		void capturesWithoutApplyingAnything() throws Exception {

			when(repository.findFirstByTargetIdAndOperationAndStatus(TARGET_ID,
					BackOfficeOperation.UPDATE_USER_DETAILS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)).thenReturn(Optional.empty());
			queueAccepts();

			var response = service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID,
					"Jane Doe", Map.of("firstName", "Jane"));

			// "003" and not "00": the caller must be able to tell "waiting for approval" from "done",
			// or the screen tells the operator a change has taken effect when it has not.
			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.TRAN_PENDING_AUTHORIZATION);
			assertThat(handler.executions)
					.as("the change must not be applied until a checker approves it")
					.isZero();
			assertThat(handler.validations)
					.as("an impossible request belongs on the maker's screen, not in the checker's queue")
					.isEqualTo(1);
			assertAudited(AuditAction.CLIENT_MAINTENANCE_REQUEST_INITIATED);
		}

		/**
		 * The queued action must name the BACK OFFICE participant. The engine derives the
		 * authorisation type from whatever sits there, so pointing it at the client being changed
		 * would route a bank approval through that company's own approvers and tiers — the client
		 * deciding whether the bank may change their mandate.
		 */
		@Test
		@DisplayName("queues the action against the back office participant, never the target client")
		void queuesAgainstTheBackOfficeParticipant() throws Exception {

			when(repository.findFirstByTargetIdAndOperationAndStatus(anyString(), any(), any()))
					.thenReturn(Optional.empty());
			queueAccepts();

			service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
					Map.of("firstName", "Jane"));

			verify(authorizationService).initiateAction(queuedActionCaptor.capture());
			var queued = queuedActionCaptor.getValue();
			assertThat(queued.getClientId()).isNotEqualTo(CLIENT_ID);
			assertThat(queued.getAction()).isEqualTo(Action.CLIENT_MAINTENANCE);
			assertThat(queued.getCreatedBy()).isEqualTo(MAKER_ID);
			// The engine overwrites the authorisation type from the participant, so setting one here
			// would be a lie the reader has to disprove.
			assertThat(queued.getAuthType()).isNull();
		}

		@Test
		@DisplayName("routes an onboarding capture to the onboarding permission pair")
		void onboardingCaptureUsesTheOnboardingAction() throws Exception {

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.ONBOARDING_INITIATE);
			handler = new RecordingHandler(BackOfficeOperation.CREATE_CORPORATE_USER);
			setUpServiceWith(handler);
			queueAccepts();

			service.submit(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null, "jdoe",
					Map.of("username", "jdoe"));

			verify(authorizationService).initiateAction(queuedActionCaptor.capture());
			assertThat(queuedActionCaptor.getValue().getAction()).isEqualTo(Action.CLIENT_ONBOARDING);
			verify(userService).getClientUsersByPermission(any(), eq(SystemPermission.ONBOARDING_APPROVE));
		}

		/**
		 * A row left sitting at pending when the action was never queued is work nobody can decide and
		 * nobody can withdraw — and, worse, it blocks the one-in-flight guard for that record forever.
		 */
		@Test
		@DisplayName("a refused queue leaves no lingering pending row")
		void refusedQueueClosesTheRow() throws Exception {

			when(repository.findFirstByTargetIdAndOperationAndStatus(anyString(), any(), any()))
					.thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder()
							.responseCode(ResponseCodes.FORBIDDEN)
							.responseDescription("User unauthorized for requested action")
							.build());

			var response = service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID,
					"Jane Doe", Map.of("firstName", "Jane"));

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.FORBIDDEN);

			var saved = ArgumentCaptor.forClass(BackOfficeChangeRequest.class);
			verify(repository, atLeastOnce()).saveAndFlush(saved.capture());
			assertThat(saved.getValue().getStatus()).isEqualTo(BackOfficeChangeRequestStatus.REJECTED);
			assertThat(saved.getValue().getFailureMessage()).contains("unauthorized");
			verifyNoInteractions(notificationService);
		}

		/**
		 * Two officers editing one record leaves a checker holding two conflicting proposals, and
		 * whichever is approved second silently overwrites the first — on the record that decides who
		 * may move a client's money.
		 */
		@Test
		@DisplayName("refuses a second pending change on the same record")
		void refusesASecondPendingChangeOnTheSameRecord() {

			when(repository.findFirstByTargetIdAndOperationAndStatus(TARGET_ID,
					BackOfficeOperation.UPDATE_USER_DETAILS, BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION))
					.thenReturn(Optional.of(pendingRequest()));

			var thrown = assertThrows(ValidationException.class, () ->
					service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
							Map.of("firstName", "Jane")));

			assertThat(thrown.getMessage()).contains("awaiting approval for this record");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
		}

		/**
		 * The pre-check is check-then-insert, so two makers can both pass it; the database's partial
		 * unique index is what actually makes the duplicate impossible. The loser must get the SAME
		 * refusal as the maker who simply arrived second, not a raw constraint error.
		 */
		@Test
		@DisplayName("a lost race is refused with the same message as an ordinary second attempt")
		void concurrentCaptureIsRefusedIdentically() {

			when(repository.findFirstByTargetIdAndOperationAndStatus(anyString(), any(), any()))
					.thenReturn(Optional.empty());
			when(repository.saveAndFlush(any(BackOfficeChangeRequest.class)))
					.thenThrow(new DataIntegrityViolationException("duplicate key"));

			var thrown = assertThrows(ValidationException.class, () ->
					service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
							Map.of("firstName", "Jane")));

			assertThat(thrown.getMessage()).contains("awaiting approval for this record");
		}

		/**
		 * Creating a request that CREATES something carries no target, so the one-in-flight guard must
		 * not apply — capturing six users for one client at once is exactly how onboarding works.
		 */
		@Test
		@DisplayName("a create is never blocked by another pending create")
		void createsAreNotHeldAgainstEachOther() throws Exception {

			handler = new RecordingHandler(BackOfficeOperation.CREATE_CORPORATE_USER);
			setUpServiceWith(handler);
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.ONBOARDING_INITIATE);
			queueAccepts();

			service.submit(BackOfficeOperation.CREATE_CORPORATE_USER, CLIENT_ID, null, "jdoe",
					Map.of("username", "jdoe"));

			verify(repository, never()).findFirstByTargetIdAndOperationAndStatus(any(), any(), any());
		}

		/**
		 * The agreed rollback: if dual control ever blocks onboarding, ops restores the previous
		 * behaviour with a config flip rather than waiting for a redeploy. The change must then apply
		 * on the spot — and, for a new user, the credentials email must go out as it always did.
		 */
		@Test
		@DisplayName("with dual control switched off the change applies immediately and queues nothing")
		void killSwitchAppliesTheChangeDirectly() throws Exception {

			when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(false);

			var response = service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID,
					"Jane Doe", Map.of("firstName", "Jane"));

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.SUCCESS);
			assertThat(handler.executions).isEqualTo(1);
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
			// Nothing to decide means nothing to queue: a row that was never pending would only clutter
			// the checker's history.
			verify(repository, never()).saveAndFlush(any(BackOfficeChangeRequest.class));
			assertAudited(AuditAction.CLIENT_MAINTENANCE_REQUEST_COMPLETED);
		}

		@Test
		@DisplayName("a handler refusal stops the capture before anything is queued")
		void handlerValidationRefusesTheCapture() {

			handler.validateFailure = new ValidationException("The username jdoe is already taken");

			var thrown = assertThrows(ValidationException.class, () ->
					service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
							Map.of("firstName", "Jane")));

			assertThat(thrown.getMessage()).contains("already taken");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
			// A refusal leaves no row for anyone to find later, so without its own record an operator
			// being turned away again and again is invisible — the very pattern worth being able to see.
			assertAuditedWithResult(AuditAction.CLIENT_MAINTENANCE_REQUEST_INITIATED, AuditResult.DENIED);
		}

		/**
		 * The engine refuses a maker over their pending-request limit by THROWING, and a checked
		 * exception does not roll this transaction back — so the row persisted moments earlier would
		 * commit as pending with no action to decide it. That row is undecidable, unwithdrawable, and
		 * holds the one-in-flight guard against the record for good.
		 */
		@Test
		@DisplayName("a throw from the approval engine leaves no orphaned pending row")
		void aThrowWhileQueueingClosesTheRow() {

			when(repository.findFirstByTargetIdAndOperationAndStatus(anyString(), any(), any()))
					.thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class)))
					.thenThrow(new IllegalStateException("You have reached the limit for pending requests"));

			assertThrows(IllegalStateException.class, () ->
					service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
							Map.of("firstName", "Jane")));

			var saved = ArgumentCaptor.forClass(BackOfficeChangeRequest.class);
			verify(repository, atLeastOnce()).saveAndFlush(saved.capture());
			assertThat(saved.getValue().getStatus())
					.as("the row must not be left waiting for a checker who has nothing to decide")
					.isEqualTo(BackOfficeChangeRequestStatus.REJECTED);
			assertThat(saved.getValue().getFailureMessage()).contains("limit for pending requests");
		}

		/**
		 * Several operations target the client id itself, so a guard keyed on the record alone would
		 * let a routine details edit waiting in the queue block an urgent deactivation of the same
		 * client — the one change nobody can afford to have queued behind another.
		 */
		@Test
		@DisplayName("a pending change of one kind does not block a different kind on the same record")
		void theGuardIsScopedToTheOperation() throws Exception {

			handler = new RecordingHandler(BackOfficeOperation.CHANGE_CLIENT_STATUS);
			setUpServiceWith(handler);
			queueAccepts();

			service.submit(BackOfficeOperation.CHANGE_CLIENT_STATUS, CLIENT_ID, CLIENT_ID, "INACTIVE",
					Map.of("status", "INACTIVE"));

			// Asked about ITS OWN operation, never about the record alone.
			verify(repository).findFirstByTargetIdAndOperationAndStatus(CLIENT_ID,
					BackOfficeOperation.CHANGE_CLIENT_STATUS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
		}

		@Test
		@DisplayName("the refusal names the operation already holding the record")
		void theRefusalNamesTheBlockingOperation() {

			when(repository.findFirstByTargetIdAndOperationAndStatus(TARGET_ID,
					BackOfficeOperation.UPDATE_USER_DETAILS, BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION))
					.thenReturn(Optional.of(pendingRequest()));

			var thrown = assertThrows(ValidationException.class, () ->
					service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
							Map.of("firstName", "Jane")));

			// Naming it is the difference between a maker knowing where to look and guessing.
			assertThat(thrown.getMessage()).contains("update user details");
			assertAuditedWithResult(AuditAction.CLIENT_MAINTENANCE_REQUEST_INITIATED, AuditResult.DENIED);
		}
	}

	@Nested
	@DisplayName("processApproval")
	class ProcessApproval {

		@BeforeEach
		void authenticateChecker() {
			MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID, SystemPermission.CLIENT_MAINTAIN_APPROVE);
		}

		private QueuedAction approvedAction() {

			var queuedAction = QueuedAction.builder()
					.action(Action.CLIENT_MAINTENANCE)
					.status(ActionStatus.PENDING)
					.resourceId(REQUEST_ID)
					.createdBy(MAKER_ID)
					.build();
			queuedAction.setId("action-1");
			return queuedAction;
		}

		private void approvalSucceeds(QueuedAction queuedAction) {

			when(actionService.getAndValidateAction(anyString(), any())).thenReturn(queuedAction);
			when(authorizationService.authorizeAction(any(ActionApprovalRequest.class), any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());
			repository.saveAndFlush(pendingRequest());
		}

		/**
		 * The one behaviour the whole gate exists for: the real change — and, for a new user, the
		 * credentials email — happens HERE and nowhere earlier.
		 */
		@Test
		@DisplayName("runs the handler exactly once, on approval")
		void appliesTheChangeOnApproval() {

			approvalSucceeds(approvedAction());

			var result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(handler.executions).isEqualTo(1);
			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.COMPLETED);
			assertThat(result.getCreatedResourceId()).isEqualTo(AFFECTED_ID);
			assertThat(result.getProcessed())
					.as("when the change was applied is not the same instant as when it was decided")
					.isNotNull();
			assertAudited(AuditAction.CLIENT_MAINTENANCE_REQUEST_COMPLETED);
		}

		/**
		 * A request waits in the queue for as long as it takes somebody to look at it, and in that time
		 * another officer may have changed the very record it edits. Applying the stale capture would
		 * silently undo their change with no trace that anything was overwritten.
		 */
		@Test
		@DisplayName("refuses to apply a change whose target moved while it waited")
		void refusesWhenTheTargetMovedUnderneath() {

			var stale = pendingRequest();
			stale.setBeforeSnapshot("{\"email\":\"jane@acme.co.zw\"}");
			repository.saveAndFlush(stale);
			handler.snapshot = "{\"email\":\"someone.else@acme.co.zw\"}";

			when(actionService.getAndValidateAction(anyString(), any())).thenReturn(approvedAction());
			when(authorizationService.authorizeAction(any(ActionApprovalRequest.class), any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.SUCCESS).build());

			var result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(handler.executions).isZero();
			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.FAILED);
			assertThat(result.getFailureMessage()).contains("changed by someone else");
			assertAudited(AuditAction.CLIENT_MAINTENANCE_REQUEST_FAILED);
		}

		/**
		 * The approval is already committed and centrally audited by the time the handler runs, so a
		 * failure here must be RECORDED and shown, never rethrown: rethrowing would leave a decision
		 * that happened looking as if it had not, and hide the failure from the queue.
		 */
		@Test
		@DisplayName("a failing handler is recorded, not rethrown")
		void handlerFailureIsRecordedAndVisible() {

			approvalSucceeds(approvedAction());
			handler.executeFailure = new IllegalStateException("bank rejected the account");

			var result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.FAILED);
			assertThat(result.getFailureMessage()).isNotBlank();

			verify(auditEventPublisher, atLeastOnce()).publish(auditEventCaptor.capture());
			var failure = auditEventCaptor.getAllValues().stream()
					.filter(event -> AuditAction.CLIENT_MAINTENANCE_REQUEST_FAILED == event.getAction())
					.findFirst();
			assertThat(failure).isPresent();
			// A failure recorded as a success is a failure nobody will ever search for.
			assertThat(failure.get().getResult()).isEqualTo(AuditResult.FAILURE);
		}

		/**
		 * A maker told only "rejected" captures the same request again unchanged, so the reason has to
		 * survive onto the row AND reach them.
		 */
		@Test
		@DisplayName("a rejection keeps the reason and tells the maker")
		void rejectionKeepsTheReasonAndNotifiesTheMaker() {

			repository.saveAndFlush(pendingRequest());
			when(actionService.getActionByResource(anyString(), any())).thenReturn(Optional.of(approvedAction()));
			when(authorizationService.authorizeAction(any(ActionApprovalRequest.class), any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.REJECTED).build());
			var maker = new User();
			maker.setEmail("maker@innbucks.co.zw");
			when(userService.get(MAKER_ID)).thenReturn(Optional.of(maker));

			var result = service.processApproval(ActionApprovalRequest.builder()
					.resourceId(REQUEST_ID)
					.message("The mobile number does not match the mandate form")
					.status(ApprovalStatus.REJECTED).build());

			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.REJECTED);
			assertThat(result.getRejectedReason()).contains("mandate form");
			assertThat(handler.executions)
					.as("a rejected change must leave the client's record untouched")
					.isZero();
			verify(notificationService).sendEmail(any(String[].class), anyString(), anyString(), eq(true));
		}

		/**
		 * The reason is free text a maker or checker typed, and it lands in an email body — raw
		 * interpolation would let one of them plant markup in the very message the other is trained to
		 * trust.
		 */
		@Test
		@DisplayName("a rejection reason is escaped before it reaches an inbox")
		void rejectionReasonIsEscapedInTheEmail() {

			repository.saveAndFlush(pendingRequest());
			when(actionService.getActionByResource(anyString(), any())).thenReturn(Optional.of(approvedAction()));
			when(authorizationService.authorizeAction(any(ActionApprovalRequest.class), any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode(ResponseCodes.REJECTED).build());
			var maker = new User();
			maker.setEmail("maker@innbucks.co.zw");
			when(userService.get(MAKER_ID)).thenReturn(Optional.of(maker));

			service.processApproval(ActionApprovalRequest.builder()
					.resourceId(REQUEST_ID)
					.message("<a href='http://evil.example'>click here</a>")
					.status(ApprovalStatus.REJECTED).build());

			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(any(String[].class), anyString(), body.capture(), eq(true));
			assertThat(body.getValue()).doesNotContain("<a href='http://evil.example'>");
			assertThat(body.getValue()).contains("&lt;a href=");
		}

		@Test
		@DisplayName("a change already decided cannot be decided again")
		void refusesADecidedRequest() {

			var decided = pendingRequest();
			decided.setStatus(BackOfficeChangeRequestStatus.COMPLETED);
			repository.saveAndFlush(decided);
			when(actionService.getAndValidateAction(anyString(), any())).thenReturn(approvedAction());

			assertThrows(ValidationException.class, () -> service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build()));

			assertThat(handler.executions).isZero();
		}
	}

	@Nested
	@DisplayName("cancel")
	class Cancel {

		@BeforeEach
		void authenticateMaker() {
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.CLIENT_MAINTAIN_INITIATE);
		}

		@Test
		@DisplayName("the maker may withdraw their own pending capture")
		void makerWithdrawsTheirOwnCapture() throws Exception {

			repository.saveAndFlush(pendingRequest());
			var queuedAction = QueuedAction.builder()
					.action(Action.CLIENT_MAINTENANCE).status(ActionStatus.PENDING)
					.resourceId(REQUEST_ID).createdBy(MAKER_ID).build();
			queuedAction.setId("action-1");
			when(actionService.getActionByResource(anyString(), any())).thenReturn(Optional.of(queuedAction));

			var result = service.cancel(REQUEST_ID);

			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.CANCELLED);
			// The queued action is invalidated FIRST so a stale approval cannot land mid-cancel.
			assertThat(queuedAction.getStatus()).isEqualTo(ActionStatus.CANCELLED);
			assertAudited(AuditAction.CLIENT_MAINTENANCE_REQUEST_CANCELLED);
		}

		@Test
		@DisplayName("one maker cannot clear another's queue")
		void anotherMakerMayNotCancel() {

			repository.saveAndFlush(pendingRequest());
			MockSecurityContext.setUserWithIdAndPermissions("someone-else",
					SystemPermission.CLIENT_MAINTAIN_INITIATE);

			var thrown = assertThrows(ValidationException.class, () -> service.cancel(REQUEST_ID));
			assertThat(thrown.getMessage()).contains("Only the user who captured");
		}

		/**
		 * An approver's vote commits before the handler runs, so in that window the row still reads
		 * pending while the change is already being applied. Cancelling then would flip a committed
		 * approval to withdrawn and race the handler's own write.
		 */
		@Test
		@DisplayName("a capture that is already being applied can no longer be withdrawn")
		void refusesOnceTheDecisionIsCommitted() {

			repository.saveAndFlush(pendingRequest());
			var decided = QueuedAction.builder()
					.action(Action.CLIENT_MAINTENANCE).status(ActionStatus.APPROVED)
					.resourceId(REQUEST_ID).createdBy(MAKER_ID).build();
			decided.setId("action-1");
			when(actionService.getActionByResource(anyString(), any())).thenReturn(Optional.of(decided));

			var thrown = assertThrows(ValidationException.class, () -> service.cancel(REQUEST_ID));
			assertThat(thrown.getMessage()).contains("already been decided");
		}
	}

	/** Rebuilds the service around a different handler, for the operations the default one does not cover. */
	private void setUpServiceWith(BackOfficeChangeHandler replacement) {

		var approvalDelegator = new ApprovalDelegator(actionService, authorizationService, auditEventPublisher);
		service = new BackOfficeChangeRequestServiceImpl(repository, List.of(replacement), actionService,
				authorizationService, approvalDelegator, auditEventPublisher, notificationService,
				userService, participantService, new BackOfficeChangeRequestMapper(new ObjectMapper()),
				serviceConfig, new ObjectMapper());
	}
}
