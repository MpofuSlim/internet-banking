package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BackOfficeRtgsService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SafTransactionService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TransactionProcessorTest {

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

	private TransactionProcessor processor;

	@BeforeEach
	void setUp() {
		processor = new TransactionProcessor(batchService, serviceConfig, trustlinkClient, transactionService,
				authProfileService, bankersRealmClient, safTransactionService, participantService,
				backOfficeRtgsService, notificationService);

		// Skip @PostConstruct — wire a direct-execution pool for deterministic tests
		ExecutorService direct = Executors.newSingleThreadExecutor();
		ReflectionTestUtils.setField(processor, "batchExecutor", direct);
	}

	@Nested
	@DisplayName("processPendingBatchTransactions()")
	class PendingBatch {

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
							ExtendedType.WALLET_TO_BANK, ExtendedType.RTGS)));
		}

		@Test
		void noTransactionsIsNoOp() {
			when(serviceConfig.getTranPollerLimit()).thenReturn(50);
			when(transactionService.getPendingBatchTransactions(any(Integer.class), any(), any()))
					.thenReturn(Collections.emptyList());

			processor.processPendingBatchTransactions();

			verify(transactionService, never()).processApprovedTransaction(any());
			verify(transactionService, never()).updateTransactionAsync(any());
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
							ExtendedType.WALLET_TO_BANK, ExtendedType.RTGS)));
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
			when(serviceConfig.getMaxReversalAttempts()).thenReturn(3);
			when(safTransactionService.getTransactions(TranStatus.PENDING)).thenReturn(List.of(saf));

			processor.processPendingReversals();

			assertThat(saf.getAttempts()).isEqualTo(1);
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
		void selfHealsOrphanedChildrenForAuthApprovedBatch() {
			Batch batch = TestFixtures.batch();
			batch.setStatus(TranStatus.AUTH_APPROVED);
			when(batchService.geBatchesByStatuses(any())).thenReturn(List.of(batch));
			when(transactionService.getBatchTransactionSummary(batch.getClientId(), batch.getId()))
					.thenReturn(emptySummary());

			processor.processBatchReporter();

			verify(transactionService).syncBatchApproval(batch);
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
		}

		private BatchTransactionSummary emptySummary() {
			return new BatchTransactionSummary(0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
					0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L);
		}
	}
}
