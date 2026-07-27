package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.BatchRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.StandingOrderRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Conversion is a one-way, irreversible change to who can move a client's money and how it is approved.
 * These tests pin the guards that make it safe (corporate-only, one active login, no money in flight) and
 * the two changes that must always travel together — type→INDIVIDUAL and auth→SIMPLE — plus the audit
 * record. A guard that silently stops firing turns a careful action into a data-corrupting one.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ClientConversionServiceImplTest {

	@Mock private ParticipantService    participantService;
	@Mock private ParticipantRepository participantRepository;
	@Mock private UserService           userService;
	@Mock private UserRepository        userRepository;
	@Mock private TransactionRepository transactionRepository;
	@Mock private BatchRepository       batchRepository;
	@Mock private StandingOrderRepository standingOrderRepository;
	@Mock private AuditEventPublisher   auditEventPublisher;

	private ClientConversionServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ClientConversionServiceImpl(participantService, participantRepository, userService,
				userRepository, transactionRepository, batchRepository, standingOrderRepository,
				auditEventPublisher);
	}

	private Participant corporate() {
		// id lives on the base entity, which the Lombok @Builder does not expose — set it after build,
		// exactly as the onboarding test does.
		var p = Participant.builder().name("Acme Ltd")
				.participantType(ParticipantType.CORPORATE).authType(AuthType.EXTENDED).active(true).build();
		p.setId("corp-1");
		return p;
	}

	private User activeLogin() {
		var u = User.builder().participantId("corp-1").active(true).build();
		u.setId("user-1");
		return u;
	}

	private Participant individual() {
		var p = Participant.builder().name("Jane Doe")
				.participantType(ParticipantType.INDIVIDUAL).authType(AuthType.SIMPLE).active(true).build();
		p.setId("corp-1");
		return p;
	}

	private void noMoneyInFlight() {
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(false);
		when(batchRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(false);
		when(standingOrderRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyList())).thenReturn(false);
	}

	@Test
	void refusesWhileAStandingOrderCouldStillFire() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(activeLogin()));
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(false);
		when(batchRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(false);
		// A standing order carries its OWN status enum, so the transaction/batch checks above cannot see
		// it. Without a dedicated guard it survives the conversion and keeps emitting payments under a
		// mandate the client no longer has.
		when(standingOrderRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyList())).thenReturn(true);

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("standing orders");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void theStandingOrderGuardExcludesOnlyTheTerminalStates() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(activeLogin()));
		noMoneyInFlight();
		when(participantRepository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

		service.convertToIndividual("corp-1");

		// PAUSED is deliberately absent from the excluded set: a paused order is resumable, so the profile
		// is not quiet. Pin the exact list so a future status cannot be silently treated as terminal.
		var statuses = ArgumentCaptor.forClass(List.class);
		verify(standingOrderRepository).existsByClientIdAndStatusNotIn(eq("corp-1"), statuses.capture());
		assertThat(statuses.getValue())
				.containsExactlyInAnyOrder(StandingOrderStatus.COMPLETED, StandingOrderStatus.CANCELLED,
						StandingOrderStatus.REJECTED, StandingOrderStatus.ERROR);
	}

	@Test
	void convertsACorporateWithOneLoginToAnIndividualLockedToSimpleAuth() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(activeLogin()));
		noMoneyInFlight();
		when(participantRepository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

		var result = service.convertToIndividual("corp-1");

		assertThat(result.getParticipantType()).isEqualTo(ParticipantType.INDIVIDUAL);
		// The type flip is worthless without this: a one-person profile on EXTENDED auth waits forever for
		// a second approver who does not exist. Type and auth MUST change together.
		assertThat(result.getAuthType()).isEqualTo(AuthType.SIMPLE);
		verify(participantRepository).saveAndFlush(any(Participant.class));
	}

	@Test
	void realignsTheSurvivingLoginToTheFixedIndividualMandate() throws Exception {
		var login = activeLogin();
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(login));
		noMoneyInFlight();
		when(participantRepository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

		service.convertToIndividual("corp-1");

		// The corporate permission picker must be stripped and replaced with the fixed retail set — a
		// leftover corporate permission would outlive the conversion.
		verify(userService).applyIndividualPermissionSet(login);
	}

	@Test
	void refusesToConvertAProfileThatIsNotACorporate() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(individual());

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("corporate");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
		verify(userService, never()).applyIndividualPermissionSet(any(User.class));
	}

	@Test
	void refusesWhenTheCorporateHasMoreThanOneUser() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1"))
				.thenReturn(List.of(activeLogin(), User.builder().active(true).build()));

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("one login");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void refusesWhenTheSingleUserIsNotActive() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1"))
				.thenReturn(List.of(User.builder().active(false).build()));

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class);

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void refusesWhileATransactionIsStillInFlight() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(activeLogin()));
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(true);

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("in progress");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void refusesWhileABatchIsStillInFlight() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(activeLogin()));
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(false);
		when(batchRepository.existsByClientIdAndStatusNotIn(eq("corp-1"), anyCollection())).thenReturn(true);

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("in progress");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void aSuccessfulConversionIsRecordedInTheAuditTrail() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(corporate());
		when(userRepository.findAllByParticipantId("corp-1")).thenReturn(List.of(activeLogin()));
		noMoneyInFlight();
		when(participantRepository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

		service.convertToIndividual("corp-1");

		ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());

		AuditEvent event = captor.getValue();
		assertThat(event.getAction()).isEqualTo(AuditAction.CORPORATE_CONVERTED_TO_INDIVIDUAL);
		assertThat(event.getResourceId()).isEqualTo("corp-1");
		assertThat(event.getDetails()).containsEntry("clientName", "Acme Ltd");
		// the mandate that was overturned — answers "what did it used to require"
		assertThat(event.getDetails()).containsEntry("previousAuthType", AuthType.EXTENDED.name());
	}

	/**
	 * A refused conversion must leave a FAILURE record, published BEFORE the throw — the rollback is
	 * coming and a SUCCESS event would wait for a commit that never happens. Publish it after and the
	 * refusals most worth seeing are the ones that vanish.
	 */
	@Test
	void aRefusedConversionIsRecordedAsAFailure() throws Exception {
		when(participantService.findByIdAndValidate("corp-1")).thenReturn(individual());

		assertThatThrownBy(() -> service.convertToIndividual("corp-1"))
				.isInstanceOf(ValidationException.class);

		verify(auditEventPublisher).publishFailure(
				eq(AuditAction.CORPORATE_CONVERTED_TO_INDIVIDUAL), anyString(), anyMap());
		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	/**
	 * REGRESSION GUARD — mirrors onboarding. core's ValidationException is CHECKED, and jakarta's
	 * @Transactional rolls back only on RuntimeException/Error. Without rollbackOn = Exception a refusal
	 * after the type was flipped would COMMIT a corporate-shaped user on an individual profile. Rollback is
	 * container behaviour, so the annotation that drives it is what the unit test can pin.
	 */
	@Test
	void theTransactionRollsBackOnACheckedValidationException() {
		var tx = ClientConversionServiceImpl.class.getAnnotation(jakarta.transaction.Transactional.class);

		assertThat(tx).as("@Transactional must be present").isNotNull();
		assertThat(tx.rollbackOn())
				.as("must roll back on checked exceptions — core ValidationException extends Exception")
				.contains(Exception.class);
	}
}
