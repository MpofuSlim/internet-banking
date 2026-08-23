package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the blast-radius-critical behaviour of the Batch Cash Requests feature against H2: the
 * standalone {@code /service-requests} list must EXCLUDE batched children ({@code batchId IS NULL}),
 * the child list/count must scope to one batch, and the bulk approve/reject/cancel methods must touch
 * only the INITIATED children of the target batch. Mirrors {@code TransactionRepositoryTest}.
 */
@DataJpaTest
@ActiveProfiles("test")
class ServiceRequestRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private ServiceRequestRepository repository;

	private static final String CLIENT_ID = "client-1";

	private ServiceRequest save(String batchId, TranStatus status, String narration, String reference) {
		ServiceRequest sr = ServiceRequest.builder()
				.clientId(CLIENT_ID)
				.batchId(batchId)
				.type(RequestType.CASH_INSTRUCTION)
				.status(status)
				.sourceAccount("2637000001")
				.feeAccount("1009000001")
				.amount(BigDecimal.TEN)
				.currency(Currency.USD)
				.narration(narration)
				.reference(reference)
				.approvedBy(new ArrayList<>())
				.rejectedBy(new ArrayList<>())
				.notificationEmails(new ArrayList<>())
				.build();
		return em.persistFlushFind(sr);
	}

	@BeforeEach
	void cleanSlate() {
		em.getEntityManager().createQuery("delete from ServiceRequest").executeUpdate();
	}

	@Nested
	@DisplayName("standalone list excludes batched children")
	class StandaloneList {

		@Test
		void findAllByClientIdAndBatchIdIsNullExcludesBatchedChildren() {
			ServiceRequest standaloneA = save(null, TranStatus.INITIATED, "Standalone A", "REF-A");
			ServiceRequest standaloneB = save(null, TranStatus.COMPLETED, "Standalone B", "REF-B");
			save("batch-1", TranStatus.INITIATED, "Child 1", "REF-C1");
			save("batch-1", TranStatus.INITIATED, "Child 2", "REF-C2");

			var page = repository.findAllByClientIdAndBatchIdIsNull(CLIENT_ID, PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(ServiceRequest::getId)
					.containsExactlyInAnyOrder(standaloneA.getId(), standaloneB.getId());
		}

		@Test
		void scopesToClient() {
			save(null, TranStatus.INITIATED, "Mine", "REF-MINE");
			ServiceRequest other = ServiceRequest.builder()
					.clientId("other-client").type(RequestType.CASH_INSTRUCTION).status(TranStatus.INITIATED)
					.amount(BigDecimal.ONE).currency(Currency.USD).reference("REF-OTHER")
					.approvedBy(new ArrayList<>()).rejectedBy(new ArrayList<>()).notificationEmails(new ArrayList<>())
					.build();
			em.persistFlushFind(other);

			var page = repository.findAllByClientIdAndBatchIdIsNull(CLIENT_ID, PageRequest.of(0, 10));

			assertThat(page.getContent()).hasSize(1);
			assertThat(page.getContent().get(0).getReference()).isEqualTo("REF-MINE");
		}

		@Test
		void searchExcludesBatchedChildrenEvenOnMatchingNarration() {
			ServiceRequest standalone = save(null, TranStatus.INITIATED, "Magya payout", "REF-S");
			save("batch-1", TranStatus.INITIATED, "Magya payout", "REF-CHILD"); // same narration, but batched

			var page = repository.searchByClientIdAndBatchIdIsNull(CLIENT_ID, "magya", PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(ServiceRequest::getId).containsExactly(standalone.getId());
		}
	}

	@Nested
	@DisplayName("child list / count")
	class Children {

		@Test
		void findAllByClientIdAndBatchIdReturnsOnlyThatBatchesChildren() {
			save("batch-1", TranStatus.INITIATED, "Child 1", "REF-1");
			save("batch-1", TranStatus.INITIATED, "Child 2", "REF-2");
			save("batch-2", TranStatus.INITIATED, "Other batch", "REF-3");

			var page = repository.findAllByClientIdAndBatchId(CLIENT_ID, "batch-1", PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(ServiceRequest::getReference)
					.containsExactlyInAnyOrder("REF-1", "REF-2");
		}

		@Test
		void countByBatchIdCountsOnlyThatBatch() {
			save("batch-1", TranStatus.INITIATED, "Child 1", "REF-1");
			save("batch-1", TranStatus.INITIATED, "Child 2", "REF-2");
			save("batch-2", TranStatus.INITIATED, "Other", "REF-3");
			save(null, TranStatus.INITIATED, "Standalone", "REF-4");

			assertThat(repository.countByBatchId("batch-1")).isEqualTo(2);
			assertThat(repository.countByBatchId("batch-2")).isEqualTo(1);
		}

		@Test
		void findAllByBatchIdOrderByCreatedAscReturnsEveryChild() {
			save("batch-1", TranStatus.INITIATED, "Child 1", "REF-1");
			save("batch-1", TranStatus.INITIATED, "Child 2", "REF-2");
			save("batch-2", TranStatus.INITIATED, "Other", "REF-3");

			List<ServiceRequest> children = repository.findAllByBatchIdOrderByCreatedAsc("batch-1");

			assertThat(children).extracting(ServiceRequest::getReference)
					.containsExactlyInAnyOrder("REF-1", "REF-2");
		}
	}

	@Nested
	@DisplayName("converter-backed columns hold long values")
	class WideColumns {

		@Test
		void notificationEmailsBeyond255CharactersPersists() {
			// Ten corporate addresses join to well over the 255-char varchar default that used to
			// reject the INSERT — the columns are text now (@Column(columnDefinition = "text")).
			List<String> emails = new ArrayList<>();
			for (int i = 1; i <= 10; i++) {
				emails.add("approver.number" + i + "@corporate-client-domain.co.za");
			}
			assertThat(String.join(";", emails).length()).isGreaterThan(255);

			ServiceRequest sr = ServiceRequest.builder()
					.clientId(CLIENT_ID)
					.type(RequestType.CASH_INSTRUCTION)
					.status(TranStatus.INITIATED)
					.amount(BigDecimal.TEN)
					.currency(Currency.USD)
					.reference("REF-WIDE")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.notificationEmails(emails)
					.build();

			ServiceRequest reloaded = em.persistFlushFind(sr);

			assertThat(reloaded.getNotificationEmails()).containsExactlyElementsOf(emails);
		}
	}

	@Nested
	@DisplayName("bulk status updates")
	class BulkUpdates {

		@Test
		void approveByBatchIdCompletesOnlyInitiatedChildrenOfTheBatch() {
			ServiceRequest initiated = save("batch-1", TranStatus.INITIATED, "Child 1", "REF-1");
			ServiceRequest alreadyDone = save("batch-1", TranStatus.COMPLETED, "Child 2", "REF-2");
			ServiceRequest otherBatch = save("batch-2", TranStatus.INITIATED, "Other", "REF-3");

			int updated = repository.approveByBatchId("batch-1", List.of("Approver One"), TranStatus.COMPLETED);

			assertThat(updated).isEqualTo(1);
			em.clear();
			ServiceRequest reloaded = em.find(ServiceRequest.class, initiated.getId());
			assertThat(reloaded.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(reloaded.getApprovedBy()).containsExactly("Approver One");
			assertThat(reloaded.getResponseCode()).isEqualTo("00");
			// untouched: already-terminal child + the other batch
			assertThat(em.find(ServiceRequest.class, alreadyDone.getId()).getResponseCode()).isNull();
			assertThat(em.find(ServiceRequest.class, otherBatch.getId()).getStatus()).isEqualTo(TranStatus.INITIATED);
		}

		@Test
		void rejectByBatchIdRejectsInitiatedChildrenWithReason() {
			ServiceRequest a = save("batch-1", TranStatus.INITIATED, "Child 1", "REF-1");
			ServiceRequest other = save("batch-2", TranStatus.INITIATED, "Other", "REF-2");

			int updated = repository.rejectByBatchId("batch-1", List.of("Approver One"), "Wrong details");

			assertThat(updated).isEqualTo(1);
			em.clear();
			ServiceRequest reloaded = em.find(ServiceRequest.class, a.getId());
			assertThat(reloaded.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(reloaded.getRejectedReason()).isEqualTo("Wrong details");
			assertThat(reloaded.getRejectedBy()).containsExactly("Approver One");
			assertThat(em.find(ServiceRequest.class, other.getId()).getStatus()).isEqualTo(TranStatus.INITIATED);
		}

		@Test
		void cancelByBatchIdCancelsInitiatedChildren() {
			ServiceRequest a = save("batch-1", TranStatus.INITIATED, "Child 1", "REF-1");
			ServiceRequest done = save("batch-1", TranStatus.COMPLETED, "Child 2", "REF-2");

			int updated = repository.cancelByBatchId("batch-1");

			assertThat(updated).isEqualTo(1);
			em.clear();
			assertThat(em.find(ServiceRequest.class, a.getId()).getStatus()).isEqualTo(TranStatus.CANCELLED);
			// terminal child is not re-cancelled
			assertThat(em.find(ServiceRequest.class, done.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
		}
	}
}
