package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.model.DebtorSupplier;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The reads behind the submission gate and the debtor picker. A wrong one here does not break a
 * screen — it either lets a supplier submit against an anchor that never agreed to them, or hides an
 * anchor that did.
 */
@DataJpaTest
@ActiveProfiles("test")
class DebtorSupplierRepositoryTest {

	@Autowired
	private TestEntityManager entityManager;

	@Autowired
	private DebtorSupplierRepository repository;

	private DebtorSupplier persist(String debtorId, String supplierId, LocalDateTime deleted) {

		var entry = DebtorSupplier.builder()
				.debtorParticipantId(debtorId)
				.supplierParticipantId(supplierId)
				.suggestedDiscountRate(new BigDecimal("12.00"))
				.capturedBy("officer-1")
				.capturedByName("Credit Officer")
				.build();
		entry.setDeleted(deleted);
		return entityManager.persistAndFlush(entry);
	}

	@Test
	void gateSeesOnlyLiveEntries() {

		persist("debtor-1", "supplier-live", null);
		// a removed supplier is a soft delete; the gate must stop seeing it the moment it is removed
		persist("debtor-1", "supplier-removed", LocalDateTime.now());
		entityManager.clear();

		assertThat(repository.existsByDebtorParticipantIdAndSupplierParticipantId("debtor-1", "supplier-live")).isTrue();
		assertThat(repository.existsByDebtorParticipantIdAndSupplierParticipantId("debtor-1", "supplier-removed")).isFalse();
		assertThat(repository.existsByDebtorParticipantIdAndSupplierParticipantId("debtor-2", "supplier-live")).isFalse();
	}

	@Test
	void listsAreScopedToOneSideAndExcludeRemovedEntries() {

		persist("debtor-1", "supplier-1", null);
		persist("debtor-1", "supplier-2", null);
		persist("debtor-2", "supplier-1", null);
		persist("debtor-2", "supplier-3", LocalDateTime.now());
		entityManager.clear();

		assertThat(repository.findAllByDebtorParticipantIdOrderByCreatedAsc("debtor-1"))
				.extracting(DebtorSupplier::getSupplierParticipantId)
				.containsExactly("supplier-1", "supplier-2");
		assertThat(repository.findAllBySupplierParticipantIdOrderByCreatedAsc("supplier-1"))
				.extracting(DebtorSupplier::getDebtorParticipantId)
				.containsExactlyInAnyOrder("debtor-1", "debtor-2");
		assertThat(repository.findAllByDebtorParticipantIdOrderByCreatedAsc("debtor-2"))
				.extracting(DebtorSupplier::getSupplierParticipantId)
				.containsExactly("supplier-1");
	}

	@Test
	void entryLookupIsScopedToItsDebtor() {

		var entry = persist("debtor-1", "supplier-1", null);
		entityManager.clear();

		assertThat(repository.findFirstByIdAndDebtorParticipantId(entry.getId(), "debtor-1")).isPresent();
		// the same id under another debtor's path must not resolve — a remove would otherwise cross lists
		assertThat(repository.findFirstByIdAndDebtorParticipantId(entry.getId(), "debtor-2")).isEmpty();
	}
}
