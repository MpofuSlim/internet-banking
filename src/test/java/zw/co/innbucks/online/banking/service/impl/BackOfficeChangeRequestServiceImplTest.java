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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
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
import zw.co.innbucks.online.banking.service.ClientNotice;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
	@Mock private ClientChangeNotices clientNotices;
	@Mock private ActionService                     actionService;
	@Mock private AuthorizationService              authorizationService;
	@Mock private AuditEventPublisher               auditEventPublisher;
	@Mock private NotificationService               notificationService;
	@Mock private UserService                       userService;
	@Mock private ParticipantService                participantService;
	@Mock private ServiceConfig                     serviceConfig;
	@Mock private SystemSettingService              systemSettingService;
	/** {@code toDtos} resolves maker names through this — the client banner and the queue share it. */
	@Mock private JpaCrudRepository<User>           userRepository;

	@Captor private ArgumentCaptor<QueuedAction> queuedActionCaptor;
	@Captor private ArgumentCaptor<BackOfficeChangeRequest> requestCaptor;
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
				serviceConfig, systemSettingService, new ObjectMapper(), clientNotices);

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

		var participant = Participant.builder().name("Acme Corp")
				.participantType(ParticipantType.CORPORATE).build();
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
			var maker = MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.CLIENT_MAINTAIN_INITIATE);
			maker.setFirstName("Fari");
			maker.setLastName("Maker");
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
			verify(repository, atLeastOnce()).saveAndFlush(requestCaptor.capture());
			assertThat(requestCaptor.getValue().getInitiatorName())
					.as("the maker's name is snapshotted at capture, like every other initiator")
					.isEqualTo("Fari Maker");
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
			// Off means the build before this gate: the screen's own permission still applies the change.
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.CLIENT_MAINTAIN_INITIATE, SystemPermission.CORPORATE_USERS_MANAGE);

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
		@DisplayName("with dual control switched off the client is still told, read before the change applies")
		void killSwitchStillTellsTheClient() throws Exception {

			when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(false);
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.CLIENT_MAINTAIN_INITIATE, SystemPermission.CORPORATE_USERS_MANAGE);
			var notices = List.of(ClientNotice.to("Jane", "Your online banking details have been changed.",
					"jane@client.test"));
			when(clientNotices.prepare(any(BackOfficeChangeRequest.class))).thenAnswer(inv -> {
				assertThat(handler.executions).as("read from the record BEFORE it changes").isZero();
				return notices;
			});

			service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID, "Jane Doe",
					Map.of("firstName", "Jane"));

			verify(clientNotices).sendAfterCommit(notices);
		}

		/**
		 * The capture authority is granted in the deploy window to every role that held ANY of the old
		 * manage permissions, because the URL demands it whether or not dual control is on. With the
		 * switch OFF there is no checker, so that authority alone would let one officer rewrite, say, a
		 * client's approval tiers when yesterday's build refused them. Off has to mean yesterday's rule.
		 */
		@Test
		@DisplayName("with dual control switched off the operation's original permission is still required")
		void killSwitchStillDemandsTheOriginalPermission() {

			when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(false);
			handler = new RecordingHandler(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS);
			setUpServiceWith(handler);
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.ONBOARDING_INITIATE, SystemPermission.CORPORATE_USERS_MANAGE);

			var thrown = assertThrows(ValidationException.class, () ->
					service.submit(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS, CLIENT_ID, CLIENT_ID,
							"Acme Corp", Map.of("tiers", "[]")));

			assertThat(thrown.getMessage()).contains("Set approval tiers").contains("approval tiers");
			assertThat(handler.executions).isZero();
			verify(repository, never()).saveAndFlush(any(BackOfficeChangeRequest.class));
			assertAuditedWithResult(AuditAction.ONBOARDING_REQUEST_INITIATED, AuditResult.DENIED);
		}

		@Test
		@DisplayName("with dual control switched off an administrator applies the change as before")
		void killSwitchLetsAnAdministratorApplyDirectly() throws Exception {

			when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(false);
			var admin = TestFixtures.authenticatedUser();
			admin.setId(MAKER_ID);
			admin.setAuthorities(List.of(new SimpleGrantedAuthority("ROLE_ADMIN"),
					new SimpleGrantedAuthority(SystemPermission.CLIENT_MAINTAIN_INITIATE.name())));
			MockSecurityContext.setCurrentUser(admin);

			var response = service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, CLIENT_ID, TARGET_ID,
					"Jane Doe", Map.of("firstName", "Jane"));

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.SUCCESS);
			assertThat(handler.executions).isEqualTo(1);
		}

		/**
		 * The corporate and individual screens share the details, status and user-status operations
		 * but never shared a permission: an individual's record answered to INDIVIDUALS_MANAGE.
		 */
		@Test
		@DisplayName("with dual control switched off an individual's record needs the individuals permission")
		void killSwitchUsesTheIndividualPermissionForAnIndividual() throws Exception {

			when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(false);
			var individual = Participant.builder().name("Jane Person")
					.participantType(ParticipantType.INDIVIDUAL).build();
			individual.setId("individual-1");
			when(participantService.get("individual-1")).thenReturn(Optional.of(individual));

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.CLIENT_MAINTAIN_INITIATE, SystemPermission.CORPORATE_USERS_MANAGE);
			assertThrows(ValidationException.class, () ->
					service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, "individual-1", TARGET_ID,
							"Jane Person", Map.of("firstName", "Jane")));
			assertThat(handler.executions).isZero();

			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID,
					SystemPermission.CLIENT_MAINTAIN_INITIATE, SystemPermission.INDIVIDUALS_MANAGE);
			var response = service.submit(BackOfficeOperation.UPDATE_USER_DETAILS, "individual-1", TARGET_ID,
					"Jane Person", Map.of("firstName", "Jane"));

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.SUCCESS);
			assertThat(handler.executions).isEqualTo(1);
		}

		/**
		 * A "corporate user" captured against the bank's own participant would be created as a
		 * back-office login carrying whatever roles the payload names — the admin Users screen's job.
		 * Refused whichever way the switch is set, before the handler is even asked.
		 */
		@Test
		@DisplayName("the bank's own participant is never a valid target")
		void aBackOfficeParticipantIsNeverAValidTarget() {

			var bank = Participant.builder().name("InnBucks MicroBank")
					.participantType(ParticipantType.BACK_OFFICE).build();
			bank.setId("bank");
			when(participantService.get("bank")).thenReturn(Optional.of(bank));
			handler = new RecordingHandler(BackOfficeOperation.CREATE_CORPORATE_USER);
			setUpServiceWith(handler);
			MockSecurityContext.setUserWithIdAndPermissions(MAKER_ID, SystemPermission.ONBOARDING_INITIATE,
					SystemPermission.CORPORATE_USERS_MANAGE);

			for (boolean enabled : new boolean[] {true, false}) {
				// lenient: the refusal comes BEFORE the switch is even consulted, which is the point
				lenient().when(serviceConfig.isOnboardingMakerCheckerEnabled()).thenReturn(enabled);

				var thrown = assertThrows(ValidationException.class, () ->
						service.submit(BackOfficeOperation.CREATE_CORPORATE_USER, "bank", null, "admin2",
								Map.of("username", "admin2")));

				assertThat(thrown.getMessage()).contains("Back office users");
			}
			assertThat(handler.executions).isZero();
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
			verify(repository, never()).saveAndFlush(any(BackOfficeChangeRequest.class));
			assertAuditedWithResult(AuditAction.ONBOARDING_REQUEST_INITIATED, AuditResult.DENIED);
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

			// Naming it — in the words the queue uses — is the difference between a maker knowing where
			// to look and guessing.
			assertThat(thrown.getMessage()).contains("A request to change user details is already awaiting approval");
			assertAuditedWithResult(AuditAction.CLIENT_MAINTENANCE_REQUEST_INITIATED, AuditResult.DENIED);
		}
	}

	@Nested
	@DisplayName("processApproval")
	class ProcessApproval {

		@BeforeEach
		void authenticateChecker() {
			var checker = MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID,
					SystemPermission.CLIENT_MAINTAIN_APPROVE);
			checker.setFirstName("Prudence");
			checker.setLastName("Checker");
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
			assertThat(result.getApprovedBy())
					.as("the second pair of eyes is recorded on the request, not only in the audit trail")
					.containsExactly("Prudence Checker");
			assertAudited(AuditAction.CLIENT_MAINTENANCE_REQUEST_COMPLETED);
		}

		/**
		 * The client hears about a change to their own profile from the bank, not by noticing it. The
		 * facts are read before the handler runs (a removed account cannot be read afterwards) and the
		 * email is handed over only once the change applied.
		 */
		@Test
		@DisplayName("tells the client once the approved change has applied")
		void tellsTheClientOnceApplied() {

			approvalSucceeds(approvedAction());
			var notices = List.of(ClientNotice.to("Jane", "Your online banking details have been changed.",
					"jane@client.test"));
			when(clientNotices.prepare(any(BackOfficeChangeRequest.class))).thenAnswer(inv -> {
				assertThat(handler.executions).as("read from the record BEFORE it changes").isZero();
				return notices;
			});

			service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			verify(clientNotices).sendAfterCommit(notices);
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
		 * The officer has to be told WHY, and the reason arrives WRAPPED.
		 *
		 * <p>Handlers reach the client services through Spring proxies, and a checked exception
		 * crossing a CGLIB proxy comes back as an {@link java.lang.reflect.UndeclaredThrowableException}
		 * whose own message is null. An {@code instanceof ValidationException} at the catch sees the
		 * wrapper, not the exception — so in the live app EVERY validation failure was recorded as the
		 * generic sentence, telling the officer to capture it again "once the problem is understood"
		 * while withholding the one sentence that explained it. Found in QA: a duplicate username
		 * failed with "could not be applied: null" and a message that named nothing.
		 */
		@Test
		@DisplayName("the real reason survives a proxy wrapper onto the row")
		void wrappedValidationFailureKeepsItsReason() {

			approvalSucceeds(approvedAction());
			handler.executeFailure = new java.lang.reflect.UndeclaredThrowableException(
					new ValidationException("The username qa.mc.race is already taken"));

			var result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.FAILED);
			assertThat(result.getFailureMessage())
					.as("the officer must be told what actually went wrong")
					.isEqualTo("The username qa.mc.race is already taken");
		}

		/**
		 * The counterpart: an UNPLANNED failure's message is written for a developer and may name
		 * internals, so it must NOT be echoed onto a screen an officer reads.
		 */
		@Test
		@DisplayName("an unexpected failure keeps the neutral wording")
		void unexpectedFailureIsNotEchoedToTheOfficer() {

			approvalSucceeds(approvedAction());
			handler.executeFailure = new IllegalStateException("could not open JDBC connection at 10.0.0.4");

			var result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(result.getFailureMessage()).doesNotContain("10.0.0.4");
			// It must still ASK for something. Every surface already says the change was approved and
			// not applied, so this line's job is the next step, not a second telling of the first.
			assertThat(result.getFailureMessage()).contains("Capture the change again");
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
			// A failure the maker alone hears about waits for their return from leave.
			verify(userService).getClientUsersByPermission(any(), eq(SystemPermission.CLIENT_MAINTAIN_APPROVE));

			verify(auditEventPublisher, atLeastOnce()).publish(auditEventCaptor.capture());
			var failure = auditEventCaptor.getAllValues().stream()
					.filter(event -> AuditAction.CLIENT_MAINTENANCE_REQUEST_FAILED == event.getAction())
					.findFirst();
			assertThat(failure).isPresent();
			// A failure recorded as a success is a failure nobody will ever search for.
			assertThat(failure.get().getResult()).isEqualTo(AuditResult.FAILURE);
		}

		@Test
		@DisplayName("a change that did not apply tells the client nothing")
		void aFailedChangeTellsTheClientNothing() {

			approvalSucceeds(approvedAction());
			handler.executeFailure = new IllegalStateException("bank rejected the account");
			when(clientNotices.prepare(any(BackOfficeChangeRequest.class))).thenReturn(List.of(
					ClientNotice.to("Jane", "An account has been linked to your online banking profile.",
							"jane@client.test")));

			var result = service.processApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF001").token("123456")
					.status(ApprovalStatus.APPROVED).build());

			assertThat(result.getStatus()).isEqualTo(BackOfficeChangeRequestStatus.FAILED);
			verify(clientNotices, never()).sendAfterCommit(any());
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
			assertThat(result.getRejectedBy()).containsExactly("Prudence Checker");
			assertThat(result.getProcessed()).as("the decision time is recorded on a rejection too").isNotNull();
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

	/**
	 * The two reads behind the failure surfaces — the attention chip, the dashboard card and the
	 * banner on a client's own page.
	 *
	 * <p>What is worth pinning here is the SCOPING, because it is the one thing that differs between
	 * the two counts and it differs deliberately. A pending request is somebody's queue; a request
	 * that was approved and then failed to apply is nobody's, and scoping that to the maker's
	 * department would hide a client record the bank believes it changed and did not.
	 */
	@Nested
	@DisplayName("the failure surfaces")
	class FailureSurfaces {

		private static final String OPS_DEPARTMENT = "group-ops";

		@Test
		@DisplayName("the not-applied count ignores the viewer's department, even when segregation is on")
		void failedCountIsNeverDepartmentScoped() {

			// Everything that would scope the PENDING count: segregation on, an approver, a department.
			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, OPS_DEPARTMENT,
					SystemPermission.CLIENT_MAINTAIN_APPROVE);
			when(repository.countByStatusAndProcessedAfter(eq(BackOfficeChangeRequestStatus.FAILED), any()))
					.thenReturn(4L);

			assertThat(service.countFailed()).isEqualTo(4L);

			// The scoped query must not be the one that answered — a department-scoped failure count
			// is a failure only one team can see, and nobody is being asked to look.
			verify(repository, never()).countQueueForGroup(any(), anyString());
		}

		/**
		 * FAILED is terminal and nothing ever clears it — the remedy writes a NEW row — so an all-time
		 * count climbs for ever and the chip it feeds stops being read. The window is what keeps it an
		 * alarm, and it is keyed on when the change was DECIDED, never on when it was captured: a
		 * request captured last week and approved this morning failed this morning.
		 */
		@Test
		@DisplayName("the not-applied count looks back a bounded window, keyed on the decision")
		void failedCountIsWindowedOnTheDecisionTime() {

			MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID, SystemPermission.ONBOARDING_VIEW);
			var cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
			when(repository.countByStatusAndProcessedAfter(eq(BackOfficeChangeRequestStatus.FAILED),
					cutoff.capture())).thenReturn(1L);

			assertThat(service.countFailed()).isEqualTo(1L);

			// An unbounded count would answer a different question from the one the screen asks.
			verify(repository, never()).countByStatus(BackOfficeChangeRequestStatus.FAILED);
			assertThat(cutoff.getValue())
					.as("the window must be in the recent past, not the epoch")
					.isAfter(LocalDateTime.now().minusDays(3))
					.isBefore(LocalDateTime.now());
		}

		@Test
		@DisplayName("the pending count stays department-scoped — the difference is deliberate")
		void pendingCountRemainsDepartmentScoped() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, OPS_DEPARTMENT,
					SystemPermission.CLIENT_MAINTAIN_APPROVE);
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
			when(repository.countQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					OPS_DEPARTMENT)).thenReturn(2L);

			assertThat(service.countPending()).isEqualTo(2L);
			verify(repository, never()).countByStatus(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
		}

		/**
		 * WHICH states the client's page declares, and which failures are still recent enough to
		 * declare, are both decided in the query — see the repository test. What is pinned here is
		 * that the client read is handed the SAME window the count uses: unwindowed, a failure sat on
		 * a client's header for ever while the chip counting the same thing had long stopped
		 * mentioning it, and the two surfaces told different stories about one incident.
		 */
		@Test
		@DisplayName("a client's outstanding changes are windowed on the same recent past as the count")
		void clientReadReturnsOnlyTheOutstandingStates() {

			MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID, SystemPermission.ONBOARDING_VIEW);
			var waiting = pendingRequest();
			var failed = pendingRequest();
			failed.setStatus(BackOfficeChangeRequestStatus.FAILED);
			failed.setFailureMessage("Username already exists");

			var failedSince = ArgumentCaptor.forClass(LocalDateTime.class);
			when(repository.findOutstandingForClient(eq(CLIENT_ID), failedSince.capture()))
					.thenReturn(List.of(waiting, failed));
			when(userService.getRepository()).thenReturn(userRepository);
			when(userRepository.findAllById(any())).thenReturn(List.of());

			var outstanding = service.getOpenAndFailedForClient(CLIENT_ID);

			assertThat(outstanding).hasSize(2);
			assertThat(outstanding).extracting(dto -> dto.getStatus())
					.containsExactly(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION.name(),
							BackOfficeChangeRequestStatus.FAILED.name());
			assertThat(failedSince.getValue())
					.as("the window must be in the recent past, not the epoch")
					.isAfter(LocalDateTime.now().minusDays(3))
					.isBefore(LocalDateTime.now());
			// The WAITING row came back from a query that windows only the failures — a capture
			// nobody has decided is live work however long it has been there.
			assertThat(outstanding).extracting(dto -> dto.getStatus())
					.contains(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION.name());
		}

		/**
		 * The request page links back to the client, and corporates and individuals live under
		 * different paths — so the type has to travel with the single request or the link cannot be
		 * built. The queue deliberately does NOT carry it: a participant lookup per row on the busiest
		 * read here, to build a link the queue does not show.
		 */
		@Test
		@DisplayName("one request carries the client type; a queue page does not")
		void clientTypeTravelsWithASingleRequestOnly() {

			MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID, SystemPermission.ONBOARDING_VIEW);
			var request = pendingRequest();

			assertThat(service.toDto(request).getClientType()).isEqualTo("CORPORATE");

			when(userService.getRepository()).thenReturn(userRepository);
			when(userRepository.findAllById(any())).thenReturn(List.of());
			assertThat(service.toDtos(List.of(request)))
					.singleElement()
					.extracting(BackOfficeChangeRequestDto::getClientType)
					.isNull();
		}

		@Test
		@DisplayName("no client, no query")
		void blankClientAsksTheDatabaseNothing() {

			assertThat(service.getOpenAndFailedForClient(" ")).isEmpty();
			verifyNoInteractions(repository);
		}
	}

	/**
	 * What the filter bar sends versus what the query is handed. Every one of these is a conversion
	 * that looks like a formality and is not: get one wrong and the screen quietly answers a different
	 * question from the one the officer asked.
	 */
	@Nested
	@DisplayName("the queue filter bar")
	class QueueFilters {

		@BeforeEach
		void unscopedViewer() {
			MockSecurityContext.setUserWithIdAndPermissions(CHECKER_ID, SystemPermission.ONBOARDING_VIEW);
			// lenient: the department-scoped case below deliberately never reaches this query.
			lenient().when(repository.searchQueue(any(), any(), any(), any(), any(), any()))
					.thenReturn(new PageImpl<>(List.of()));
		}

		private void search(String term, LocalDate from, LocalDate to) {
			service.getQueue(null, null, term, from, to, PageRequest.of(0, 10));
		}

		@Test
		@DisplayName("an empty box is NO filter, never a search for the empty string")
		void blankSearchBecomesNull() {

			// A blank term passed through as "" would LIKE '%%' and match everything — which looks like
			// it worked, so nobody would notice the box does nothing.
			search("   ", null, null);

			verify(repository).searchQueue(isNull(), isNull(), isNull(), isNull(), isNull(), any());
		}

		@Test
		@DisplayName("a term a user typed is data, not LIKE syntax")
		void wildcardsInTheTermAreEscaped() {

			// Unescaped, a stray % silently widens the officer's search to everything.
			search("100%", null, null);

			var term = ArgumentCaptor.forClass(String.class);
			verify(repository).searchQueue(isNull(), isNull(), term.capture(), isNull(), isNull(), any());
			assertThat(term.getValue()).isEqualTo("100\\%");
		}

		@Test
		@DisplayName("the upper bound covers the WHOLE of the last day")
		void theWindowIsHalfOpenOnTheUpperBound() {

			search(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

			var from = ArgumentCaptor.forClass(LocalDateTime.class);
			var to = ArgumentCaptor.forClass(LocalDateTime.class);
			verify(repository).searchQueue(isNull(), isNull(), isNull(), from.capture(), to.capture(), any());

			assertThat(from.getValue()).isEqualTo(LocalDate.of(2026, 3, 1).atStartOfDay());
			// The START of 1 April — anything captured during 31 March is still inside.
			assertThat(to.getValue()).isEqualTo(LocalDate.of(2026, 4, 1).atStartOfDay());
		}

		@Test
		@DisplayName("the open queue reads oldest first, history newest first")
		void orderingFollowsTheStatusBeingViewed() {

			service.getQueue(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null,
					PageRequest.of(0, 10));
			var open = ArgumentCaptor.forClass(Pageable.class);
			verify(repository).searchQueue(any(), any(), any(), any(), any(), open.capture());

			// Oldest first is a fairness rule: newest-first buries whoever has waited longest.
			assertThat(open.getValue().getSort().getOrderFor("created").getDirection())
					.isEqualTo(Sort.Direction.ASC);

			service.getQueue(BackOfficeChangeRequestStatus.COMPLETED, null, null, null, null,
					PageRequest.of(0, 10));
			var history = ArgumentCaptor.forClass(Pageable.class);
			verify(repository, atLeastOnce())
					.searchQueue(any(), any(), any(), any(), any(), history.capture());
			assertThat(history.getValue().getSort().getOrderFor("created").getDirection())
					.isEqualTo(Sort.Direction.DESC);
		}

		@Test
		@DisplayName("a department-scoped checker searches only their own department")
		void scopedViewerUsesTheScopedQuery() {

			MockSecurityContext.setUserWithIdPermissionsAndGroup(CHECKER_ID, "group-ops",
					SystemPermission.CLIENT_MAINTAIN_APPROVE);
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);
			when(repository.searchQueueForGroup(any(), any(), any(), any(), any(), any(), any()))
					.thenReturn(new PageImpl<>(List.of()));

			search("acme", null, null);

			// The filter bar must not become a way around segregation.
			verify(repository).searchQueueForGroup(eq("group-ops"), isNull(), isNull(), eq("acme"),
					isNull(), isNull(), any());
			verify(repository, never()).searchQueue(any(), any(), any(), any(), any(), any());
		}
	}

	/** Rebuilds the service around a different handler, for the operations the default one does not cover. */
	private void setUpServiceWith(BackOfficeChangeHandler replacement) {

		var approvalDelegator = new ApprovalDelegator(actionService, authorizationService, auditEventPublisher);
		service = new BackOfficeChangeRequestServiceImpl(repository, List.of(replacement), actionService,
				authorizationService, approvalDelegator, auditEventPublisher, notificationService,
				userService, participantService, new BackOfficeChangeRequestMapper(new ObjectMapper()),
				serviceConfig, systemSettingService, new ObjectMapper(), clientNotices);
	}
}
