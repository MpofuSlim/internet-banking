package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the feature matrix actually persists and reads back — the service tests mock this repository, so
 * nothing else exercises the entity mapping or the derived query names against a real database.
 *
 * The distinction these queries turn on is a NULL participant_id: that is what separates a type-level rule
 * (applies to every client of that type) from a single-client exception. Getting the IsNull clauses wrong
 * would silently mix the two — a client's exception read as everyone's rule, or vice versa.
 */
@DataJpaTest
@ActiveProfiles("test")
class ClientFeatureSettingRepositoryTest {

	private static final String CLIENT_ID = "client-1";
	private static final String OTHER_CLIENT_ID = "client-2";

	@Autowired private TestEntityManager em;
	@Autowired private ClientFeatureSettingRepository repository;

	private ClientFeatureSetting saveTypeRule(ClientFeature feature, ParticipantType type, boolean enabled) {
		return em.persistFlushFind(ClientFeatureSetting.builder()
				.feature(feature).participantType(type).enabled(enabled).build());
	}

	private ClientFeatureSetting saveOverride(ClientFeature feature, String clientId, boolean enabled) {
		return em.persistFlushFind(ClientFeatureSetting.builder()
				.feature(feature).participantType(ParticipantType.INDIVIDUAL)
				.participantId(clientId).enabled(enabled).build());
	}

	@Test
	@DisplayName("a type rule round-trips with its feature, type and enabled flag")
	void typeRuleRoundTrips() {
		saveTypeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.CORPORATE, true);

		var found = repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
				ClientFeature.BATCH_PAYMENTS, ParticipantType.CORPORATE);

		assertThat(found).isPresent();
		assertThat(found.get().getFeature()).isEqualTo(ClientFeature.BATCH_PAYMENTS);
		assertThat(found.get().getParticipantType()).isEqualTo(ParticipantType.CORPORATE);
		assertThat(found.get().isEnabled()).isTrue();
		assertThat(found.get().getParticipantId()).isNull();
	}

	@Test
	@DisplayName("a client's exception is NOT returned as the type rule")
	void anExceptionIsNeverMistakenForATypeRule() {
		// same feature + type, but scoped to one client — the IsNull clause must exclude it
		saveOverride(ClientFeature.SERVICE_REQUESTS, CLIENT_ID, true);

		var typeRule = repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
				ClientFeature.SERVICE_REQUESTS, ParticipantType.INDIVIDUAL);

		assertThat(typeRule).isEmpty();
	}

	@Test
	@DisplayName("the type rule is NOT returned as a client's exception")
	void aTypeRuleIsNeverMistakenForAnException() {
		saveTypeRule(ClientFeature.SERVICE_REQUESTS, ParticipantType.INDIVIDUAL, false);

		var override = repository.findFirstByFeatureAndParticipantId(
				ClientFeature.SERVICE_REQUESTS, CLIENT_ID);

		assertThat(override).isEmpty();
	}

	@Test
	@DisplayName("an exception is scoped to its own client")
	void exceptionsDoNotLeakBetweenClients() {
		saveOverride(ClientFeature.SERVICE_REQUESTS, CLIENT_ID, true);

		assertThat(repository.findFirstByFeatureAndParticipantId(
				ClientFeature.SERVICE_REQUESTS, CLIENT_ID)).isPresent();
		assertThat(repository.findFirstByFeatureAndParticipantId(
				ClientFeature.SERVICE_REQUESTS, OTHER_CLIENT_ID)).isEmpty();
	}

	@Test
	@DisplayName("findAllByParticipantIdIsNull returns every type rule and no exception")
	void listingTypeRulesExcludesExceptions() {
		saveTypeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.CORPORATE, true);
		saveTypeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL, false);
		saveOverride(ClientFeature.SERVICE_REQUESTS, CLIENT_ID, true);

		var rules = repository.findAllByParticipantIdIsNull();

		assertThat(rules).hasSize(2);
		assertThat(rules).allSatisfy(rule -> assertThat(rule.getParticipantId()).isNull());
	}

	@Test
	@DisplayName("findAllByParticipantTypeAndParticipantIdIsNull returns one type's rules only")
	void listingOneTypesRules() {
		saveTypeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.CORPORATE, true);
		saveTypeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL, false);
		saveOverride(ClientFeature.BATCH_PAYMENTS, CLIENT_ID, true);

		var rules = repository.findAllByParticipantTypeAndParticipantIdIsNull(ParticipantType.INDIVIDUAL);

		assertThat(rules).hasSize(1);
		assertThat(rules.get(0).getParticipantType()).isEqualTo(ParticipantType.INDIVIDUAL);
		assertThat(rules.get(0).isEnabled()).isFalse();
	}

	@Test
	@DisplayName("findAllByParticipantId returns one client's exceptions only")
	void listingOneClientsExceptions() {
		saveOverride(ClientFeature.SERVICE_REQUESTS, CLIENT_ID, true);
		saveOverride(ClientFeature.TELEGRAPHIC_TRANSFER, CLIENT_ID, false);
		saveOverride(ClientFeature.SERVICE_REQUESTS, OTHER_CLIENT_ID, true);
		saveTypeRule(ClientFeature.BATCH_PAYMENTS, ParticipantType.INDIVIDUAL, false);

		var exceptions = repository.findAllByParticipantId(CLIENT_ID);

		assertThat(exceptions).hasSize(2);
		assertThat(exceptions).allSatisfy(e -> assertThat(e.getParticipantId()).isEqualTo(CLIENT_ID));
	}

	@Test
	@DisplayName("a cleared exception (soft delete) stops being found")
	void clearingAnExceptionRemovesItFromReads() {
		var override = saveOverride(ClientFeature.SERVICE_REQUESTS, CLIENT_ID, true);

		// Clearing an exception hands the client back to its type's rule. The entity carries the standard
		// @Where(deleted is null) filter, so a deleted row must not resurface as an override.
		repository.delete(override);
		em.flush();
		em.clear();

		assertThat(repository.findFirstByFeatureAndParticipantId(
				ClientFeature.SERVICE_REQUESTS, CLIENT_ID)).isEmpty();
		assertThat(repository.findAllByParticipantId(CLIENT_ID)).isEmpty();
	}
}
