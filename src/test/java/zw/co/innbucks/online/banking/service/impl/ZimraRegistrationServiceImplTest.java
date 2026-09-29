package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.ZimraRegistrationStatus;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.ZimraRegistrationRequest;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ZimraRegistrationRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.UtilityService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The corporate's own ZIMRA registration: what may be captured, by whom, and what ZIMRA's answer does to
 * the local records. The two rules worth stating: the participant is ALWAYS the active profile (never a
 * body value), and the SIGN_UP is sent from the confirmation, never from the capture.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ZimraRegistrationServiceImplTest {

	@Mock private ZimraRegistrationRequestRepository repository;
	@Mock private ParticipantService                 participantService;
	@Mock private ClientAccountService               clientAccountService;
	@Mock private ClientAccountRepository            clientAccountRepository;
	@Mock private UtilityService                     utilityService;
	@Mock private AuthorizationService               authorizationService;
	@Mock private ActionService                      actionService;
	@Mock private ClientFeatureService               clientFeatureService;
	@Mock private AuditEventPublisher                auditEventPublisher;
	@Mock private PlatformTransactionManager         transactionManager;

	private ZimraRegistrationServiceImpl service;

	private Participant   participant;
	private ClientAccount registered;
	private ClientAccount other;
	private ClientAccount wallet;
	private ClientAccount readOnly;

	@BeforeEach
	void setUp() {
		lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
		service = new ZimraRegistrationServiceImpl(repository, participantService, clientAccountService,
				clientAccountRepository, utilityService, authorizationService, actionService,
				new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				clientFeatureService, auditEventPublisher, new TransactionTemplate(transactionManager));

		// A BASIC corporate, already registered with one nominated account: proves the forcing to SIMPLE
		// happens in the engine (this service never looks at the auth type) and gives every test a
		// "before" to compare against.
		participant = TestFixtures.participant(AuthType.BASIC);
		participant.setParticipantType(ParticipantType.CORPORATE);
		participant.setTin("1001129313");
		participant.setTaxpayerName("Acme Corp (Pvt) Ltd");

		registered = account("1000000001", Currency.USD, "1000****0001");
		registered.setZimraTaxAccount(true);
		other = account("1000000002", Currency.ZWG, "1000****0002");
		wallet = account("263771234567", Currency.USD, "2637****4567");
		wallet.setAccountType("WALLET");
		readOnly = account("1000000003", Currency.USD, "1000****0003");
		readOnly.setReadOnlyAccount(true);

		lenient().when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
		lenient().when(clientFeatureService.isEnabled(ClientFeature.ZIMRA_DOMESTIC_TAX, participant)).thenReturn(true);
		// The eligible set: what the shared filter returns (the wallet and the read-only account are NOT in it).
		lenient().when(clientAccountService.getZimraEligibleAccounts(TestFixtures.PARTICIPANT_ID))
				.thenReturn(List.of(registered, other));
		lenient().when(clientAccountRepository.findAllByParticipantIdAndZimraTaxAccountTrue(TestFixtures.PARTICIPANT_ID))
				.thenReturn(List.of(registered));
		// Completing a registration re-reads each nominated account by id before flagging it.
		for (var fixture : List.of(registered, other, wallet, readOnly)) {
			lenient().when(clientAccountService.get(fixture.getId())).thenReturn(Optional.of(fixture));
		}
		lenient().when(repository.findAllByParticipantIdAndStatus(anyString(), any())).thenReturn(List.of());
		lenient().when(repository.saveAndFlush(any(ZimraRegistrationRequest.class)))
				.thenAnswer(TestFixtures.assignIdOnSave("request-1"));
		lenient().when(repository.findById(anyString())).thenAnswer(invocation -> Optional.of(
				ZimraRegistrationRequest.builder().status(ZimraRegistrationStatus.INITIATED).build()));
	}

	private static ClientAccount account(String number, Currency currency, String mask) {
		var account = TestFixtures.clientAccount(number, currency);
		account.setMask(mask);
		return account;
	}

	private void queueAccepts() {
		when(authorizationService.initiateAction(any(QueuedAction.class)))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		when(authorizationService.initiateActionApproval(any(QueuedAction.class)))
				.thenReturn(ActionResponseDto.builder().responseCode("00").actionId("action-1")
						.reference("REF001").twoFactorAuthEnabled(true).build());
	}

	private static TransactionDto verified(String name) {
		var data = new HashMap<String, Object>();
		data.put("BILL_DETAILS", name);
		return TransactionDto.builder().responseCode("000").additionalData(data).build();
	}

	private static ZimraRegistrationCaptureDto capture(String tin, ClientAccount... accounts) {
		var ids = new ArrayList<String>();
		for (var account : accounts) ids.add(account.getId());
		return ZimraRegistrationCaptureDto.builder().tin(tin).accountIds(ids).build();
	}

	private ZimraRegistrationRequest savedRequest() {
		var captor = ArgumentCaptor.forClass(ZimraRegistrationRequest.class);
		verify(repository).saveAndFlush(captor.capture());
		return captor.getValue();
	}

	@Nested
	@DisplayName("initiate() — capture")
	class Initiate {

		@Test
		void participantIsTheActiveProfileNeverABodyValue() {
			queueAccepts();

			var response = service.initiate(capture("1001129313", registered, other));

			assertThat(response.getResponseCode()).isEqualTo("00");
			assertThat(savedRequest().getParticipantId()).isEqualTo(TestFixtures.PARTICIPANT_ID);
			// The DTO has no participant field at all — the only id it could ever act on is the session's.
			assertThat(ZimraRegistrationCaptureDto.class.getDeclaredFields())
					.extracting(java.lang.reflect.Field::getName)
					.containsExactlyInAnyOrder("tin", "accountIds");
		}

		@Test
		void signUpIsNeverSentAtCapture() {
			queueAccepts();

			service.initiate(capture("1001129313", registered, other));

			verify(utilityService, never()).registerTaxpayerAccounts(anyString(), anyList());
			var request = savedRequest();
			assertThat(request.getStatus()).isEqualTo(ZimraRegistrationStatus.INITIATED);
			assertThat(request.getPreviousTin()).isEqualTo("1001129313");
			assertThat(request.getPreviousAccountIds()).containsExactly(registered.getId());
			assertThat(request.getAccountIds()).containsExactlyInAnyOrder(registered.getId(), other.getId());
			// Flags untouched until ZIMRA says yes.
			assertThat(other.isZimraTaxAccount()).isFalse();
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.ZIMRA_REGISTRATION_INITIATED),
					eq("ZimraRegistration"), eq("request-1"), any());
		}

		@Test
		void foreignWalletAndReadOnlyAccountsAreRefused() {
			var foreign = account("9000000009", Currency.USD, "9000****0009");
			foreign.setParticipantId("someone-else");

			for (var refused : List.of(foreign, wallet, readOnly)) {
				assertThatThrownBy(() -> service.initiate(capture("1001129313", registered, refused)))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("not eligible");
			}
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
			verify(auditEventPublisher, org.mockito.Mockito.times(3))
					.publishDenied(eq(AuditAction.ZIMRA_REGISTRATION_INITIATED), anyString(), any());
		}

		@Test
		void changedTinIsReVerifiedServerSideAndTheAggregatorsNameIsSnapshotted() {
			when(utilityService.verifyTaxpayer("2002002002")).thenReturn(verified("New Name Ltd"));
			queueAccepts();

			service.initiate(capture("2002002002", registered));

			var request = savedRequest();
			assertThat(request.getTin()).isEqualTo("2002002002");
			assertThat(request.getPreviousTin()).isEqualTo("1001129313");
			assertThat(request.getTaxpayerName()).isEqualTo("New Name Ltd");
			// Nothing on the participant moves at capture.
			assertThat(participant.getTin()).isEqualTo("1001129313");
		}

		@Test
		void unchangedTinIsNotReVerified() {
			queueAccepts();

			service.initiate(capture("1001129313", registered, other));

			verify(utilityService, never()).verifyTaxpayer(anyString());
			assertThat(savedRequest().getTaxpayerName()).isEqualTo("Acme Corp (Pvt) Ltd");
		}

		@Test
		void changedTinThatFailsVerificationIsRefusedWithNoQueuedAction() {
			when(utilityService.verifyTaxpayer("2002002002")).thenReturn(TransactionDto.builder()
					.responseCode("004").responseDescription("Taxpayer not found").build());

			assertThatThrownBy(() -> service.initiate(capture("2002002002", registered)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Taxpayer not found");

			verify(repository, never()).saveAndFlush(any());
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
			verify(auditEventPublisher).publishDenied(eq(AuditAction.ZIMRA_REGISTRATION_INITIATED),
					org.mockito.ArgumentMatchers.contains("Taxpayer not found"), any());
		}

		@Test
		void sameTinAndSameSetIsANoOp() {
			assertThatThrownBy(() -> service.initiate(capture("1001129313", registered)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("No changes");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
		}

		@Test
		void emptySelectionIsRefused() {
			assertThatThrownBy(() -> service.initiate(ZimraRegistrationCaptureDto.builder()
					.tin("1001129313").accountIds(List.of()).build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("At least one account");
		}

		@Test
		void sameSetWithANewTinIsAllowed() {
			when(utilityService.verifyTaxpayer("2002002002")).thenReturn(verified("New Name Ltd"));
			queueAccepts();

			var response = service.initiate(capture("2002002002", registered));

			assertThat(response.getResponseCode()).isEqualTo("00");
		}

		@Test
		void featureOffIsRefusedAndRecordedAsDenied() {
			when(clientFeatureService.isEnabled(ClientFeature.ZIMRA_DOMESTIC_TAX, participant)).thenReturn(false);

			var response = service.initiate(capture("1001129313", registered, other));

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("not available");
			verify(auditEventPublisher).publishDenied(eq(AuditAction.ZIMRA_REGISTRATION_INITIATED), anyString(), any());
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
		}

		@Test
		void individualIsRefusedAndRecordedAsDenied() {
			participant.setParticipantType(ParticipantType.INDIVIDUAL);

			var response = service.initiate(capture("1001129313", registered, other));

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("corporate");
			verify(auditEventPublisher).publishDenied(eq(AuditAction.ZIMRA_REGISTRATION_INITIATED), anyString(), any());
		}

		@Test
		void approveOnlyUserIsRefusedAndRecordedAsDenied() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			var response = service.initiate(capture("1001129313", registered, other));

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("permission");
			verify(auditEventPublisher).publishDenied(eq(AuditAction.ZIMRA_REGISTRATION_INITIATED), anyString(), any());
		}

		@Test
		void earlierInitiatedRequestIsCancelledWithItsActionOnReCapture() {
			var earlier = ZimraRegistrationRequest.builder().participantId(TestFixtures.PARTICIPANT_ID)
					.status(ZimraRegistrationStatus.INITIATED).tin("1001129313").build();
			earlier.setId("earlier");
			var earlierAction = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			when(repository.findAllByParticipantIdAndStatus(TestFixtures.PARTICIPANT_ID, ZimraRegistrationStatus.INITIATED))
					.thenReturn(List.of(earlier));
			when(repository.findById("earlier")).thenReturn(Optional.of(earlier));
			when(actionService.getActionByResource("earlier", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(earlierAction));
			queueAccepts();

			service.initiate(capture("1001129313", registered, other));

			assertThat(earlier.getStatus()).isEqualTo(ZimraRegistrationStatus.CANCELLED);
			assertThat(earlierAction.getStatus()).isEqualTo(ActionStatus.CANCELLED);
			verify(actionService).put(earlierAction);
		}

		@Test
		void queueThrowingLeavesNoInitiatedOrphan() {
			when(authorizationService.initiateAction(any(QueuedAction.class)))
					.thenThrow(new RuntimeException("You have reached the limit for pending requests"));

			assertThatThrownBy(() -> service.initiate(capture("1001129313", registered, other)))
					.hasMessageContaining("limit");

			var captor = ArgumentCaptor.forClass(ZimraRegistrationRequest.class);
			verify(repository, org.mockito.Mockito.atLeast(2)).saveAndFlush(captor.capture());
			assertThat(captor.getValue().getStatus()).isEqualTo(ZimraRegistrationStatus.FAILED);
			assertThat(captor.getValue().getResponseDescription()).contains("limit");
		}

		@Test
		void softRefusalFromTheQueueClosesTheRequest() {
			when(authorizationService.initiateAction(any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode("03")
							.responseDescription("User unauthorized for requested action").build());

			var response = service.initiate(capture("1001129313", registered, other));

			assertThat(response.getResponseCode()).isEqualTo("03");
			var captor = ArgumentCaptor.forClass(ZimraRegistrationRequest.class);
			verify(repository, org.mockito.Mockito.atLeast(2)).saveAndFlush(captor.capture());
			assertThat(captor.getValue().getStatus()).isEqualTo(ZimraRegistrationStatus.FAILED);
			verify(authorizationService, never()).initiateActionApproval(any());
		}

		@Test
		void refusedTokenIssueClosesTheRequestAndCancelsThePendingAction() {
			when(authorizationService.initiateAction(any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(authorizationService.initiateActionApproval(any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode("03")
							.responseDescription("User unauthorized for requested action").build());

			var response = service.initiate(capture("1001129313", registered, other));

			assertThat(response.getResponseCode()).isEqualTo("03");
			var actionCaptor = ArgumentCaptor.forClass(QueuedAction.class);
			verify(actionService).put(actionCaptor.capture());
			assertThat(actionCaptor.getValue().getStatus()).isEqualTo(ActionStatus.CANCELLED);
		}
	}

	@Nested
	@DisplayName("processApproval() — the confirmation sends SIGN_UP")
	class Approve {

		private ZimraRegistrationRequest request;
		private QueuedAction             action;

		@BeforeEach
		void pending() {
			request = ZimraRegistrationRequest.builder()
					.participantId(TestFixtures.PARTICIPANT_ID)
					.tin("2002002002").previousTin("1001129313").taxpayerName("New Name Ltd")
					.accountIds(List.of(other.getId()))
					.previousAccountIds(List.of(registered.getId()))
					.status(ZimraRegistrationStatus.INITIATED)
					.initiatedBy(TestFixtures.USER_ID)
					.build();
			request.setId("request-1");
			action = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			action.setResourceId("request-1");

			lenient().when(actionService.getAndValidateAction("action-1", TestFixtures.PARTICIPANT_ID)).thenReturn(action);
			lenient().when(repository.findFirstByIdAndParticipantId("request-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(request));
			lenient().when(repository.findById("request-1")).thenReturn(Optional.of(request));
			lenient().when(clientAccountService.put(any(ClientAccount.class))).thenAnswer(i -> i.getArgument(0));
			lenient().when(participantService.put(any(Participant.class))).thenAnswer(i -> i.getArgument(0));
		}

		private ActionApprovalRequest approval(String token) {
			return ActionApprovalRequest.builder().actionId("action-1").reference("REF001").token(token)
					.status(ApprovalStatus.APPROVED).build();
		}

		private void engineApproves() {
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		}

		@Test
		void signUpCarriesTheNominatedAccountsAndReplacesTheFlags() {
			engineApproves();
			when(utilityService.registerTaxpayerAccounts(eq("2002002002"), anyList()))
					.thenReturn(TransactionDto.builder().responseCode("000").upstreamReference("ZM-1")
							.additionalData(Map.of("BILL_DETAILS", "New Name Ltd")).build());

			var result = service.processApproval(approval("123456"));

			@SuppressWarnings("unchecked")
			ArgumentCaptor<List<Map<String, String>>> sent = ArgumentCaptor.forClass(List.class);
			verify(utilityService).registerTaxpayerAccounts(eq("2002002002"), sent.capture());
			assertThat(sent.getValue()).containsExactly(Map.of("accountNumber", "1000000002", "currency", "ZWG"));

			assertThat(result.getStatus()).isEqualTo(ZimraRegistrationStatus.COMPLETED);
			assertThat(result.getUpstreamReference()).isEqualTo("ZM-1");
			assertThat(participant.getTin()).isEqualTo("2002002002");
			assertThat(participant.getTaxpayerName()).isEqualTo("New Name Ltd");
			assertThat(registered.isZimraTaxAccount()).as("left out of the set → deregistered").isFalse();
			assertThat(other.isZimraTaxAccount()).as("nominated → registered").isTrue();
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.ZIMRA_REGISTRATION_COMPLETED),
					eq("ZimraRegistration"), eq("request-1"), any());
		}

		@Test
		void nullTokenCompletesWhenTwoFactorIsOff() {
			action.setTwoFactorAuthEnabled(false);
			engineApproves();
			when(utilityService.registerTaxpayerAccounts(anyString(), anyList()))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			var result = service.processApproval(approval(null));

			assertThat(result.getStatus()).isEqualTo(ZimraRegistrationStatus.COMPLETED);
		}

		@Test
		void declineLeavesEveryRecordUntouched() {
			engineApproves();
			when(utilityService.registerTaxpayerAccounts(anyString(), anyList()))
					.thenReturn(TransactionDto.builder().responseCode("006")
							.responseDescription("Account not permitted").build());

			var result = service.processApproval(approval("123456"));

			assertThat(result.getStatus()).isEqualTo(ZimraRegistrationStatus.FAILED);
			assertThat(result.isOutcomeUnknown()).isFalse();
			assertThat(result.getResponseDescription()).isEqualTo("ZIMRA declined the registration: Account not permitted");
			assertThat(participant.getTin()).isEqualTo("1001129313");
			assertThat(registered.isZimraTaxAccount()).isTrue();
			assertThat(other.isZimraTaxAccount()).isFalse();
			verify(auditEventPublisher).publishFailure(eq(AuditAction.ZIMRA_REGISTRATION_FAILED), anyString(), any());
			verify(participantService, never()).put(any(Participant.class));
		}

		@Test
		void serviceErrorOrThrowIsAnUnknownOutcomeNotADecline() {
			engineApproves();
			when(utilityService.registerTaxpayerAccounts(anyString(), anyList()))
					.thenReturn(TransactionDto.builder().responseCode("096").responseDescription("Service error").build());

			var result = service.processApproval(approval("123456"));

			assertThat(result.getStatus()).isEqualTo(ZimraRegistrationStatus.FAILED);
			assertThat(result.isOutcomeUnknown()).isTrue();
			assertThat(result.getResponseDescription()).isEqualTo(ZimraRegistrationServiceImpl.OUTCOME_UNKNOWN_MESSAGE);
			assertThat(participant.getTin()).isEqualTo("1001129313");
		}

		@Test
		void aggregatorThrowingNeverEscapesAndIsAnUnknownOutcome() {
			engineApproves();
			when(utilityService.registerTaxpayerAccounts(anyString(), anyList()))
					.thenThrow(new RuntimeException("connection reset"));

			var result = service.processApproval(approval("123456"));

			assertThat(result.getStatus()).isEqualTo(ZimraRegistrationStatus.FAILED);
			assertThat(result.isOutcomeUnknown()).isTrue();
			assertThat(result.getResponseCode()).as("never the decline code for a don't-know").isNull();
			assertThat(registered.isZimraTaxAccount()).isTrue();
		}

		@Test
		void accountNoLongerEligibleAtConfirmationIsADefinitiveRefusalWithNoSignUp() {
			engineApproves();
			// The nominated account was made read-only while the capture waited.
			when(clientAccountService.getZimraEligibleAccounts(TestFixtures.PARTICIPANT_ID)).thenReturn(List.of(registered));

			var result = service.processApproval(approval("123456"));

			assertThat(result.getStatus()).isEqualTo(ZimraRegistrationStatus.FAILED);
			assertThat(result.isOutcomeUnknown()).isFalse();
			assertThat(result.getResponseDescription()).contains("no longer eligible");
			verify(utilityService, never()).registerTaxpayerAccounts(anyString(), anyList());
		}

		@Test
		void engineRefusalDoesNotSendSignUp() {
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("03")
							.responseDescription("User unauthorized for requested action").build());

			assertThatThrownBy(() -> service.processApproval(approval("123456")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("unauthorized");
			verify(utilityService, never()).registerTaxpayerAccounts(anyString(), anyList());
			assertThat(request.getStatus()).isEqualTo(ZimraRegistrationStatus.INITIATED);
		}

		@Test
		void anAlreadyDecidedRequestIsNotConfirmedTwice() {
			request.setStatus(ZimraRegistrationStatus.COMPLETED);

			assertThatThrownBy(() -> service.processApproval(approval("123456")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");
			verify(authorizationService, never()).authorizeAction(any(), any());
		}
	}

	@Nested
	@DisplayName("cancel() and resendToken() — the initiator only")
	class CancelAndResend {

		private ZimraRegistrationRequest request;

		@BeforeEach
		void pending() {
			request = ZimraRegistrationRequest.builder().participantId(TestFixtures.PARTICIPANT_ID)
					.tin("1001129313").status(ZimraRegistrationStatus.INITIATED)
					.initiatedBy(TestFixtures.USER_ID).build();
			request.setId("request-1");
			lenient().when(repository.findFirstByIdAndParticipantId("request-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(request));
			lenient().when(repository.findById("request-1")).thenReturn(Optional.of(request));
		}

		@Test
		void initiatorCancelsAndThePendingActionIsClosed() {
			var action = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			when(actionService.getActionByResource("request-1", TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(action));

			var cancelled = service.cancel("request-1");

			assertThat(cancelled.getStatus()).isEqualTo(ZimraRegistrationStatus.CANCELLED);
			assertThat(action.getStatus()).isEqualTo(ActionStatus.CANCELLED);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.ZIMRA_REGISTRATION_CANCELLED),
					eq("ZimraRegistration"), eq("request-1"), any());
		}

		@Test
		void aColleagueCannotCancelIt() {
			MockSecurityContext.setUserWithIdAndPermissions("colleague", SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			assertThatThrownBy(() -> service.cancel("request-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only the user who captured");
			assertThat(request.getStatus()).isEqualTo(ZimraRegistrationStatus.INITIATED);
		}

		@Test
		void resendIsGatedOnTheActionKindAndTheInitiator() {
			var action = TestFixtures.queuedAction(Action.ZIMRA_REGISTRATION, AuthType.SIMPLE, TestFixtures.USER_ID);
			when(actionService.getAndValidateAction("action-1", TestFixtures.PARTICIPANT_ID)).thenReturn(action);
			var tokenRequest = new ActionTokenRequestDto();
			tokenRequest.setActionId("action-1");
			tokenRequest.setReference("REF001");
			when(authorizationService.resendActionToken(tokenRequest, false))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			assertThat(service.resendToken(tokenRequest, false).getResponseCode()).isEqualTo("00");

			MockSecurityContext.setUserWithIdAndPermissions("colleague", SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			assertThatThrownBy(() -> service.resendToken(tokenRequest, false))
					.isInstanceOf(ValidationException.class);

			// Another kind of action is not this endpoint's to resend, whoever captured it.
			MockSecurityContext.setDefaultUser();
			action.setAction(Action.ADD_BENEFICIARY);
			assertThatThrownBy(() -> service.resendToken(tokenRequest, false))
					.isInstanceOf(ValidationException.class);
		}
	}

	@Nested
	@DisplayName("verifyTin()")
	class Verify {

		@Test
		void verifiesAnyTinServerSideAndShapesTheAnswer() {
			when(utilityService.verifyTaxpayer("3003003003")).thenReturn(verified("Third Party Ltd"));

			var taxpayer = service.verifyTin("  3003003003 ");

			assertThat(taxpayer.isVerified()).isTrue();
			assertThat(taxpayer.getTin()).isEqualTo("3003003003");
			assertThat(taxpayer.getTaxpayerName()).isEqualTo("Third Party Ltd");
		}

		@Test
		void blankTinIsRefusedBeforeAnyCall() {
			assertThatThrownBy(() -> service.verifyTin("  "))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("TIN is required");
			verify(utilityService, never()).verifyTaxpayer(anyString());
		}

		@Test
		void individualCannotVerify() {
			participant.setParticipantType(ParticipantType.INDIVIDUAL);

			assertThatThrownBy(() -> service.verifyTin("3003003003"))
					.isInstanceOf(ValidationException.class);
			verify(utilityService, never()).verifyTaxpayer(anyString());
		}
	}
}
