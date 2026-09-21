package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.BeneficiaryRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class BeneficiaryServiceImplTest {

	@Mock private BeneficiaryRepository repository;
	@Mock private UserService userService;
	@Mock private ActionService actionService;
	@Mock private SystemSettingService systemSettingService;
	@Mock private ParticipantService participantService;
	@Mock private AuthProfileService authProfileService;
	@Mock private NotificationService notificationService;
	@Mock private AuthorizationService authorizationService;
	@Mock private TransactionService transactionService;
	@Mock private ClientFeatureService clientFeatureService;

	@Mock private AuditEventPublisher auditEventPublisher;

	private BeneficiaryServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new BeneficiaryServiceImpl(repository, userService, actionService, systemSettingService,
				participantService, authProfileService, notificationService, authorizationService,
				transactionService, new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				clientFeatureService, auditEventPublisher);
		// Beneficiaries are on for this client unless a test says otherwise — a bare mock returns false and
		// would trip the kill switch before the behaviour under test runs.
		lenient().when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.BENEFICIARIES))
				.thenReturn(true);
	}

	@Nested
	@DisplayName("create() — 2FA divergence by AuthType")
	class Create2FADivergence {

		@Test
		void simpleAuthTriggersImmediate2FA() {
			Beneficiary input = TestFixtures.internalBeneficiary();
			input.setStatus(BeneficiaryStatus.INITIATED);
			input.setId(null);

			Participant p = TestFixtures.participant(AuthType.SIMPLE);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(p));
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(false);
			when(transactionService.getAccountDetails(anyString(), any()))
					.thenReturn(TestFixtures.accountInquiry("000"));
			when(repository.saveAndFlush(any(Beneficiary.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto initiateResponse = ActionResponseDto.builder()
					.responseCode("00").twoFactorAuthEnabled(true).build();
			when(authorizationService.initiateAction(any())).thenReturn(initiateResponse);

			ActionResponseDto simpleApproval = ActionResponseDto.builder()
					.responseCode("00").responseDescription("2FA requested").build();
			when(authorizationService.initiateActionApproval(any())).thenReturn(simpleApproval);

			ActionResponseDto result = service.create(input);

			assertThat(result).isSameAs(simpleApproval);
			verify(authorizationService, times(1)).initiateActionApproval(any());
			// No notification path for SIMPLE — approvers not emailed
			verify(notificationService, never())
					.sendEmail(any(String[].class), anyString(), anyString(), eq(true));
		}

		@Test
		void basicAuthNotifiesApproversWithoutTriggering2FA() {
			Beneficiary input = TestFixtures.internalBeneficiary();
			input.setStatus(BeneficiaryStatus.INITIATED);

			Participant p = TestFixtures.participant(AuthType.BASIC);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(p));
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(false);
			when(transactionService.getAccountDetails(anyString(), any()))
					.thenReturn(TestFixtures.accountInquiry("000"));

			when(repository.saveAndFlush(any(Beneficiary.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("bene-generated"));
			when(repository.findById(anyString()))
					.thenAnswer(i -> Optional.of(input));

			when(authorizationService.initiateAction(any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").twoFactorAuthEnabled(true).build());

			when(userService.getClientUsersByPermission(anyString(), any()))
					.thenReturn(Collections.emptyList());

			ActionResponseDto result = service.create(input);

			assertThat(result.getResponseCode()).isEqualTo("003");
			assertThat(result.getResponseDescription()).contains("pending");
			verify(authorizationService, never()).initiateActionApproval(any());
		}
	}

	@Nested
	@DisplayName("createFromTransaction() — never triggers 2FA")
	class CreateFromTransaction {

		@Test
		void simpleAuthStillWaitsForSeparateApproval() {
			Beneficiary input = TestFixtures.internalBeneficiary();
			input.setStatus(BeneficiaryStatus.INITIATED);

			Participant p = TestFixtures.participant(AuthType.SIMPLE);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(p));
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(false);

			when(repository.saveAndFlush(any(Beneficiary.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("bene-generated"));
			when(repository.findById(anyString())).thenAnswer(i -> Optional.of(input));

			when(authorizationService.initiateAction(any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(anyString(), any()))
					.thenReturn(Collections.emptyList());

			ActionResponseDto result = service.createFromTransaction(input);

			assertThat(result.getResponseCode()).isEqualTo("003");
			verify(authorizationService, never()).initiateActionApproval(any());
		}

		@Test
		void duplicateCheckIsScopedToTheBeneficiaryCurrency() {
			Beneficiary input = TestFixtures.internalBeneficiary(); // currency ZWG
			input.setStatus(BeneficiaryStatus.INITIATED);
			Participant p = TestFixtures.participant(AuthType.SIMPLE);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(p));
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(false);
			when(repository.saveAndFlush(any(Beneficiary.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("bene-generated"));
			when(repository.findById(anyString())).thenAnswer(i -> Optional.of(input));
			when(authorizationService.initiateAction(any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(anyString(), any()))
					.thenReturn(Collections.emptyList());

			service.createFromTransaction(input);

			// currency is part of the duplicate key — the same account in another currency is allowed
			verify(repository).existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), eq(input.getAccountNumber()), eq(input.getType()),
					eq(input.getCurrency()), anyList());
		}

		@Test
		void softValidationReturnsErrorDtoWhenLimitReached() {
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(30L);

			ActionResponseDto result = service.createFromTransaction(TestFixtures.internalBeneficiary());

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("Maximum");
			verify(authorizationService, never()).initiateAction(any());
		}

		@Test
		void softValidationReturnsErrorDtoOnDuplicate() {
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(true);

			ActionResponseDto result = service.createFromTransaction(TestFixtures.internalBeneficiary());

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("already exists");
		}
	}

	@Nested
	@DisplayName("create() — hard validation")
	class HardValidation {

		@Test
		void exceedingLimitThrowsValidationException() {
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(30L);
			when(participantService.get(anyString()))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			assertThatThrownBy(() -> service.create(TestFixtures.internalBeneficiary()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Maximum");
		}

		@Test
		void duplicateBeneficiaryThrows() {
			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(true);
			when(participantService.get(anyString()))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			assertThatThrownBy(() -> service.create(TestFixtures.internalBeneficiary()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
		}

		@Test
		void rtgsMissingBankIdThrows() {
			Beneficiary b = TestFixtures.rtgsBeneficiary();
			b.setBankId(null);

			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(false);
			when(participantService.get(anyString()))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			assertThatThrownBy(() -> service.create(b))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Bank is required");
		}

		// A saved beneficiary is reused by every future transfer, so a spreadsheet number that has lost
		// digits ("9.14E+12") is refused before the duplicate check and before anything is stored.
		// It fails ahead of the participant/limit lookups, hence no stubs.
		@Test
		void spreadsheetFormattedAccountNumberThrows() {
			Beneficiary b = TestFixtures.rtgsBeneficiary();
			b.setAccountNumber("9.14E+12");

			assertThatThrownBy(() -> service.create(b))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Account number '9.14E+12'")
					.hasMessageContaining("Format the account column as Text");
			verify(repository, never()).saveAndFlush(any(Beneficiary.class));
		}

		// Spacing and a trailing ".00" are repaired, and the repaired number is what the duplicate
		// check compares (and what would be saved).
		@Test
		void accountNumberIsRepairedBeforeTheDuplicateCheck() {
			Beneficiary b = TestFixtures.rtgsBeneficiary();
			b.setAccountNumber(" 9140008952328.00 ");

			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), eq("9140008952328"), any(), any(), anyList())).thenReturn(true);
			when(participantService.get(anyString()))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));

			assertThatThrownBy(() -> service.create(b))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
		}

		@Test
		void internalAccountInquiryFailureThrows() {
			Beneficiary b = TestFixtures.internalBeneficiary();

			when(systemSettingService.getMaxBeneficiariesPerClient()).thenReturn(30);
			when(repository.countByClientIdAndStatusIn(anyString(), anyList())).thenReturn(0L);
			when(repository.existsByClientIdAndAccountNumberAndTypeAndCurrencyAndStatusIn(
					anyString(), anyString(), any(), any(), anyList())).thenReturn(false);
			when(participantService.get(anyString()))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			when(transactionService.getAccountDetails(anyString(), any()))
					.thenReturn(TestFixtures.accountInquiry("006"));

			assertThatThrownBy(() -> service.create(b))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Invalid account");
		}
	}

	@Nested
	@DisplayName("archive()")
	class Archive {

		@Test
		void activeBeneficiaryWithPendingTransactionsBlocksArchive() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(transactionService.countPendingByBeneficiary(b.getClientId(), b.getId()))
					.thenReturn(3L);

			assertThatThrownBy(() -> service.archive(b.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("3 pending");
		}

		@Test
		void activeBeneficiaryWithNoPendingGetsSoftDeleted() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(transactionService.countPendingByBeneficiary(b.getClientId(), b.getId()))
					.thenReturn(0L);
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(Beneficiary.class))).thenAnswer(i -> i.getArgument(0));

			service.archive(b.getId());

			assertThat(b.getDeleted()).isNotNull();
		}

		@Test
		void initiatedBeneficiaryCannotBeArchived() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			b.setStatus(BeneficiaryStatus.INITIATED);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));

			assertThatThrownBy(() -> service.archive(b.getId()))
					.isInstanceOf(ValidationException.class);
			verify(transactionService, never()).countPendingByBeneficiary(anyString(), anyString());
		}

		@Test
		void rejectedBeneficiarySkipsPendingCheck() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			b.setStatus(BeneficiaryStatus.REJECTED);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(Beneficiary.class))).thenAnswer(i -> i.getArgument(0));

			service.archive(b.getId());

			verify(transactionService, never()).countPendingByBeneficiary(anyString(), anyString());
			assertThat(b.getDeleted()).isNotNull();
		}
	}

	@Nested
	@DisplayName("cancel()")
	class Cancel {

		@Test
		void nonInitiatorCannotCancel() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			b.setStatus(BeneficiaryStatus.INITIATED);
			b.setInitiatedBy("some-other-user");
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));

			assertThatThrownBy(() -> service.cancel(b.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only the initiator");
		}

		@Test
		void activeBeneficiaryCannotBeCancelled() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			b.setStatus(BeneficiaryStatus.ACTIVE);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));

			assertThatThrownBy(() -> service.cancel(b.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");
		}
	}

	@Nested
	@DisplayName("read-only query methods")
	class Queries {

		@Test
		void getActiveBeneficiariesDelegates() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			when(repository.findAllByClientIdAndStatusOrderByNameAsc(TestFixtures.CLIENT_ID, BeneficiaryStatus.ACTIVE))
					.thenReturn(List.of(b));

			assertThat(service.getActiveBeneficiaries(TestFixtures.CLIENT_ID)).containsExactly(b);
		}

		@Test
		void updateUsageDelegatesToAtomicClientScopedIncrement() {
			Beneficiary b = TestFixtures.internalBeneficiary();

			service.updateUsage(b.getId());

			// Atomic DB-side increment scoped to the caller's client — no read-modify-write to race.
			verify(repository).incrementUsage(
					eq(b.getId()), eq(TestFixtures.PARTICIPANT_ID), any(LocalDateTime.class));
		}
	}

	/**
	 * Characterization tests written BEFORE the ApprovalDelegator extraction — they lock
	 * in the current strict contract: ValidationException on every failure (permission,
	 * not-found, eligibility, unhandled auth code) and the 00/01/02 decision tails.
	 */
	@Nested
	@DisplayName("processApproval()")
	class ProcessApproval {

		@BeforeEach
		void approverContext() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
		}

		private Beneficiary pendingBeneficiary() {
			Beneficiary b = TestFixtures.internalBeneficiary();
			b.setStatus(BeneficiaryStatus.INITIATED);
			return b;
		}

		private QueuedAction action(Beneficiary b) {
			QueuedAction qa = TestFixtures.queuedAction(Action.ADD_BENEFICIARY, AuthType.BASIC, "user-2");
			qa.setResourceId(b.getId());
			return qa;
		}

		@Test
		void fullApprovalActivatesBeneficiary() {
			Beneficiary b = pendingBeneficiary();
			QueuedAction qa = action(b);

			when(actionService.getAndValidateAction(qa.getId(), TestFixtures.PARTICIPANT_ID)).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(Beneficiary.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").responseDescription("ok").build());

			Beneficiary result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(b.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(result.getStatus()).isEqualTo(BeneficiaryStatus.ACTIVE);
			assertThat(result.getApprovedBy()).isNotEmpty();
		}

		@Test
		void partialApprovalParksBeneficiaryPartiallyApproved() {
			Beneficiary b = pendingBeneficiary();
			QueuedAction qa = action(b);

			when(actionService.getAndValidateAction(qa.getId(), TestFixtures.PARTICIPANT_ID)).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(Beneficiary.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01").build());

			Beneficiary result = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(b.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(result.getStatus()).isEqualTo(BeneficiaryStatus.PARTIALLY_APPROVED);
		}

		@Test
		void rejectionMovesBeneficiaryToRejectedAndEmailsInitiator() {
			Beneficiary b = pendingBeneficiary();
			QueuedAction qa = action(b);

			when(actionService.getActionByResource(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(Beneficiary.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02")
							.responseDescription("rejected").build());
			when(userService.get(b.getInitiatedBy())).thenReturn(Optional.of(TestFixtures.user()));

			Beneficiary result = service.processApproval(ActionApprovalRequest.builder()
					.resourceId(b.getId()).message("Wrong account")
					.status(ApprovalStatus.REJECTED).build());

			assertThat(result.getStatus()).isEqualTo(BeneficiaryStatus.REJECTED);
			assertThat(result.getRejectedReason()).isEqualTo("Wrong account");
			verify(notificationService).sendEmail(any(String[].class), anyString(), anyString(), eq(true));
		}

		@Test
		void unhandledAuthCodeThrowsWithoutPersisting() {
			Beneficiary b = pendingBeneficiary();
			QueuedAction qa = action(b);

			when(actionService.getAndValidateAction(qa.getId(), TestFixtures.PARTICIPANT_ID)).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("03")
							.responseDescription("Unauthorized to approve").build());

			assertThatThrownBy(() -> service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(b.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Unauthorized");
			verify(repository, never()).saveAndFlush(any(Beneficiary.class));
		}

		@Test
		void ineligibleStatusThrows() {
			Beneficiary b = TestFixtures.internalBeneficiary();   // ACTIVE
			QueuedAction qa = action(b);

			when(actionService.getAndValidateAction(qa.getId(), TestFixtures.PARTICIPANT_ID)).thenReturn(qa);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));

			assertThatThrownBy(() -> service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId(b.getId())
					.status(ApprovalStatus.APPROVED).token("123456").build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");
		}

		@Test
		void permissionGuardThrowsWhenApproverLacksRole() {
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_CLIENT);

			assertThatThrownBy(() -> service.processApproval(ActionApprovalRequest.builder()
					.resourceId("b-1").status(ApprovalStatus.APPROVED).build()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("permission");
		}
	}
}
