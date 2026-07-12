package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.model.InternationalBank;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class InternationalBankRepositoryTest {

	@Autowired
	private TestEntityManager entityManager;
	@Autowired
	private InternationalBankRepository repository;

	private InternationalBank persistBank(String swiftCode, String bankName, String country, String city) {
		return entityManager.persistFlushFind(InternationalBank.builder()
				.swiftCode(swiftCode)
				.bankName(bankName)
				.country(country)
				.city(city)
				.build());
	}

	private PageRequest firstTen() {
		return PageRequest.of(0, 10, Sort.by("bankName").ascending());
	}

	@Test
	void searchMatchesBankNameCaseInsensitively() {
		persistBank("BARCGB22", "Barclays Bank", "United Kingdom", "London");
		persistBank("SBZAZAJJ", "Standard Bank", "South Africa", "Johannesburg");

		var page = repository.search("barclays", firstTen());

		assertThat(page.getContent()).extracting(InternationalBank::getSwiftCode)
				.containsExactly("BARCGB22");
	}

	@Test
	void searchMatchesSwiftCode() {
		persistBank("BARCGB22", "Barclays Bank", "United Kingdom", "London");
		persistBank("SBZAZAJJ", "Standard Bank", "South Africa", "Johannesburg");

		var page = repository.search("sbzaza", firstTen());

		assertThat(page.getContent()).extracting(InternationalBank::getBankName)
				.containsExactly("Standard Bank");
	}

	@Test
	void searchMatchesCountry() {
		persistBank("BARCGB22", "Barclays Bank", "United Kingdom", "London");
		persistBank("SBZAZAJJ", "Standard Bank", "South Africa", "Johannesburg");
		persistBank("FIRNZAJJ", "FirstRand Bank", "South Africa", "Johannesburg");

		var page = repository.search("south africa", firstTen());

		assertThat(page.getContent()).extracting(InternationalBank::getSwiftCode)
				.containsExactlyInAnyOrder("SBZAZAJJ", "FIRNZAJJ");
	}

	@Test
	void softDeletedBanksAreInvisible() {
		var bank = persistBank("BARCGB22", "Barclays Bank", "United Kingdom", "London");
		bank.setDeleted(LocalDateTime.now());
		entityManager.persistAndFlush(bank);
		entityManager.clear();

		assertThat(repository.search("barclays", firstTen()).getContent()).isEmpty();
		assertThat(repository.findFirstBySwiftCodeIgnoreCase("BARCGB22")).isEmpty();
	}

	@Test
	void findFirstBySwiftCodeIsCaseInsensitive() {
		persistBank("BARCGB22", "Barclays Bank", "United Kingdom", "London");

		assertThat(repository.findFirstBySwiftCodeIgnoreCase("barcgb22")).isPresent();
	}
}
