package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DataJpaTest
@ActiveProfiles("test")
class BeneficiaryRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private BeneficiaryRepository repository;

	private Beneficiary beneficiary;

	@BeforeEach
	void setUp() {
		beneficiary = TestFixtures.internalBeneficiary();
		beneficiary.setUsageCount(3);
		beneficiary.setId(null); // let the provider assign the id
		beneficiary = em.persistFlushFind(beneficiary);
	}

	@Test
	@DisplayName("incrementUsage bumps the counter and stamps lastUsed atomically")
	void incrementUsageBumpsCounterAndLastUsed() {
		LocalDateTime now = LocalDateTime.now();

		int updated = repository.incrementUsage(beneficiary.getId(), beneficiary.getClientId(), now);

		assertThat(updated).isEqualTo(1);
		em.clear(); // drop the cached instance so we read the DB row, not the stale context
		Beneficiary reloaded = em.find(Beneficiary.class, beneficiary.getId());
		assertThat(reloaded.getUsageCount()).isEqualTo(4);
		// H2 stores timestamp(6); the in-memory nanos get truncated, so compare with tolerance.
		assertThat(reloaded.getLastUsed()).isCloseTo(now, within(1, ChronoUnit.SECONDS));
	}

	@Test
	@DisplayName("incrementUsage applied twice reflects both bumps (no lost update)")
	void incrementUsageIsCumulative() {
		repository.incrementUsage(beneficiary.getId(), beneficiary.getClientId(), LocalDateTime.now());
		repository.incrementUsage(beneficiary.getId(), beneficiary.getClientId(), LocalDateTime.now());

		em.clear();
		Beneficiary reloaded = em.find(Beneficiary.class, beneficiary.getId());
		assertThat(reloaded.getUsageCount()).isEqualTo(5);
	}

	@Test
	@DisplayName("incrementUsage is client-scoped — a foreign clientId touches no row")
	void incrementUsageIsClientScoped() {
		int updated = repository.incrementUsage(beneficiary.getId(), "some-other-client", LocalDateTime.now());

		assertThat(updated).isZero();
		em.clear();
		Beneficiary reloaded = em.find(Beneficiary.class, beneficiary.getId());
		assertThat(reloaded.getUsageCount()).isEqualTo(3);
	}
}
