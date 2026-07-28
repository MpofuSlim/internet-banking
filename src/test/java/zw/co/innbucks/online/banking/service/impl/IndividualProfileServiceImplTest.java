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
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.BatchRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.StandingOrderRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;

import java.util.List;
import java.util.Optional;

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
 * Deleting an individual removes the whole profile — its one login AND the participant — and is
 * irreversible. These tests pin the guards that keep it safe (individual-only, no linked accounts, no
 * money in flight) and that both the login and the profile actually go, plus the audit record.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class IndividualProfileServiceImplTest {

	@Mock private ParticipantService    participantService;
	@Mock private ParticipantRepository participantRepository;
	@Mock private UserService           userService;
	@Mock private UserRepository        userRepository;
	@Mock private TransactionRepository transactionRepository;
	@Mock private BatchRepository       batchRepository;
	@Mock private StandingOrderRepository standingOrderRepository;
	@Mock private ClientAccountService  clientAccountService;
	@Mock private AuditEventPublisher   auditEventPublisher;

	private IndividualProfileServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new IndividualProfileServiceImpl(participantService, participantRepository, userService,
				userRepository, transactionRepository, batchRepository, standingOrderRepository,
				clientAccountService, auditEventPublisher);
	}

	private Participant individual() {
		var p = Participant.builder().name("Jane Doe")
				.participantType(ParticipantType.INDIVIDUAL).authType(AuthType.SIMPLE).active(true).build();
		p.setId("ind-1");
		return p;
	}

	private User login() {
		var u = User.builder().participantId("ind-1").active(true).build();
		u.setId("user-1");
		return u;
	}

	private void quietProfile() {
		when(clientAccountService.getNumberOfAccounts("ind-1")).thenReturn(0L);
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyCollection())).thenReturn(false);
		when(batchRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyCollection())).thenReturn(false);
		when(standingOrderRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyList())).thenReturn(false);
	}

	@Test
	void refusesToDeleteWhileAStandingOrderCouldStillFire() throws Exception {
		when(participantService.get("ind-1")).thenReturn(Optional.of(individual()));
		when(clientAccountService.getNumberOfAccounts("ind-1")).thenReturn(0L);
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyCollection())).thenReturn(false);
		when(batchRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyCollection())).thenReturn(false);
		// The scheduler picks orders by status + date and never loads the participant, and the order holds
		// its own copy of the account number — so a deleted profile's orders keep debiting. There is no
		// recovery surface either: cancelling needs the login this deletion destroys.
		when(standingOrderRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyList())).thenReturn(true);

		assertThatThrownBy(() -> service.deleteProfile("ind-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("standing orders");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
		verify(userService, never()).deleteUser(anyString(), anyString());
	}

	@Test
	void deletesBothTheLoginAndTheProfile() throws Exception {
		var participant = individual();
		when(participantService.get("ind-1")).thenReturn(Optional.of(participant));
		quietProfile();
		when(userRepository.findAllByParticipantId("ind-1")).thenReturn(List.of(login()));

		service.deleteProfile("ind-1");

		// the one login goes...
		verify(userService).deleteUser("ind-1", "user-1");
		// ...and the profile itself is soft-deleted (deleted timestamp set, then persisted)
		assertThat(participant.getDeleted()).isNotNull();
		verify(participantRepository).saveAndFlush(participant);
	}

	@Test
	void refusesToDeleteANonIndividual() throws Exception {
		var corporate = Participant.builder().name("Acme Ltd")
				.participantType(ParticipantType.CORPORATE).authType(AuthType.EXTENDED).active(true).build();
		corporate.setId("ind-1");
		when(participantService.get("ind-1")).thenReturn(Optional.of(corporate));

		assertThatThrownBy(() -> service.deleteProfile("ind-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("individual");

		verify(userService, never()).deleteUser(anyString(), anyString());
		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void refusesWhenTheProfileStillHasLinkedAccounts() throws Exception {
		when(participantService.get("ind-1")).thenReturn(Optional.of(individual()));
		when(clientAccountService.getNumberOfAccounts("ind-1")).thenReturn(2L);

		assertThatThrownBy(() -> service.deleteProfile("ind-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("linked accounts");

		verify(userService, never()).deleteUser(anyString(), anyString());
		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void refusesWhileATransactionIsStillInFlight() throws Exception {
		when(participantService.get("ind-1")).thenReturn(Optional.of(individual()));
		when(clientAccountService.getNumberOfAccounts("ind-1")).thenReturn(0L);
		when(transactionRepository.existsByClientIdAndStatusNotIn(eq("ind-1"), anyCollection())).thenReturn(true);

		assertThatThrownBy(() -> service.deleteProfile("ind-1"))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("in progress");

		verify(participantRepository, never()).saveAndFlush(any(Participant.class));
	}

	@Test
	void aRefusedDeletionIsRecordedAsAFailure() throws Exception {
		var corporate = Participant.builder().name("Acme Ltd")
				.participantType(ParticipantType.CORPORATE).authType(AuthType.EXTENDED).active(true).build();
		corporate.setId("ind-1");
		when(participantService.get("ind-1")).thenReturn(Optional.of(corporate));

		assertThatThrownBy(() -> service.deleteProfile("ind-1"))
				.isInstanceOf(ValidationException.class);

		verify(auditEventPublisher).publishFailure(
				eq(AuditAction.INDIVIDUAL_PROFILE_DELETED), anyString(), anyMap());
		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	@Test
	void aSuccessfulDeletionIsRecordedInTheAuditTrail() throws Exception {
		when(participantService.get("ind-1")).thenReturn(Optional.of(individual()));
		quietProfile();
		when(userRepository.findAllByParticipantId("ind-1")).thenReturn(List.of(login()));

		service.deleteProfile("ind-1");

		ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());

		AuditEvent event = captor.getValue();
		assertThat(event.getAction()).isEqualTo(AuditAction.INDIVIDUAL_PROFILE_DELETED);
		assertThat(event.getResourceId()).isEqualTo("ind-1");
		assertThat(event.getDetails()).containsEntry("clientName", "Jane Doe");
	}

	/**
	 * REGRESSION GUARD — core's ValidationException is CHECKED, and jakarta's @Transactional rolls back
	 * only on RuntimeException/Error. Without rollbackOn = Exception a refusal after the login was already
	 * soft-deleted would COMMIT a login-less-but-not-deleted profile.
	 */
	@Test
	void theTransactionRollsBackOnACheckedValidationException() {
		var tx = IndividualProfileServiceImpl.class.getAnnotation(jakarta.transaction.Transactional.class);

		assertThat(tx).as("@Transactional must be present").isNotNull();
		assertThat(tx.rollbackOn())
				.as("must roll back on checked exceptions — core ValidationException extends Exception")
				.contains(Exception.class);
	}
}
