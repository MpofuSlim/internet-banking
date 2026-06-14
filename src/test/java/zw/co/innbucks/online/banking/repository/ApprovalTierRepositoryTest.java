package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierLimit;
import zw.co.innbucks.online.banking.domain.model.User;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class ApprovalTierRepositoryTest {

	private static final String PID = "participant-1";

	@Autowired private TestEntityManager em;
	@Autowired private ApprovalTierRepository repository;

	private User saveUser(String email) {
		return em.persistFlushFind(User.builder()
				.firstName("Test").lastName("User").email(email)
				.active(true).participantId(PID).build());
	}

	private ApprovalTier saveTier(int level, Set<User> members, Currency... currencies) {
		ApprovalTier tier = em.persistFlushFind(ApprovalTier.builder()
				.participantId(PID).name("Level " + level)
				.tierLevel(level).requiredApprovals(1)
				.members(members)
				.build());
		// Persist limits from the owning (child) side so this setup is independent of the
		// parent collection type.
		for (Currency c : currencies) {
			em.persistAndFlush(ApprovalTierLimit.builder()
					.approvalTier(tier).currency(c)
					.maxAmount(BigDecimal.valueOf(10_000)).build());
		}
		return tier;
	}

	// REGRESSION: the EntityGraph on this query joins members + limits in one SQL. With
	// limits declared as a List (Hibernate bag) the cartesian rows were kept, so every
	// limit surfaced once per member (2 members x 2 currencies = 4 entries). The Set
	// declaration collapses them back to one per currency.
	@Test
	@DisplayName("limits are not duplicated when a tier has multiple members")
	void limitsNotDuplicatedByMemberJoin() {
		Set<User> members = Set.of(saveUser("a@example.com"), saveUser("b@example.com"));
		saveTier(1, members, Currency.USD, Currency.ZWG);
		em.clear();

		List<ApprovalTier> tiers = repository.findAllByParticipantIdOrderByTierLevelAsc(PID);

		assertThat(tiers).hasSize(1);
		assertThat(tiers.get(0).getMembers()).hasSize(2);
		assertThat(tiers.get(0).getLimits())
				.hasSize(2)
				.extracting(ApprovalTierLimit::getCurrency)
				.containsExactlyInAnyOrder(Currency.USD, Currency.ZWG);
	}

	@Test
	@DisplayName("tiers come back ordered by level")
	void tiersOrderedByLevel() {
		saveTier(2, Set.of(saveUser("c@example.com")), Currency.USD);
		saveTier(1, Set.of(saveUser("d@example.com")), Currency.USD);
		em.clear();

		List<ApprovalTier> tiers = repository.findAllByParticipantIdOrderByTierLevelAsc(PID);

		assertThat(tiers).extracting(ApprovalTier::getTierLevel).containsExactly(1, 2);
	}
}
