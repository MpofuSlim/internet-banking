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
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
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

		// The service asks for PROCESSING too: a transfer held on an unknown outcome has been sent, and the
		// dispatch stamps processed when the non-answer comes back. One still mid-call is not stamped yet, so
		// the processed window is what keeps it out — not the status.
		@Test
		void aSentTransferAwaitingItsOutcomeIsInButOneStillMidCallIsNot() {
			LocalDateTime inWindow = LocalDateTime.now().minusHours(6);
			Transaction held = saveProcessedTx(TranStatus.PROCESSING, inWindow);
			saveTx(TranStatus.PROCESSING);                       // mid-dispatch: processed not stamped
			saveProcessedTx(TranStatus.INITIATED, inWindow);

			var extract = repository.findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(
					List.of(TranStatus.COMPLETED, TranStatus.ERROR, TranStatus.PROCESSING),
					LocalDateTime.now().minusDays(1), LocalDateTime.now());

			assertThat(extract).extracting(Transaction::getId).containsExactly(held.getId());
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
	@DisplayName("markDebitReversed()")
	class MarkDebitReversed {

		@Test
		void marksOnlyThatTransactionAndLeavesTheRestOfItAlone() {
			Transaction given = saveTx(TranStatus.COMPLETED);
			Transaction other = saveTx(TranStatus.COMPLETED);

			assertThat(repository.markDebitReversed(given.getId())).isEqualTo(1);
			em.clear();

			Transaction marked = em.find(Transaction.class, given.getId());
			assertThat(marked.isDebitReversed()).isTrue();
			assertThat(marked.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(marked.getReference()).isEqualTo(given.getReference());
			assertThat(em.find(Transaction.class, other.getId()).isDebitReversed()).isFalse();
		}

		@Test
		void anUnknownIdMarksNothing() {
			assertThat(repository.markDebitReversed("no-such-transaction")).isZero();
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

		// A held line's wallet credit may have landed: refunding its bank debit would pay the customer twice.
		// Same source-guard as above, for the same reason (the query cannot run on H2).
		@Test
		void neverSelectsALineHeldAwaitingTheWalletOutcome() throws Exception {
			String source = Files.readString(Path.of(
					"src/main/java/zw/co/innbucks/online/banking/repository/TransactionRepository.java"));
			int start = source.indexOf("select t.* from transactions as t");
			int end = source.indexOf("getFailedTransactions", start);

			assertThat(source.substring(start, end))
					// the query spells the code through the shared constant ("009"), so the guard reads in source form
					.contains("and not (t.status = 'PROCESSING' and coalesce(t.response_code, '') = '\" + "
							+ "WalletLegOutcome.IN_PROGRESS_CODE + \"')");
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

		// A held wallet line (PROCESSING with an in-progress code and a processed stamp) is pending, not
		// failed — so its batch stays open until the outcome is known instead of closing with it counted failed.
		@Test
		void aHeldWalletLineIsPendingNotFailed() {
			String batchId = "batch-held";
			LocalDateTime now = LocalDateTime.now();
			saveChild(batchId, TranStatus.COMPLETED, "000", now, ExtendedType.BANK_TO_WALLET);
			saveHeldChild(batchId, ExtendedType.BANK_TO_WALLET, "009");

			var summary = repository.getBatchTransactionSummary(CLIENT_ID, batchId);

			assertThat(summary.getFailedEntries()).isZero();
			assertThat(summary.getPendingEntries()).isEqualTo(1);
			assertThat(summary.getSuccessfulEntries() + summary.getFailedEntries())
					.as("the reporter closes a batch only when these two reach the total")
					.isLessThan(summary.getTotalEntries());
		}
	}

	// A held wallet line: left PROCESSING with the wallet platform's "still being processed" code. The pair
	// is the hold — there is no separate marker column.
	private Transaction saveHeldChild(String batchId, ExtendedType type, String inProgressCode) {
		return saveChild(batchId, TranStatus.PROCESSING, inProgressCode, LocalDateTime.now(), type);
	}

	// The Failed Payments CSV is in batch-upload format: whatever it lists, a client can re-upload and pay
	// again. A line still in flight — a held wallet line, or a ZIPIT child the switch has not settled — has
	// not failed, and listing it invites a second payment of the same beneficiary.
	@Nested
	@DisplayName("findAllByClientIdAndBatchIdAndResponseCodeNotAndStatusNot…() — the Failed Payments file")
	class FailedBatchLines {

		@Test
		void listsAnsweredFailuresButNeverALineStillInFlight() {
			String batchId = "batch-failed-file";
			LocalDateTime now = LocalDateTime.now();
			Transaction declined = saveChild(batchId, TranStatus.COMPLETED, "004", now, ExtendedType.BANK_TO_WALLET);
			Transaction errored = saveChild(batchId, TranStatus.ERROR, "006", now, ExtendedType.BANK_TO_WALLET);
			saveHeldChild(batchId, ExtendedType.BANK_TO_WALLET, "009");
			saveChild(batchId, TranStatus.PROCESSING, "009", now, ExtendedType.ZIPIT);
			saveChild(batchId, TranStatus.COMPLETED, "000", now, ExtendedType.BANK_TO_WALLET);
			saveChild("another-batch", TranStatus.COMPLETED, "004", now, ExtendedType.BANK_TO_WALLET);

			var rows = repository.findAllByClientIdAndBatchIdAndResponseCodeNotAndStatusNotOrderByCreatedDesc(
					CLIENT_ID, batchId, "000", TranStatus.PROCESSING);

			assertThat(rows).extracting(Transaction::getId)
					.containsExactlyInAnyOrder(declined.getId(), errored.getId());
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

		// A held wallet line looks exactly like a lost terminal write — PROCESSING, an answer code, a
		// processed stamp — but its outcome is unknown. Settling it COMPLETED would read as a failed payment
		// within seconds of the hold, so held rows are excluded, on both wallet crossings. "002" is an
		// ordinary answer, so a line carrying it is settled like any other lost write.
		@Test
		void neverSettlesALineHeldAwaitingTheWalletOutcome() {
			String batchId = "batch-settle-held";
			LocalDateTime now = LocalDateTime.now();
			Transaction heldCredit = saveHeldChild(batchId, ExtendedType.BANK_TO_WALLET, "009");
			Transaction answered002 = saveHeldChild(batchId, ExtendedType.BANK_TO_WALLET, "002");
			Transaction heldDebit = saveHeldChild(batchId, ExtendedType.WALLET_TO_BANK, "009");
			Transaction stuck = saveChild(batchId, TranStatus.PROCESSING, "004", now, ExtendedType.BANK_TO_WALLET);
			// "09" is a definitive answer, so a lost terminal write carrying it is still settled
			Transaction stuckDefinitive = saveChild(batchId, TranStatus.PROCESSING, "09", now, ExtendedType.WALLET_TO_BANK);

			assertThat(repository.settleAnsweredProcessingChildren(batchId)).isEqualTo(3);
			em.clear();

			assertThat(em.find(Transaction.class, heldCredit.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(em.find(Transaction.class, answered002.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(em.find(Transaction.class, heldDebit.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(em.find(Transaction.class, stuck.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(em.find(Transaction.class, stuckDefinitive.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
		}

		// The same trap for a payout the BANK was sent and never answered (SingleLegOutcome): it looks like a
		// lost terminal write, but nobody knows whether the bank paid it. Settling it COMPLETED would list it
		// in the Failed Payments file, and a re-upload would pay the beneficiary a second time.
		@Test
		void neverSettlesATransferHeldAwaitingTheBank() {
			String batchId = "batch-settle-held-transfer";
			LocalDateTime now = LocalDateTime.now();
			Transaction heldInternal = saveHeldChild(batchId, ExtendedType.INTERNAL, "009");
			Transaction heldRtgs = saveHeldChild(batchId, ExtendedType.RTGS, "009");
			Transaction heldOwnAccount = saveHeldChild(batchId, ExtendedType.OWN_ACCOUNT, "009");
			// an answer whose terminal write was lost is still settled, as ever
			Transaction stuck = saveChild(batchId, TranStatus.PROCESSING, "004", now, ExtendedType.INTERNAL);

			assertThat(repository.settleAnsweredProcessingChildren(batchId)).isEqualTo(1);
			em.clear();

			assertThat(em.find(Transaction.class, heldInternal.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(em.find(Transaction.class, heldRtgs.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(em.find(Transaction.class, heldOwnAccount.getId()).getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(em.find(Transaction.class, stuck.getId()).getStatus()).isEqualTo(TranStatus.COMPLETED);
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

	// A held wallet line (WalletLegOutcome): PROCESSING + "009". Every write here is guarded on that, so it
	// lands only while the line is still held and returns 1 to the single caller that settled it.
	@Nested
	@DisplayName("held wallet lines — enquiry candidates, claims and guarded settle writes")
	class HeldWalletLines {

		private static final int MAX = 45;

		private Transaction line(ExtendedType type, TranStatus status, String code, String consent,
		                         String creditCode) {
			Transaction t = Transaction.builder()
					.type(TranType.TRANSFER)
					.extendedType(type)
					.status(status)
					.responseCode(code)
					.upstreamReference(consent)
					.creditReference(ExtendedType.BANK_TO_WALLET == type ? consent : null)
					.debitReference(ExtendedType.BANK_TO_WALLET == type ? "BULK-DEBIT-REF" : consent)
					.debitResponseCode(ExtendedType.BANK_TO_WALLET == type ? "000" : code)
					.creditResponseCode(creditCode)
					.processed(LocalDateTime.now())
					.batchId("batch-held")
					.amount(BigDecimal.ONE)
					.currency(Currency.USD)
					.clientId(CLIENT_ID)
					.debitMode(DebitMode.BULK)
					.sourceAccount("1111")
					.beneficiaryAccount("2222")
					.reference("OBBP-SHARED")
					.build();
			return em.persistFlushFind(t);
		}

		private Transaction held(ExtendedType type) {
			return line(type, TranStatus.PROCESSING, "009", "consent-" + System.nanoTime(), null);
		}

		// @UpdateTimestamp stamps every persist with now; an enquiry candidate must look older than that.
		private Transaction age(Transaction t, LocalDateTime updated, int attempts) {
			em.getEntityManager().createQuery(
							"update Transaction t set t.updated = :u, t.reconciliationAttempts = :a where t.id = :id")
					.setParameter("u", updated).setParameter("a", attempts).setParameter("id", t.getId())
					.executeUpdate();
			em.clear();
			return em.find(Transaction.class, t.getId());
		}

		private Transaction reload(Transaction t) {
			return repository.findById(t.getId()).orElseThrow();
		}

		@Test
		void candidatesAreHeldLinesWithAConsentDueAnEnquiryOldestFirst() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			LocalDateTime cutoff = now.minusSeconds(60);
			Transaction older = age(held(ExtendedType.WALLET_TO_BANK), now.minusMinutes(10), 3);
			Transaction newer = age(held(ExtendedType.BANK_TO_WALLET), now.minusMinutes(5), 0);
			// each exclusion on its own row
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "009", null, null), now.minusMinutes(5), 0);
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "009", "  ", null), now.minusMinutes(5), 0);
			age(line(ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "009", "consent-claimed", "009"),
					now.minusMinutes(5), 0);
			age(held(ExtendedType.BANK_TO_WALLET), now.minusMinutes(5), MAX);
			held(ExtendedType.BANK_TO_WALLET);                                       // enquired inside the interval
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.COMPLETED, "009", "consent-done", null),
					now.minusMinutes(5), 0);
			age(line(ExtendedType.ZIPIT, TranStatus.PROCESSING, "009", "consent-zipit", null), now.minusMinutes(5), 0);
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "002", "consent-002", null),
					now.minusMinutes(5), 0);
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, null, "consent-nocode", null),
					now.minusMinutes(5), 0);

			var rows = repository.findHeldWalletLinesToEnquire(cutoff, MAX,
					org.springframework.data.domain.PageRequest.of(0, 50));

			assertThat(rows).extracting(Transaction::getId).containsExactly(older.getId(), newer.getId());
		}

		// The back-office queue takes every held line, including the ones the enquiry never handles: no
		// consent, past the attempt cap, a claimed bank credit. Oldest first; nothing that is not held.
		@Test
		void theBackOfficeQueueListsEveryHeldLineOldestFirstAndCountsThem() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction noConsent = age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "009", null, null),
					now.minusMinutes(30), 0);
			Transaction atCap = age(held(ExtendedType.BANK_TO_WALLET), now.minusMinutes(20), MAX);
			Transaction claimedCredit = age(line(ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "009", "c",
					"009"), now.minusMinutes(10), 0);
			// not held
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.COMPLETED, "009", "consent-done", null), now.minusMinutes(40), 0);
			age(line(ExtendedType.ZIPIT, TranStatus.PROCESSING, "009", "consent-zipit", null), now.minusMinutes(40), 0);
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "09", "consent-09", null), now.minusMinutes(40), 0);
			age(line(ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "096", "consent-096", null), now.minusMinutes(40), 0);
			age(line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "002", "consent-002", null), now.minusMinutes(40), 0);

			var page = repository.findHeldPayments(org.springframework.data.domain.PageRequest.of(0, 2));

			assertThat(page.getContent()).extracting(Transaction::getId).containsExactly(noConsent.getId(), atCap.getId());
			assertThat(page.getTotalElements()).isEqualTo(3);
			assertThat(repository.findHeldPayments(org.springframework.data.domain.PageRequest.of(1, 2)).getContent())
					.extracting(Transaction::getId).containsExactly(claimedCredit.getId());
			assertThat(repository.countHeldPayments()).isEqualTo(3);
		}

		@Test
		void anEnquiryClaimCountsOnceAndSpacesTheNext() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			LocalDateTime cutoff = now.minusSeconds(60);
			Transaction t = age(held(ExtendedType.BANK_TO_WALLET), now.minusMinutes(5), 2);

			assertThat(repository.claimHeldWalletLineForEnquiry(t.getId(), cutoff, MAX, now)).isEqualTo(1);
			// a second node in the same cycle (same cutoff) misses: the claim stamped `updated`
			assertThat(repository.claimHeldWalletLineForEnquiry(t.getId(), cutoff, MAX, now)).isZero();
			em.clear();

			Transaction claimed = em.find(Transaction.class, t.getId());
			assertThat(claimed.getReconciliationAttempts()).isEqualTo(3);
			assertThat(claimed.getUpdated()).isEqualTo(now);
			assertThat(claimed.getStatus()).as("the claim leaves the line held").isEqualTo(TranStatus.PROCESSING);
		}

		@Test
		void anEnquiryClaimMissesAtTheCapAndOnALineNotHeld() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			LocalDateTime cutoff = now.minusSeconds(60);
			Transaction atCap = age(held(ExtendedType.BANK_TO_WALLET), now.minusMinutes(5), MAX);
			Transaction done = age(line(ExtendedType.BANK_TO_WALLET, TranStatus.COMPLETED, "009", "c", null),
					now.minusMinutes(5), 0);
			Transaction claimedCredit = age(line(ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "009", "c",
					"009"), now.minusMinutes(5), 0);

			assertThat(repository.claimHeldWalletLineForEnquiry(atCap.getId(), cutoff, MAX, now)).isZero();
			assertThat(repository.claimHeldWalletLineForEnquiry(done.getId(), cutoff, MAX, now)).isZero();
			assertThat(repository.claimHeldWalletLineForEnquiry(claimedCredit.getId(), cutoff, MAX, now)).isZero();
		}

		@Test
		void settlingABankToWalletWritesTheOutcomeAndReadsBackFresh() {
			Transaction t = held(ExtendedType.BANK_TO_WALLET);
			Long version = t.getVersion();
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

			assertThat(repository.settleHeldBankToWallet(t.getId(), "000", "Approved", "consent-x.1730", now))
					.isEqualTo(1);

			// No em.clear(): the reload must read the write, not the cached PROCESSING copy.
			Transaction settled = reload(t);
			assertThat(settled.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(settled.getResponseCode()).isEqualTo("000");
			assertThat(settled.getCreditResponseCode()).isEqualTo("000");
			assertThat(settled.getResponseDescription()).isEqualTo("Approved");
			assertThat(settled.getCreditReference()).isEqualTo("consent-x.1730");
			assertThat(settled.getUpstreamReference()).isEqualTo("consent-x.1730");
			assertThat(settled.getDebitReference()).as("a bulk child's basket debit").isEqualTo("BULK-DEBIT-REF");
			assertThat(settled.getProcessed()).isEqualTo(now);
			assertThat(settled.getUpdated()).isEqualTo(now);
			assertThat(settled.getVersion()).isEqualTo(version + 1);
			// settled once: a second caller finds it no longer held
			assertThat(repository.settleHeldBankToWallet(t.getId(), "006", "x", "y", now)).isZero();
		}

		@Test
		void aBankToWalletSettleMissesEveryLineThatIsNotHeld() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			for (Transaction t : List.of(
					line(ExtendedType.BANK_TO_WALLET, TranStatus.COMPLETED, "009", "c", null),
					line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, null, "c", null),
					line(ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "002", "c", null),
					line(ExtendedType.ZIPIT, TranStatus.PROCESSING, "009", "c", null),
					held(ExtendedType.WALLET_TO_BANK))) {
				assertThat(repository.settleHeldBankToWallet(t.getId(), "000", "d", "r", now))
						.as("%s %s %s", t.getExtendedType(), t.getStatus(), t.getResponseCode()).isZero();
			}
		}

		@Test
		void aDeclinedWalletDebitSettlesOnlyAnUnclaimedWalletToBank() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = held(ExtendedType.WALLET_TO_BANK);
			Transaction claimed = line(ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "009", "c", "009");

			assertThat(repository.settleHeldWalletToBankDebit(claimed.getId(), "006", "d", "r", now)).isZero();
			assertThat(repository.settleHeldWalletToBankDebit(held(ExtendedType.BANK_TO_WALLET).getId(), "006", "d",
					"r", now)).isZero();
			assertThat(repository.settleHeldWalletToBankDebit(t.getId(), "006", "Declined", "r", now)).isEqualTo(1);

			Transaction settled = reload(t);
			assertThat(settled.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(settled.getResponseCode()).isEqualTo("006");
			assertThat(settled.getDebitResponseCode()).isEqualTo("006");
			assertThat(settled.getCreditResponseCode()).isNull();
			assertThat(repository.settleHeldWalletToBankDebit(t.getId(), "006", "d", "r", now)).isZero();
		}

		@Test
		void aClaimedBankCreditKeepsTheLineHeldAndOutOfEveryOtherPath() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = age(held(ExtendedType.WALLET_TO_BANK), now.minusMinutes(5), 0);

			assertThat(repository.claimHeldWalletToBankCredit(t.getId(), "Approved", "consent-x.1", now)).isEqualTo(1);
			assertThat(repository.claimHeldWalletToBankCredit(t.getId(), "Approved", "consent-x.1", now))
					.as("the credit is claimed once").isZero();

			Transaction claimed = reload(t);
			assertThat(claimed.getDebitResponseCode()).isEqualTo("000");
			assertThat(claimed.getDebitReference()).isEqualTo("consent-x.1");
			assertThat(claimed.getCreditResponseCode()).isEqualTo("009");
			assertThat(claimed.getCreditResponseDescription()).isEqualTo("Bank credit in progress");
			assertThat(zw.co.innbucks.online.banking.util.WalletLegOutcome.isHeld(claimed)).isTrue();
			// still held: the lost-write sweep leaves it, the enquiry never picks it again, nor settles its debit
			assertThat(repository.settleAnsweredProcessingChildren("batch-held")).isZero();
			assertThat(repository.findHeldWalletLinesToEnquire(now.plusMinutes(1), MAX,
					org.springframework.data.domain.PageRequest.of(0, 50))).isEmpty();
			assertThat(repository.settleHeldWalletToBankDebit(t.getId(), "006", "d", "r", now)).isZero();
		}

		@Test
		void theBankCreditsAnswerSettlesOnlyAClaimedCredit() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction unclaimed = held(ExtendedType.WALLET_TO_BANK);
			Transaction t = line(ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "009", "consent-x", "009");

			assertThat(repository.settleWalletToBankCredit(unclaimed.getId(), "000", "d", "BR-1", "BR-1", now)).isZero();
			assertThat(repository.settleWalletToBankCredit(t.getId(), "000", "Credited", "BR-1", "BR-1", now))
					.isEqualTo(1);

			Transaction settled = reload(t);
			assertThat(settled.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(settled.getResponseCode()).isEqualTo("000");
			assertThat(settled.getCreditResponseCode()).isEqualTo("000");
			assertThat(settled.getCreditReference()).isEqualTo("BR-1");
			assertThat(settled.getUpstreamReference()).isEqualTo("BR-1");
			assertThat(settled.getDebitReference()).isEqualTo("consent-x");
			assertThat(repository.settleWalletToBankCredit(t.getId(), "006", "d", "r", "r", now)).isZero();
		}

		// A bank-to-wallet whose BANK DEBIT was sent and never answered: our own in-progress mark on the debit,
		// and a wallet credit that has not been sent. It is given a consent here on purpose — it never has one —
		// so that only the mark keeps the wallet's side of the machinery off it.
		private Transaction awaitingItsBankDebit() {
			Transaction t = held(ExtendedType.BANK_TO_WALLET);
			em.getEntityManager().createQuery("update Transaction t set t.debitResponseCode = '009', "
							+ "t.debitResponseDescription = 'Bank debit in progress' where t.id = :id")
					.setParameter("id", t.getId()).executeUpdate();
			em.clear();
			return em.find(Transaction.class, t.getId());
		}

		// A wallet verdict applied to it would call a transfer paid that never credited anyone, or refund a debit
		// nobody has confirmed. The queue still lists it: back office is who answers.
		@Test
		void aLineAwaitingItsBankDebitIsNeverEnquiredNorSettledOnAWalletVerdict() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = age(awaitingItsBankDebit(), now.minusMinutes(5), 0);

			assertThat(repository.findHeldWalletLinesToEnquire(now.minusSeconds(60), MAX,
					org.springframework.data.domain.PageRequest.of(0, 50))).isEmpty();
			assertThat(repository.claimHeldWalletLineForEnquiry(t.getId(), now.minusSeconds(60), MAX, now)).isZero();
			assertThat(repository.settleHeldBankToWallet(t.getId(), "000", "d", "r", now)).isZero();
			assertThat(repository.settleHeldBankToWallet(t.getId(), "006", "d", "r", now)).isZero();

			assertThat(zw.co.innbucks.online.banking.util.HeldWalletState.of(reload(t)))
					.isEqualTo(zw.co.innbucks.online.banking.util.HeldWalletState.BANK_DEBIT_UNCONFIRMED);
			assertThat(repository.findHeldPayments(org.springframework.data.domain.PageRequest.of(0, 10)).getContent())
					.extracting(Transaction::getId).containsExactly(t.getId());
			assertThat(repository.countHeldPayments()).isEqualTo(1);
		}

		@Test
		void aBankDebitThatNeverHappenedSettlesOnlyALineAwaitingItsBankDebit() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = awaitingItsBankDebit();
			Transaction settledElsewhere = awaitingItsBankDebit();
			em.getEntityManager().createQuery("update Transaction t set t.status = 'COMPLETED' where t.id = :id")
					.setParameter("id", settledElsewhere.getId()).executeUpdate();
			em.clear();
			// debit confirmed (the wallet credit is the question), and a wallet-to-bank whose "009" is the WALLET's
			for (Transaction other : List.of(held(ExtendedType.BANK_TO_WALLET), held(ExtendedType.WALLET_TO_BANK),
					settledElsewhere)) {
				assertThat(repository.settleHeldBankToWalletDebit(other.getId(), "006", "d", now))
						.as("%s debit %s", other.getExtendedType(), other.getDebitResponseCode()).isZero();
			}

			assertThat(repository.settleHeldBankToWalletDebit(t.getId(), "006", "Failed", now)).isEqualTo(1);
			assertThat(repository.settleHeldBankToWalletDebit(t.getId(), "006", "Failed", now))
					.as("settled once").isZero();

			Transaction settled = reload(t);
			assertThat(settled.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(settled.getResponseCode()).isEqualTo("006");
			assertThat(settled.getDebitResponseCode()).isEqualTo("006");
			assertThat(settled.getResponseDescription()).isEqualTo("Failed");
			assertThat(settled.getDebitResponseDescription()).isEqualTo("Failed");
			assertThat(settled.getProcessed()).isEqualTo(now);
			assertThat(settled.getUpdated()).isEqualTo(now);
			// nothing was sent to the wallet, so nothing about a credit is written
			assertThat(settled.getCreditResponseCode()).isNull();
		}

		// Confirming the debit replaces our mark with the bank's success, exactly once: the caller that gets 1
		// is the only one that sends the wallet credit. The line stays held, now as any bank-to-wallet awaiting
		// its wallet credit — which is the first moment a wallet verdict may settle it.
		@Test
		void claimingTheWalletCreditRecordsTheBankDebitOnceAndLeavesAnOrdinaryHeldLine() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = awaitingItsBankDebit();
			Transaction debitAlreadyConfirmed = held(ExtendedType.BANK_TO_WALLET);

			assertThat(repository.claimHeldBankToWalletCredit(debitAlreadyConfirmed.getId(), "Approved", now)).isZero();
			assertThat(repository.claimHeldBankToWalletCredit(t.getId(), "Approved", now)).isEqualTo(1);
			assertThat(repository.claimHeldBankToWalletCredit(t.getId(), "Approved", now))
					.as("the credit is claimed once").isZero();

			Transaction claimed = reload(t);
			assertThat(claimed.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(claimed.getResponseCode()).isEqualTo("009");
			assertThat(claimed.getDebitResponseCode()).isEqualTo("000");
			assertThat(claimed.getDebitResponseDescription()).isEqualTo("Approved");
			assertThat(zw.co.innbucks.online.banking.util.HeldWalletState.of(claimed))
					.isEqualTo(zw.co.innbucks.online.banking.util.HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			// no longer the bank's question: it cannot be declined as "never debited" any more
			assertThat(repository.settleHeldBankToWalletDebit(t.getId(), "006", "d", now)).isZero();
			assertThat(repository.settleHeldBankToWallet(t.getId(), "000", "Credited", "VG-1", now)).isEqualTo(1);
			assertThat(reload(t).getStatus()).isEqualTo(TranStatus.COMPLETED);
		}

		// The wallet may answer the credit "still being processed". Its consent id goes where a dispatch puts
		// it, which is what the enquiry asks by — and only on a line whose debit is confirmed.
		@Test
		void theWalletsStillProcessingAnswerIsKeptWithItsConsentOnceTheDebitIsConfirmed() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = awaitingItsBankDebit();

			assertThat(repository.holdBankToWalletCredit(t.getId(), "consent-9", "Still processing", now))
					.as("not before the debit is confirmed").isZero();
			assertThat(repository.claimHeldBankToWalletCredit(t.getId(), "Approved", now)).isEqualTo(1);
			assertThat(repository.holdBankToWalletCredit(t.getId(), "consent-9", "Still processing", now)).isEqualTo(1);

			Transaction waiting = age(reload(t), now.minusMinutes(5), 0);
			assertThat(waiting.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(waiting.getCreditResponseCode()).isEqualTo("009");
			assertThat(waiting.getCreditResponseDescription()).isEqualTo("Still processing");
			assertThat(waiting.getCreditReference()).isEqualTo("consent-9");
			assertThat(waiting.getUpstreamReference()).isEqualTo("consent-9");
			assertThat(repository.findHeldWalletLinesToEnquire(now.minusSeconds(60), MAX,
					org.springframework.data.domain.PageRequest.of(0, 50)))
					.extracting(Transaction::getId).containsExactly(t.getId());
		}
	}

	// A held utility payment (UtilityPaymentOutcome): PROCESSING + "009" on a UTILITY. The enquiry waits out a
	// grace window after the dispatch, asks at most once per interval and stops at a cap.
	@Nested
	@DisplayName("held utility payments — enquiry candidates, claims and guarded settle writes")
	class HeldUtilityPayments {

		private static final int MAX = 432;

		private Transaction payment(TranStatus status, String code) {
			Transaction t = Transaction.builder()
					.type(TranType.UTILITY)
					.extendedType(ExtendedType.PAYMENT)
					.status(status)
					.responseCode(code)
					.debitReference("DEBIT-REF")
					.processed(LocalDateTime.now())
					.amount(BigDecimal.ONE)
					.currency(Currency.USD)
					.clientId(CLIENT_ID)
					.sourceAccount("1111")
					.beneficiaryAccount("0772000000")
					.provider("Econet")
					.reference("OB-UTIL-" + System.nanoTime())
					.build();
			return em.persistFlushFind(t);
		}

		private Transaction held() {
			return payment(TranStatus.PROCESSING, "009");
		}

		// @UpdateTimestamp stamps every persist with now; a candidate must look older than that.
		private Transaction age(Transaction t, LocalDateTime processed, LocalDateTime updated, int attempts) {
			em.getEntityManager().createQuery("update Transaction t set t.processed = :p, t.updated = :u, "
							+ "t.reconciliationAttempts = :a where t.id = :id")
					.setParameter("p", processed).setParameter("u", updated).setParameter("a", attempts)
					.setParameter("id", t.getId())
					.executeUpdate();
			em.clear();
			return em.find(Transaction.class, t.getId());
		}

		@Test
		void candidatesArePastTheGraceWindowNotEnquiredWithinTheIntervalAndUnderTheCap() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			LocalDateTime heldBefore = now.minusMinutes(10);
			LocalDateTime updatedBefore = now.minusMinutes(5);
			Transaction older = age(held(), now.minusHours(2), now.minusMinutes(30), 7);
			Transaction newer = age(held(), now.minusMinutes(11), now.minusMinutes(11), 0);
			// each exclusion on its own row
			age(held(), now.minusMinutes(9), now.minusMinutes(9), 0);                   // inside the grace window
			age(held(), now.minusHours(1), now.minusMinutes(4), 3);                     // enquired inside the interval
			age(held(), now.minusHours(1), now.minusMinutes(30), MAX);                  // at the cap
			age(payment(TranStatus.PROCESSING, "096"), now.minusHours(1), now.minusMinutes(30), 0);
			age(payment(TranStatus.COMPLETED, "009"), now.minusHours(1), now.minusMinutes(30), 0);
			Transaction transfer = age(held(), now.minusHours(1), now.minusMinutes(30), 0);
			em.getEntityManager().createQuery("update Transaction t set t.type = :type where t.id = :id")
					.setParameter("type", TranType.TRANSFER).setParameter("id", transfer.getId()).executeUpdate();

			var rows = repository.findHeldUtilityPaymentsToEnquire(heldBefore, updatedBefore, MAX,
					org.springframework.data.domain.PageRequest.of(0, 50));

			assertThat(rows).extracting(Transaction::getId).containsExactly(older.getId(), newer.getId());
		}

		@Test
		void aClaimCountsOnceAndSpacesTheNext() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			LocalDateTime heldBefore = now.minusMinutes(10);
			LocalDateTime updatedBefore = now.minusMinutes(5);
			Transaction t = age(held(), now.minusHours(1), now.minusMinutes(30), 2);

			assertThat(repository.claimHeldUtilityPaymentForEnquiry(t.getId(), heldBefore, updatedBefore, MAX, now))
					.isEqualTo(1);
			// a second node in the same cycle misses: the claim stamped `updated`
			assertThat(repository.claimHeldUtilityPaymentForEnquiry(t.getId(), heldBefore, updatedBefore, MAX, now))
					.isZero();
			em.clear();

			Transaction claimed = em.find(Transaction.class, t.getId());
			assertThat(claimed.getReconciliationAttempts()).isEqualTo(3);
			assertThat(claimed.getUpdated()).isEqualTo(now);
			assertThat(claimed.getStatus()).as("the claim leaves the payment held").isEqualTo(TranStatus.PROCESSING);
		}

		@Test
		void aClaimMissesInsideTheGraceWindowAtTheCapAndOnAPaymentNotHeld() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			LocalDateTime heldBefore = now.minusMinutes(10);
			LocalDateTime updatedBefore = now.minusMinutes(5);
			Transaction tooNew = age(held(), now.minusMinutes(9), now.minusMinutes(9), 0);
			Transaction atCap = age(held(), now.minusHours(1), now.minusMinutes(30), MAX);
			Transaction done = age(payment(TranStatus.COMPLETED, "009"), now.minusHours(1), now.minusMinutes(30), 0);

			for (Transaction t : List.of(tooNew, atCap, done)) {
				assertThat(repository.claimHeldUtilityPaymentForEnquiry(t.getId(), heldBefore, updatedBefore, MAX, now))
						.isZero();
			}
		}

		// "Outcome unknown" leaves exactly one enquiry; it never lowers a count already past that.
		@Test
		void raisingTheAttemptsLeavesOneEnquiryAndNeverLowersTheCount() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction early = age(held(), now.minusHours(1), now.minusMinutes(30), 1);
			Transaction late = age(held(), now.minusHours(1), now.minusMinutes(30), MAX);

			assertThat(repository.raiseHeldUtilityPaymentAttempts(early.getId(), MAX - 1)).isEqualTo(1);
			assertThat(repository.raiseHeldUtilityPaymentAttempts(late.getId(), MAX - 1)).isZero();
			em.clear();

			assertThat(em.find(Transaction.class, early.getId()).getReconciliationAttempts()).isEqualTo(MAX - 1);
			assertThat(em.find(Transaction.class, late.getId()).getReconciliationAttempts()).isEqualTo(MAX);
			// one more enquiry, then none
			assertThat(repository.claimHeldUtilityPaymentForEnquiry(early.getId(), now.minusMinutes(10),
					now.plusMinutes(1), MAX, now.plusMinutes(1))).isEqualTo(1);
			assertThat(repository.claimHeldUtilityPaymentForEnquiry(early.getId(), now.minusMinutes(10),
					now.plusMinutes(10), MAX, now.plusMinutes(10))).isZero();
		}

		@Test
		void settlingWritesTheOutcomeOnceAndKeepsTheDebitReference() {
			Transaction t = held();
			Long version = t.getVersion();
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

			assertThat(repository.settleHeldUtilityPayment(t.getId(), TranStatus.COMPLETED, "000", "Paid", "RECEIPT-1",
					now)).isEqualTo(1);

			// No em.clear(): the reload must read the write, not the cached PROCESSING copy.
			Transaction settled = repository.findById(t.getId()).orElseThrow();
			assertThat(settled.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(settled.getResponseCode()).isEqualTo("000");
			assertThat(settled.getResponseDescription()).isEqualTo("Paid");
			assertThat(settled.getUpstreamReference()).isEqualTo("RECEIPT-1");
			assertThat(settled.getDebitReference()).isEqualTo("DEBIT-REF");
			assertThat(settled.getProcessed()).isEqualTo(now);
			assertThat(settled.getUpdated()).isEqualTo(now);
			assertThat(settled.getVersion()).isEqualTo(version + 1);
			assertThat(repository.settleHeldUtilityPayment(t.getId(), TranStatus.ERROR, "025", "x", null, now)).isZero();
		}

		@Test
		void aNeverRecordedPaymentEndsInError() {
			Transaction t = held();
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

			assertThat(repository.settleHeldUtilityPayment(t.getId(), TranStatus.ERROR, "025", "Failed", null, now))
					.isEqualTo(1);

			Transaction settled = repository.findById(t.getId()).orElseThrow();
			assertThat(settled.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(settled.getResponseCode()).isEqualTo("025");
			assertThat(settled.getUpstreamReference()).isNull();
		}

		// One queue for both kinds of held payment, oldest first.
		@Test
		void theBackOfficeQueueListsHeldUtilityPaymentsBesideWalletLines() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction utility = age(held(), now.minusHours(1), now.minusMinutes(30), MAX);
			Transaction wallet = em.persistFlushFind(Transaction.builder()
					.type(TranType.TRANSFER).extendedType(ExtendedType.BANK_TO_WALLET).status(TranStatus.PROCESSING)
					.responseCode("009").amount(BigDecimal.ONE).currency(Currency.USD).clientId(CLIENT_ID)
					.sourceAccount("1111").beneficiaryAccount("2222").reference("OB-W").build());
			age(payment(TranStatus.PROCESSING, "096"), now.minusHours(2), now.minusHours(2), 0);   // not held

			var page = repository.findHeldPayments(org.springframework.data.domain.PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(Transaction::getId).containsExactly(utility.getId(), wallet.getId());
			assertThat(repository.countHeldPayments()).isEqualTo(2);
		}
	}

	// A held single-request transfer (SingleLegOutcome): PROCESSING + "009" on an internal, own-account or RTGS
	// transfer that the dispatch has stamped processed. Nothing asks the bank about it; back office settles it.
	@Nested
	@DisplayName("held single-request transfers — the queue and the guarded settle write")
	class HeldSingleLegTransfers {

		private Transaction transfer(TranType tranType, ExtendedType type, TranStatus status, String code,
		                             LocalDateTime processed) {
			return em.persistFlushFind(Transaction.builder()
					.type(tranType).extendedType(type).status(status).responseCode(code).processed(processed)
					.amount(BigDecimal.ONE).currency(Currency.USD).clientId(CLIENT_ID)
					.debitMode(DebitMode.INDIVIDUAL).sourceAccount("1111").beneficiaryAccount("2222")
					.reference("REF-" + System.nanoTime()).build());
		}

		private Transaction held(ExtendedType type) {
			return transfer(TranType.TRANSFER, type, TranStatus.PROCESSING, "009", LocalDateTime.now());
		}

		private List<Transaction> everythingThatIsNotAHeldTransfer() {
			LocalDateTime now = LocalDateTime.now();
			return List.of(
					// still waiting on the bank: the dispatch has not come back to stamp it
					transfer(TranType.TRANSFER, ExtendedType.INTERNAL, TranStatus.PROCESSING, "009", null),
					// the bank's own "009" is an answer, and ends the transfer
					transfer(TranType.TRANSFER, ExtendedType.INTERNAL, TranStatus.COMPLETED, "009", now),
					transfer(TranType.TRANSFER, ExtendedType.RTGS, TranStatus.PROCESSING, "003", now),
					transfer(TranType.TRANSFER, ExtendedType.OWN_ACCOUNT, TranStatus.ERROR, "006", now),
					// the reconciliation poller's
					transfer(TranType.TRANSFER, ExtendedType.ZIPIT, TranStatus.PROCESSING, "009", now));
		}

		@Test
		void theBackOfficeQueueListsHeldTransfersAndNothingStillInFlight() {
			Transaction internal = held(ExtendedType.INTERNAL);
			Transaction ownAccount = held(ExtendedType.OWN_ACCOUNT);
			Transaction rtgs = held(ExtendedType.RTGS);
			everythingThatIsNotAHeldTransfer();

			var page = repository.findHeldPayments(org.springframework.data.domain.PageRequest.of(0, 20));

			assertThat(page.getContent()).extracting(Transaction::getId)
					.containsExactlyInAnyOrder(internal.getId(), ownAccount.getId(), rtgs.getId());
			assertThat(repository.countHeldPayments()).isEqualTo(3);
			// the Java predicate and its JPQL twin agree on every row
			assertThat(page.getContent()).allMatch(zw.co.innbucks.online.banking.util.SingleLegOutcome::isHeld);
		}

		// One queue for every kind of held payment.
		@Test
		void aHeldTransferIsListedBesideAHeldWalletLineAndAHeldUtilityPayment() {
			Transaction internal = held(ExtendedType.INTERNAL);
			Transaction wallet = transfer(TranType.TRANSFER, ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "009",
					LocalDateTime.now());
			Transaction utility = transfer(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.PROCESSING, "009",
					LocalDateTime.now());

			assertThat(repository.findHeldPayments(org.springframework.data.domain.PageRequest.of(0, 20)).getContent())
					.extracting(Transaction::getId)
					.containsExactlyInAnyOrder(internal.getId(), wallet.getId(), utility.getId());
			assertThat(repository.countHeldPayments()).isEqualTo(3);
		}

		@Test
		void settlingATransferWritesItsOutcomeOnceAndReadsBackFresh() {
			LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
			Transaction t = held(ExtendedType.RTGS);
			int versionBefore = t.getVersion() == null ? 0 : t.getVersion().intValue();

			assertThat(repository.settleHeldSingleLeg(t.getId(), "000", "Approved or completed successfully",
					NotificationStatus.PENDING, now)).isEqualTo(1);
			assertThat(repository.settleHeldSingleLeg(t.getId(), "006", "Failed", NotificationStatus.NOT_REQUIRED, now))
					.as("settled once: a second verdict lands on nothing").isZero();

			Transaction settled = repository.findById(t.getId()).orElseThrow();
			assertThat(settled.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(settled.getResponseCode()).isEqualTo("000");
			assertThat(settled.getResponseDescription()).isEqualTo("Approved or completed successfully");
			assertThat(settled.getNotificationStatus()).isEqualTo(NotificationStatus.PENDING);
			assertThat(settled.getProcessed()).isEqualTo(now);
			assertThat(settled.getUpdated()).isEqualTo(now);
			assertThat(settled.getVersion().intValue()).isEqualTo(versionBefore + 1);
			assertThat(repository.countHeldPayments()).isZero();
		}

		@Test
		void aTransferSettleMissesEverythingThatIsNotAHeldTransfer() {
			LocalDateTime now = LocalDateTime.now();
			var others = new java.util.ArrayList<>(everythingThatIsNotAHeldTransfer());
			// held, but another kind's to settle
			others.add(transfer(TranType.TRANSFER, ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "009", now));
			others.add(transfer(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.PROCESSING, "009", now));

			for (Transaction other : others) {
				assertThat(repository.settleHeldSingleLeg(other.getId(), "000", "d", NotificationStatus.NOT_REQUIRED, now))
						.as("%s %s %s %s", other.getType(), other.getExtendedType(), other.getStatus(),
								other.getResponseCode()).isZero();
			}
		}
	}

	/**
	 * The back-office Transactions history is one list of two kinds of row: the participant's own tax
	 * payments and everything else. Each kind is returned only when its flag is on, and the two kinds
	 * are each other's complement, so every row belongs to exactly one, including rows with null
	 * provider fields.
	 */
	@Nested
	@DisplayName("back-office history: one list, and each viewer gets only the rows they may see")
	class BankTaxLists {

		private List<String> history(String clientId, String groupId, String search,
		                             boolean includeTransfers, boolean includeBankTax) {
			return repository.searchBackOfficeTransactions(clientId, groupId, search,
							includeTransfers, includeBankTax, page).getContent().stream()
					.map(Transaction::getId).toList();
		}

		private Transaction save(ExtendedType extendedType, String provider, String product, String groupId,
		                         TranStatus status) {
			Transaction t = Transaction.builder()
					.type(extendedType == ExtendedType.PAYMENT ? TranType.UTILITY : TranType.TRANSFER)
					.extendedType(extendedType)
					.provider(provider)
					.providerProduct(product)
					.status(status)
					.amount(BigDecimal.TEN)
					.currency(Currency.USD)
					.clientId(CLIENT_ID)
					.groupId(groupId)
					.debitMode(DebitMode.INDIVIDUAL)
					.sourceAccount("1111")
					.beneficiaryAccount("1001129313")
					.reference("REF-" + System.nanoTime())
					.build();
			return em.persistFlushFind(t);
		}

		private final org.springframework.data.domain.Pageable page = org.springframework.data.domain.PageRequest.of(0, 50);

		@Test
		void everyRowLandsInExactlyOneList() {
			var tax = save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", null, TranStatus.INITIATED);
			var taxOddCase = save(ExtendedType.PAYMENT, "Zimra", "domestic_tax", null, TranStatus.COMPLETED);
			var customs = save(ExtendedType.PAYMENT, "ZIMRA", "CUSTOMS_DUTY", null, TranStatus.COMPLETED);
			var airtime = save(ExtendedType.PAYMENT, "Econet", "DOMESTIC_TAX", null, TranStatus.COMPLETED);
			var noProvider = save(ExtendedType.PAYMENT, null, null, null, TranStatus.COMPLETED);
			var transfer = save(ExtendedType.RTGS, null, null, null, TranStatus.INITIATED);

			// Finance (tax permissions only): the tax payments and never an ordinary transfer.
			assertThat(history(CLIENT_ID, null, null, false, true))
					.containsExactlyInAnyOrder(tax.getId(), taxOddCase.getId());
			// A teller (TRANSFER_VIEW only): everything else and never a tax payment.
			assertThat(history(CLIENT_ID, null, null, true, false))
					.as("null provider fields must not hide a row from everyone")
					.containsExactlyInAnyOrder(customs.getId(), airtime.getId(), noProvider.getId(), transfer.getId());
			// Both (or admin): every row, once.
			assertThat(history(CLIENT_ID, null, null, true, true))
					.containsExactlyInAnyOrder(tax.getId(), taxOddCase.getId(), customs.getId(), airtime.getId(),
							noProvider.getId(), transfer.getId());
			// Neither: nothing, rather than everything.
			assertThat(history(CLIENT_ID, null, null, false, false)).isEmpty();
		}

		@Test
		void departmentSearchAndParticipantNarrowEveryCombination() {
			var finance = save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", "dept-finance", TranStatus.INITIATED);
			var otherTax = save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", "dept-other", TranStatus.INITIATED);
			var financeTransfer = save(ExtendedType.RTGS, null, null, "dept-finance", TranStatus.INITIATED);
			save(ExtendedType.RTGS, null, null, "dept-other", TranStatus.INITIATED);

			assertThat(history(CLIENT_ID, "dept-finance", null, false, true)).containsExactly(finance.getId());
			assertThat(history(CLIENT_ID, "dept-finance", null, true, false)).containsExactly(financeTransfer.getId());
			// The OR between the two kinds must not escape the department filter.
			assertThat(history(CLIENT_ID, "dept-finance", null, true, true))
					.containsExactlyInAnyOrder(finance.getId(), financeTransfer.getId())
					.doesNotContain(otherTax.getId());
			assertThat(history(CLIENT_ID, null, finance.getReference().toLowerCase(), true, true))
					.containsExactly(finance.getId());
			// A search never widens what the viewer may see: a teller searching a tax reference finds nothing.
			assertThat(history(CLIENT_ID, null, finance.getReference().toLowerCase(), true, false)).isEmpty();
			assertThat(history(CLIENT_ID, null, "no-such-thing", true, true)).isEmpty();
			// Nor does the OR escape the participant filter.
			assertThat(history("another-client", null, null, true, true)).isEmpty();
		}

		@Test
		void openPaymentsAreTheUndecidedAndTheUnanswered() {
			var waiting = save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", null, TranStatus.INITIATED);
			var held = save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", null, TranStatus.PROCESSING);
			save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", null, TranStatus.COMPLETED);
			save(ExtendedType.PAYMENT, "ZIMRA", "DOMESTIC_TAX", null, TranStatus.CANCELLED);
			save(ExtendedType.RTGS, null, null, null, TranStatus.INITIATED);

			assertThat(repository.findOpenBankTaxPayments(CLIENT_ID)).extracting(Transaction::getId)
					.containsExactlyInAnyOrder(waiting.getId(), held.getId());
		}
	}
}
