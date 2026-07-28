package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureMatrixDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;
import zw.co.innbucks.online.banking.repository.ClientFeatureSettingRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.SystemSettingRepository;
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
import static org.mockito.Mockito.times;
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
	@Mock private SystemSettingRepository        systemSettingRepository;
	@Mock private AuditEventPublisher            auditEventPublisher;

	private ClientFeatureServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ClientFeatureServiceImpl(repository, participantRepository, systemSettingRepository,
				auditEventPublisher);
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
			assertThat(service.isEnabled(ClientFeature.AIRTIME, backOffice)).isTrue();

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

	@Nested
	@DisplayName("audit trail")
	class Auditing {

		/**
		 * Withdrawing a feature from a client type takes it away from every client of that type at once.
		 * "Who turned this off, and what was it before?" must be answerable by searching the feature — so
		 * the record is per changed cell, and it carries the previous value.
		 */
		@Test
		void aTypeRuleChangeIsRecordedPerCellWithItsPreviousValue() {
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.BATCH_PAYMENTS, ParticipantType.CORPORATE))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.CORPORATE, true)));
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.INDIVIDUAL, false)));
			when(repository.findAllByParticipantIdIsNull()).thenReturn(List.of());

			// Corporate stays true (no change); individual flips false -> true. One cell changed.
			service.updateMatrix(List.of(ClientFeatureMatrixDto.builder()
					.feature(ClientFeature.BATCH_PAYMENTS)
					.corporateEnabled(true)
					.individualEnabled(true)
					.build()));

			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());

			var event = captor.getValue();
			assertThat(event.getAction()).isEqualTo(AuditAction.CLIENT_FEATURE_CHANGED);
			assertThat(event.getDetails()).containsEntry("feature", ClientFeature.BATCH_PAYMENTS.name());
			assertThat(event.getDetails()).containsEntry("clientType", ParticipantType.INDIVIDUAL.name());
			assertThat(event.getDetails()).containsEntry("previouslyEnabled", false);
			assertThat(event.getDetails()).containsEntry("enabled", true);
		}

		/**
		 * Clearing an exception deletes the row, so the record must say what the client falls back to —
		 * otherwise it does not reveal whether the client kept the feature or lost it.
		 */
		@Test
		void clearingAnExceptionIsRecordedWithTheTypeRuleItFallsBackTo() {
			when(participantRepository.findById(CLIENT_ID)).thenReturn(Optional.of(individual()));
			when(repository.findAllByParticipantId(CLIENT_ID)).thenReturn(List.of());
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.empty());
			when(repository.findFirstByFeatureAndParticipantId(ClientFeature.SERVICE_REQUESTS, CLIENT_ID))
					.thenReturn(Optional.of(override(ClientFeature.SERVICE_REQUESTS, true)));

			service.setClientOverride(CLIENT_ID, ClientFeature.SERVICE_REQUESTS, null);

			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());

			var event = captor.getValue();
			assertThat(event.getAction()).isEqualTo(AuditAction.CLIENT_FEATURE_EXCEPTION_CHANGED);
			// The client, not the deleted row — the row's id is not a stable handle to search on.
			assertThat(event.getResourceId()).isEqualTo(CLIENT_ID);
			assertThat(event.getDetails()).containsEntry("feature", ClientFeature.SERVICE_REQUESTS.name());
			assertThat(event.getDetails()).containsEntry("previousOverride", true);
			assertThat(event.getDetails()).containsEntry("cleared", true);
			assertThat(event.getDetails()).containsEntry("typeRuleEnabled", false);
		}

		@Test
		void grantingAnExceptionIsRecorded() {
			when(participantRepository.findById(CLIENT_ID)).thenReturn(Optional.of(individual()));
			when(repository.findAllByParticipantId(CLIENT_ID)).thenReturn(List.of());
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.empty());
			when(repository.findFirstByFeatureAndParticipantId(ClientFeature.SERVICE_REQUESTS, CLIENT_ID))
					.thenReturn(Optional.empty());

			service.setClientOverride(CLIENT_ID, ClientFeature.SERVICE_REQUESTS, true);

			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());

			var event = captor.getValue();
			assertThat(event.getAction()).isEqualTo(AuditAction.CLIENT_FEATURE_EXCEPTION_CHANGED);
			assertThat(event.getDetails()).containsEntry("newOverride", true);
			assertThat(event.getDetails()).containsEntry("cleared", false);
		}

		/** A submission that changes nothing writes nothing — and must not fake a record either. */
		@Test
		void aSubmissionThatChangesNothingRecordsNothing() {
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(any(), any()))
					.thenReturn(Optional.of(typeRule(ClientFeature.BATCH_PAYMENTS,
							ParticipantType.CORPORATE, true)));

			assertThatThrownBy(() -> service.updateMatrix(List.of(ClientFeatureMatrixDto.builder()
					.feature(ClientFeature.BATCH_PAYMENTS)
					.corporateEnabled(true)
					.individualEnabled(true)
					.build())))
					.isInstanceOf(ValidationException.class);

			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}
	}

	@Nested
	@DisplayName("retireLegacyFeatureFlags()")
	class LegacyMigration {

		@Test
		void deletesTheRetiredSettingRowsAndOrphanedUtilityRows() {
			var zipit = legacySetting("ZIPIT_ENABLED");
			var multi = legacySetting("MULTI_PROFILE_ACCESS_ENABLED");
			when(repository.deleteByFeatureName("UTILITY_PAYMENTS")).thenReturn(2);
			when(systemSettingRepository.findByKey("ZIPIT_ENABLED")).thenReturn(Optional.of(zipit));
			// One flag already gone — the migration must tolerate a partially-migrated database.
			when(systemSettingRepository.findByKey("TELEGRAPHIC_TRANSFER_ENABLED")).thenReturn(Optional.empty());
			when(systemSettingRepository.findByKey("MULTI_PROFILE_ACCESS_ENABLED")).thenReturn(Optional.of(multi));

			service.retireLegacyFeatureFlags();

			verify(systemSettingRepository).delete(zipit);
			verify(systemSettingRepository).delete(multi);
			// The rows that no longer map to any enum constant are cleared natively by their stored name.
			verify(repository).deleteByFeatureName("UTILITY_PAYMENTS");
		}

		@Test
		void forcesExistingTelegraphicCellsOffSoItDoesNotGoLiveOnDeploy() {
			// The flag row still present marks the migrating boot; telegraphic's corporate cell is live
			// (its old default) and must be dialled back or dropping the flag turns it on for corporates.
			when(systemSettingRepository.findByKey("TELEGRAPHIC_TRANSFER_ENABLED"))
					.thenReturn(Optional.of(legacySetting("TELEGRAPHIC_TRANSFER_ENABLED")));
			lenient().when(systemSettingRepository.findByKey("ZIPIT_ENABLED")).thenReturn(Optional.empty());
			lenient().when(systemSettingRepository.findByKey("MULTI_PROFILE_ACCESS_ENABLED"))
					.thenReturn(Optional.empty());
			var corp = typeRule(ClientFeature.TELEGRAPHIC_TRANSFER, ParticipantType.CORPORATE, true);
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.TELEGRAPHIC_TRANSFER, ParticipantType.CORPORATE)).thenReturn(Optional.of(corp));

			service.retireLegacyFeatureFlags();

			assertThat(corp.isEnabled()).isFalse();
			verify(repository).saveAndFlush(corp);
		}

		@Test
		void carriesAnEnabledFlagOntoTheMatrixSoALiveCapabilityIsNotWithdrawnOnDeploy() {
			// Multi-profile is ON in production but its new constant seeds OFF. If the migration trusted the
			// seed, every user who signs in once and switches between companies would lose the profile
			// switcher on deploy. Both type cells must come up ON to match the flag.
			when(systemSettingRepository.findByKey("MULTI_PROFILE_ACCESS_ENABLED"))
					.thenReturn(Optional.of(legacySetting("MULTI_PROFILE_ACCESS_ENABLED", true)));
			lenient().when(systemSettingRepository.findByKey("TELEGRAPHIC_TRANSFER_ENABLED"))
					.thenReturn(Optional.empty());
			lenient().when(systemSettingRepository.findByKey("ZIPIT_ENABLED")).thenReturn(Optional.empty());

			var corp = typeRule(ClientFeature.MULTI_PROFILE_ACCESS, ParticipantType.CORPORATE, false);
			var indiv = typeRule(ClientFeature.MULTI_PROFILE_ACCESS, ParticipantType.INDIVIDUAL, false);
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.MULTI_PROFILE_ACCESS, ParticipantType.CORPORATE)).thenReturn(Optional.of(corp));
			when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.MULTI_PROFILE_ACCESS, ParticipantType.INDIVIDUAL)).thenReturn(Optional.of(indiv));

			service.retireLegacyFeatureFlags();

			assertThat(corp.isEnabled()).isTrue();
			assertThat(indiv.isEnabled()).isTrue();
			// Counted, not matched per cell: both are unsaved entities with a null id, so they are equal to
			// Mockito and a per-object verify cannot tell them apart.
			verify(repository, times(2)).saveAndFlush(any(ClientFeatureSetting.class));
		}

		@Test
		void leavesTheSeedAloneWhenTheRetiredFlagWasOff() {
			// ZIPIT is off in production. A disabled flag must agree with the OFF seed and write nothing —
			// so the migration cannot be the thing that turns a money rail on.
			when(systemSettingRepository.findByKey("ZIPIT_ENABLED"))
					.thenReturn(Optional.of(legacySetting("ZIPIT_ENABLED", false)));
			lenient().when(systemSettingRepository.findByKey("TELEGRAPHIC_TRANSFER_ENABLED"))
					.thenReturn(Optional.empty());
			lenient().when(systemSettingRepository.findByKey("MULTI_PROFILE_ACCESS_ENABLED"))
					.thenReturn(Optional.empty());

			var corp = typeRule(ClientFeature.ZIPIT, ParticipantType.CORPORATE, false);
			lenient().when(repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
					ClientFeature.ZIPIT, ParticipantType.CORPORATE)).thenReturn(Optional.of(corp));

			service.retireLegacyFeatureFlags();

			assertThat(corp.isEnabled()).isFalse();
			verify(repository, never()).saveAndFlush(corp);
		}

		@Test
		void isANoOpOnceThereIsNothingLeftToRetire() {
			when(systemSettingRepository.findByKey(anyString())).thenReturn(Optional.empty());
			when(repository.deleteByFeatureName("UTILITY_PAYMENTS")).thenReturn(0);

			service.retireLegacyFeatureFlags();

			verify(systemSettingRepository, never()).delete(any(SystemSetting.class));
		}

		private SystemSetting legacySetting(String key) {
			return legacySetting(key, true);
		}

		private SystemSetting legacySetting(String key, boolean enabled) {
			SystemSetting setting = SystemSetting.builder()
					.key(key).value(String.valueOf(enabled)).enabled(enabled).build();
			setting.setId(key);
			return setting;
		}
	}
}
