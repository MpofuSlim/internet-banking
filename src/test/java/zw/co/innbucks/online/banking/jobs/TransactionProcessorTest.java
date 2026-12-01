package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import com.hazelcast.core.HazelcastInstance;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.core.util.TransactionUtil;
import com.hazelcast.cp.CPSubsystem;
import com.hazelcast.cp.lock.FencedLock;
import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.core.rest.client.VeenguClient;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BackOfficeRtgsService;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SafTransactionService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TransactionProcessorTest {

	// The reversal lists production serves (config-vault online-banking.yaml; neither prod profile
	// overrides them). Kept verbatim so a test about "is this code refunded" answers for production.
	// Arrays.asList, as Spring binds a mutable list: List.of(...).contains(null) throws where the bound
	// list answers false, and a blank credit code is one of the cases under test.
	private static final List<String> PROD_REVERSE_DEBIT_ONLY_CODES = Arrays.asList("004", "001", "61", "51", "06");
	private static final List<String> PROD_REVERSE_CREDIT_CODES     = Arrays.asList("96");

	@Mock private BatchService batchService;
	@Mock private ServiceConfig serviceConfig;
	@Mock private TrustlinkClient trustlinkClient;
	@Mock private TransactionService transactionService;
	@Mock private AuthProfileService authProfileService;
	@Mock private BankersRealmClient bankersRealmClient;
	@Mock private SafTransactionService safTransactionService;
	@Mock private ParticipantService participantService;
	@Mock private BackOfficeRtgsService backOfficeRtgsService;
	@Mock private NotificationService notificationService;
	@Mock private HazelcastInstance hazelcastInstance;
	@Mock private AuditEventPublisher auditEventPublisher;
	@Mock private BackOfficeStpHolidayService holidayService;
	@Mock private SystemSettingService systemSettingService;
	@Mock private VeenguClient walletClient;

	private TransactionProcessor processor;

	@BeforeEach
	void setUp() {
		processor = new TransactionProcessor(batchService, serviceConfig, trustlinkClient, transactionService,
				authProfileService, bankersRealmClient, safTransactionService, participantService,
				backOfficeRtgsService, notificationService, hazelcastInstance, auditEventPublisher,
				holidayService, systemSettingService, walletClient);

		// Skip @PostConstruct — wire a direct-execution pool for deterministic tests
		ExecutorService direct = Executors.newSingleThreadExecutor();
		ReflectionTestUtils.setField(processor, "batchExecutor", direct);
	}

	/** Every record about a refund that was published, in order (audit/RefundAudit). */
	private List<zw.co.innbucks.online.banking.audit.AuditEvent> refundRecords() {
		var events = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.audit.AuditEvent.class);
		verify(auditEventPublisher, org.mockito.Mockito.atLeast(0)).publish(events.capture());
		return events.getAllValues().stream()
				.filter(event -> event != null && event.getAction().name().startsWith("TRANSACTION_REFUND_"))
				.toList();
	}

	@Nested
	@DisplayName("processPendingBatchTransactions()")
	class PendingBatch {

		@Mock private CPSubsystem cpSubsystem;
		@Mock private FencedLock lock;

		// The dispatch cycle is single-node (cluster lock): same-account serialization only holds if
		// one node drains the queue per cycle — see the lock-skip test below.
		@BeforeEach
		void lockAcquired() {
			when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
			when(cpSubsystem.getLock("pending-batch-transactions-poller")).thenReturn(lock);
			when(lock.tryLock()).thenReturn(true);
		}

		@Test
		void skipsTheCycleWhenAnotherNodeHoldsTheLock() {
			// Two nodes claiming DIFFERENT rows of the same account would debit it concurrently —
			// exactly the contention the grouping exists to avoid — so a node that misses the lock
			// must do no work at all, and must not release a lock it never took.
			when(lock.tryLock()).thenReturn(false);

			processor.processPendingBatchTransactions();

			verify(transactionService, never()).getPendingBatchTransactions(anyInt(), any(), any());
			verify(lock, never()).unlock();
		}

		@Test
		void queriesAuthApprovedAndBulkDebitApprovedAcrossAllTransferTypes() {
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(eq(50), any(), any()))
					.thenReturn(Collections.emptyList());

			processor.processPendingBatchTransactions();

			verify(transactionService).getPendingBatchTransactions(
					eq(50),
					eq(Arrays.asList(TranStatus.AUTH_APPROVED, TranStatus.BULK_DEBIT_APPROVED)),
					eq(Arrays.asList(ExtendedType.INTERNAL, ExtendedType.BANK_TO_WALLET,
							ExtendedType.WALLET_TO_BANK, ExtendedType.RTGS, ExtendedType.ZIPIT)));
		}

		@Test
		void noTransactionsIsNoOp() {
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(Collections.emptyList());

			processor.processPendingBatchTransactions();

			verify(transactionService, never()).processApprovedTransaction(any());
			verify(transactionService, never()).updateTransactionAsync(any(), any());
			verify(lock).unlock();   // the lock is always released, even on an empty cycle
		}

		@Test
		void skipsDispatchEntirelyWhenTheClaimIsLost() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(0);

			processor.processPendingBatchTransactions();

			// Lost the row to another node: don't dispatch, and don't write our stale copy back over it.
			verify(transactionService).claimForProcessing(tx.getId());
			verify(transactionService, never()).processApprovedTransaction(any());
			verify(transactionService, never()).updateTransactionAsync(any(), any());
		}

		@Test
		void claimedRowThatFailsValidationIsPersistedButNotDispatched() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setExtendedType(ExtendedType.RTGS);
			tx.setSourceAccountName("Acme Corp");        // skip source-name resolution
			tx.setBeneficiaryBankName("No Such Bank");   // no match in an empty bank list
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(1);

			processor.processPendingBatchTransactions();

			verify(transactionService, never()).processApprovedTransaction(any());
			// persist the invalid-bank outcome — guarded on the claimed state, so a row that moved on
			// while the save was queued is left alone rather than overlaid
			verify(transactionService).updateTransactionAsync(tx, TranStatus.PROCESSING);
			assertThat(tx.getStatus()).isEqualTo(TranStatus.COMPLETED);
		}

		// REGRESSION GUARD: an unexpected exception mid-dispatch on a row WE claimed must be stamped with the
		// transaction-family definitive-failure code "006" (TRAN_PROCESSING_ERROR), NEVER "96" (SYSTEM_ERROR
		// is approval-workflow only). Recon tells "it failed" from "we don't know" by the code, so handing a
		// definitively-failed row the approval-workflow code corrupts that signal. The sibling paths
		// (syncBatchApproval, processApprovedTransaction's own catch) are pinned elsewhere; this catch was not.
		// A PRE_APPROVAL batch's children were already verified (name resolved, msisdn swapped) by the
		// verification poller — re-inquiring at dispatch doubles the core-banking traffic for every
		// entry, for an answer we already persisted.
		@Test
		void preApprovalVerifiedChildSkipsTheDispatchTimeInquiry() {
			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.PRE_APPROVAL);
			Transaction tx = TestFixtures.transferTransaction();   // beneficiaryName resolved at verification
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setBatchId(batch.getId());
			tx.setSourceAccountName("Acme Corp");        // skip source-name resolution
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));

			processor.processPendingBatchTransactions();

			verify(transactionService, never()).getAccountDetails(any(), any());
			verify(transactionService).processApprovedTransaction(tx);
		}

		// POST_APPROVAL / NO_VALIDATION children were never verified — the dispatch-time inquiry is
		// what resolves their beneficiary details, so it must still run.
		@Test
		void postApprovalChildStillGetsTheDispatchTimeInquiry() {
			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.POST_APPROVAL);
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setBatchId(batch.getId());
			tx.setSourceAccountName("Acme Corp");        // skip source-name resolution
			var inquiry = AccountInquiryResponseDto.builder().responseCode("000").build();
			inquiry.setFirstName("Jane");
			inquiry.setLastName("Doe");
			inquiry.setCurrency(Currency.ZWG);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));
			when(transactionService.getAccountDetails(eq(tx.getBeneficiaryAccount()), any()))
					.thenReturn(inquiry);

			processor.processPendingBatchTransactions();

			verify(transactionService).getAccountDetails(eq(tx.getBeneficiaryAccount()), any());
			verify(transactionService).processApprovedTransaction(tx);
		}

		// Safety net: if the batch can't be read the child falls back to the inquiry rather than
		// dispatching unverified.
		@Test
		void missingBatchFallsBackToTheDispatchTimeInquiry() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setBatchId("gone-batch");
			tx.setSourceAccountName("Acme Corp");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(1);
			when(batchService.get("gone-batch")).thenReturn(Optional.empty());

			processor.processPendingBatchTransactions();

			verify(transactionService).getAccountDetails(eq(tx.getBeneficiaryAccount()), any());
		}

		// ---- an entry turned away AFTER its batch was debited (BulkEntryRefund) ----
		// In a batch whose entries are only checked when they are paid, a beneficiary account that is not there
		// fails here — after the whole batch, this entry included, has been debited into the bank's pool.

		private Transaction fundedEntryOfABatchCheckedOnlyNow() {
			Batch batch = TestFixtures.batch();
			batch.setId("batch-late");
			batch.setEntryValidationMode(BatchEntryValidationMode.POST_APPROVAL);
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-late");
			tx.setDebitReference("BULK-DEBIT-REF");
			tx.setSourceAccountName("Acme Corp");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(1);
			when(batchService.get("batch-late")).thenReturn(Optional.of(batch));
			return tx;
		}

		private void beneficiaryIsNotThere(Transaction tx) {
			when(transactionService.getAccountDetails(eq(tx.getBeneficiaryAccount()), any()))
					.thenReturn(AccountInquiryResponseDto.builder().responseCode("014")
							.responseDescription("No such account").build());
		}

		@Test
		void anEntryTurnedAwayAfterItsBatchWasDebitedHasItsRefundQueuedBeforeItIsSaved() {
			Transaction tx = fundedEntryOfABatchCheckedOnlyNow();
			beneficiaryIsNotThere(tx);
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);

			processor.processPendingBatchTransactions();

			assertThat(tx.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(tx.getResponseCode()).isEqualTo("014");
			var saf = ArgumentCaptor.forClass(SafTransaction.class);
			var order = inOrder(safTransactionService, transactionService);
			order.verify(safTransactionService).post(saf.capture());
			order.verify(transactionService).updateTransactionAsync(tx, TranStatus.PROCESSING);
			assertThat(saf.getValue().getType()).isEqualTo(SafType.BULK_DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getValue().getTransaction()).isSameAs(tx);
			verify(transactionService, never()).processApprovedTransaction(any());
		}

		// Off — as it ships — nothing is queued and nothing is logged, as nothing ever was. What is new: the
		// entry was never sent, so its share of the batch's debit IS owed, and its own audit trail now says so.
		@Test
		void whileEntriesMayNotBeRefundedSuchAnEntryIsLeftAsItAlwaysWasAndRecordedAsOwed() {
			Transaction tx = fundedEntryOfABatchCheckedOnlyNow();
			beneficiaryIsNotThere(tx);

			processor.processPendingBatchTransactions();

			assertThat(tx.getResponseCode()).isEqualTo("014");
			verify(safTransactionService, never()).post(any());
			verify(transactionService).updateTransactionAsync(tx, TranStatus.PROCESSING);
			assertThat(refundRecords()).hasSize(1);
			var record = refundRecords().get(0);
			assertThat(record.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC);
			assertThat(record.getResourceId()).isEqualTo(tx.getId());
			assertThat(record.getFailureReason()).contains("turned away before it was sent (014)")
					.contains("owed a manual refund of it");
		}

		// The row could not be written: a failed attempt to queue the refund, and nothing else will queue it.
		@Test
		void anEntrysRefundThatCouldNotBeQueuedIsRecordedAsAFailedQueueing() {
			Transaction tx = fundedEntryOfABatchCheckedOnlyNow();
			beneficiaryIsNotThere(tx);
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			processor.processPendingBatchTransactions();

			verify(transactionService).updateTransactionAsync(tx, TranStatus.PROCESSING);   // the entry is still saved
			assertThat(refundRecords()).hasSize(1);
			var record = refundRecords().get(0);
			assertThat(record.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_QUEUED);
			assertThat(record.getResult()).isEqualTo(AuditResult.FAILURE);
			assertThat(record.getFailureReason()).contains("could not be queued").contains("owed a manual refund of it");
		}

		// An entry debited on its own was never paid for when it is turned away here: there is nothing to hand back.
		@Test
		void anEntryDebitedOnItsOwnOwesNothingWhenItIsTurnedAway() {
			Transaction tx = fundedEntryOfABatchCheckedOnlyNow();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setDebitMode(DebitMode.INDIVIDUAL);
			tx.setDebitReference(null);
			beneficiaryIsNotThere(tx);
			// (never asked: an entry that was not paid for by a batch's debit is turned away before the switch is read)
			org.mockito.Mockito.lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);

			processor.processPendingBatchTransactions();

			verify(safTransactionService, never()).post(any());
			assertThat(refundRecords()).isEmpty();
		}

		// An unexpected error is not proof that nothing was sent — the dispatch itself may have thrown after
		// the bank was called. Money is not handed back on that.
		@Test
		void anUnexpectedErrorIsNotProofThatTheEntryWasNeverSent() {
			Transaction tx = fundedEntryOfABatchCheckedOnlyNow();
			when(transactionService.getAccountDetails(eq(tx.getBeneficiaryAccount()), any()))
					.thenThrow(new IllegalStateException("something broke"));
			org.mockito.Mockito.lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);

			processor.processPendingBatchTransactions();

			assertThat(tx.getStatus()).isEqualTo(TranStatus.ERROR);
			verify(safTransactionService, never()).post(any());
		}

		// The deadlock guard: two entries debiting the SAME account must never be in flight at once
		// (core banking locks the account row per debit — concurrent debits deadlock its DB under
		// load), while entries on a DIFFERENT account keep running in parallel.
		@Test
		void sameSourceAccountDispatchesSequentiallyWhileOtherAccountsRunInParallel() throws Exception {
			ReflectionTestUtils.setField(processor, "batchExecutor", Executors.newFixedThreadPool(4));

			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.PRE_APPROVAL);

			Transaction a1 = TestFixtures.transferTransaction();
			Transaction a2 = TestFixtures.transferTransaction();
			Transaction b1 = TestFixtures.transferTransaction();
			for (Transaction tx : List.of(a1, a2, b1)) {
				tx.setStatus(TranStatus.AUTH_APPROVED);
				tx.setBatchId(batch.getId());
				tx.setSourceAccountName("Acme Corp");
			}
			a1.setSourceAccount("ACC-A");
			a2.setSourceAccount("ACC-A");
			b1.setSourceAccount("ACC-B");

			var a1Entered = new CountDownLatch(1);
			var release = new CountDownLatch(1);
			var b1Done = new CountDownLatch(1);
			var a2Started = new AtomicBoolean(false);

			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(a1, a2, b1));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(any())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));
			when(transactionService.processApprovedTransaction(any())).thenAnswer(invocation -> {
				Transaction tx = invocation.getArgument(0);
				if (tx == a1) {
					a1Entered.countDown();
					release.await(5, TimeUnit.SECONDS);   // hold account A's worker mid-debit
				} else if (tx == a2) {
					a2Started.set(true);
				} else if (tx == b1) {
					b1Done.countDown();
				}
				return tx;
			});

			var poller = new Thread(processor::processPendingBatchTransactions);
			poller.start();
			try {
				assertThat(a1Entered.await(5, TimeUnit.SECONDS)).isTrue();
				// a different account is NOT held up by A's in-flight debit
				assertThat(b1Done.await(5, TimeUnit.SECONDS)).isTrue();
				// the same account's next entry must wait for the in-flight debit
				Thread.sleep(200);
				assertThat(a2Started).as("second debit on the same account started concurrently").isFalse();
			} finally {
				release.countDown();
				poller.join(5000);
			}
			assertThat(a2Started).as("second debit dispatched after the first completed").isTrue();
		}

		// Every bulk INTERNAL child pays out as BULK_DISBURSEMENT from the SAME pool GL of its currency
		// (bankers-realm's bank-to-wallet suspense), whoever the payer — run in parallel they deadlocked
		// 90–250 lines of every payroll run. They must dispatch one at a time per currency, across
		// payers, while another currency's pool keeps running.
		@Test
		void bulkInternalChildrenShareTheirCurrencyPoolAndDispatchSequentially() throws Exception {
			ReflectionTestUtils.setField(processor, "batchExecutor", Executors.newFixedThreadPool(4));

			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.PRE_APPROVAL);

			Transaction usd1 = TestFixtures.transferTransaction();
			Transaction usd2 = TestFixtures.transferTransaction();
			Transaction zwg1 = TestFixtures.transferTransaction();
			for (Transaction tx : List.of(usd1, usd2, zwg1)) {
				tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
				tx.setDebitMode(DebitMode.BULK);            // fixture is INTERNAL → BULK_DISBURSEMENT
				tx.setBatchId(batch.getId());
				tx.setSourceAccountName("Acme Corp");
			}
			usd1.setCurrency(Currency.USD);
			usd2.setCurrency(Currency.USD);
			zwg1.setCurrency(Currency.ZWG);
			usd1.setSourceAccount("ACC-PAYER-1");
			usd2.setSourceAccount("ACC-PAYER-2");          // a DIFFERENT payer still shares the USD pool
			zwg1.setSourceAccount("ACC-PAYER-1");

			var usd1Entered = new CountDownLatch(1);
			var release = new CountDownLatch(1);
			var zwg1Done = new CountDownLatch(1);
			var usd2Started = new AtomicBoolean(false);

			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(usd1, usd2, zwg1));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(any())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));
			when(transactionService.processApprovedTransaction(any())).thenAnswer(invocation -> {
				Transaction tx = invocation.getArgument(0);
				if (tx == usd1) {
					usd1Entered.countDown();
					release.await(5, TimeUnit.SECONDS);   // hold the USD pool mid-posting
				} else if (tx == usd2) {
					usd2Started.set(true);
				} else if (tx == zwg1) {
					zwg1Done.countDown();
				}
				return tx;
			});

			var poller = new Thread(processor::processPendingBatchTransactions);
			poller.start();
			try {
				assertThat(usd1Entered.await(5, TimeUnit.SECONDS)).isTrue();
				// another currency's pool is a different GL row — not held up
				assertThat(zwg1Done.await(5, TimeUnit.SECONDS)).isTrue();
				Thread.sleep(200);
				assertThat(usd2Started).as("second USD pool payout started concurrently").isFalse();
			} finally {
				release.countDown();
				poller.join(5000);
			}
			assertThat(usd2Started).as("second USD pool payout dispatched after the first completed").isTrue();
		}

		// The other BULK children post nothing to core banking at dispatch (RTGS's credit is a later
		// Trustlink notification, ZIPIT goes preApproved, BANK_TO_WALLET credits at Veengu), so they
		// keep the pool's full parallelism. BANK_TO_WALLET stands in for the three here.
		@Test
		void bulkBankToWalletChildrenOnTheSameSourceAccountDispatchInParallel() throws Exception {
			ReflectionTestUtils.setField(processor, "batchExecutor", Executors.newFixedThreadPool(4));

			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.PRE_APPROVAL);

			Transaction c1 = TestFixtures.transferTransaction();
			Transaction c2 = TestFixtures.transferTransaction();
			for (Transaction tx : List.of(c1, c2)) {
				tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
				tx.setDebitMode(DebitMode.BULK);
				tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
				tx.setBatchId(batch.getId());
				tx.setSourceAccount("ACC-BULK");           // SAME source for both children
				tx.setSourceAccountName("Acme Corp");
			}

			var c1Entered = new CountDownLatch(1);
			var release = new CountDownLatch(1);
			var c2Done = new CountDownLatch(1);

			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(c1, c2));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(any())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));
			when(transactionService.processApprovedTransaction(any())).thenAnswer(invocation -> {
				Transaction tx = invocation.getArgument(0);
				if (tx == c1) {
					c1Entered.countDown();
					release.await(5, TimeUnit.SECONDS);   // hold the first child mid-dispatch
				} else if (tx == c2) {
					c2Done.countDown();
				}
				return tx;
			});

			var poller = new Thread(processor::processPendingBatchTransactions);
			poller.start();
			try {
				assertThat(c1Entered.await(5, TimeUnit.SECONDS)).isTrue();
				// the second child of the SAME source account is NOT held up — no bank row to fight over
				assertThat(c2Done.await(5, TimeUnit.SECONDS))
						.as("bulk child dispatched in parallel with its sibling").isTrue();
			} finally {
				release.countDown();
				poller.join(5000);
			}
		}

		// Wallet-sourced entries debit at Veengu, not core banking — the account-row contention the
		// guard exists for does not occur there, so a single-wallet-source batch keeps full
		// parallelism. The wallet test is the same predicate processRequest routes on.
		@Test
		void walletSourcedEntriesOnTheSameWalletDispatchInParallel() throws Exception {
			ReflectionTestUtils.setField(processor, "batchExecutor", Executors.newFixedThreadPool(4));

			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.PRE_APPROVAL);

			Transaction w1 = TestFixtures.transferTransaction();
			Transaction w2 = TestFixtures.transferTransaction();
			for (Transaction tx : List.of(w1, w2)) {
				tx.setStatus(TranStatus.AUTH_APPROVED);
				tx.setExtendedType(ExtendedType.WALLET_TO_BANK);
				tx.setBatchId(batch.getId());
				tx.setSourceAccount("3000012345");         // SAME wallet source (isWalletAccount: '3' prefix)
				tx.setSourceAccountName("Acme Corp");
			}

			var w1Entered = new CountDownLatch(1);
			var release = new CountDownLatch(1);
			var w2Done = new CountDownLatch(1);

			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(w1, w2));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(any())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));
			when(transactionService.processApprovedTransaction(any())).thenAnswer(invocation -> {
				Transaction tx = invocation.getArgument(0);
				if (tx == w1) {
					w1Entered.countDown();
					release.await(5, TimeUnit.SECONDS);   // hold the first entry mid-dispatch
				} else if (tx == w2) {
					w2Done.countDown();
				}
				return tx;
			});

			var poller = new Thread(processor::processPendingBatchTransactions);
			poller.start();
			try {
				assertThat(w1Entered.await(5, TimeUnit.SECONDS)).isTrue();
				assertThat(w2Done.await(5, TimeUnit.SECONDS))
						.as("wallet-sourced entry dispatched in parallel with its sibling").isTrue();
			} finally {
				release.countDown();
				poller.join(5000);
			}
		}

		// A row predating the debit_mode column carries null — it must take the CONSERVATIVE path
		// (treated as an INDIVIDUAL bank debit and serialized), never the parallel one.
		@Test
		void nullDebitModeEntriesOnTheSameBankAccountStillSerialize() throws Exception {
			ReflectionTestUtils.setField(processor, "batchExecutor", Executors.newFixedThreadPool(4));

			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.PRE_APPROVAL);

			Transaction n1 = TestFixtures.transferTransaction();
			Transaction n2 = TestFixtures.transferTransaction();
			for (Transaction tx : List.of(n1, n2)) {
				tx.setStatus(TranStatus.AUTH_APPROVED);
				tx.setDebitMode(null);                     // legacy row — no debit mode recorded
				tx.setBatchId(batch.getId());
				tx.setSourceAccount("0100000001");         // SAME bank source (leading zero)
				tx.setSourceAccountName("Acme Corp");
			}

			var n1Entered = new CountDownLatch(1);
			var release = new CountDownLatch(1);
			var n2Started = new AtomicBoolean(false);

			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(n1, n2));
			when(authProfileService.getBanksByTranType(any())).thenReturn(Collections.emptyList());
			when(transactionService.claimForProcessing(any())).thenReturn(1);
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));
			when(transactionService.processApprovedTransaction(any())).thenAnswer(invocation -> {
				Transaction tx = invocation.getArgument(0);
				if (tx == n1) {
					n1Entered.countDown();
					release.await(5, TimeUnit.SECONDS);   // hold the first debit
				} else if (tx == n2) {
					n2Started.set(true);
				}
				return tx;
			});

			var poller = new Thread(processor::processPendingBatchTransactions);
			poller.start();
			try {
				assertThat(n1Entered.await(5, TimeUnit.SECONDS)).isTrue();
				Thread.sleep(200);
				assertThat(n2Started)
						.as("null-debit-mode debit on the same account started concurrently").isFalse();
			} finally {
				release.countDown();
				poller.join(5000);
			}
			assertThat(n2Started).as("second debit dispatched after the first completed").isTrue();
		}

		@Test
		void unexpectedDispatchErrorStampsDefinitiveFailureCodeNotSystemError() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setExtendedType(ExtendedType.RTGS);
			tx.setSourceAccountName("Acme Corp");        // skip source-name resolution
			tx.setBeneficiaryBankName("ZB Bank");
			BankDto bank = new BankDto();
			bank.setName("ZB Bank");
			bank.setBin("bin-zb");
			bank.setSwiftCode("ZBBKZWHA");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(List.of(tx));
			when(authProfileService.getBanksByTranType(any())).thenReturn(List.of(bank));
			when(transactionService.claimForProcessing(tx.getId())).thenReturn(1);
			// the dispatch itself blows up after the row is claimed and validated
			when(transactionService.processApprovedTransaction(any()))
					.thenThrow(new RuntimeException("core banking unreachable"));

			processor.processPendingBatchTransactions();

			assertThat(tx.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(tx.getResponseCode()).isEqualTo(ResponseCodes.TRAN_PROCESSING_ERROR);
			verify(transactionService).updateTransactionAsync(tx, TranStatus.PROCESSING);
		}
	}

	@Nested
	@DisplayName("processPendingVerificationBatchTransactions()")
	class PendingVerification {

		@Test
		void queriesPendingVerificationAcrossAllTransferTypes() {
			when(serviceConfig.getTranPollerLimit()).thenReturn(25);
			when(transactionService.getPendingBatchTransactions(eq(25), any(), any()))
					.thenReturn(Collections.emptyList());

			processor.processPendingVerificationBatchTransactions();

			verify(transactionService).getPendingBatchTransactions(
					eq(25),
					eq(List.of(TranStatus.PENDING_VERIFICATION)),
					eq(Arrays.asList(ExtendedType.INTERNAL, ExtendedType.BANK_TO_WALLET,
							ExtendedType.WALLET_TO_BANK, ExtendedType.RTGS, ExtendedType.ZIPIT)));
		}

		// The verified row is saved guarded on the state it was LOADED in. This save is queued and can
		// run after the initiator has cancelled the batch; the guard is what stops it writing INITIATED
		// straight back over the CANCELLED row.
		@Test
		void savesTheVerifiedRowGuardedOnPendingVerification() {
			Batch batch = TestFixtures.batch();
			batch.setEntryValidationMode(BatchEntryValidationMode.NO_VALIDATION);
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.PENDING_VERIFICATION);
			tx.setBatchId(batch.getId());
			tx.setSourceAccountName("Acme Corp");   // skip source-name resolution
			when(serviceConfig.getTranPollerLimit()).thenReturn(25);
			when(transactionService.getPendingBatchTransactions(eq(25), any(), any())).thenReturn(List.of(tx));
			when(batchService.get(batch.getId())).thenReturn(Optional.of(batch));

			processor.processPendingVerificationBatchTransactions();

			assertThat(tx.getStatus()).isEqualTo(TranStatus.INITIATED);
			verify(transactionService).updateTransactionAsync(tx, TranStatus.PENDING_VERIFICATION);
		}
	}

	// The failed-transaction sweeper's ONLY output is a SAF row. It must never re-save the transaction:
	// it selects on the debit/credit codes, which are persisted a beat BEFORE the terminal status, so it
	// can pick a row up mid-dispatch — and the queued re-save of that snapshot is what wrote PROCESSING
	// back over a completed child and stuck its batch (prod, 2026-08-28).
	@Nested
	@DisplayName("processFailedTransactions()")
	class FailedTransactions {

		@Test
		void writesTheSafRowOnItsOwnAndNeverReSavesTheTransaction() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setStatus(TranStatus.COMPLETED);
			tx.setCreditResponseCode("004");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("004"));
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			var saf = ArgumentCaptor.forClass(SafTransaction.class);
			verify(safTransactionService).post(saf.capture());
			assertThat(saf.getValue().getTransaction()).isSameAs(tx);
			assertThat(saf.getValue().getType()).isEqualTo(SafType.BULK_DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.ABORTED);   // bulk reversals are disabled
			verify(transactionService, never()).updateTransactionAsync(any(), any());
			// Nothing on the audit trail from here: this entry was spoken for when the wallet's answer arrived
			// (TransactionServiceImpl.giveBackDeclinedBankToWallet), and a second record of the same decision,
			// half a minute later and only for a batch uploaded in the last two hours, would say nothing new.
			assertThat(refundRecords()).isEmpty();
		}

		// When entries may be refunded one by one (BulkEntryRefund), the refund is queued where the wallet's
		// answer arrives, before that answer is saved — so this job only ever finds a declined entry with no row
		// when that queueing failed. It must NOT queue one itself: it has no claim, and two schedulers reading
		// the same entry would each write a row, and each row would be paid. It writes the entry off, loudly.
		@Test
		void aBulkEntryFoundWithNoRefundQueuedIsWrittenOffForBackOfficeAndNeverQueuedFromHere() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			tx.setStatus(TranStatus.COMPLETED);
			tx.setCreditResponseCode("004");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("004"));
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			var saf = ArgumentCaptor.forClass(SafTransaction.class);
			verify(safTransactionService).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(SafType.BULK_DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).as("never PENDING: PENDING is paid").isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getValue().getResponseDescription())
					.isEqualTo(TransactionProcessor.BULK_ENTRY_REFUND_NOT_QUEUED);
			// ... and said on the entry's own trail: the row is written off, so it records nothing by itself
			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC);
			assertThat(refundRecords().get(0).getResourceId()).isEqualTo(tx.getId());
			assertThat(refundRecords().get(0).getFailureReason()).contains("declined the batch entry's credit (004)")
					.contains("no refund was queued").contains("owed a manual refund of it");
		}

		// The write-off is put on the entry's trail once its row is THERE. With no row the entry is found again
		// half a minute later, and again, for two hours: said before the row was written, the same sentence would
		// go on the trail every time.
		@Test
		void aWriteOffWhoseRowCannotBeWrittenIsNotRecordedOnEveryRun() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			tx.setStatus(TranStatus.COMPLETED);
			tx.setCreditResponseCode("004");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("004"));
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			processor.processFailedTransactions();
			processor.processFailedTransactions();

			assertThat(refundRecords()).isEmpty();
		}

		@Test
		void individualDebitGetsAPendingDebitReversal() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setCreditResponseCode("004");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("004"));
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			var saf = ArgumentCaptor.forClass(SafTransaction.class);
			verify(safTransactionService).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(SafType.DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
		}

		@Test
		void aCodeInNeitherReversalListWritesNothingAtAll() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setCreditResponseCode("006");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("004"));
			when(serviceConfig.getReverseCreditResponseCodes()).thenReturn(List.of("051"));
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			verify(safTransactionService, never()).post(any());
			verify(transactionService, never()).updateTransactionAsync(any(), any());
		}

		// A credit code the production refund lists do not name raises no reversal. "009" is the wallet
		// platform's "still being processed" — the credit may have landed, and a refund would pay twice — and
		// "002" is in neither list either. Run against the reversal lists production actually serves — an
		// empty or invented list would pass whatever the code did.
		@ParameterizedTest(name = "credit code {0}, bulk={1}")
		@CsvSource({"002,false", "002,true", "009,false", "009,true"})
		void aCreditCodeOutsideTheRefundListsIsNeverReversed(String creditCode, boolean bulk) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.COMPLETED);
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode(creditCode);
			if (bulk) {
				tx.setDebitMode(DebitMode.BULK);
				tx.setBatchId("batch-1");
			}
			// lenient: "009" is turned away before either list is read
			org.mockito.Mockito.lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes())
					.thenReturn(PROD_REVERSE_DEBIT_ONLY_CODES);
			org.mockito.Mockito.lenient().when(serviceConfig.getReverseCreditResponseCodes())
					.thenReturn(PROD_REVERSE_CREDIT_CODES);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			verify(safTransactionService, never()).post(any());
			verify(transactionService, never()).updateTransactionAsync(any(), any());
		}

		// "Still being processed" is never a refusal, WHATEVER the lists say. The wallet's answer is saved a beat
		// before the line is marked held, so the job can read a line that is not held yet; a reversal written for
		// it would be sent the moment the line was settled as paid. A list that names "009" must change nothing.
		@ParameterizedTest(name = "bulk={0}")
		@ValueSource(booleans = {false, true})
		void stillBeingProcessedIsNeverReversedEvenWhenThatAnswerIsOnTheList(boolean bulk) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.PROCESSING);          // the answer is saved; the hold is not yet
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode("009");
			if (bulk) {
				tx.setDebitMode(DebitMode.BULK);
				tx.setBatchId("batch-1");
			}
			org.mockito.Mockito.lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes())
					.thenReturn(Arrays.asList("009", "004"));
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			verify(safTransactionService, never()).post(any());
		}

		// Our own read timeout on the credit call leaves the credit code blank. Same unknown outcome, same
		// rule: List.contains(null) must stay a plain "no", never a refund and never a NullPointerException
		// that the job's catch would hide.
		@ParameterizedTest(name = "bulk={0}")
		@ValueSource(booleans = {false, true})
		void aCreditThatNeverAnsweredIsNeverReversed(boolean bulk) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.COMPLETED);
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode(null);
			if (bulk) {
				tx.setDebitMode(DebitMode.BULK);
				tx.setBatchId("batch-1");
			}
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(PROD_REVERSE_DEBIT_ONLY_CODES);
			when(serviceConfig.getReverseCreditResponseCodes()).thenReturn(PROD_REVERSE_CREDIT_CODES);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			verify(safTransactionService, never()).post(any());
		}

		// The SQL already excludes a held line; this is the second guard, for the day the query changes. A
		// held line whose credit code the production lists DO name (004) still gets no SAF row.
		@Test
		void aHeldLineIsNeverReversedEvenWithAReversibleCreditCode() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode("004");
			org.mockito.Mockito.lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(PROD_REVERSE_DEBIT_ONLY_CODES);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			verify(safTransactionService, never()).post(any());
		}

		// "002" is an ordinary answer, so the guard does not hold the line: a reversible credit code refunds it.
		@Test
		void aLineAnswered002IsNotHeldByTheGuard() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("002");
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode("004");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(PROD_REVERSE_DEBIT_ONLY_CODES);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			verify(safTransactionService).post(any());
		}

		// The control for the two tests above: the same line answered with a code the lists DO name is
		// refunded, so "no SAF row" there is the code's doing and not a job that writes nothing.
		@Test
		void theSameLineAnsweredFailedIsStillReversedUnderTheProductionLists() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.COMPLETED);
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode("004");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(PROD_REVERSE_DEBIT_ONLY_CODES);
			when(transactionService.getFailedTransactions(any())).thenReturn(List.of(tx));

			processor.processFailedTransactions();

			var saf = ArgumentCaptor.forClass(SafTransaction.class);
			verify(safTransactionService).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(SafType.DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
		}
	}

	@Nested
	@DisplayName("processPendingBulkDebitBatches()")
	class BulkDebit {

		@Test
		void queriesBatchesInPendingBulkDebitStatus() {
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(Collections.emptyList());

			processor.processPendingBulkDebitBatches();

			verify(batchService).geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT));
			verifyNoMoreInteractions(transactionService);
		}
	}

	@Nested
	@DisplayName("processPendingReversals()")
	class PendingReversals {

		@Test
		void countsEachReversalAttemptAsExactlyOne() {
			// Each run advances attempts by exactly 1 — reversalWindowHours is a time-window
			// config, not a step size. BULK_DEBIT_REVERSAL takes the no-external-call branch but
			// still runs the shared pre-switch counter increment.
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.BULK_DEBIT_REVERSAL)
					.attempts(0)
					.transaction(TestFixtures.transferTransaction())
					.build();
			saf.setId("saf-bulk");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-bulk", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);   // this node won the claim

			processor.processPendingReversals();

			assertThat(saf.getAttempts()).isEqualTo(1);
		}

		private SafTransaction reversalDueFor(Transaction payment, String id) {
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).attempts(0).transaction(payment).build();
			saf.setId(id);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal(id, TranStatus.PENDING, TranStatus.PROCESSING)).thenReturn(1);
			return saf;
		}

		// However a reversal row came to be here, a payment that reads PAID is never reversed: the money given
		// back on top of a payment that went through is a second payment. Ended, not retried, and nothing sent.
		@ParameterizedTest(name = "{0}")
		@EnumSource(value = ExtendedType.class, names = {"BANK_TO_WALLET", "WALLET_TO_BANK"})
		void aPaymentThatReadsPaidIsNeverReversed(ExtendedType type) {
			Transaction paid = TestFixtures.transferTransaction();
			paid.setExtendedType(type);
			paid.setStatus(TranStatus.COMPLETED);
			paid.setResponseCode("000");
			SafTransaction saf = reversalDueFor(paid, "saf-paid");

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo(TransactionProcessor.REVERSAL_OF_A_PAID_PAYMENT);
			assertThat(saf.getAttempts()).isZero();
			verify(bankersRealmClient, never()).postTransaction(any());
			verify(walletClient, never()).postTransaction(any());
			verify(transactionService, never()).markDebitReversed(any());
			verify(safTransactionService).put(saf);
		}

		// A reversal queued at the dispatch exists a beat before its payment's own outcome is saved. Sent in that
		// beat, the "given back" mark it leaves on the payment is overwritten by that save. So a row written
		// moments ago waits a run while its payment still reads PROCESSING — and spends no try doing it.
		@Test
		void aReversalWrittenMomentsAgoWaitsWhileItsPaymentsOutcomeIsStillBeingWritten() {
			Transaction inFlight = TestFixtures.transferTransaction();
			inFlight.setExtendedType(ExtendedType.BANK_TO_WALLET);
			inFlight.setStatus(TranStatus.PROCESSING);
			inFlight.setDebitResponseCode("000");
			SafTransaction saf = reversalDueFor(inFlight, "saf-fresh");
			saf.setCreated(java.time.LocalDateTime.now().minusSeconds(5));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getAttempts()).isZero();
			assertThat(saf.getLastAttempt()).isNull();
			verify(bankersRealmClient, never()).postTransaction(any());
			verify(safTransactionService).put(saf);
		}

		// Only a fresh row waits. A payment left PROCESSING for good — its dispatch died after the wallet said no —
		// must still get its money back: once the row is no longer fresh the reversal is sent as it always was.
		@Test
		void aReversalForAPaymentLeftProcessingForGoodIsStillSent() {
			Transaction parked = TestFixtures.transferTransaction();
			parked.setExtendedType(ExtendedType.BANK_TO_WALLET);
			parked.setStatus(TranStatus.PROCESSING);
			parked.setDebitResponseCode("000");
			SafTransaction saf = reversalDueFor(parked, "saf-parked");
			saf.setCreated(java.time.LocalDateTime.now().minus(TransactionProcessor.REVERSAL_ROW_IS_FRESH_FOR)
					.minusSeconds(1));
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(bankersRealmClient.postTransaction(any()))
					.thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("000").build());

			processor.processPendingReversals();

			verify(bankersRealmClient, times(1)).postTransaction(any());
			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getAttempts()).isEqualTo(1);
			verify(transactionService).markDebitReversed(parked.getId());
		}

		// A fresh row for a payment whose outcome IS on record is sent at once: nothing is waited for.
		@Test
		void aReversalWrittenMomentsAgoForAFinishedPaymentIsSentAtOnce() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-now");
			saf.setCreated(java.time.LocalDateTime.now().minusSeconds(5));
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(bankersRealmClient.postTransaction(any()))
					.thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("000").build());

			processor.processPendingReversals();

			verify(bankersRealmClient, times(1)).postTransaction(any());
			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
		}

		// A reversal the upstream answers with one of the final codes is closed and never tried again, although
		// this request gave no money back. That is right for "already reversed" and wrong to leave unseen for
		// anything else, so it is logged for back office. The row ends as it always did, and the payment is NOT
		// marked as given back.
		@ParameterizedTest(name = "{0}")
		@EnumSource(value = ExtendedType.class, names = {"BANK_TO_WALLET", "WALLET_TO_BANK"})
		void aReversalClosedOnAFinalAnswerIsNotMarkedAsGivenBack(ExtendedType type) {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(type);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-final");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getReversalFinalResponseCodes()).thenReturn(List.of("025"));
			var notFound = zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("025")
					.responseDescription("No such movement").build();
			if (ExtendedType.WALLET_TO_BANK == type) {
				when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
				when(walletClient.postTransaction(any())).thenReturn(notFound);
			} else {
				when(bankersRealmClient.postTransaction(any())).thenReturn(notFound);
			}

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getResponseCode()).isEqualTo("025");
			assertThat(saf.getAttempts()).isEqualTo(1);
			verify(transactionService, never()).markDebitReversed(any());
			verify(safTransactionService).put(saf);
		}

		// A reversal that the upstream kept refusing, or could not be reached for, until its tries ran out. The
		// customer is still owed the money, so giving up is logged for back office, not done in silence.
		@Test
		void aReversalThatRunsOutOfTriesIsAbandonedForBackOffice() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-spent");
			saf.setAttempts(3);
			saf.setResponseCode("096");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Reversal aborted, max attempt limit of 3 reached");
			verify(bankersRealmClient, never()).postTransaction(any());
			verify(transactionService, never()).markDebitReversed(any());
			verify(safTransactionService).put(saf);
		}

		// ---- how a refund ENDED goes on the payment's own audit trail ----

		@ParameterizedTest(name = "{0}")
		@EnumSource(value = ExtendedType.class, names = {"BANK_TO_WALLET", "WALLET_TO_BANK"})
		void aRefundThatIsMadeIsRecordedAgainstThePayment(ExtendedType type) {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(type);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-made");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			var done = zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("000").upstreamReference("REV-1").build();
			if (ExtendedType.WALLET_TO_BANK == type) {
				when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
				when(walletClient.postTransaction(any())).thenReturn(done);
			} else {
				when(bankersRealmClient.postTransaction(any())).thenReturn(done);
			}

			processor.processPendingReversals();

			assertThat(refundRecords()).hasSize(1);
			var record = refundRecords().get(0);
			assertThat(record.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_COMPLETED);
			assertThat(record.getResult()).isEqualTo(AuditResult.SUCCESS);
			assertThat(record.getResourceId()).isEqualTo(declined.getId());
			assertThat(record.getDetails()).containsEntry("answer", "000").containsEntry("tries", 1)
					.containsEntry("upstreamReference", "REV-1");
			// after the row's own save (and even if that save fails: aRefundThatWasMadeIsRecordedEvenIfItsRowCannotBeSaved)
			InOrder order = inOrder(safTransactionService, auditEventPublisher);
			order.verify(safTransactionService).put(saf);
			order.verify(auditEventPublisher).publish(any());
		}

		@Test
		void aRefundClosedWithoutPayingIsRecordedAsFailed() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			reversalDueFor(declined, "saf-closed");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getReversalFinalResponseCodes()).thenReturn(List.of("025"));
			when(bankersRealmClient.postTransaction(any())).thenReturn(
					zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("025").build());

			processor.processPendingReversals();

			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_FAILED);
			// what to check, not "a refund is owed": a final answer can also mean the money already went back
			assertThat(refundRecords().get(0).getFailureReason()).contains("025")
					.contains("check the bank's records").doesNotContain("owed");
		}

		@Test
		void aRefundThatRunsOutOfTriesIsRecordedAsFailed() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-out");
			saf.setAttempts(3);
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);

			processor.processPendingReversals();

			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_FAILED);
			assertThat(refundRecords().get(0).getFailureReason()).contains("max attempt limit of 3 reached");
		}

		// What the upstream answered is what happened to the money, whether or not this row could then be saved.
		// A refund that WAS made must not be left looking, on the payment's trail, as if it never ended.
		@Test
		void aRefundThatWasMadeIsRecordedEvenIfItsRowCannotBeSaved() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-unsaved");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(bankersRealmClient.postTransaction(any())).thenReturn(
					zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("000").upstreamReference("REV-9").build());
			when(safTransactionService.put(saf)).thenThrow(new IllegalStateException("database away"));

			org.assertj.core.api.Assertions.assertThatThrownBy(() -> processor.processPendingReversals())
					.isInstanceOf(IllegalStateException.class);

			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_COMPLETED);
			assertThat(refundRecords().get(0).getDetails()).containsEntry("upstreamReference", "REV-9");
		}

		// A refusal that is not final is tried again: the refund has not ended, so nothing is recorded yet.
		@Test
		void aRefundThatWillBeTriedAgainRecordsNothingYet() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-again");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getReversalFinalResponseCodes()).thenReturn(List.of("025"));
			when(bankersRealmClient.postTransaction(any())).thenReturn(
					zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("096").build());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(refundRecords()).isEmpty();
		}

		@Test
		void aRowWhoseClaimWasLostRecordsNothing() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).attempts(0).transaction(tx).build();
			saf.setId("saf-elsewhere");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-elsewhere", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(0);

			processor.processPendingReversals();

			verifyNoInteractions(auditEventPublisher);
		}

		// P1-3: on a multi-node cluster a SAF already claimed by another worker (claim returns 0) must not
		// be reversed again — the row is skipped entirely: no upstream post, no attempt increment, no write.
		@Test
		void skipsReversalWhenClaimIsLost() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).attempts(0).transaction(tx).build();
			saf.setId("saf-lost");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-lost", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(0);   // another node already owns it

			processor.processPendingReversals();

			verify(bankersRealmClient, never()).postTransaction(any());
			verify(safTransactionService, never()).put(any());
			assertThat(saf.getAttempts()).isZero();
		}

		// P1-3: the claim winner posts the reversal exactly once and writes the row durably via put()
		// (not the lossy updateAsync), so a claimed row can't strand in PROCESSING.
		@Test
		void postsReversalOnceWhenClaimWon() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).attempts(0).transaction(tx).build();
			saf.setId("saf-won");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-won", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);
			when(bankersRealmClient.postTransaction(any()))
					.thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("000").build());

			processor.processPendingReversals();

			verify(bankersRealmClient, times(1)).postTransaction(any());
			verify(safTransactionService, times(1)).put(saf);
			// The original transaction is never re-saved from here: the copy on the SAF is a snapshot from
			// whenever the SAF page was loaded. Only the fact that its debit came back is written, by id.
			verify(transactionService, never()).updateTransactionAsync(any(), any());
			verify(transactionService).markDebitReversed(tx.getId());
		}

		// ---- a wallet-to-bank's wallet debit, given back by the wallet platform ----

		private SafTransaction walletDebitReversal(String id) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.WALLET_TO_BANK);
			tx.setStatus(TranStatus.COMPLETED);
			tx.setResponseCode("014");
			tx.setReference("OB-W2B-1");
			tx.setSourceAccount("2001000002");
			tx.setDebitResponseCode("000");
			tx.setDebitReference("VG-DEBIT-1");
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).attempts(0).transaction(tx).build();
			saf.setId(id);
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal(id, TranStatus.PENDING, TranStatus.PROCESSING)).thenReturn(1);
			return saf;
		}

		@Test
		void aWalletToBankReversalAsksTheWalletPlatformForTheWithdrawalBackAndNeverTheBank() {
			SafTransaction saf = walletDebitReversal("saf-wallet");
			Transaction tx = saf.getTransaction();
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			when(serviceConfig.getWalletToBankParticipantId()).thenReturn("participant-w2b");
			when(walletClient.postTransaction(any())).thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder()
					.responseCode("000").responseDescription("Approved").upstreamReference("VG-REV-1").build());

			processor.processPendingReversals();

			var sent = ArgumentCaptor.forClass(zw.co.innbucks.core.dto.TransactionDto.class);
			verify(walletClient, times(1)).postTransaction(sent.capture());
			var reversal = sent.getValue();
			// The withdrawal leg as it was sent, marked REVERSAL, and named by both references.
			assertThat(reversal.getMessageType()).isEqualTo(zw.co.innbucks.core.dto.enums.MessageType.REVERSAL);
			assertThat(reversal.getTransactionType()).isEqualTo(zw.co.innbucks.core.dto.enums.TransactionTypeDto.WITHDRAWAL);
			assertThat(reversal.getExtendedType()).isEqualTo(zw.co.innbucks.core.dto.enums.ExtendedTypeDto.WALLET_TO_BANK);
			assertThat(reversal.getSourceAccount()).isEqualTo("2001000002");
			assertThat(reversal.getParticipantId()).isEqualTo("participant-w2b");
			assertThat(reversal.getReference()).isEqualTo("rev-OB-W2B-1");
			assertThat(reversal.getOriginalReference()).isEqualTo("OB-W2B-1");
			assertThat(reversal.getOriginalUpstreamReference()).isEqualTo("VG-DEBIT-1");
			assertThat(reversal.getAmount()).isEqualByComparingTo("10000");   // minor units, as every leg is sent
			verifyNoInteractions(bankersRealmClient);
			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getUpstreamReference()).isEqualTo("VG-REV-1");
			verify(transactionService).markDebitReversed(tx.getId());
			verify(safTransactionService).put(saf);
		}

		// The kill switch stops SENDS, not only new rows: one queued before it was turned off is handed to
		// back office, visibly, instead of waiting where nobody looks.
		@Test
		void aWalletToBankReversalIsAbortedAndNothingIsSentWhileSwitchedOff() {
			SafTransaction saf = walletDebitReversal("saf-off");

			processor.processPendingReversals();

			verifyNoInteractions(walletClient, bankersRealmClient);
			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Wallet debit reversals are switched off");
			verify(transactionService, never()).markDebitReversed(any());
			verify(safTransactionService).put(saf);
		}

		@Test
		void aWalletReversalTheWalletPlatformRefusesIsTriedAgainAndMarksNothing() {
			SafTransaction saf = walletDebitReversal("saf-refused-wallet");
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			when(walletClient.postTransaction(any())).thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder()
					.responseCode("096").responseDescription("System error").build());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getAttempts()).isEqualTo(1);
			verify(transactionService, never()).markDebitReversed(any());
		}
		// The flag used to be set on the SAF's copy of the transaction and never saved, so a payment whose
		// debit had been given back still read as not reversed. It is only true when the bank said yes.
		@Test
		void aRefusedReversalDoesNotMarkTheDebitAsGivenBack() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).attempts(0).transaction(tx).build();
			saf.setId("saf-refused");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-refused", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);
			when(bankersRealmClient.postTransaction(any()))
					.thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("096").build());

			processor.processPendingReversals();

			verify(transactionService, never()).markDebitReversed(any());
			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);   // tried again next cycle
			verify(safTransactionService).put(saf);
		}

		// The bank has given the money back, so the reversal is complete even if the note about it on the
		// transaction cannot be written — a failure there must not leave the reversal looking unfinished.
		@Test
		void aFailureToMarkTheTransactionDoesNotUndoACompletedReversal() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).attempts(0).transaction(tx).build();
			saf.setId("saf-unmarked");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-unmarked", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);
			when(bankersRealmClient.postTransaction(any())).thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder()
					.responseCode("000").responseDescription("Approved").build());
			org.mockito.Mockito.doThrow(new IllegalStateException("database away"))
					.when(transactionService).markDebitReversed(tx.getId());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getResponseDescription()).isEqualTo("Approved");
			verify(safTransactionService).put(saf);
		}

		// A held line's wallet leg may have executed: its refund must not go out. The claim is handed back
		// (PENDING) without spending an attempt, so the reversal still runs if the line later proves failed.
		@Test
		void neverPostsAReversalForAHeldLineAndHandsTheClaimBack() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			SafTransaction saf = SafTransaction.builder()
					.type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING).attempts(0).transaction(tx).build();
			saf.setId("saf-held");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-held", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);

			processor.processPendingReversals();

			verify(bankersRealmClient, never()).postTransaction(any());
			verify(safTransactionService).put(saf);
			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getAttempts()).isZero();
			assertThat(saf.getLastAttempt()).isNull();
		}

		// ---- one batch entry's money handed back (BulkEntryRefund) ----
		// A payout of that entry's amount from the bank's bulk disbursement pool to the account the batch was
		// debited from. Never a reversal of the batch's debit: that returns the entries that WERE paid as well.

		private Batch basket() {
			Batch batch = TestFixtures.batch();          // BULK, ZWG, debited from bank account 1000000001
			batch.setId("batch-1");
			batch.setType(BatchType.INTERNAL_TRANSFER);
			batch.setDebitReference("BULK-DEBIT-REF");
			return batch;
		}

		private Transaction unpaidEntry() {
			Transaction entry = TestFixtures.transferTransaction();   // INTERNAL, ZWG 100, from 1000000001
			entry.setDebitMode(DebitMode.BULK);
			entry.setBatchId("batch-1");
			entry.setDebitReference("BULK-DEBIT-REF");
			entry.setStatus(TranStatus.COMPLETED);
			entry.setResponseCode("051");
			return entry;
		}

		private SafTransaction refundDueFor(Transaction entry) {
			SafTransaction saf = SafTransaction.builder().type(SafType.BULK_DEBIT_REVERSAL)
					.status(TranStatus.PENDING).attempts(0).transaction(entry).build();
			saf.setId("saf-entry");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-entry", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);
			return saf;
		}

		@Mock private CPSubsystem cpSubsystem;
		@Mock private FencedLock dispatchLock;

		/** Refunds are switched on, and no dispatch run is paying out of the pool: its lock is free to take. */
		private void entriesMayBeRefunded() {
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			org.mockito.Mockito.lenient().when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
			org.mockito.Mockito.lenient().when(cpSubsystem.getLock(TransactionProcessor.DISPATCH_LOCK))
					.thenReturn(dispatchLock);
			org.mockito.Mockito.lenient().when(dispatchLock.tryLock()).thenReturn(true);
		}

		/** What the entry's own record says NOW — read again before anything is sent, whatever the row's copy says. */
		private void onRecord(Transaction queuedFor, Transaction asItIsNow) {
			when(transactionService.get(queuedFor.getId())).thenReturn(Optional.of(asItIsNow));
		}

		private void onRecord(Transaction entry) {
			onRecord(entry, entry);
		}

		/** The same entry as its record reads a moment later. */
		private Transaction laterRecordOf(Transaction entry) {
			Transaction now = unpaidEntry();
			now.setId(entry.getId());
			return now;
		}

		@Test
		void anUnpaidBatchEntryIsPaidBackOutOfThePoolToTheBatchesAccount() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder()
					.responseCode("000").responseDescription("Approved").upstreamReference("BR-REFUND-1").build());

			processor.processPendingReversals();

			var sent = ArgumentCaptor.forClass(zw.co.innbucks.core.dto.TransactionDto.class);
			verify(bankersRealmClient, times(1)).postTransaction(sent.capture());
			assertThat(sent.getValue().getMessageType()).isEqualTo(zw.co.innbucks.core.dto.enums.MessageType.REQUEST);
			assertThat(sent.getValue().getExtendedType())
					.isEqualTo(zw.co.innbucks.core.dto.enums.ExtendedTypeDto.BULK_DISBURSEMENT);
			assertThat(sent.getValue().getReference()).isEqualTo("BULK-DEBIT-REF");
			assertThat(sent.getValue().getDestinationAccount()).isEqualTo("1000000001");
			assertThat(sent.getValue().getAmount())
					.isEqualTo(zw.co.innbucks.core.util.TransactionUtil.getAmountInMinorCurrency(entry.getAmount()));
			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getResponseCode()).isEqualTo("000");
			assertThat(saf.getUpstreamReference()).isEqualTo("BR-REFUND-1");
			verify(transactionService).markDebitReversed(entry.getId());
			verify(safTransactionService).put(saf);
		}

		@Test
		void aBatchEntrysRefundIsRecordedWhenItIsMadeAndWhenItIsNot() {
			Transaction entry = unpaidEntry();
			refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder()
					.responseCode("051").responseDescription("Insufficient funds in the pool").build());

			processor.processPendingReversals();

			var records = refundRecords();
			assertThat(records).hasSize(1);
			assertThat(records.get(0).getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_FAILED);
			assertThat(records.get(0).getResourceId()).isEqualTo(entry.getId());
			assertThat(records.get(0).getFailureReason()).contains("051").contains("NOT sent again");
			assertThat(records.get(0).getDetails()).containsEntry("refund", "batch entry refund from the bulk pool");
		}

		// Off — as it ships — nothing is sent, and the row ends exactly as it always has.
		@Test
		void whileEntriesMayNotBeRefundedTheRowIsAbortedAsItAlwaysWas() {
			SafTransaction saf = refundDueFor(unpaidEntry());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Bulk debit reversals are disabled");
			verify(bankersRealmClient, never()).postTransaction(any());
			verifyNoInteractions(batchService);
			verify(transactionService, never()).get(any());
		}

		// An RTGS or ZIPIT basket's money is in another suspense. A payout from the bulk disbursement pool would
		// be paid out of other batches' money.
		@Test
		void anEntryOfAnRtgsBatchIsStillBackOffices() {
			Transaction entry = unpaidEntry();
			entry.setExtendedType(ExtendedType.RTGS);
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Bulk debit reversals are disabled");
			verify(bankersRealmClient, never()).postTransaction(any());
		}

		// The refund is refused, not guessed at, whenever the record does not vouch for it. The two that would
		// pay twice: an entry that reads PAID, and one already handed back.
		@Test
		void anEntryThatReadsPaidIsNeverRefunded() {
			Transaction entry = unpaidEntry();               // the copy loaded with the row: unpaid
			Transaction now = laterRecordOf(entry);
			now.setResponseCode("000");                      // its record, read again: paid
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry, now);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription())
					.isEqualTo("Not refunded automatically: it is not on record as finished and unpaid");
			verify(bankersRealmClient, never()).postTransaction(any());
			verify(transactionService, never()).markDebitReversed(any());
		}

		@Test
		void anEntryAlreadyHandedBackIsNeverRefundedAgain() {
			Transaction entry = unpaidEntry();               // the copy loaded with the row: not handed back
			Transaction now = laterRecordOf(entry);
			now.setDebitReversed(true);                      // its record, read again: handed back since
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry, now);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).contains("already been handed back");
			verify(bankersRealmClient, never()).postTransaction(any());
		}

		@Test
		void anEntryWhoseBatchCannotBeFoundOrIsNotItsOwnIsLeftToBackOffice() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.empty());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Not refunded automatically: its batch could not be found");
			verify(bankersRealmClient, never()).postTransaction(any());
		}

		// Payouts of a batch share its reference, so the bank cannot tell a repeat from a new one. Anything
		// short of a clear "done" therefore ENDS the refund: it is never sent a second time.
		@Test
		void aRefundTheBankRefusesIsNotSentAgain() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenReturn(zw.co.innbucks.core.dto.TransactionDto.builder()
					.responseCode("096").responseDescription("Outcome unknown").build());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).as("not PENDING: PENDING is sent again next cycle").isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseCode()).isEqualTo("096");
			assertThat(saf.getResponseDescription()).contains("096").contains("NOT sent again");
			verify(transactionService, never()).markDebitReversed(any());
			verify(safTransactionService).put(saf);
		}

		@Test
		void aRefundThatGetsNoAnswerIsNotSentAgain() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).contains("not answered").contains("NOT sent again");
			verify(transactionService, never()).markDebitReversed(any());
		}

		@Test
		void aRefundAnsweredWithNothingIsNotSentAgain() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenReturn(null);

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			verify(transactionService, never()).markDebitReversed(any());
		}

		// The one failure that is tried again: the request provably never left, so nothing can have been paid.
		@Test
		void aRefundThatNeverLeftIsTriedAgain() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenThrow(new RuntimeException("refused",
					new java.net.ConnectException("Connection refused")));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getAttempts()).isEqualTo(1);
			verify(safTransactionService).put(saf);
			verify(transactionService, never()).markDebitReversed(any());
		}

		// A refund is queued a beat BEFORE its entry's own outcome is saved. Read in between, the entry still says
		// PROCESSING: that is "not yet", so the row waits for the next run — it is not written off.
		@Test
		void aRefundReadBeforeItsEntrysOutcomeIsSavedWaitsForIt() {
			Transaction entry = unpaidEntry();
			Transaction now = laterRecordOf(entry);
			now.setStatus(TranStatus.PROCESSING);
			now.setResponseCode(null);
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry, now);

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getAttempts()).as("a wait spends a try, so it cannot wait for ever").isEqualTo(1);
			verify(bankersRealmClient, never()).postTransaction(any());
			verifyNoInteractions(batchService);
			verify(safTransactionService).put(saf);
		}

		@Test
		void aRefundWhoseEntryNeverSettlesEndsForBackOfficeOnItsLastTry() {
			Transaction entry = unpaidEntry();
			Transaction now = laterRecordOf(entry);
			now.setStatus(TranStatus.PROCESSING);
			now.setResponseCode(null);
			SafTransaction saf = refundDueFor(entry);
			saf.setAttempts(2);                              // of 3: this run is the last
			entriesMayBeRefunded();
			onRecord(entry, now);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription())
					.isEqualTo("Not refunded automatically: it is not on record as finished and unpaid");
			verify(bankersRealmClient, never()).postTransaction(any());
		}

		@Test
		void anEntryThatCannotBeReadIsLeftToBackOffice() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			when(transactionService.get(entry.getId())).thenReturn(Optional.empty());

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Not refunded automatically: the entry could not be read");
			verify(bankersRealmClient, never()).postTransaction(any());
		}

		// Nothing in the database stops a second refund row for one entry, and nothing at the bank would tell its
		// payout from the first. So an entry with two rows is refunded by NEITHER — whichever is read first.
		@Test
		void anEntryWithTwoRefundsOnFileIsRefundedByNeither() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(safTransactionService.countFor(entry.getId(), SafType.BULK_DEBIT_REVERSAL)).thenReturn(2L);

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).contains("more than one refund on file");
			verify(bankersRealmClient, never()).postTransaction(any());
			verifyNoInteractions(batchService);
			verify(transactionService, never()).markDebitReversed(any());
		}

		// The row is marked as sent BEFORE the request goes. So when something nobody foresaw happens during the
		// call — not an exception the code handles, an Error — the job's own save still writes "do not send again",
		// never the PENDING the row was loaded with (which is sent again 70 seconds later).
		@Test
		void aFailureNobodyForesawStillLeavesTheRowMarkedAsSent() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenThrow(new StackOverflowError("simulated"));

			org.assertj.core.api.Assertions.assertThatThrownBy(() -> processor.processPendingReversals())
					.isInstanceOf(StackOverflowError.class);

			assertThat(saf.getStatus()).as("not PENDING").isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo(TransactionProcessor.BULK_ENTRY_REFUND_OUTCOME_NOT_RECORDED);
			verify(safTransactionService).put(saf);
			verify(transactionService, never()).markDebitReversed(any());
			// ... and the payment's audit trail says the same: the refund may be with the bank, check before refunding
			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_FAILED);
			assertThat(refundRecords().get(0).getFailureReason())
					.isEqualTo(TransactionProcessor.BULK_ENTRY_REFUND_OUTCOME_NOT_RECORDED);
		}

		// The same when what nobody foresaw is an exception, AFTER the bank has answered: the job's catch-all used
		// to replace the row's words with "Error processing request", and with them the one sentence that stops
		// the entry being refunded a second time by hand.
		@Test
		void anErrorAfterTheRequestHasGoneDoesNotEraseThatItMayHaveBeenSent() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			var unreadable = org.mockito.Mockito.mock(zw.co.innbucks.core.dto.TransactionDto.class);
			when(unreadable.getResponseCode()).thenThrow(new IllegalStateException("simulated"));
			when(bankersRealmClient.postTransaction(any())).thenReturn(unreadable);

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo(TransactionProcessor.BULK_ENTRY_REFUND_OUTCOME_NOT_RECORDED);
			verify(safTransactionService).put(saf);
			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getFailureReason()).contains("check the bank's records before refunding by hand");
		}

		// The same for a row the run has already ENDED: the bank did not answer the refund, the row says so, and
		// then letting go of the dispatch lock fails. What the row says must still be what happened.
		@Test
		void anErrorAfterTheRowWasEndedDoesNotEraseWhatItSays() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));
			org.mockito.Mockito.doThrow(new IllegalStateException("simulated")).when(dispatchLock).unlock();

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).startsWith("The refund was sent to the bank and not answered");
			assertThat(refundRecords()).hasSize(1);
			assertThat(refundRecords().get(0).getFailureReason())
					.isEqualTo(saf.getResponseDescription());
		}

		// Any other row the catch-all meets says what it always did, and is tried again.
		@Test
		void anErrorBeforeAnythingWasSentStillReadsAsAnError() {
			Transaction declined = TestFixtures.transferTransaction();
			declined.setExtendedType(ExtendedType.BANK_TO_WALLET);
			declined.setStatus(TranStatus.COMPLETED);
			declined.setResponseCode("006");
			SafTransaction saf = reversalDueFor(declined, "saf-error");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(bankersRealmClient.postTransaction(any())).thenThrow(new IllegalStateException("simulated"));

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getResponseDescription()).isEqualTo("Error processing request");
			assertThat(refundRecords()).isEmpty();
		}

		// A refund the bank does not answer is ended for back office, never retried. So once the bank fails to
		// answer one, no more are sent in that run: a bank that has stopped answering must not turn every queued
		// refund into a manual one. The rest are left untouched — not claimed, no try spent — for the next run.
		private SafTransaction[] twoRefundsDue() {
			Transaction first = unpaidEntry();
			Transaction second = unpaidEntry();
			SafTransaction one = SafTransaction.builder().type(SafType.BULK_DEBIT_REVERSAL)
					.status(TranStatus.PENDING).attempts(0).transaction(first).build();
			one.setId("saf-1");
			SafTransaction two = SafTransaction.builder().type(SafType.BULK_DEBIT_REVERSAL)
					.status(TranStatus.PENDING).attempts(0).transaction(second).build();
			two.setId("saf-2");
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(one, two));
			when(safTransactionService.claimForReversal("saf-1", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);
			entriesMayBeRefunded();
			onRecord(first);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			return new SafTransaction[]{one, two};
		}

		@Test
		void onceTheBankDoesNotAnswerARefundNoMoreAreSentInThatRun() {
			SafTransaction[] due = twoRefundsDue();
			when(bankersRealmClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			processor.processPendingReversals();

			assertThat(due[0].getStatus()).isEqualTo(TranStatus.ABORTED);
			verify(bankersRealmClient, times(1)).postTransaction(any());
			verify(safTransactionService, never()).claimForReversal(eq("saf-2"), any(), any());
			verify(safTransactionService, never()).put(due[1]);
			assertThat(due[1].getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(due[1].getAttempts()).isZero();
		}

		@Test
		void onceARefundCannotReachTheBankNoMoreAreTriedInThatRun() {
			SafTransaction[] due = twoRefundsDue();
			when(bankersRealmClient.postTransaction(any())).thenThrow(new RuntimeException("refused",
					new java.net.ConnectException("Connection refused")));

			processor.processPendingReversals();

			assertThat(due[0].getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(due[0].getAttempts()).isEqualTo(1);
			verify(bankersRealmClient, times(1)).postTransaction(any());
			verify(safTransactionService, never()).claimForReversal(eq("saf-2"), any(), any());
			assertThat(due[1].getAttempts()).isZero();
		}

		// A refund is a posting on the pool's row at the bank, like every payout, and two postings there at once
		// deadlock the bank, which fails one of them. So a refund goes out under the dispatch run's own lock.
		@Test
		void theRefundIsSentUnderTheDispatchRunsLockWhichIsAlwaysGivenBack() {
			Transaction entry = unpaidEntry();
			refundDueFor(entry);
			entriesMayBeRefunded();
			onRecord(entry);
			when(batchService.get("batch-1")).thenReturn(Optional.of(basket()));
			when(bankersRealmClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			processor.processPendingReversals();

			InOrder order = inOrder(dispatchLock, bankersRealmClient);
			order.verify(dispatchLock).tryLock();
			order.verify(bankersRealmClient).postTransaction(any());
			order.verify(dispatchLock).unlock();
		}

		// While a dispatch run holds that lock — here or on another node — nothing is sent. That can last as long
		// as a payroll takes, so the wait costs no try: the row goes back exactly as it was, and the next one is
		// not even claimed.
		@Test
		void whileADispatchRunIsPayingOutOfThePoolARefundWaitsWithoutSpendingATry() {
			SafTransaction[] due = twoRefundsDue();
			when(dispatchLock.tryLock()).thenReturn(false);

			processor.processPendingReversals();

			assertThat(due[0].getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(due[0].getAttempts()).as("no try spent").isZero();
			verify(safTransactionService).put(due[0]);
			verify(bankersRealmClient, never()).postTransaction(any());
			verify(dispatchLock, never()).unlock();
			verify(safTransactionService, never()).claimForReversal(eq("saf-2"), any(), any());
		}

		// A bank that answers — whatever it answers — does not stop the run: the next refund is sent.
		@Test
		void aRefundTheBankRefusesDoesNotStopTheNextOne() {
			SafTransaction[] due = twoRefundsDue();
			onRecord(due[1].getTransaction());
			when(safTransactionService.claimForReversal("saf-2", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);
			when(bankersRealmClient.postTransaction(any())).thenReturn(
					zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("051").build(),
					zw.co.innbucks.core.dto.TransactionDto.builder().responseCode("000").build());

			processor.processPendingReversals();

			assertThat(due[0].getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(due[1].getStatus()).isEqualTo(TranStatus.COMPLETED);
			verify(bankersRealmClient, times(2)).postTransaction(any());
		}

		// Only a refund that never once reached the bank can use up its tries. Nothing was sent, so it ends like
		// any reversal that ran out — and says so for back office.
		@Test
		void aRefundThatCouldNeverBeSentEndsWhenItsTriesRunOut() {
			Transaction entry = unpaidEntry();
			SafTransaction saf = refundDueFor(entry);
			saf.setAttempts(3);                              // of 3: none left

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getResponseDescription()).isEqualTo("Reversal aborted, max attempt limit of 3 reached");
			verify(bankersRealmClient, never()).postTransaction(any());
			verify(safTransactionService).put(saf);
		}

		// An entry the bank never answered is held, and may yet prove paid. Its refund — should a row for one
		// ever exist — waits, without spending an attempt.
		@Test
		void anEntryStillAwaitingItsOutcomeIsNotRefunded() {
			Transaction entry = unpaidEntry();
			entry.setStatus(TranStatus.PROCESSING);
			entry.setResponseCode("009");
			entry.setProcessed(java.time.LocalDateTime.now());
			SafTransaction saf = SafTransaction.builder().type(SafType.BULK_DEBIT_REVERSAL)
					.status(TranStatus.PENDING).attempts(0).transaction(entry).build();
			saf.setId("saf-entry");
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(safTransactionService.getTransactions(eq(TranStatus.PENDING), anyInt())).thenReturn(List.of(saf));
			when(safTransactionService.claimForReversal("saf-entry", TranStatus.PENDING, TranStatus.PROCESSING))
					.thenReturn(1);

			processor.processPendingReversals();

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getAttempts()).isZero();
			verify(bankersRealmClient, never()).postTransaction(any());
		}
	}

	@Nested
	@DisplayName("reconcileHeldWalletTransactions() — the held wallet-line enquiry")
	class HeldWalletEnquiry {

		private Transaction held(int attempts) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			tx.setUpstreamReference("consent-1");
			tx.setReconciliationAttempts(attempts);
			return tx;
		}

		private void enabled() {
			when(serviceConfig.isWalletOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getWalletOutcomeEnquiryIntervalSeconds()).thenReturn(60);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
		}

		// Ships dark: the wallet platform's side of the enquiry is not released yet.
		@Test
		void offDoesNothingAtAll() {
			processor.reconcileHeldWalletTransactions();

			verifyNoInteractions(transactionService, hazelcastInstance);
		}

		@Test
		void claimsEachLineThenEnquiresIt() {
			enabled();
			Transaction tx = held(0);
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);
			when(transactionService.getHeldWalletTransactions(any(), eq(50))).thenReturn(List.of(tx));
			when(transactionService.claimHeldWalletEnquiry(eq(tx.getId()), any(), any())).thenReturn(1);
			when(transactionService.reconcileHeldWalletTransaction(tx)).thenReturn(Optional.empty());

			processor.reconcileHeldWalletTransactions();

			InOrder order = inOrder(transactionService);
			order.verify(transactionService).claimHeldWalletEnquiry(eq(tx.getId()), any(), any());
			order.verify(transactionService).reconcileHeldWalletTransaction(tx);
			verifyNoInteractions(hazelcastInstance);                 // a per-row claim, never a cluster lock
		}

		// The claim and the candidate query use ONE cutoff, `interval` before the claim's own stamp: a second
		// node in the same cycle then misses the row the first one stamped.
		@Test
		void theClaimIsGatedOnTheSameCutoffTheCandidatesWereReadWith() {
			enabled();
			Transaction tx = held(0);
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);
			when(transactionService.getHeldWalletTransactions(any(), eq(50))).thenReturn(List.of(tx));
			when(transactionService.claimHeldWalletEnquiry(any(), any(), any())).thenReturn(1);
			when(transactionService.reconcileHeldWalletTransaction(tx)).thenReturn(Optional.empty());

			processor.reconcileHeldWalletTransactions();

			var readCutoff = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var claimCutoff = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var claimNow = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			verify(transactionService).getHeldWalletTransactions(readCutoff.capture(), eq(50));
			verify(transactionService).claimHeldWalletEnquiry(eq(tx.getId()), claimCutoff.capture(), claimNow.capture());
			assertThat(claimCutoff.getValue()).isEqualTo(readCutoff.getValue());
			assertThat(claimNow.getValue()).isEqualTo(readCutoff.getValue().plusSeconds(60));
		}

		@Test
		void aLostClaimIsNeverEnquired() {
			enabled();
			Transaction tx = held(0);
			when(transactionService.getHeldWalletTransactions(any(), eq(50))).thenReturn(List.of(tx));
			when(transactionService.claimHeldWalletEnquiry(eq(tx.getId()), any(), any())).thenReturn(0);

			processor.reconcileHeldWalletTransactions();

			verify(transactionService, never()).reconcileHeldWalletTransaction(any());
		}

		// One line's failure never ends the cycle for the rest.
		@Test
		void aFailingLineDoesNotStopTheNext() {
			enabled();
			Transaction first = held(0);
			Transaction second = held(0);
			second.setId("second");
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);
			when(transactionService.getHeldWalletTransactions(any(), eq(50))).thenReturn(List.of(first, second));
			when(transactionService.claimHeldWalletEnquiry(any(), any(), any())).thenReturn(1);
			when(transactionService.reconcileHeldWalletTransaction(first)).thenThrow(new RuntimeException("boom"));
			when(transactionService.reconcileHeldWalletTransaction(second)).thenReturn(Optional.empty());

			processor.reconcileHeldWalletTransactions();

			verify(transactionService).reconcileHeldWalletTransaction(second);
		}

		@Test
		void theLastAllowedEnquiryStillRuns() {
			enabled();
			Transaction tx = held(44);
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);
			when(transactionService.getHeldWalletTransactions(any(), eq(50))).thenReturn(List.of(tx));
			when(transactionService.claimHeldWalletEnquiry(eq(tx.getId()), any(), any())).thenReturn(1);
			when(transactionService.reconcileHeldWalletTransaction(tx)).thenReturn(Optional.empty());

			processor.reconcileHeldWalletTransactions();

			verify(transactionService).reconcileHeldWalletTransaction(tx);
		}
	}

	@Nested
	@DisplayName("reconcileHeldUtilityPayments() — the held utility-payment enquiry")
	class HeldUtilityEnquiry {

		private static final int MAX = 432;

		private ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs;

		@org.junit.jupiter.api.BeforeEach
		void captureLogs() {
			logs = new ch.qos.logback.core.read.ListAppender<>();
			logs.start();
			((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(TransactionProcessor.class)).addAppender(logs);
		}

		@org.junit.jupiter.api.AfterEach
		void releaseLogs() {
			((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(TransactionProcessor.class)).detachAppender(logs);
		}

		private long capAlerts() {
			return logs.list.stream()
					.filter(event -> event.getLevel() == ch.qos.logback.classic.Level.ERROR
							&& event.getFormattedMessage().contains("back office must settle it"))
					.count();
		}

		private Transaction held(int attempts) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setType(zw.co.innbucks.online.banking.domain.enums.TranType.UTILITY);
			tx.setExtendedType(ExtendedType.PAYMENT);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			tx.setReconciliationAttempts(attempts);
			return tx;
		}

		private void enabled() {
			when(serviceConfig.isUtilityOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getUtilityOutcomeEnquiryGraceMinutes()).thenReturn(10);
			when(serviceConfig.getUtilityOutcomeEnquiryIntervalMinutes()).thenReturn(5);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
		}

		private void oneCandidate(Transaction tx) {
			when(transactionService.getHeldUtilityPayments(any(), any(), eq(50))).thenReturn(List.of(tx));
			when(transactionService.claimHeldUtilityEnquiry(eq(tx.getId()), any(), any(), any())).thenReturn(1);
		}

		@Test
		void offDoesNothingAtAll() {
			processor.reconcileHeldUtilityPayments();

			verifyNoInteractions(transactionService, hazelcastInstance);
		}

		// One grace cutoff and one interval cutoff, read once: the claim repeats both, so a second node in the same
		// cycle misses the row the first one stamped.
		@Test
		void claimsEachPaymentOnTheCutoffsItWasReadWithThenEnquiresIt() {
			enabled();
			Transaction tx = held(0);
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);
			oneCandidate(tx);
			when(transactionService.reconcileHeldUtilityPayment(tx)).thenReturn(Optional.empty());

			processor.reconcileHeldUtilityPayments();

			var readHeld = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var readUpdated = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var claimHeld = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var claimUpdated = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var claimNow = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			InOrder order = inOrder(transactionService);
			order.verify(transactionService).getHeldUtilityPayments(readHeld.capture(), readUpdated.capture(), eq(50));
			order.verify(transactionService).claimHeldUtilityEnquiry(eq(tx.getId()), claimHeld.capture(),
					claimUpdated.capture(), claimNow.capture());
			order.verify(transactionService).reconcileHeldUtilityPayment(tx);
			assertThat(claimHeld.getValue()).isEqualTo(readHeld.getValue());
			assertThat(claimUpdated.getValue()).isEqualTo(readUpdated.getValue());
			assertThat(claimNow.getValue()).isEqualTo(readHeld.getValue().plusMinutes(10))
					.isEqualTo(readUpdated.getValue().plusMinutes(5));
			assertThat(capAlerts()).isZero();
			verifyNoInteractions(hazelcastInstance);                 // a per-row claim, never a cluster lock
		}

		@Test
		void aLostClaimIsNeverEnquired() {
			enabled();
			Transaction tx = held(0);
			when(transactionService.getHeldUtilityPayments(any(), any(), eq(50))).thenReturn(List.of(tx));
			when(transactionService.claimHeldUtilityEnquiry(eq(tx.getId()), any(), any(), any())).thenReturn(0);

			processor.reconcileHeldUtilityPayments();

			verify(transactionService, never()).reconcileHeldUtilityPayment(any());
		}

		@Test
		void aFailingPaymentDoesNotStopTheNext() {
			enabled();
			Transaction first = held(0);
			Transaction second = held(0);
			second.setId("second");
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);
			when(transactionService.getHeldUtilityPayments(any(), any(), eq(50))).thenReturn(List.of(first, second));
			when(transactionService.claimHeldUtilityEnquiry(any(), any(), any(), any())).thenReturn(1);
			when(transactionService.reconcileHeldUtilityPayment(first)).thenThrow(new RuntimeException("boom"));
			when(transactionService.reconcileHeldUtilityPayment(second)).thenReturn(Optional.empty());

			processor.reconcileHeldUtilityPayments();

			verify(transactionService).reconcileHeldUtilityPayment(second);
		}

		@Test
		void theLastEnquiryWithoutAnAnswerAlertsBackOfficeOnce() {
			enabled();
			Transaction tx = held(MAX - 1);
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);
			oneCandidate(tx);
			when(transactionService.reconcileHeldUtilityPayment(tx)).thenReturn(Optional.empty());

			processor.reconcileHeldUtilityPayments();

			assertThat(capAlerts()).isEqualTo(1);
		}

		@Test
		void aSettledLastEnquiryRaisesNoAlert() {
			enabled();
			Transaction tx = held(MAX - 1);
			oneCandidate(tx);
			when(transactionService.reconcileHeldUtilityPayment(tx)).thenReturn(Optional.of(tx));

			processor.reconcileHeldUtilityPayments();

			assertThat(capAlerts()).isZero();
		}

		// A first "outcome unknown" raises the count to MAX - 1 after the candidate was read: silent now; the next
		// cycle reads it at MAX - 1, its claim reaches the cap and a second unknown answer alerts.
		@Test
		void twoUnknownAnswersReachTheCapAndAlertOnlyOnTheSecond() {
			enabled();
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);
			Transaction first = held(3);
			oneCandidate(first);
			when(transactionService.reconcileHeldUtilityPayment(first)).thenReturn(Optional.empty());

			processor.reconcileHeldUtilityPayments();
			assertThat(capAlerts()).isZero();

			Transaction raised = held(MAX - 1);
			raised.setId(first.getId());
			oneCandidate(raised);
			when(transactionService.reconcileHeldUtilityPayment(raised)).thenReturn(Optional.empty());

			processor.reconcileHeldUtilityPayments();
			assertThat(capAlerts()).isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("processBatchReporter()")
	class BatchReporter {

		@Test
		void queriesAuthApprovedPendingVerificationAndBulkDebitApproved() {
			when(batchService.geBatchesByStatuses(any())).thenReturn(Collections.emptyList());

			processor.processBatchReporter();

			verify(batchService).geBatchesByStatuses(Arrays.asList(
					TranStatus.AUTH_APPROVED, TranStatus.PENDING_VERIFICATION,
					TranStatus.BULK_DEBIT_APPROVED));
		}

		@Test
		@DisplayName("a batch that finishes is recorded — the trail used to go quiet exactly where the money moved")
		void recordsTheBatchOutcomeWhenItCompletes() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.AUTH_APPROVED);
			when(batchService.geBatchesByStatuses(any())).thenReturn(List.of(batch));

			// Every child accounted for → the reporter closes the batch as COMPLETED.
			var summary = emptySummary();
			summary.setTotalEntries(2L);
			summary.setSuccessfulEntries(2L);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(summary);

			processor.processBatchReporter();

			var event = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(event.capture());

			assertThat(event.getValue().getAction()).isEqualTo(AuditAction.BATCH_PROCESSED);
			assertThat(event.getValue().getResult()).isEqualTo(AuditResult.SUCCESS);
			assertThat(event.getValue().getResourceId()).isEqualTo(batch.getId());
			// The poller has no logged-in user, so the client has to be set explicitly or the record
			// belongs to nobody and never appears under the client it concerns.
			assertThat(event.getValue().getParticipantId()).isEqualTo(batch.getClientId());
		}

		@Test
		@DisplayName("a batch still in flight records NOTHING — the reporter re-parks it, and a record per pass is noise")
		void recordsNothingWhileTheBatchIsStillRunning() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.AUTH_APPROVED);
			when(batchService.geBatchesByStatuses(any())).thenReturn(List.of(batch));

			// One of two children still unaccounted for, so the reporter leaves the batch where it is.
			// (An EMPTY summary is not "in flight" — 0 + 0 == 0 closes the batch as COMPLETED.)
			var summary = emptySummary();
			summary.setTotalEntries(2L);
			summary.setSuccessfulEntries(1L);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(summary);

			processor.processBatchReporter();

			verifyNoInteractions(auditEventPublisher);
		}

		@Test
		void selfHealsOrphanedChildrenForAuthApprovedBatch() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.AUTH_APPROVED);
			when(batchService.geBatchesByStatuses(any())).thenReturn(List.of(batch));
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(emptySummary());

			processor.processBatchReporter();

			verify(transactionService).syncBatchApproval(batch);
			// ...and settles any child whose dispatch finished but whose terminal write was lost, or
			// the batch can never reach successful + failed == total.
			verify(transactionService).settleAnsweredProcessingChildren(batch.getId());
		}

		@Test
		void selfHealsOrphanedChildrenForBulkDebitApprovedBatch() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			when(batchService.geBatchesByStatuses(any())).thenReturn(List.of(batch));
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(emptySummary());

			processor.processBatchReporter();

			verify(transactionService).syncBatchApproval(batch);
			// ...and settles any child whose dispatch finished but whose terminal write was lost, or
			// the batch can never reach successful + failed == total.
			verify(transactionService).settleAnsweredProcessingChildren(batch.getId());
		}

		@Test
		void skipsSelfHealForPendingVerificationBatch() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.PENDING_VERIFICATION);
			when(batchService.geBatchesByStatuses(any())).thenReturn(List.of(batch));
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(emptySummary());

			processor.processBatchReporter();

			verify(transactionService, never()).syncBatchApproval(any());
			verify(transactionService, never()).settleAnsweredProcessingChildren(any());
		}

		private BatchTransactionSummary emptySummary() {
			return new BatchTransactionSummary(0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
					0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO);
		}
	}

	@Nested
	@DisplayName("processPendingBulkDebitBatches()")
	class PendingBulkDebit {

		// P1-2: the bulk debit must charge only the fundable (PENDING_BULK_DEBIT) sum, never the full
		// original total — otherwise per-entry rejected/failed children are debited but not disbursed,
		// stranding the surplus in bulk suspense (reversals disabled).
		@Test
		void debitAmountExcludesRejectedAndFailedChildren() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(List.of(batch));
			when(batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT)).thenReturn(1);   // this node won the claim

			// 10 × $100 batch with 2 entries rejected: total $1000, fundable $800.
			BigDecimal total = BigDecimal.valueOf(1000);
			BigDecimal fundable = BigDecimal.valueOf(800);
			BatchTransactionSummary summary = new BatchTransactionSummary(10L, total, 2L, BigDecimal.valueOf(200),
					0L, BigDecimal.ZERO, 8L, fundable, 0L, fundable);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(summary);
			when(transactionService.processRequest(any(), any()))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			processor.processPendingBulkDebitBatches();

			ArgumentCaptor<TransactionDto> captor = ArgumentCaptor.forClass(TransactionDto.class);
			verify(transactionService).processRequest(captor.capture(), any());
			assertThat(captor.getValue().getAmount())
					.as("debit must be the fundable $800, not the full $1000")
					.isEqualTo(TransactionUtil.getAmountInMinorCurrency(fundable))
					.isNotEqualTo(TransactionUtil.getAmountInMinorCurrency(total));
		}

		// A ZIPIT basket funds the ZimSwitch suspense GL, which bankers-realm maps from TRANSFER + ZIPIT.
		// It must NOT go through processRequest — that dispatches every ZIPIT to zimswitch-integration,
		// which would send the basket total to the switch as a transfer instead of funding the suspense
		// the children are later credited from.
		@Test
		void zipitBasketDebitsToBankersRealmNotZimswitch() {
			Batch batch = TestFixtures.batch();
			batch.setType(BatchType.ZIPIT_TRANSFER);
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(List.of(batch));
			when(batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT)).thenReturn(1);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(new BatchTransactionSummary(1L, BigDecimal.TEN, 0L, BigDecimal.ZERO,
							0L, BigDecimal.ZERO, 1L, BigDecimal.TEN, 0L, BigDecimal.TEN));
			when(transactionService.postZipitBulkDebit(any()))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			processor.processPendingBulkDebitBatches();

			ArgumentCaptor<TransactionDto> captor = ArgumentCaptor.forClass(TransactionDto.class);
			verify(transactionService).postZipitBulkDebit(captor.capture());
			verify(transactionService, never()).processRequest(any(), any());
			// bankers-realm routes the debit to the ZimSwitch suspense off this envelope, not off an account.
			assertThat(captor.getValue().getExtendedType()).isEqualTo(ExtendedTypeDto.ZIPIT);
			assertThat(captor.getValue().getTransactionType()).isEqualTo(TransactionTypeDto.TRANSFER);
		}

		// The basket debit must land in the SAME suspense the children are paid out of, and bankers-realm
		// picks that suspense off the envelope. An RTGS basket must therefore be debited as TRANSFER + RTGS
		// (→ RTGS suspense), NOT as the generic INTERNAL_BULK_DEBIT (→ the internal disbursement pool), or
		// the money is funded into an account the Trustlink credits never draw from.
		@Test
		void rtgsBasketDebitsToTheRtgsSuspense() {
			Batch batch = TestFixtures.batch();
			batch.setType(BatchType.RTGS_TRANSFER);
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(List.of(batch));
			when(batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT)).thenReturn(1);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(new BatchTransactionSummary(1L, BigDecimal.TEN, 0L, BigDecimal.ZERO,
							0L, BigDecimal.ZERO, 1L, BigDecimal.TEN, 0L, BigDecimal.TEN));
			when(transactionService.processRequest(any(), any()))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			processor.processPendingBulkDebitBatches();

			ArgumentCaptor<TransactionDto> captor = ArgumentCaptor.forClass(TransactionDto.class);
			verify(transactionService).processRequest(captor.capture(), any());
			assertThat(captor.getValue().getExtendedType()).isEqualTo(ExtendedTypeDto.RTGS);
			assertThat(captor.getValue().getTransactionType()).isEqualTo(TransactionTypeDto.TRANSFER);
		}

		// Regression guard on the envelope switch: an internal basket must keep funding the internal
		// disbursement pool exactly as before.
		@Test
		void internalBasketStillDebitsWithTheInternalBulkDebitEnvelope() {
			Batch batch = TestFixtures.batch();
			batch.setType(BatchType.INTERNAL_TRANSFER);
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(List.of(batch));
			when(batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT)).thenReturn(1);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(new BatchTransactionSummary(1L, BigDecimal.TEN, 0L, BigDecimal.ZERO,
							0L, BigDecimal.ZERO, 1L, BigDecimal.TEN, 0L, BigDecimal.TEN));
			when(transactionService.processRequest(any(), any()))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			processor.processPendingBulkDebitBatches();

			ArgumentCaptor<TransactionDto> captor = ArgumentCaptor.forClass(TransactionDto.class);
			verify(transactionService).processRequest(captor.capture(), any());
			assertThat(captor.getValue().getExtendedType()).isEqualTo(ExtendedTypeDto.INTERNAL_BULK_DEBIT);
		}

		// P1-3: on a multi-node cluster a batch already claimed by another worker (claim returns 0)
		// must NOT be debited again — the whole dispatch is skipped, no money moves.
		@Test
		void skipsDebitWhenClaimIsLost() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(List.of(batch));
			when(batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT)).thenReturn(0);   // another node already owns it

			processor.processPendingBulkDebitBatches();

			verify(transactionService, never()).processRequest(any(), any());
			verify(transactionService, never()).getBatchTransactionSummary(any(), any());
		}

		// P2-D: children stranded in INITIATED (a lost approval-time async sync) must be healed into
		// PENDING_BULK_DEBIT BEFORE the fundable amount is computed — so they are both debited and later
		// dispatched, never disbursed unfunded. The heal must run before getBatchTransactionSummary.
		@Test
		void healsStrandedInitiatedChildrenBeforeComputingDebit() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			when(batchService.geBatchesByStatuses(List.of(TranStatus.PENDING_BULK_DEBIT)))
					.thenReturn(List.of(batch));
			when(batchService.claimForBulkDebit(batch.getId(), TranStatus.PENDING_BULK_DEBIT,
					TranStatus.PROCESSING_BULK_DEBIT)).thenReturn(1);
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(new BatchTransactionSummary(1L, BigDecimal.TEN, 0L, BigDecimal.ZERO,
							0L, BigDecimal.ZERO, 1L, BigDecimal.TEN, 0L, BigDecimal.TEN));
			when(transactionService.processRequest(any(), any()))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			processor.processPendingBulkDebitBatches();

			InOrder inOrder = inOrder(transactionService);
			inOrder.verify(transactionService)
					.syncInitiatedChildrenToPendingBulkDebit(batch.getId(), batch.getApprovedBy());
			inOrder.verify(transactionService).getBatchTransactionSummary(batch.getClientId(), batch.getId());
		}
	}

	@Nested
	@DisplayName("isBeneficiaryBankValid() — exact bank resolution for RTGS money")
	class BankResolution {

		private boolean resolve(Transaction tx, List<BankDto> banks) {
			return Boolean.TRUE.equals(
					ReflectionTestUtils.invokeMethod(processor, "isBeneficiaryBankValid", tx, banks));
		}

		private BankDto bank(String name, String bin, String swift) {
			BankDto b = new BankDto();
			b.setName(name);
			b.setBin(bin);
			b.setSwiftCode(swift);
			return b;
		}

		@Test
		void exactMatchResolvesBinAndSwiftIgnoringCaseAndSpacing() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setBeneficiaryBankName("  standard   bank  ");
			List<BankDto> banks = List.of(
					bank("CBZ Bank", "bin-cbz", "CBZWZWHA"),
					bank("Standard Bank", "bin-std", "SBZAZWHX"));

			assertThat(resolve(tx, banks)).isTrue();
			assertThat(tx.getBeneficiaryBankId()).isEqualTo("bin-std");
			assertThat(tx.getBeneficiaryBankName()).isEqualTo("Standard Bank");
			assertThat(tx.getBeneficiaryBankSwiftCode()).isEqualTo("SBZAZWHX");
		}

		@Test
		void partialNameNoLongerMatches() {
			// "Standard" used to substring-match "Standard Chartered Bank" and route money there.
			Transaction tx = TestFixtures.transferTransaction();
			tx.setBeneficiaryBankName("Standard");
			List<BankDto> banks = List.of(bank("Standard Chartered Bank", "bin-scb", "SCBLZWHX"));

			assertThat(resolve(tx, banks)).isFalse();
			assertThat(tx.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(tx.getResponseDescription()).isEqualTo("Beneficiary bank not valid");
		}

		@Test
		void exactNameWinsOverTokenOverlappingSibling() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setBeneficiaryBankName("ABC Bank");
			List<BankDto> banks = List.of(
					bank("ABC Bank", "bin-abc", "ABCXZWHA"),
					bank("ABC Bank Limited", "bin-abcl", "ABCLZWHA"));

			assertThat(resolve(tx, banks)).isTrue();
			assertThat(tx.getBeneficiaryBankId()).isEqualTo("bin-abc");
		}

		@Test
		void ambiguousMatchIsRejected() {
			// Two list entries normalise to the same name — refuse rather than findFirst().
			Transaction tx = TestFixtures.transferTransaction();
			tx.setBeneficiaryBankName("ABC Bank");
			List<BankDto> banks = List.of(
					bank("ABC Bank", "bin-1", "ABC1ZWHA"),
					bank("abc  bank", "bin-2", "ABC2ZWHA"));

			assertThat(resolve(tx, banks)).isFalse();
			assertThat(tx.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(tx.getBeneficiaryBankId()).isNull();
		}

		@Test
		void normaliseBankNameHandlesNullBlankAndSpacing() {
			assertThat(TransactionProcessor.normaliseBankName(null)).isEmpty();
			assertThat(TransactionProcessor.normaliseBankName("   ")).isEmpty();
			assertThat(TransactionProcessor.normaliseBankName("  Foo   Bank ")).isEqualTo("foo bank");
		}
	}

	@Nested
	@DisplayName("processPendingSwiftMessages() — cluster-wide lock")
	class SwiftPoller {

		@Mock private CPSubsystem cpSubsystem;
		@Mock private FencedLock lock;

		private void givenLockAcquired(boolean acquired) {
			when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
			when(cpSubsystem.getLock("swift-message-poller")).thenReturn(lock);
			when(lock.tryLock()).thenReturn(acquired);
		}

		@Test
		void skipsTheCycleWhenAnotherNodeHoldsTheLock() {
			givenLockAcquired(false);

			processor.processPendingSwiftMessages();

			// Lost the lock: do no work at all and don't release a lock we never took.
			verify(transactionService, never()).getPendingSwiftTransactions(anyInt());
			verify(lock, never()).unlock();
		}

		@Test
		void processesAndReleasesTheLockWhenAcquired() {
			givenLockAcquired(true);
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingSwiftTransactions(50)).thenReturn(Collections.emptyList());

			processor.processPendingSwiftMessages();

			verify(transactionService).getPendingSwiftTransactions(50);
			verify(lock).unlock();
		}
	}

	@Nested
	@DisplayName("processPendingSwiftMessages() — holiday gate")
	class SwiftHolidayGate {

		@Mock private CPSubsystem cpSubsystem;
		@Mock private FencedLock lock;

		@BeforeEach
		void lockAcquired() {
			when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
			when(cpSubsystem.getLock("swift-message-poller")).thenReturn(lock);
			when(lock.tryLock()).thenReturn(true);
		}

		@Test
		void holdsEverythingOnANonBusinessDay() throws Exception {
			when(holidayService.getBusinessDayStatus()).thenReturn(BusinessDayStatusDto.builder()
					.date(LocalDate.now()).businessDay(false).holidayName("Heroes' Day")
					.nextBusinessDay(LocalDate.now().plusDays(2)).build());

			processor.processPendingSwiftMessages();

			// Entries stay PENDING and go out on the next business-day run — nothing is even read.
			verify(transactionService, never()).getPendingSwiftTransactions(anyInt());
			verify(lock).unlock();
		}

		@Test
		void releasesHeldEntriesAsSoonAsTheGateReopens() throws Exception {
			// The verdict is asked fresh every run — a holiday deleted same-day (a date entered in
			// error) must reopen the gate on the very next run, not after a restart or at midnight.
			when(holidayService.getBusinessDayStatus())
					.thenReturn(BusinessDayStatusDto.builder()
							.date(LocalDate.now()).businessDay(false).holidayName("Entered in error").build())
					.thenReturn(BusinessDayStatusDto.builder()
							.date(LocalDate.now()).businessDay(true).build());
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingSwiftTransactions(50)).thenReturn(Collections.emptyList());

			processor.processPendingSwiftMessages();
			verify(transactionService, never()).getPendingSwiftTransactions(anyInt());

			processor.processPendingSwiftMessages();
			verify(holidayService, times(2)).getBusinessDayStatus();
			verify(transactionService).getPendingSwiftTransactions(50);
		}

		@Test
		void failsOpenWhenTheStatusCannotBeRead() throws Exception {
			// Trustlink runs the same gate at the terminal hop, so a blip here must never stop RTGS.
			when(holidayService.getBusinessDayStatus()).thenThrow(new RuntimeException("connect timed out"));
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingSwiftTransactions(50)).thenReturn(Collections.emptyList());

			processor.processPendingSwiftMessages();

			verify(transactionService).getPendingSwiftTransactions(50);
			verify(lock).unlock();
		}

		@Test
		void processesNormallyOnABusinessDay() throws Exception {
			when(holidayService.getBusinessDayStatus()).thenReturn(BusinessDayStatusDto.builder()
					.date(LocalDate.now()).businessDay(true).build());
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingSwiftTransactions(50)).thenReturn(Collections.emptyList());

			processor.processPendingSwiftMessages();

			verify(transactionService).getPendingSwiftTransactions(50);
		}
	}
}
