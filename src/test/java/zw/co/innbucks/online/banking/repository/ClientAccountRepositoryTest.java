package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Executes the cash-request eligibility queries against H2 — the union of the read-only custodial
 * baseline and full-access accounts in the widened currency, scoped to ONE participant. The unit
 * tests mock the repository, so without this the JPQL itself would ship unexecuted.
 */
@DataJpaTest
@ActiveProfiles("test")
class ClientAccountRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private ClientAccountRepository repository;

	private static final String CLIENT_ID = "client-1";

	private ClientAccount save(String participantId, String number, Currency currency, boolean readOnly) {
		return save(participantId, number, currency, readOnly, readOnly ? "CUSTODIAL" : "CURRENT");
	}

	private ClientAccount save(String participantId, String number, Currency currency, boolean readOnly,
	                           String accountType) {
		ClientAccount account = ClientAccount.builder()
				.name("Account " + number)
				.accountNumber(number)
				.currency(currency)
				.participantId(participantId)
				.accountType(accountType)
				.readOnlyAccount(readOnly)
				.build();
		return em.persistFlushFind(account);
	}

	@BeforeEach
	void cleanSlate() {
		em.getEntityManager().createQuery("delete from ClientAccount").executeUpdate();
	}

	@Test
	@DisplayName("eligible = read-only custodial ∪ widened-currency full-access bank, this participant only")
	void unionScopesToParticipantAndRule() {
		ClientAccount custodialZwg = save(CLIENT_ID, "2637000001", Currency.ZWG, true);
		ClientAccount fullUsd = save(CLIENT_ID, "1009000001", Currency.USD, false);
		save(CLIENT_ID, "1009000002", Currency.ZWG, false);           // full-access non-USD — out
		save("client-2", "1009000003", Currency.USD, false);          // another participant's USD — out
		save(CLIENT_ID, "2637001111", Currency.USD, false, "WALLET"); // full-access USD WALLET — out
		ClientAccount custodialWallet =
				save(CLIENT_ID, "2637002222", Currency.USD, true, "WALLET"); // read-only wallet — baseline, in
		ClientAccount nullTypeUsd =
				save(CLIENT_ID, "1009000004", Currency.USD, false, null);    // untyped USD — not a wallet, in

		assertThat(repository.findAllCashRequestEligible(CLIENT_ID, Currency.USD))
				.extracting(ClientAccount::getId)
				.containsExactlyInAnyOrder(custodialZwg.getId(), fullUsd.getId(),
						custodialWallet.getId(), nullTypeUsd.getId());
	}

	@Test
	@DisplayName("exists variant answers the same rule")
	void existsFollowsTheSameRule() {
		save(CLIENT_ID, "1009000002", Currency.ZWG, false);           // full-access non-USD
		save(CLIENT_ID, "2637001111", Currency.USD, false, "WALLET"); // full-access USD wallet

		assertThat(repository.existsCashRequestEligible(CLIENT_ID, Currency.USD)).isFalse();

		save(CLIENT_ID, "1009000001", Currency.USD, false);

		assertThat(repository.existsCashRequestEligible(CLIENT_ID, Currency.USD)).isTrue();
	}

	@Test
	@DisplayName("soft-deleted accounts never qualify")
	void softDeletedAccountsAreExcluded() {
		ClientAccount usd = save(CLIENT_ID, "1009000001", Currency.USD, false);
		usd.setDeleted(java.time.LocalDateTime.now());
		em.persistAndFlush(usd);
		em.clear();

		assertThat(repository.findAllCashRequestEligible(CLIENT_ID, Currency.USD)).isEmpty();
		assertThat(repository.existsCashRequestEligible(CLIENT_ID, Currency.USD)).isFalse();
	}
}
