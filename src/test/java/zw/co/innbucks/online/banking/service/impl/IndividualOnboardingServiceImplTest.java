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
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Onboarding is the one sanctioned way an individual comes into being: profile and its single user in a
 * single transaction, through UserService.post so the fixed permission set is assigned and exactly one
 * set-password email goes out. It is also the future maker-checker handler body, so it must stay a single
 * call taking a single DTO.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class IndividualOnboardingServiceImplTest {

	@Mock private ParticipantService  participantService;
	@Mock private UserService         userService;
	@Mock private AuditEventPublisher auditEventPublisher;

	private IndividualOnboardingServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new IndividualOnboardingServiceImpl(participantService, userService, auditEventPublisher);
	}

	private IndividualOnboardingDto request(boolean transactionConfirmation) {
		var dto = new IndividualOnboardingDto();
		dto.setFirstName("John");
		dto.setLastName("Moyo");
		dto.setEmail("john.moyo@example.com");
		dto.setMsisdn("263771234567");
		dto.setUsername("john.moyo");
		dto.setTransactionConfirmationEnabled(transactionConfirmation);
		return dto;
	}

	private void participantIsCreated() {
		lenient().when(participantService.createIndividual(any(Participant.class))).thenAnswer(invocation -> {
			Participant p = invocation.getArgument(0);
			p.setId("individual-1");
			return p;
		});
	}

	@Test
	void createsAnIndividualProfileLockedToSimpleAuthorization() {
		participantIsCreated();

		service.onboardIndividual(request(true));

		ArgumentCaptor<Participant> captor = ArgumentCaptor.forClass(Participant.class);
		verify(participantService).createIndividual(captor.capture());

		Participant created = captor.getValue();
		assertThat(created.getParticipantType()).isEqualTo(ParticipantType.INDIVIDUAL);
		// SIMPLE is the only auth type a one-person profile can hold — anything higher waits forever
		// for a second approver who does not exist.
		assertThat(created.getAuthType()).isEqualTo(AuthType.SIMPLE);
		assertThat(created.getName()).isEqualTo("John Moyo");
		assertThat(created.getEmail()).isEqualTo("john.moyo@example.com");
		assertThat(created.isActive()).isTrue();
		assertThat(created.isTwoFactorAuthEnabled()).isTrue();
	}

	@Test
	void theTransactionConfirmationToggleIsWhatMakesAProfileFeelLikeNoAuthorization() {
		participantIsCreated();

		service.onboardIndividual(request(false));

		ArgumentCaptor<Participant> captor = ArgumentCaptor.forClass(Participant.class);
		verify(participantService).createIndividual(captor.capture());

		// still SIMPLE — "no authorization" is SIMPLE with the code switched off, not a new auth type
		assertThat(captor.getValue().getAuthType()).isEqualTo(AuthType.SIMPLE);
		assertThat(captor.getValue().isTwoFactorAuthEnabled()).isFalse();
	}

	@Test
	void createsExactlyOneUserThroughUserServicePost() {
		participantIsCreated();

		service.onboardIndividual(request(true));

		ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
		// Through post(), never around it: post() is what assigns the fixed permission set and sends the
		// one set-password email. A second call would mean a second credential email.
		verify(userService, times(1)).post(captor.capture());

		User user = captor.getValue();
		assertThat(user.getFirstName()).isEqualTo("John");
		assertThat(user.getLastName()).isEqualTo("Moyo");
		assertThat(user.getEmail()).isEqualTo("john.moyo@example.com");
		assertThat(user.getMsisdn()).isEqualTo("263771234567");
		assertThat(user.getParticipantId()).isEqualTo("individual-1");
		assertThat(user.isActive()).isTrue();
		assertThat(user.getCredential().getUsername()).isEqualTo("john.moyo");
		// no permission picker for an individual — assignUserRole grants the fixed set
		assertThat(user.getUserPermissions()).isEmpty();
	}

	/**
	 * REGRESSION GUARD. Asserting that the exception merely propagates is NOT enough and gave false
	 * confidence: core's ValidationException is CHECKED, and jakarta's @Transactional rolls back only on
	 * RuntimeException/Error, so the participant createIndividual() already flushed was being COMMITTED on
	 * the failure path — a user-less individual nobody can log into and that post() refuses to repair.
	 * Rollback is container behaviour, so what the unit test CAN pin is the annotation that drives it.
	 */
	@Test
	void theTransactionRollsBackOnACheckedValidationException() {
		var tx = IndividualOnboardingServiceImpl.class.getAnnotation(jakarta.transaction.Transactional.class);

		assertThat(tx).as("@Transactional must be present").isNotNull();
		assertThat(tx.rollbackOn())
				.as("must roll back on checked exceptions — core ValidationException extends Exception")
				.contains(Exception.class);
	}

	@Test
	void aRejectedUserAbortsTheWholeOnboarding() {
		participantIsCreated();
		// e.g. the username is taken. The @Transactional boundary rolls the participant back, so no
		// user-less individual is left behind — the failure must propagate, not be swallowed.
		// Thrown from an Answer because ValidationException is checked and post() declares it only
		// through @SneakyThrows, exactly as the real service does.
		when(userService.post(any(User.class))).thenAnswer(invocation -> {
			throw new ValidationException("Username already exists");
		});

		assertThatThrownBy(() -> service.onboardIndividual(request(true)))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("Username already exists");
	}

	/**
	 * Admitting a client to the bank creates a profile AND a login that can move money. The login is
	 * recorded by UserService.post as USER_CREATED; without this record nothing says who admitted the
	 * client itself.
	 */
	@Test
	void onboardingIsRecordedInTheAuditTrail() {
		participantIsCreated();

		service.onboardIndividual(request(true));

		ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());

		AuditEvent event = captor.getValue();
		assertThat(event.getAction()).isEqualTo(AuditAction.CLIENT_ONBOARDED);
		assertThat(event.getResourceId()).isEqualTo("individual-1");
		assertThat(event.getDetails()).containsEntry("clientName", "John Moyo");
		assertThat(event.getDetails()).containsEntry("username", "john.moyo");
		assertThat(event.getDetails()).containsEntry("clientType", ParticipantType.INDIVIDUAL.name());
	}

	/**
	 * A refused onboarding must leave a FAILURE record. It is published BEFORE the throw on purpose: the
	 * rollback is already coming, and a SUCCESS event would wait for a commit that never happens. Publish
	 * it after the throw and the attempts most worth seeing are the ones that vanish.
	 */
	@Test
	void aRejectedOnboardingIsRecordedAsAFailure() {
		participantIsCreated();
		when(userService.post(any(User.class))).thenAnswer(invocation -> {
			throw new ValidationException("Username already exists");
		});

		assertThatThrownBy(() -> service.onboardIndividual(request(true)))
				.isInstanceOf(ValidationException.class);

		verify(auditEventPublisher).publishFailure(
				eq(AuditAction.CLIENT_ONBOARDED), eq("Username already exists"), anyMap());
		// and no success record for a client that does not exist
		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}
}
