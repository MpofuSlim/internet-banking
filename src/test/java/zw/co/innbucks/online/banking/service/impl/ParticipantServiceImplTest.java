package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ParticipantServiceImplTest {

	@Mock private ParticipantRepository repository;
	@Mock private ApprovalTierRepository approvalTierRepository;

	@InjectMocks
	private ParticipantServiceImpl service;

	private static UpdateClientDetailsDto detailsRequest(Participant current, AuthType authType) {
		UpdateClientDetailsDto request = new UpdateClientDetailsDto();
		request.setName(current.getName());
		request.setEmail(current.getEmail());
		request.setAuthType(authType);
		request.setTwoFactorAuthEnabled(current.isTwoFactorAuthEnabled());
		return request;
	}

	@Nested
	@DisplayName("updateClientDetails() — TIERED flip guard")
	class TieredFlipGuard {

		// REGRESSION: flipping a client to TIERED with zero tiers configured used
		// to succeed — after which EVERY initiation for the client failed with "Approval tiers
		// not configured" (a one-click payment outage). The flip must be rejected until tiers exist.
		@Test
		void flipToTieredWithoutTiersIsRejected() {
			Participant participant = TestFixtures.participant(AuthType.BASIC);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(approvalTierRepository.existsByParticipantId(TestFixtures.PARTICIPANT_ID)).thenReturn(false);

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.TIERED);

			assertThatThrownBy(() -> service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Configure approval levels");

			assertThat(participant.getAuthType()).isEqualTo(AuthType.BASIC);   // unchanged
			verify(repository, never()).saveAndFlush(any(Participant.class));
		}

		@Test
		void flipToTieredWithTiersConfiguredSucceeds() {
			Participant participant = TestFixtures.participant(AuthType.BASIC);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(approvalTierRepository.existsByParticipantId(TestFixtures.PARTICIPANT_ID)).thenReturn(true);
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.TIERED);
			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getAuthType()).isEqualTo(AuthType.TIERED);
		}

		// The guard only fires on a CHANGE to TIERED — a client already on TIERED keeps
		// updating other details without re-probing tier config.
		@Test
		void alreadyTieredClientUpdatesOtherDetailsWithoutGuard() {
			Participant participant = TestFixtures.participant(AuthType.TIERED);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.TIERED);
			request.setEmail("new-finance@acme.example");

			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getEmail()).isEqualTo("new-finance@acme.example");
			verify(approvalTierRepository, never()).existsByParticipantId(anyString());
		}

		// Moving AWAY from TIERED is deliberately unguarded — in-flight actions carry their
		// auth-type snapshot and complete under TIERED rules regardless.
		@Test
		void flipAwayFromTieredIsAllowed() {
			Participant participant = TestFixtures.participant(AuthType.TIERED);
			when(repository.findById(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
			when(repository.saveAndFlush(any(Participant.class))).thenAnswer(i -> i.getArgument(0));

			UpdateClientDetailsDto request = detailsRequest(participant, AuthType.EXTENDED);
			Participant result = service.updateClientDetails(TestFixtures.PARTICIPANT_ID, request);

			assertThat(result.getAuthType()).isEqualTo(AuthType.EXTENDED);
			verify(approvalTierRepository, never()).existsByParticipantId(anyString());
		}
	}
}
