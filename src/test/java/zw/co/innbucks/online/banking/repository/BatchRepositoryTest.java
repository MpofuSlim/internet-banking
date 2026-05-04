package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class BatchRepositoryTest {

	@Autowired private TestEntityManager em;
	@Autowired private BatchRepository repository;

	private Batch saveBatch(String clientId, TranStatus status, String reference) {
		Batch b = Batch.builder()
				.clientId(clientId)
				.status(status)
				.reference(reference)
				.type(BatchType.INTERNAL_TRANSFER)
				.debitMode(DebitMode.BULK)
				.currency(Currency.USD)
				.initiatedBy("user-1")
				.build();
		return em.persistFlushFind(b);
	}

	@Nested
	@DisplayName("findAllByClientIdOrderByUpdatedDesc")
	class ClientBatches {

		@Test
		void returnsOnlyClientsBatches() {
			Batch mine = saveBatch("client-a", TranStatus.INITIATED, "REF-A");
			saveBatch("client-b", TranStatus.INITIATED, "REF-B");

			List<Batch> results = repository.findAllByClientIdOrderByUpdatedDesc("client-a");

			assertThat(results).extracting(Batch::getId).containsExactly(mine.getId());
		}
	}

	@Nested
	@DisplayName("findAllByStatusIn")
	class ByStatuses {

		@Test
		void matchesAnyOfTheStatuses() {
			Batch a = saveBatch("client-a", TranStatus.INITIATED, "REF-A");
			Batch b = saveBatch("client-a", TranStatus.PENDING_BULK_DEBIT, "REF-B");
			saveBatch("client-a", TranStatus.COMPLETED, "REF-C");

			List<Batch> results = repository.findAllByStatusIn(
					List.of(TranStatus.INITIATED, TranStatus.PENDING_BULK_DEBIT));

			assertThat(results).extracting(Batch::getId).containsExactlyInAnyOrder(a.getId(), b.getId());
		}
	}

	@Nested
	@DisplayName("findAllByClientIdAndReferenceContainingIgnoreCase")
	class SearchByReference {

		@Test
		void caseInsensitiveSubstringMatch() {
			Batch a = saveBatch("client-a", TranStatus.INITIATED, "PAYROLL-JAN-2026");
			Batch b = saveBatch("client-a", TranStatus.INITIATED, "RTGS-BULK-001");
			saveBatch("client-b", TranStatus.INITIATED, "PAYROLL-FEB");

			var page = repository.findAllByClientIdAndReferenceContainingIgnoreCase(
					"client-a", "payroll", PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(Batch::getId).containsExactly(a.getId());
			assertThat(page.getContent()).extracting(Batch::getId).doesNotContain(b.getId());
		}
	}

	@Nested
	@DisplayName("findFirstByIdAndClientId")
	class ScopedLookup {

		@Test
		void returnsBatchWhenClientMatches() {
			Batch b = saveBatch("client-a", TranStatus.INITIATED, "REF-A");
			assertThat(repository.findFirstByIdAndClientId(b.getId(), "client-a")).isPresent();
		}

		@Test
		void returnsEmptyWhenClientDoesNotMatch() {
			Batch b = saveBatch("client-a", TranStatus.INITIATED, "REF-A");
			assertThat(repository.findFirstByIdAndClientId(b.getId(), "other")).isEmpty();
		}
	}
}
