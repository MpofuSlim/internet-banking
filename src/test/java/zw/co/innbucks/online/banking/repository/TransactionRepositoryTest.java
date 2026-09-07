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
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.User;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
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
	@DisplayName("daily recon extract — settled AND failed, or stranded money stays invisible")
	class ReconExtract {

		private Transaction saveProcessedTx(TranStatus status, LocalDateTime processed) {
			Transaction t = saveTx(status);
			t.setProcessed(processed);
			return em.persistFlushFind(t);
		}

		// A ZIPIT that fails lands ERROR, while a failed RTGS/INTERNAL lands terminal-COMPLETED with a
		// non-"000" code. Extracting COMPLETED alone therefore dropped every failed ZIPIT out of the recon
		// report — including a bulk child whose money is sitting in the ZimSwitch suspense unrefunded.
		// Recon is who finds that money; it cannot find what it is never shown.
		@Test
		void extractCarriesFailedTransactionsNotJustSettledOnes() {
			LocalDateTime inWindow = LocalDateTime.now().minusHours(6);
			saveProcessedTx(TranStatus.COMPLETED, inWindow);
			saveProcessedTx(TranStatus.ERROR, inWindow);

			var extract = repository.findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(
					List.of(TranStatus.COMPLETED, TranStatus.ERROR),
					LocalDateTime.now().minusDays(1), LocalDateTime.now());

			assertThat(extract)
					.as("a failed transaction is exactly the one whose money may be stranded — recon needs it")
					.hasSize(2)
					.extracting(Transaction::getStatus)
					.containsExactlyInAnyOrder(TranStatus.COMPLETED, TranStatus.ERROR);
		}

		@Test
		void inFlightAndUnprocessedTransactionsAreExcluded() {
			LocalDateTime inWindow = LocalDateTime.now().minusHours(6);
			saveProcessedTx(TranStatus.PROCESSING, inWindow);   // not terminal — outcome unknown
			saveProcessedTx(TranStatus.INITIATED, inWindow);

			var extract = repository.findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(
					List.of(TranStatus.COMPLETED, TranStatus.ERROR),
					LocalDateTime.now().minusDays(1), LocalDateTime.now());

			assertThat(extract).isEmpty();
		}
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

		// Locks the "full substring" contract that the pg_trgm indexes exist to keep fast: search must
		// match MID-STRING (surname) and by account SUFFIX (last 4 digits) — the two most common real
		// searches. If anyone ever anchors the query to LIKE 'term%' (to lean on a plain btree), these
		// break, which is the intended signal. See docs/db/transaction-search-trgm.sql.
		@Test
		void searchMatchesMidStringNameAndAccountSuffix() {
			Transaction tx = saveTx(TranStatus.COMPLETED);
			tx.setBeneficiaryName("John Smith");
			tx.setBeneficiaryAccount("0153301501");
			em.persistAndFlush(tx);

			var bySurname = repository.searchClientTransactions(CLIENT_ID, "smith",
					org.springframework.data.domain.PageRequest.of(0, 10));
			assertThat(bySurname.getContent()).extracting(Transaction::getId).contains(tx.getId());

			var byLast4 = repository.searchClientTransactions(CLIENT_ID, "1501",
					org.springframework.data.domain.PageRequest.of(0, 10));
			assertThat(byLast4.getContent()).extracting(Transaction::getId).contains(tx.getId());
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

	@Nested
	@DisplayName("report query ordering")
	class ReportOrdering {

		private void saveCompleted(String ref, LocalDateTime processed) {
			Transaction t = Transaction.builder()
					.type(TranType.TRANSFER).extendedType(ExtendedType.INTERNAL)
					.status(TranStatus.COMPLETED).amount(BigDecimal.TEN).currency(Currency.USD)
					.clientId(CLIENT_ID).debitMode(DebitMode.INDIVIDUAL)
					.sourceAccount("1111").beneficiaryAccount("2222").reference(ref).build();
			t.setProcessed(processed);
			em.persistFlushFind(t);
		}

		@Test
		void findAllByStatusAndProcessedBetweenReturnsRowsProcessedAscending() {
			LocalDateTime base = LocalDateTime.of(2026, 1, 10, 9, 0);
			// persist out of order — the query's ORDER BY processed must sort them
			saveCompleted("R-MID", base.plusHours(2));
			saveCompleted("R-FIRST", base);
			saveCompleted("R-LAST", base.plusHours(5));
			em.clear();

			var rows = repository.findAllByStatusAndProcessedBetweenOrderByProcessedAsc(
					TranStatus.COMPLETED, base.minusDays(1), base.plusDays(1));

			assertThat(rows).extracting(Transaction::getReference)
					.containsExactly("R-FIRST", "R-MID", "R-LAST");
		}
	}

	@Nested
	@DisplayName("getFailedTransactions() — soft delete")
	class GetFailedTransactions {

		// Source-guard: the query uses Postgres to_timestamp(), which H2 (even in PostgreSQL mode)
		// cannot run, so it can't be exercised here. Lock the soft-delete fix by reading the source:
		// t.deleted IS NULL must sit in WHERE (filters the preserved table) and NOT in the LEFT JOIN
		// ON clause (where it only affects matching, letting soft-deleted rows leak).
		@Test
		void filtersSoftDeletedTransactionsInTheWhereClauseNotTheJoin() throws Exception {
			String source = Files.readString(Path.of(
					"src/main/java/zw/co/innbucks/online/banking/repository/TransactionRepository.java"));
			int start = source.indexOf("select t.* from transactions as t");
			int end = source.indexOf("getFailedTransactions", start);
			String query = source.substring(start, end);

			assertThat(query).contains("where t.deleted is null");
			// the join keeps st.deleted but must no longer carry t.deleted
			assertThat(query).contains("on t.id = st.original_transaction_id");
			assertThat(query).doesNotContain("original_transaction_id and t.deleted");
		}
	}

	@Nested
	@DisplayName("getOnlineBankingActivity() — soft delete")
	class GetOnlineBankingActivity {

		// Build the joined graph the projection walks: participant -> user(+credential) -> account.
		// All ids auto-generated (persist, not merge) and participantId wired to the new participant.
		// Returns the account id so the soft-delete case can re-load and mutate it.
		private String seedActiveGraph() {
			Participant participant = Participant.builder()
					.name("Acme Corp").authType(AuthType.SIMPLE).build();
			em.persist(participant);
			String participantId = participant.getId();

			Credential credential = Credential.builder()
					.username("jdoe").password("x").active(true).build();
			User user = User.builder()
					.firstName("John").lastName("Smith").email("john@example.com").msisdn("263771234567")
					.active(true).participantId(participantId).termsAccepted(true)
					.twoFactorAuthEnabled(true).preferedTokenDeliveryChannel(TokenDeliveryChannel.EMAIL)
					.credential(credential).build();        // cascade ALL persists the credential
			em.persist(user);

			ClientAccount account = ClientAccount.builder()
					.name("Main Account").accountNumber("0100000001").currency(Currency.USD)
					.participantId(participantId).accountType("CURRENT").build();
			em.persist(account);

			em.flush();
			em.clear();
			return account.getId();
		}

		@Test
		void returnsTheActiveGraph() {
			seedActiveGraph();

			assertThat(repository.getOnlineBankingActivity("CURRENT")).hasSize(1);
		}

		@Test
		void excludesRowsWhoseAccountIsSoftDeleted() {
			String accountId = seedActiveGraph();
			ClientAccount account = em.find(ClientAccount.class, accountId);
			account.setDeleted(LocalDateTime.now());
			em.flush();
			em.clear();

			// The native joins bypass @Where; without a.deleted IS NULL the soft-deleted account leaked.
			assertThat(repository.getOnlineBankingActivity("CURRENT")).isEmpty();
		}
	}

	private Transaction saveChild(String batchId, TranStatus status, String responseCode,
	                              LocalDateTime processed, ExtendedType extendedType) {
		Transaction t = Transaction.builder()
				.type(TranType.TRANSFER)
				.extendedType(extendedType)
				.status(status)
				.responseCode(responseCode)
				.processed(processed)
				.batchId(batchId)
				.amount(BigDecimal.ONE)
				.currency(Currency.USD)
				.clientId(CLIENT_ID)
				.debitMode(DebitMode.BULK)
				.sourceAccount("1111")
				.beneficiaryAccount("2222")
				.reference("REF-" + System.nanoTime())
				.build();
		return em.persistFlushFind(t);
	}

	// The batch reporter closes a batch only when successful + failed == total. A child that lands in
	// NONE of the three buckets therefore holds its batch open forever — which is what a PROCESSING
	// child with a bank answer did in prod (2026-08-28), and what a COMPLETED child with a NULL code
	// would do (NULL != '000' is not true in SQL). The buckets must partition every child.
	@Nested
	@DisplayName("getBatchTransactionSummary() — every child lands in exactly one bucket")
	class BatchSummary {

		@Test
		void successfulFailedAndPendingPartitionEveryChild() {
			String batchId = "batch-summary";
			LocalDateTime now = LocalDateTime.now();
			saveChild(batchId, TranStatus.COMPLETED, "000", now, ExtendedType.BANK_TO_WALLET);   // successful
			saveChild(batchId, TranStatus.COMPLETED, "004", now, ExtendedType.BANK_TO_WALLET);   // failed
			saveChild(batchId, TranStatus.COMPLETED, null, now, ExtendedType.BANK_TO_WALLET);    // failed: lost code
			saveChild(batchId, TranStatus.ERROR, null, now, ExtendedType.BANK_TO_WALLET);        // failed regardless of code
			saveChild(batchId, TranStatus.CANCELLED, "001", null, ExtendedType.BANK_TO_WALLET);  // failed
			saveChild(batchId, TranStatus.PROCESSING, "004", now, ExtendedType.BANK_TO_WALLET);  // pending (in flight / stuck)
			saveChild(batchId, TranStatus.INITIATED, null, null, ExtendedType.BANK_TO_WALLET);   // pending
			saveChild("another-batch", TranStatus.COMPLETED, "000", now, ExtendedType.INTERNAL);

			var summary = repository.getBatchTransactionSummary(CLIENT_ID, batchId);

			assertThat(summary.getTotalEntries()).isEqualTo(7);
			assertThat(summary.getSuccessfulEntries()).isEqualTo(1);
			assertThat(summary.getFailedEntries()).isEqualTo(4);
			assertThat(summary.getPendingEntries()).isEqualTo(2);
			assertThat(summary.getSuccessfulEntries() + summary.getFailedEntries() + summary.getPendingEntries())
					.isEqualTo(summary.getTotalEntries());
			assertThat(summary.getVerifiedEntries()).isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("settleAnsweredProcessingChildren() — a finished dispatch whose terminal write was lost")
	class SettleAnsweredProcessingChildren {

		@Test
		void completesOnlyAnsweredProcessingChildrenOfTheBatch() {
			String batchId = "batch-settle";
			LocalDateTime now = LocalDateTime.now();
			Transaction stuck = saveChild(batchId, TranStatus.PROCESSING, "004", now, ExtendedType.BANK_TO_WALLET);
			Transaction inFlight = saveChild(batchId, TranStatus.PROCESSING, null, null, ExtendedType.BANK_TO_WALLET);
			Transaction zipit = saveChild(batchId, TranStatus.PROCESSING, "009", now, ExtendedType.ZIPIT);
			Transaction done = saveChild(batchId, TranStatus.COMPLETED, "000", now, ExtendedType.BANK_TO_WALLET);
			Transaction otherBatch = saveChild("another-batch", TranStatus.PROCESSING, "004", now,
					ExtendedType.BANK_TO_WALLET);

			assertThat(repository.settleAnsweredProcessingChildren(batchId)).isEqualTo(1);
			em.clear();

			assertThat(em.find(Transaction.class, stuck.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(em.find(Transaction.class, stuck.getId()).getResponseCode()).isEqualTo("004"); // the bank's answer is kept
			// Genuinely in flight: no answer yet — leave it to the dispatcher.
			assertThat(em.find(Transaction.class, inFlight.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			// ZIPIT: PROCESSING with a code IS the in-flight state; the reconciliation poller owns it.
			assertThat(em.find(Transaction.class, zipit.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(em.find(Transaction.class, done.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(em.find(Transaction.class, otherBatch.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
		}
	}

	@Nested
	@DisplayName("lockById()")
	class LockById {

		@Test
		void readsTheRowUnderAWriteLock() {
			Transaction tx = saveTx(TranStatus.PROCESSING);

			assertThat(repository.lockById(tx.getId())).map(Transaction::getStatus).contains(TranStatus.PROCESSING);
			assertThat(repository.lockById("no-such-row")).isEmpty();
		}
	}
}
