package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class TransactionRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private TransactionRepository repository;

	private static final String CLIENT_ID = "client-1";
	private static final String BENEFICIARY_ID = "bene-1";

	private Transaction saveTx(TranStatus status) {
		Transaction t = Transaction.builder()
				.type(TranType.TRANSFER)
				.extendedType(ExtendedType.INTERNAL)
				.status(status)
				.amount(BigDecimal.TEN)
				.currency(Currency.USD)
				.clientId(CLIENT_ID)
				.debitMode(DebitMode.INDIVIDUAL)
				.sourceAccount("1111")
				.beneficiaryAccount("2222")
				.beneficiaryId(BENEFICIARY_ID)
				.reference("REF-" + status + "-" + System.nanoTime())
				.build();
		return em.persistFlushFind(t);
	}

	@BeforeEach
	void cleanSlate() {
		em.getEntityManager().createQuery("delete from Transaction").executeUpdate();
	}

	@Nested
	@DisplayName("countPendingByBeneficiary — resilient NOT-IN query")
	class CountPending {

		@Test
		void countsNonTerminalTransactionsForBeneficiary() {
			saveTx(TranStatus.INITIATED);
			saveTx(TranStatus.PENDING_VERIFICATION);
			saveTx(TranStatus.AUTH_APPROVED);
			saveTx(TranStatus.COMPLETED);   // terminal — excluded
			saveTx(TranStatus.REJECTED);    // terminal — excluded
			saveTx(TranStatus.CANCELLED);   // terminal — excluded
			saveTx(TranStatus.ERROR);       // terminal — excluded
			saveTx(TranStatus.ABORTED);     // terminal — excluded
			saveTx(TranStatus.EXPIRED);     // terminal — excluded
			saveTx(TranStatus.BULK_DEBIT_FAILED); // treated as terminal by the query

			long count = repository.countPendingByBeneficiary(CLIENT_ID, BENEFICIARY_ID);

			assertThat(count).isEqualTo(3);
		}

		@Test
		void differentClientOrBeneficiaryIsExcluded() {
			saveTx(TranStatus.INITIATED);

			assertThat(repository.countPendingByBeneficiary("other-client", BENEFICIARY_ID)).isZero();
			assertThat(repository.countPendingByBeneficiary(CLIENT_ID, "other-bene")).isZero();
		}

		@Test
		void noTransactionsReturnsZero() {
			assertThat(repository.countPendingByBeneficiary(CLIENT_ID, BENEFICIARY_ID)).isZero();
		}

		@ParameterizedTest
		@EnumSource(value = TranStatus.class, names = {
				"INITIATED", "PENDING", "PENDING_VERIFICATION", "PENDING_BULK_DEBIT",
				"AUTH_APPROVED", "BULK_DEBIT_APPROVED", "APPROVED", "PARTIALLY_APPROVED",
				"SUBMITTED", "PROCESSING", "SCHEDULED"
		})
		void eachIntermediateStatusCountsAsPending(TranStatus status) {
			saveTx(status);
			assertThat(repository.countPendingByBeneficiary(CLIENT_ID, BENEFICIARY_ID)).isEqualTo(1);
		}

		@ParameterizedTest
		@EnumSource(value = TranStatus.class, names = {
				"COMPLETED", "REJECTED", "CANCELLED", "ERROR", "ABORTED",
				"EXPIRED", "BULK_DEBIT_FAILED"
		})
		void terminalAndFailedStatusesAreExcluded(TranStatus status) {
			saveTx(status);
			assertThat(repository.countPendingByBeneficiary(CLIENT_ID, BENEFICIARY_ID)).isZero();
		}
	}

	@Nested
	@DisplayName("search / list filters")
	class SearchAndFilter {

		@Test
		void searchMatchesReferenceNarrationAndBeneficiaryFields() {
			Transaction a = saveTx(TranStatus.INITIATED);
			a.setNarration("Gym subscription");
			em.persistAndFlush(a);

			Transaction b = saveTx(TranStatus.COMPLETED);
			b.setBeneficiaryName("Jane Doe");
			em.persistAndFlush(b);

			var page = repository.searchClientTransactions(CLIENT_ID, "jane",
					org.springframework.data.domain.PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(Transaction::getId).contains(b.getId());
			assertThat(page.getContent()).extracting(Transaction::getId).doesNotContain(a.getId());
		}

		@Test
		void findFirstByIdAndClientIdScopesToClient() {
			Transaction a = saveTx(TranStatus.INITIATED);

			assertThat(repository.findFirstByIdAndClientId(a.getId(), CLIENT_ID)).isPresent();
			assertThat(repository.findFirstByIdAndClientId(a.getId(), "other-client")).isEmpty();
		}
	}

	@Nested
	@DisplayName("batch bulk update methods")
	class BatchUpdates {

		@Test
		void cancelBatchTransactionsCancelsInitiatedAndPendingVerifOnly() {
			Transaction a = saveTx(TranStatus.INITIATED);
			a.setBatchId("batch-X");
			em.persistAndFlush(a);

			Transaction b = saveTx(TranStatus.PENDING_VERIFICATION);
			b.setBatchId("batch-X");
			em.persistAndFlush(b);

			Transaction approved = saveTx(TranStatus.AUTH_APPROVED);
			approved.setBatchId("batch-X");
			em.persistAndFlush(approved);

			Transaction unrelated = saveTx(TranStatus.INITIATED);
			unrelated.setBatchId("batch-Y");
			em.persistAndFlush(unrelated);

			int updated = repository.cancelBatchTransactions("batch-X");

			assertThat(updated).isEqualTo(2);
			em.clear();
			assertThat(em.find(Transaction.class, a.getId()).getStatus()).isEqualTo(TranStatus.CANCELLED);
			assertThat(em.find(Transaction.class, b.getId()).getStatus()).isEqualTo(TranStatus.CANCELLED);
			assertThat(em.find(Transaction.class, approved.getId()).getStatus()).isEqualTo(TranStatus.AUTH_APPROVED);
			assertThat(em.find(Transaction.class, unrelated.getId()).getStatus()).isEqualTo(TranStatus.INITIATED);
		}

		@Test
		void rejectBatchTransactionsRejectsInitiatedEntries() {
			Transaction a = saveTx(TranStatus.INITIATED);
			a.setBatchId("batch-Z");
			em.persistAndFlush(a);

			int updated = repository.rejectBatchTransactions("batch-Z", List.of("approver-1"), "Invalid details");

			assertThat(updated).isEqualTo(1);
			em.clear();
			Transaction reloaded = em.find(Transaction.class, a.getId());
			assertThat(reloaded.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(reloaded.getRejectedReason()).isEqualTo("Invalid details");
		}

		@Test
		void approveBulkDebitBatchTransactionsOnlyTouchesPendingBulkDebit() {
			Transaction a = saveTx(TranStatus.PENDING_BULK_DEBIT);
			a.setBatchId("batch-B");
			em.persistAndFlush(a);

			Transaction b = saveTx(TranStatus.AUTH_APPROVED);
			b.setBatchId("batch-B");
			em.persistAndFlush(b);

			int updated = repository.approveBulkDebitBatchTransactions(
					"batch-B", TranStatus.BULK_DEBIT_APPROVED, "DEBIT-REF");

			assertThat(updated).isEqualTo(1);
			em.clear();
			assertThat(em.find(Transaction.class, a.getId()).getStatus()).isEqualTo(TranStatus.BULK_DEBIT_APPROVED);
			assertThat(em.find(Transaction.class, b.getId()).getStatus()).isEqualTo(TranStatus.AUTH_APPROVED);
		}
	}

	@Nested
	@DisplayName("claimForProcessing()")
	class ClaimForProcessing {

		@Test
		void claimsAnAuthApprovedRowExactlyOnce() {
			Transaction tx = saveTx(TranStatus.AUTH_APPROVED);

			assertThat(repository.claimForProcessing(tx.getId())).isEqualTo(1);
			em.clear();
			assertThat(em.find(Transaction.class, tx.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);

			// A second worker (or cycle) racing the same row loses — it is no longer claimable.
			assertThat(repository.claimForProcessing(tx.getId())).isZero();
		}

		@Test
		void claimsABulkDebitApprovedRow() {
			Transaction tx = saveTx(TranStatus.BULK_DEBIT_APPROVED);

			assertThat(repository.claimForProcessing(tx.getId())).isEqualTo(1);
			em.clear();
			assertThat(em.find(Transaction.class, tx.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
		}

		@ParameterizedTest
		@EnumSource(value = TranStatus.class,
				names = {"AUTH_APPROVED", "BULK_DEBIT_APPROVED"}, mode = EnumSource.Mode.EXCLUDE)
		void leavesRowsThatAreNotApprovedForDispatchUntouched(TranStatus status) {
			Transaction tx = saveTx(status);

			assertThat(repository.claimForProcessing(tx.getId())).isZero();
			em.clear();
			assertThat(em.find(Transaction.class, tx.getId()).getStatus()).isEqualTo(status);
		}
	}
}
