package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureMatrixDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ClientFeatureSettingRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The feature matrix decides both what a client sees and what the services let them do, so its
 * resolution order is load-bearing: a single-client exception beats the client type's rule, and a
 * missing row is OFF. The seeding pass is what stops "missing = OFF" from silently withdrawing a live
 * corporate feature the day a new feature ships — it must fill gaps and never overwrite.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ClientFeatureServiceImplTest {

	private static final String CLIENT_ID = "client-1";

	@Mock private ClientFeatureSettingRepository repository;
	@Mock private ParticipantRepository          participantRepository;

	private ClientFeatureServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ClientFeatureServiceImpl(repository, participantRepository);
	}

	private Participant individual() {
		Participant p = Participant.builder()
				.name("John Moyo")
				.participantType(ParticipantType.INDIVIDUAL)
				.authType(AuthType.SIMPLE)
				.active(true)
				.build();
		p.setId(CLIENT_ID);
		return p;
	}

	private ClientFeatureSetting typeRule(ClientFeature feature, ParticipantType type, boolean enabled) {
		return ClientFeatureSetting.builder()
				.feature(feature).participantType(type).enabled(enabled).build();
	}

	private ClientFeatureSetting override(ClientFeature feature, boolean enabled) {
		return ClientFeatureSetting.builder()
				.feature(feature).participantType(ParticipantType.INDIVIDUAL)
				.participantId(CLIENT_ID).enabled(enabled).build();
	}

	@Nested
	@DisplayName("isEnabled() — resolution order")
	class Resolution {

		@Test
		void typeRuleAppliesWhenTheClientHasNoException() {
			when(repository.findFirstByFeatureAndParticipantId(ClientFeature.BATCH_PAYMENTS, CLIENT_ID))
					.thenReturn(Optional.empty());
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.INDIVIDUAL, false)));

			assertThat(service.isEnabled(ClientFeature.BATCH_PAYMENTS, individual())).isFalse();
		}

		@Test
		void clientExceptionBeatsTheTypeRule() {
			// Cash requests are off for individuals as a class, but this one client is granted them —
			// the motivating case for per-client exceptions.
			when(repository.findFirstByFeatureAndParticipantId(ClientFeature.SERVICE_REQUESTS, CLIENT_ID))
					.thenReturn(Optional.of(override(ClientFeature.SERVICE_REQUESTS, true)));

			assertThat(service.isEnabled(ClientFeature.SERVICE_REQUESTS, individual())).isTrue();

			// the type rule is not even consulted once an exception exists
			verify(repository, never()).findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					any(), any());
		}

		@Test
		void aClientExceptionCanAlsoWithdrawAFeatureTheTypeAllows() {
			when(repository.findFirstByFeatureAndParticipantId(ClientFeature.TELEGRAPHIC_TRANSFER, CLIENT_ID))
					.thenReturn(Optional.of(override(ClientFeature.TELEGRAPHIC_TRANSFER, false)));

			assertThat(service.isEnabled(ClientFeature.TELEGRAPHIC_TRANSFER, individual())).isFalse();
		}

		@Test
		void missingRowIsOff() {
			when(repository.findFirstByFeatureAndParticipantId(any(), eq(CLIENT_ID)))
					.thenReturn(Optional.empty());
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.empty());

			assertThat(service.isEnabled(ClientFeature.BATCH_PAYMENTS, individual())).isFalse();
		}

		@Test
		void unknownClientIsOff() {
			when(participantRepository.findById("nobody")).thenReturn(Optional.empty());

			assertThat(service.isEnabled(ClientFeature.BATCH_PAYMENTS, "nobody")).isFalse();
		}

		@Test
		void backOfficeIsNotSubjectToTheMatrix() {
			// REGRESSION GUARD. Back office shares several client service entry points — the counter's
			// batch upload posts the SAME BatchServiceImpl.processBatchUpload as a corporate — and its
			// participant is BACK_OFFICE, a type the matrix holds no cell for. Resolving that normally
			// hits "missing row = OFF" and takes counter-initiated batches down entirely, with no toggle
			// able to bring them back. Back office is gated by BATCH_INITIATE and friends, not by this.
			Participant backOffice = Participant.builder()
					.name("InnBucks Back Office")
					.participantType(ParticipantType.BACK_OFFICE)
					.active(true)
					.build();
			backOffice.setId("back-office-1");

			assertThat(service.isEnabled(ClientFeature.BATCH_PAYMENTS, backOffice)).isTrue();
			assertThat(service.isEnabled(ClientFeature.UTILITY_PAYMENTS, backOffice)).isTrue();

			// and it never even consults the matrix
			verify(repository, never()).findFirstByFeatureAndParticipantId(any(), anyString());
			verify(repository, never()).findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any());
		}

		@Test
		void resolveAllAppliesTheSamePrecedenceToEveryFeature() {
			when(repository.findAllByParticipantTypeAndParticipantIdIsNull(ParticipantType.INDIVIDUAL))
					.thenReturn(List.of(
							typeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL, false),
							typeRule(ClientFeature.STANDING_ORDERS, ParticipantType.INDIVIDUAL, true)));
			when(repository.findAllByParticipantId(CLIENT_ID))
					.thenReturn(List.of(override(ClientFeature.BATCH_PAYMENTS, true)));

			var resolved = service.resolveAll(individual());

			assertThat(resolved.get(ClientFeature.BATCH_PAYMENTS)).isTrue();    // exception wins
			assertThat(resolved.get(ClientFeature.STANDING_ORDERS)).isTrue();   // type rule
			assertThat(resolved.get(ClientFeature.TELEGRAPHIC_TRANSFER)).isFalse(); // no row at all
		}
	}

	@Nested
	@DisplayName("seedMissingCells()")
	class Seeding {

		@Test
		void fillsEveryMissingCellFromTheEnumDefault() {
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.empty());

			service.seedMissingCells();

			// one cell per feature per client type — back office is not a client and gets none
			int expected = ClientFeature.values().length * ClientFeature.clientTypes().size();
			verify(repository, org.mockito.Mockito.times(expected))
					.saveAndFlush(any(ClientFeatureSetting.class));
		}

		@Test
		void neverOverwritesACellBackOfficeHasAlreadySet() {
			// Every cell already exists — an operator's toggle must survive the next restart.
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.CORPORATE, false)));

			service.seedMissingCells();

			verify(repository, never()).saveAndFlush(any(ClientFeatureSetting.class));
		}
	}

	@Nested
	@DisplayName("setClientOverride()")
	class Exceptions {

		@BeforeEach
		void client() {
			lenient().when(participantRepository.findById(CLIENT_ID)).thenReturn(Optional.of(individual()));
			lenient().when(repository.findAllByParticipantId(CLIENT_ID)).thenReturn(List.of());
			lenient().when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.empty());
		}

		@Test
		void clearingAnExceptionDeletesTheRowRatherThanStoringFalse() {
			// Storing "false" would pin the client below a later change to the type rule — clearing must
			// hand the client back to whatever individuals get.
			var existing = override(ClientFeature.SERVICE_REQUESTS, true);
			when(repository.findFirstByFeatureAndParticipantId(ClientFeature.SERVICE_REQUESTS, CLIENT_ID))
					.thenReturn(Optional.of(existing));

			service.setClientOverride(CLIENT_ID, ClientFeature.SERVICE_REQUESTS, null);

			verify(repository).delete(existing);
			verify(repository, never()).saveAndFlush(any(ClientFeatureSetting.class));
		}

		@Test
		void aFeatureThatIsNotOverridableIsRejected() {
			assertThatThrownBy(() -> service.setClientOverride(
					CLIENT_ID, ClientFeature.BATCH_PAYMENTS, true))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("cannot be set for a single client");

			verify(repository, never()).saveAndFlush(any(ClientFeatureSetting.class));
		}

		@Test
		void unknownClientIsRejected() {
			when(participantRepository.findById("nobody")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.setClientOverride(
					"nobody", ClientFeature.SERVICE_REQUESTS, true))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Unknown participant");
		}
	}

	@Nested
	@DisplayName("updateMatrix()")
	class Matrix {

		@Test
		void writesOnlyTheCellsThatActuallyChanged() {
			// BATCH_PAYMENTS/CORPORATE already true → untouched; BATCH_PAYMENTS/INDIVIDUAL flips to true.
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.BATCH_PAYMENTS, ParticipantType.CORPORATE))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.CORPORATE, true)));
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.INDIVIDUAL, false)));
			when(repository.findAllByParticipantIdIsNull()).thenReturn(List.of());

			service.updateMatrix(List.of(ClientFeatureMatrixDto.builder()
					.feature(ClientFeature.BATCH_PAYMENTS)
					.corporateEnabled(true)
					.individualEnabled(true)
					.build()));

			verify(repository, org.mockito.Mockito.times(1))
					.saveAndFlush(any(ClientFeatureSetting.class));
		}

		@Test
		void aSubmissionThatChangesNothingIsRejected() {
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.CORPORATE, true)));

			assertThatThrownBy(() -> service.updateMatrix(List.of(ClientFeatureMatrixDto.builder()
					.feature(ClientFeature.BATCH_PAYMENTS)
					.corporateEnabled(true)
					.individualEnabled(true)
					.build())))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("No changes detected");
		}

		@Test
		void anEmptySubmissionIsRejected() {
			assertThatThrownBy(() -> service.updateMatrix(List.of()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("No feature settings submitted");
		}
	}
}
