package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.audit.AuditSanitizer;
import zw.co.innbucks.online.banking.domain.dto.HeldWalletTransferDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.core.rest.client.BankersRealmClient;
import zw.co.innbucks.core.rest.client.UtilityAggregatorClient;
import zw.co.innbucks.core.rest.client.VeenguClient;
import zw.co.innbucks.core.rest.client.ZimSwitchClient;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.ChargeType;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.AmountBasis;
import zw.co.innbucks.online.banking.domain.enums.PaymentBasis;
import zw.co.innbucks.online.banking.domain.enums.PurposeOfPayment;
import zw.co.innbucks.online.banking.domain.enums.SourceOfFunds;
import zw.co.innbucks.online.banking.domain.enums.PaymentType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.repository.TelegraphicTransferRequestRepository;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.HeldWalletState;
import zw.co.innbucks.online.banking.util.WalletLegVerdict;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.ReferenceSequenceService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;

/**
 * Focused unit tests for TransactionServiceImpl. The service aggregates many
 * collaborators; full state-machine coverage belongs in an integration test
 * with mocked Feign clients. This class locks in the behaviours that are
 * unit-testable without reaching into processRequest's deep branching:
 * cancelTransaction guards, beneficiary pending counts, syncBatchApproval
 * routing and updateTransactionAsync delegation.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class TransactionServiceImplTest {

	@Mock private BankersRealmClient bankClient;
	@Mock private TransactionRepository repository;
	@Mock private UserService userService;
	@Mock private VeenguClient walletClient;
	@Mock private ZimSwitchClient zimSwitchClient;
	@Mock private ServiceConfig serviceConfig;
	@Mock private zw.co.innbucks.online.banking.config.NeverLeftProof neverLeftProof;
	@Mock private ActionService actionService;
	@Mock private ClientAccountService accountService;
	@Mock private FileExportService fileExportService;
	@Mock private ParticipantService participantService;
	@Mock private NotificationService notificationService;
	@Mock private AuthorizationService authorizationService;
	@Mock private BeneficiaryService beneficiaryService;
	@Mock private UtilityAggregatorClient utilityAggregatorClient;
	@Mock private SystemSettingService systemSettingService;
	@Mock private TelegraphicTransferRequestRepository telegraphicTransferRequestRepository;
	@Mock private ClientFeatureService clientFeatureService;
	@Mock private AttachmentService attachmentService;
	@Mock private BackOfficeReviewService reviewService;
	@Mock private ReferenceSequenceService referenceSequenceService;
	@Mock private PlatformTransactionManager transactionManager;

	@Mock private AuditEventPublisher auditEventPublisher;
	@Mock private zw.co.innbucks.online.banking.service.SafTransactionService safTransactionService;
	@Mock private AuthProfileService authProfileService;

	private TransactionServiceImpl service;

	@BeforeEach
	void setUp() {
		// real TransactionTemplate over a mocked manager — invokes callbacks synchronously,
		// exercising the claim/call/record segments end-to-end. Lenient: most tests never
		// reach a templated block and would otherwise fail strict-stub verification.
		org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any()))
				.thenReturn(new SimpleTransactionStatus());
		// TT references are minted from the sequence service; stub it so approved-TT paths get a reference.
		org.mockito.Mockito.lenient().when(referenceSequenceService.nextTelegraphicTransferReference())
				.thenReturn("260722INNTT01");
		service = new TransactionServiceImpl(bankClient, repository, userService, walletClient, zimSwitchClient,
				serviceConfig, actionService, accountService, fileExportService, participantService,
				clientFeatureService, notificationService,
				authorizationService, beneficiaryService, utilityAggregatorClient, systemSettingService,
				telegraphicTransferRequestRepository, attachmentService, reviewService, referenceSequenceService,
				new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				new TransactionTemplate(transactionManager), auditEventPublisher, safTransactionService,
				authProfileService, neverLeftProof);
		// Gated transfer types (telegraphic, utility payments) are on for this client unless a test says
		// otherwise — a bare mock returns false and would trip the feature gate before initiate() runs.
		org.mockito.Mockito.lenient()
				.when(clientFeatureService.isEnabled(any(ClientFeature.class), any(Participant.class)))
				.thenReturn(true);
	}

	@Nested
	@DisplayName("initiateApproval() — another client's transaction")
	class InitiateApprovalOwnership {

		// The transaction is read by id alone, but its approval is matched on the transaction AND the signed-in
		// profile. A customer who sends another client's transaction id is told it was not found, and no code is
		// generated or sent.
		@Test
		void anotherClientsTransactionCannotStartAnApproval() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setClientId("another-client");
			tx.setStatus(TranStatus.INITIATED);

			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(actionService.getActionByResource(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			var result = service.initiateApproval(tx.getId());

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getActionId()).isNull();
			verify(authorizationService, never()).initiateActionApproval(any());
		}
	}

	@Nested
	@DisplayName("cancelTransaction()")
	class Cancel {

		@Test
		void pendingTransactionCanBeCancelled() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.PENDING);

			when(repository.findFirstByIdAndClientId(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(tx));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			Transaction result = service.cancelTransaction(tx.getId());

			assertThat(result.getStatus()).isEqualTo(TranStatus.CANCELLED);
			assertThat(result.getResponseCode()).isEqualTo("02");
			assertThat(result.getProcessed()).isNotNull();
		}

		@Test
		void initiatedTransactionCanBeCancelled() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.INITIATED);

			when(repository.findFirstByIdAndClientId(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(tx));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			Transaction result = service.cancelTransaction(tx.getId());

			assertThat(result.getStatus()).isEqualTo(TranStatus.CANCELLED);
		}

		// REGRESSION: partial approvals now park the transaction in PARTIALLY_APPROVED (it used
		// to stay INITIATED), which silently removed the initiator's long-standing ability to
		// withdraw a transaction mid-approval. Batch/Beneficiary/ServiceRequest all allow it;
		// the linked queued action is cancelled too, so prior approvals cannot be replayed.
		@Test
		void partiallyApprovedTransactionCanBeCancelled() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.PARTIALLY_APPROVED);

			when(repository.findFirstByIdAndClientId(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(tx));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			Transaction result = service.cancelTransaction(tx.getId());

			assertThat(result.getStatus()).isEqualTo(TranStatus.CANCELLED);
			assertThat(result.getResponseCode()).isEqualTo("02");
		}

		@Test
		void approvedTransactionCannotBeCancelled() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);

			when(repository.findFirstByIdAndClientId(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(tx));

			assertThatThrownBy(() -> service.cancelTransaction(tx.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");

			verify(repository, never()).saveAndFlush(any(Transaction.class));
		}

		@Test
		void completedTransactionCannotBeCancelled() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.COMPLETED);

			when(repository.findFirstByIdAndClientId(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(tx));

			assertThatThrownBy(() -> service.cancelTransaction(tx.getId()))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void missingTransactionThrowsResourceNotFound() {
			when(repository.findFirstByIdAndClientId("x", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.cancelTransaction("x"))
					.isInstanceOf(ResourceNotFoundException.class);
		}

		@Test
		void pendingActionIsInvalidatedWhenCancelling() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.INITIATED);
			QueuedAction qa = QueuedAction.builder()
					.status(ActionStatus.PENDING)
					.clientId(TestFixtures.PARTICIPANT_ID).resourceId(tx.getId()).build();
			qa.setId("a-1");

			when(repository.findFirstByIdAndClientId(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(tx));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource(tx.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));

			service.cancelTransaction(tx.getId());

			assertThat(qa.getStatus()).isEqualTo(ActionStatus.CANCELLED);
			verify(actionService).put(qa);
		}
	}

	@Nested
	@DisplayName("markDebitReversed()")
	class MarkDebitReversed {

		// By id, and nothing else: the caller holds only a stale copy of the transaction, so saving
		// the entity here would be the very overwrite this method exists to avoid.
		@Test
		void writesOnlyTheFlagAndNeverSavesTheTransaction() {
			service.markDebitReversed("tran-1");

			verify(repository).markDebitReversed("tran-1");
			verify(repository, never()).saveAndFlush(any(Transaction.class));
		}
	}

	@Nested
	@DisplayName("countPendingByBeneficiary()")
	class BeneficiaryPending {

		@Test
		void delegatesToRepository() {
			when(repository.countPendingByBeneficiary(TestFixtures.CLIENT_ID, "bene-1")).thenReturn(4L);
			assertThat(service.countPendingByBeneficiary(TestFixtures.CLIENT_ID, "bene-1")).isEqualTo(4L);
		}
	}

	@Nested
	@DisplayName("syncBatchApproval() — transaction state propagation")
	class SyncBatchApproval {

		@Test
		void authApprovedBatchPropagatesToAllTransactions() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.AUTH_APPROVED);
			batch.setApprovedBy(java.util.Arrays.asList("approver"));

			service.syncBatchApproval(batch);

			verify(repository).approveBatchTransactions(batch.getId(), batch.getApprovedBy(), TranStatus.AUTH_APPROVED);
		}

		@Test
		void pendingBulkDebitBatchPropagates() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.PENDING_BULK_DEBIT);
			batch.setApprovedBy(java.util.Arrays.asList("approver"));

			service.syncBatchApproval(batch);

			verify(repository).approveBatchTransactions(batch.getId(), batch.getApprovedBy(), TranStatus.PENDING_BULK_DEBIT);
		}

		@Test
		void bulkDebitApprovedBatchUsesDedicatedRepoMethod() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			batch.setDebitReference("DBT-REF");

			service.syncBatchApproval(batch);

			verify(repository).approveBulkDebitBatchTransactions(batch.getId(), TranStatus.BULK_DEBIT_APPROVED, "DBT-REF");
		}

		@Test
		void bulkDebitFailedBatchFailsBulkDebitTransactions() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.BULK_DEBIT_FAILED);

			service.syncBatchApproval(batch);

			verify(repository).failBulkDebitBatchTransactions(batch.getId(), "001", "Bulk Debit Failed");
		}

		// "096" is ZIMSWITCH's code for an AMBIGUOUS ZIPIT outcome — money may have moved, keep polling
		// (resolveZipitStatus maps it to PROCESSING). Stamping the same string on a child we know
		// definitively failed gave one code two opposite meanings, and put it in front of recon, who then
		// cannot tell "we don't know yet" from "it failed". A failed transaction takes the transaction
		// family's definitive-failure code, "006" — never the two-char approval-workflow "96".
		@Test
		void erroredBatchStampsDefinitiveFailureNotZimSwitchsAmbiguousCode() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.ERROR);

			service.syncBatchApproval(batch);

			verify(repository).failBulkDebitBatchTransactions(batch.getId(), ResponseCodes.TRAN_PROCESSING_ERROR,
					"Unexpected error occurred processing bulk debit");
			verify(repository, never()).failBulkDebitBatchTransactions(anyString(), eq("096"), anyString());
			verify(repository, never()).failBulkDebitBatchTransactions(anyString(), eq("96"), anyString());
		}

		@Test
		void rejectedBatchRejectsTransactions() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.REJECTED);
			batch.setRejectedBy(java.util.Arrays.asList("rejecter"));
			batch.setRejectedReason("invalid");

			service.syncBatchApproval(batch);

			verify(repository).rejectBatchTransactions(batch.getId(), batch.getRejectedBy(), "invalid");
		}

		@Test
		void completedBatchIsNoOp() {
			var batch = TestFixtures.batch();
			batch.setStatus(TranStatus.COMPLETED);

			service.syncBatchApproval(batch);

			verify(repository, never()).approveBatchTransactions(any(), any(), any());
			verify(repository, never()).rejectBatchTransactions(any(), any(), any());
		}
	}

	@Nested
	@DisplayName("cancelBatchTransactions()")
	class CancelBatchTransactions {

		@Test
		void delegatesToRepository() {
			service.cancelBatchTransactions("batch-1");
			verify(repository).cancelBatchTransactions("batch-1");
		}
	}

	@Nested
	@DisplayName("two-leg wallet flows")
	class TwoLegWalletFlows {

		private TransactionDto request() {
			return TransactionDto.builder()
					.sourceAccount("1000000001")
					.destinationAccount("2000000002")
					.additionalData(new HashMap<>())
					.build();
		}

		private TransactionDto response(String code, String reference) {
			return TransactionDto.builder()
					.responseCode(code)
					.upstreamReference(reference)
					.build();
		}

		private Transaction persisted() {
			Transaction tx = TestFixtures.transferTransaction();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		@Test
		void walletToBankRecordsBothLegsAndDoesNotReverseOnCreditFailure() {
			Transaction tx = persisted();
			when(serviceConfig.getWalletToBankParticipantId()).thenReturn("wtb-participant");
			when(walletClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(response("000", "DEBIT-REF"));
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(response("006", "CREDIT-REF"));

			TransactionDto result = ReflectionTestUtils.invokeMethod(service, "processWalletToBank",
					request(), Optional.of(tx));

			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(tx.getDebitResponseCode()).isEqualTo("000");
			assertThat(tx.getDebitReference()).isEqualTo("DEBIT-REF");
			assertThat(tx.getCreditResponseCode()).isEqualTo("006");
			// Documents the known gap: a failed credit leg after a successful debit is
			// persisted but NOT auto-reversed (manual recon; see processWalletToBank's todo).
			assertThat(tx.isDebitReversed()).isFalse();
			// Twice: once with the debit leg's result before the credit is sent, once at the end.
			verify(repository, org.mockito.Mockito.times(2)).saveAndFlush(tx);
		}

		@Test
		void walletToBankDebitFailureStopsBeforeCreditLeg() {
			Transaction tx = persisted();
			when(serviceConfig.getWalletToBankParticipantId()).thenReturn("wtb-participant");
			when(walletClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(response("006", "DEBIT-REF"));

			TransactionDto result = ReflectionTestUtils.invokeMethod(service, "processWalletToBank",
					request(), Optional.of(tx));

			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(tx.getDebitResponseCode()).isEqualTo("006");
			assertThat(tx.getCreditResponseCode()).isNull();
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}

		@Test
		void bankToWalletDebitErrorReturnsProcessingErrorWithoutCreditLeg() {
			Transaction tx = persisted();
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenThrow(new RuntimeException("bank down"));

			TransactionDto result = ReflectionTestUtils.invokeMethod(service, "processBankToWallet",
					request(), Optional.of(tx));

			assertThat(result.getResponseCode()).isEqualTo("006");
			verify(walletClient, never()).postTransaction(any(TransactionDto.class));
		}

		@Test
		void missingPersistedTransactionIsInvalid() {
			TransactionDto result = ReflectionTestUtils.invokeMethod(service, "processWalletToBank",
					request(), Optional.empty());

			assertThat(result.getResponseCode()).isEqualTo("004");
		}

		// Our own Feign read timeout: connected, sent, no reply — the leg may have executed.
		private RuntimeException readTimeout() {
			var feignRequest = feign.Request.create(feign.Request.HttpMethod.POST, "http://veengu/api/transactions",
					java.util.Map.of(), null, java.nio.charset.StandardCharsets.UTF_8, null);
			return new feign.RetryableException(-1, "Read timed out executing POST", feign.Request.HttpMethod.POST,
					new java.net.SocketTimeoutException("Read timed out"), (Long) null, feignRequest);
		}

		// Never connected: the request provably never left this service.
		private RuntimeException connectRefused() {
			return new RuntimeException("connect failed", new ConnectException("Connection refused"));
		}

		private TransactionDto bankToWallet(Transaction tx) {
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			return ReflectionTestUtils.invokeMethod(service, "processBankToWallet", request(), Optional.of(tx));
		}

		private TransactionDto walletToBank(Transaction tx) {
			tx.setExtendedType(ExtendedType.WALLET_TO_BANK);
			when(serviceConfig.getWalletToBankParticipantId()).thenReturn("wtb-participant");
			return ReflectionTestUtils.invokeMethod(service, "processWalletToBank", request(), Optional.of(tx));
		}

		// The decision processApprovedTransaction takes off what the leg method returned and recorded.
		private boolean held(Transaction tx, TransactionDto result) {
			Boolean held = ReflectionTestUtils.invokeMethod(TransactionServiceImpl.class, "walletLegHeld", tx, result);
			return Boolean.TRUE.equals(held);
		}

		// A BANK leg's answer is bankers-realm's own, whatever its code: today's handling, never a hold.
		@org.junit.jupiter.params.ParameterizedTest(name = "bank debit answered {0}")
		@org.junit.jupiter.params.provider.ValueSource(strings = {"002", "009"})
		void bankToWalletBankDebitAnsweringAnInProgressCodeIsNotHeld(String code) {
			Transaction tx = persisted();
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response(code, "DEBIT-REF"));

			TransactionDto result = bankToWallet(tx);

			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(held(tx, result)).isFalse();
			verify(walletClient, never()).postTransaction(any(TransactionDto.class));
		}

		@org.junit.jupiter.params.ParameterizedTest(name = "bank credit answered {0}")
		@org.junit.jupiter.params.provider.ValueSource(strings = {"002", "009"})
		void walletToBankBankCreditAnsweringAnInProgressCodeIsNotHeld(String code) {
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response(code, "CREDIT-REF"));

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(held(tx, result)).isFalse();
		}

		// ---- bank-to-wallet: the wallet CREDIT (second leg) ----

		@Test
		void bankToWalletCreditAnsweredInProgressIsHeld() {
			String code = "009";
			Transaction tx = persisted();
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			// An in-progress answer carries the wallet platform's consent in upstreamReference: it is kept
			// in the credit leg's own reference, exactly as any answer's reference is.
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response(code, "consent-123"));

			TransactionDto result = bankToWallet(tx);

			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(result.getUpstreamReference()).isEqualTo("consent-123");
			assertThat(tx.getCreditResponseCode()).isEqualTo(code);
			assertThat(tx.getCreditReference()).isEqualTo("consent-123");
			assertThat(tx.getDebitReference()).as("the bank debit's reference is untouched").isEqualTo("DEBIT-REF");
			assertThat(held(tx, result)).isTrue();
		}

		@Test
		void bankToWalletCreditReadTimeoutIsHeldWithNoCreditCode() {
			Transaction tx = persisted();
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(walletClient.postTransaction(any(TransactionDto.class))).thenThrow(readTimeout());

			TransactionDto result = bankToWallet(tx);

			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			assertThat(tx.getCreditResponseCode()).as("no answer exists, so none is recorded").isNull();
			assertThat(tx.getCreditReference()).isNull();
			assertThat(tx.getDebitResponseCode()).isEqualTo("000");
			assertThat(held(tx, result)).isTrue();
		}

		@Test
		void bankToWalletCreditThatNeverLeftIsAnOrdinaryFailure() {
			Transaction tx = persisted();
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(walletClient.postTransaction(any(TransactionDto.class))).thenThrow(connectRefused());

			TransactionDto result = bankToWallet(tx);

			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(held(tx, result)).isFalse();
		}

		// "09" is a definitive missing-configuration answer, and 002/004/000 are ordinary answers: unchanged.
		@org.junit.jupiter.params.ParameterizedTest(name = "credit answered {0}")
		@org.junit.jupiter.params.provider.ValueSource(strings = {"09", "002", "004", "000"})
		void bankToWalletCreditWithADefinitiveAnswerIsNotHeld(String code) {
			Transaction tx = persisted();
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response(code, "CREDIT-REF"));

			TransactionDto result = bankToWallet(tx);

			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(tx.getCreditResponseCode()).isEqualTo(code);
			assertThat(tx.getCreditReference()).isEqualTo("CREDIT-REF");
			assertThat(held(tx, result)).isFalse();
		}

		// The bank debit must be on record BEFORE the wallet credit is sent: a crash between the two calls
		// otherwise loses the fact that the customer's account was debited.
		@Test
		void bankToWalletPersistsTheDebitBeforeSendingTheCredit() {
			Transaction tx = TestFixtures.transferTransaction();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			var debitCodeOnRecordWhenCreditSent = new java.util.concurrent.atomic.AtomicReference<String>();
			var lastSavedDebitCode = new java.util.concurrent.atomic.AtomicReference<String>();
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
				lastSavedDebitCode.set(((Transaction) i.getArgument(0)).getDebitResponseCode());
				return i.getArgument(0);
			});
			when(bankClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(walletClient.postTransaction(any(TransactionDto.class))).thenAnswer(i -> {
				debitCodeOnRecordWhenCreditSent.set(lastSavedDebitCode.get());
				return response("000", "CREDIT-REF");
			});

			bankToWallet(tx);

			var inOrder = org.mockito.Mockito.inOrder(bankClient, repository, walletClient);
			inOrder.verify(bankClient).postTransaction(any(TransactionDto.class));
			inOrder.verify(repository).saveAndFlush(tx);
			inOrder.verify(walletClient).postTransaction(any(TransactionDto.class));
			assertThat(debitCodeOnRecordWhenCreditSent.get()).isEqualTo("000");
		}

		// ---- wallet-to-bank: the wallet DEBIT (first leg) ----

		@Test
		void walletToBankDebitAnsweredInProgressIsHeldAndNeverCredited() {
			String code = "009";
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response(code, "consent-123"));

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(result.getUpstreamReference()).isEqualTo("consent-123");
			assertThat(tx.getDebitResponseCode()).isEqualTo(code);
			assertThat(tx.getDebitReference()).isEqualTo("consent-123");
			assertThat(held(tx, result)).isTrue();
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}

		@Test
		void walletToBankDebitReadTimeoutIsHeldAndNeverCredited() {
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenThrow(readTimeout());

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			assertThat(tx.getDebitResponseCode()).isNull();
			assertThat(tx.getDebitReference()).isNull();
			assertThat(held(tx, result)).isTrue();
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}

		@Test
		void walletToBankDebitThatNeverLeftIsAnOrdinaryFailure() {
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenThrow(connectRefused());

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(held(tx, result)).isFalse();
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}

		@org.junit.jupiter.params.ParameterizedTest(name = "debit answered {0}")
		@org.junit.jupiter.params.provider.ValueSource(strings = {"09", "002", "004"})
		void walletToBankDebitWithADefinitiveFailureIsNotHeld(String code) {
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response(code, "DEBIT-REF"));

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(held(tx, result)).isFalse();
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}

		// ---- wallet-to-bank: the bank CREDIT (second leg), sent after the wallet was debited ----

		@Test
		void walletToBankCreditReadTimeoutIsHeldAwaitingTheBank() {
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(bankClient.postTransaction(any(TransactionDto.class))).thenThrow(readTimeout());

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			// marked exactly as a claimed credit, so it is never enquired or re-sent
			assertThat(tx.getCreditResponseCode()).isEqualTo("009");
			assertThat(tx.getCreditResponseDescription()).isEqualTo("Bank credit in progress");
			assertThat(tx.getCreditReference()).isNull();
			assertThat(tx.getDebitResponseCode()).isEqualTo("000");
			assertThat(tx.getDebitReference()).isEqualTo("DEBIT-REF");
			assertThat(held(tx, result)).isTrue();
			verify(bankClient, org.mockito.Mockito.times(1)).postTransaction(any(TransactionDto.class));
		}

		@Test
		void walletToBankCreditThatNeverLeftIsAnOrdinaryFailure() {
			Transaction tx = persisted();
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(bankClient.postTransaction(any(TransactionDto.class))).thenThrow(connectRefused());

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(tx.getCreditResponseCode()).isNull();
			assertThat(held(tx, result)).isFalse();
		}

		@Test
		void walletToBankPersistsTheDebitBeforeSendingTheCredit() {
			Transaction tx = TestFixtures.transferTransaction();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			var debitCodeOnRecordWhenCreditSent = new java.util.concurrent.atomic.AtomicReference<String>();
			var lastSavedDebitCode = new java.util.concurrent.atomic.AtomicReference<String>();
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
				lastSavedDebitCode.set(((Transaction) i.getArgument(0)).getDebitResponseCode());
				return i.getArgument(0);
			});
			when(walletClient.postTransaction(any(TransactionDto.class))).thenReturn(response("000", "DEBIT-REF"));
			when(bankClient.postTransaction(any(TransactionDto.class))).thenAnswer(i -> {
				debitCodeOnRecordWhenCreditSent.set(lastSavedDebitCode.get());
				return response("000", "CREDIT-REF");
			});

			TransactionDto result = walletToBank(tx);

			assertThat(result.getResponseCode()).isEqualTo("000");
			var inOrder = org.mockito.Mockito.inOrder(walletClient, repository, bankClient);
			inOrder.verify(walletClient).postTransaction(any(TransactionDto.class));
			inOrder.verify(repository).saveAndFlush(tx);
			inOrder.verify(bankClient).postTransaction(any(TransactionDto.class));
			assertThat(debitCodeOnRecordWhenCreditSent.get()).isEqualTo("000");
			assertThat(held(tx, result)).isFalse();
		}
	}

	// A held line is neither paid nor failed: it ends PROCESSING carrying the in-progress code (that pair is
	// the hold), sends no confirmation and writes no outcome audit record (recorded when the outcome is known).
	// A wallet-to-bank whose wallet was debited and whose bank credit the bank then REFUSED used to end there:
	// marked failed, the wallet still debited, nothing queued and nobody told. With the give-back switched on,
	// a refusal the bank is trusted to mean queues the wallet debit's reversal the moment it is known.
	@Nested
	@DisplayName("processApprovedTransaction() — a wallet-to-bank the bank refuses gives the wallet debit back")
	class WalletDebitGiveBack {

		private Transaction walletToBank() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.WALLET_TO_BANK);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("000").upstreamReference("VG-DEBIT-1").build());
			return tx;
		}

		private void theBankAnswers(String code) {
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode(code).responseDescription("Answered " + code).build());
		}

		private void switchedOnTrusting(String... bankAnswers) {
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of(bankAnswers));
		}

		@Test
		void aRefusalTheBankIsTrustedToMeanQueuesTheReversalOfTheWalletDebit() {
			Transaction tx = walletToBank();
			switchedOnTrusting("014");
			theBankAnswers("014");

			Transaction result = service.processApprovedTransaction(tx);

			// Still finished and failed, with the bank's own answer: the refund is a separate movement.
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("014");
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getValue().getTransaction().getId()).isEqualTo(tx.getId());
		}

		// 096 is the bank saying it does not know. The credit may have landed, and a refund on top of it
		// would pay the customer twice — so an answer nobody listed never refunds anything.
		@Test
		void anAnswerThatIsNotOnTheListQueuesNothing() {
			Transaction tx = walletToBank();
			switchedOnTrusting("014");
			theBankAnswers("096");

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getResponseCode()).isEqualTo("096");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void switchedOffNothingIsQueuedWhateverTheBankSays() {
			Transaction tx = walletToBank();
			lenient().when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of("014"));
			theBankAnswers("014");

			service.processApprovedTransaction(tx);

			verifyNoInteractions(safTransactionService);
		}

		// A batch line's reference is the whole basket's, so a reversal by reference cannot name one line.
		@Test
		void aBatchLineIsLeftForBackOffice() {
			Transaction tx = walletToBank();
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			switchedOnTrusting("014");
			theBankAnswers("014");

			service.processApprovedTransaction(tx);

			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aPaidTransferQueuesNothing() {
			Transaction tx = walletToBank();
			lenient().when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			theBankAnswers("000");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("000");

			verifyNoInteractions(safTransactionService);
		}

		// The transfer has failed either way. If its refund cannot even be queued, that must not turn the
		// failure into an error of its own — it falls back to back office.
		@Test
		void aReversalThatCannotBeQueuedLeavesTheTransferFailedAsTheBankSaid() {
			Transaction tx = walletToBank();
			switchedOnTrusting("014");
			theBankAnswers("014");
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("014");
		}
	}
	// The mirror of the group above. The bank debit of a bank-to-wallet used to be given back only by the
	// failed-transfers job, which looks at payments CAPTURED in the last two hours — so one that waited longer than
	// that for its approver was debited, refused by the wallet, and never refunded. The dispatch now writes the
	// reversal row itself, as the wallet's answer arrives.
	@Nested
	@DisplayName("processApprovedTransaction() — a bank-to-wallet the wallet refuses gives the bank debit back")
	class BankDebitGiveBack {

		private Transaction bankToWallet() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			// captured long before it was approved: the age the failed-transfers job never looks back to
			tx.setCreated(java.time.LocalDateTime.now().minusHours(30));
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			lenient().when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		private void theBankDebits() {
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("000").upstreamReference("BR-DEBIT-1").build());
		}

		private void theWalletAnswers(String code) {
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode(code).responseDescription("Answered " + code).upstreamReference("VG-1").build());
		}

		private void refundedOn(String... walletAnswers) {
			lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of(walletAnswers));
		}

		private zw.co.innbucks.online.banking.domain.model.SafTransaction queuedRow() {
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			return saf.getValue();
		}

		@Test
		void aRefusalOnTheListQueuesTheBankDebitsReversalBeforeTheAnswerIsSaved() {
			Transaction tx = bankToWallet();
			// The failed-transfers job finds a declined credit by its SAVED answer and by there being no row. The
			// row has to exist before the answer is saved, or that job can see the transfer and write a second.
			var answerSaved = new java.util.concurrent.atomic.AtomicBoolean();
			var rowWrittenFirst = new java.util.concurrent.atomic.AtomicBoolean();
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(save -> {
				Transaction saved = save.getArgument(0);
				if ("051".equals(saved.getCreditResponseCode())) {
					answerSaved.set(true);
				}
				return saved;
			});
			when(safTransactionService.post(any())).thenAnswer(row -> {
				rowWrittenFirst.set(!answerSaved.get());
				return row.getArgument(0);
			});
			refundedOn("051");
			theBankDebits();
			theWalletAnswers("051");

			Transaction result = service.processApprovedTransaction(tx);

			// Still finished and failed, with the wallet's own answer: the refund is a separate movement.
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("051");
			assertThat(result.getDebitResponseCode()).isEqualTo("000");
			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(row.getTransaction().getId()).isEqualTo(tx.getId());
			assertThat(rowWrittenFirst).as("the reversal row is written before the wallet's answer is saved").isTrue();
			assertThat(answerSaved).isTrue();
		}

		// A batch row debited on its own (not from a basket) is the same transfer, sent by the batch job — and a
		// batch is exactly what waits hours for its approver.
		@Test
		void aBatchRowDebitedOnItsOwnIsRefundedTheSameWay() {
			Transaction tx = bankToWallet();
			tx.setBatchId("batch-1");
			tx.setDebitMode(DebitMode.INDIVIDUAL);
			refundedOn("051");
			theBankDebits();
			theWalletAnswers("051");

			service.processApprovedTransaction(tx);

			assertThat(queuedRow().getType())
					.isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
		}

		// After an answer nobody listed the credit may still land ("096" is the platform saying it does not know),
		// and a refund on top of it pays the customer twice. Nothing is queued; the log tells back office.
		@Test
		void anAnswerThatIsNotOnTheListQueuesNothing() {
			Transaction tx = bankToWallet();
			refundedOn("051");
			theBankDebits();
			theWalletAnswers("096");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("096");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void withNoAnswersListedNothingIsQueued() {
			Transaction tx = bankToWallet();
			refundedOn();
			theBankDebits();
			theWalletAnswers("051");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("051");
			verifyNoInteractions(safTransactionService);
		}

		// "Still being processed" is not a refusal, WHATEVER the list says. The transfer is held and may yet be
		// paid; a reversal queued now would be sent the moment it was settled as paid.
		@Test
		void stillBeingProcessedIsHeldAndQueuesNothingEvenIfThatAnswerIsOnTheList() {
			Transaction tx = bankToWallet();
			refundedOn("009", "051");
			theBankDebits();
			theWalletAnswers("009");

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.WalletLegOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(safTransactionService);
		}

		// A credit the wallet never answers may have landed. The transfer is held for an answer; nothing is
		// refunded on silence.
		@Test
		void aCreditThatIsNeverAnsweredQueuesNothing() {
			Transaction tx = bankToWallet();
			refundedOn("051");
			theBankDebits();
			when(walletClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.WalletLegOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(safTransactionService);
		}

		// The bank refused the debit: nothing was taken, the wallet is never asked, nothing is owed.
		@Test
		void aDebitTheBankRefusesQueuesNothing() {
			Transaction tx = bankToWallet();
			refundedOn("051");
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("051").build());

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("051");
			verify(walletClient, never()).postTransaction(any());
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aPaidTransferQueuesNothing() {
			Transaction tx = bankToWallet();
			refundedOn("000", "051");
			theBankDebits();
			theWalletAnswers("000");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("000");
			verifyNoInteractions(safTransactionService);
		}

		// The transfer has failed either way. If its refund cannot even be queued here, that must not turn the
		// failure into an error of its own: the transfer ends as the wallet said, and the log says what to check.
		@Test
		void aReversalThatCannotBeQueuedLeavesTheTransferFailedAsTheWalletSaid() {
			Transaction tx = bankToWallet();
			refundedOn("051");
			theBankDebits();
			theWalletAnswers("051");
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("051");
			assertThat(result.getCreditResponseCode()).isEqualTo("051");
		}
	}

	// The first leg took the money and the second was never handed to its upstream at all: the request provably
	// never left this service (no instance, unknown host, connection refused), or something failed here before
	// it could be sent. The second leg cannot have happened, so the first is given back on that fact alone. It
	// used to end failed with the money gone and nothing to give it back.
	@Nested
	@DisplayName("processApprovedTransaction() — a second leg that was never sent gives the first leg back")
	class UnsentSecondLeg {

		private Transaction approved(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			lenient().when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			lenient().when(serviceConfig.isUnsentSecondLegGiveBackEnabled()).thenReturn(true);
			lenient().when(neverLeftProof.holds()).thenReturn(true);
			return tx;
		}

		private Transaction batchEntry(ExtendedType type) {
			Transaction tx = approved(type);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			return tx;
		}

		private TransactionDto answered(String code) {
			return TransactionDto.builder().responseCode(code).upstreamReference("UP-" + code).build();
		}

		// What a call throws when no connection was ever made: the request provably never left.
		private RuntimeException neverLeft(Exception cause) {
			return new RuntimeException("no connection", cause);
		}

		private RuntimeException sentAndNotAnswered() {
			return new RuntimeException("Read timed out", new java.net.SocketTimeoutException("Read timed out"));
		}

		private zw.co.innbucks.online.banking.domain.model.SafTransaction queuedRow() {
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			return saf.getValue();
		}

		private void assertFailedNotHeld(Transaction result) {
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(HeldWalletState.of(result)).isNull();
		}

		// ---- bank to wallet: the bank has debited the account, the wallet is never asked ----

		static java.util.stream.Stream<Exception> neverLeftCauses() {
			return java.util.stream.Stream.of(new ConnectException("Connection refused"),
					new UnknownHostException("veengu-integration"), new java.net.NoRouteToHostException("No route to host"));
		}

		@org.junit.jupiter.params.ParameterizedTest(name = "{0}")
		@org.junit.jupiter.params.provider.MethodSource("neverLeftCauses")
		void aWalletCreditThatCouldNotBeSentGivesTheBankDebitBack(Exception cause) {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(neverLeft(cause));

			Transaction result = service.processApprovedTransaction(tx);

			// Still failed, as it always was: the refund is a separate movement.
			assertFailedNotHeld(result);
			assertThat(result.getDebitResponseCode()).isEqualTo("000");
			assertThat(result.getCreditResponseCode()).as("the wallet gave no answer, so none is recorded").isNull();
			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(row.getTransaction().getId()).isEqualTo(tx.getId());
		}

		// Off, the transfer ends exactly as it used to: failed, nothing queued. (The refund owed is logged.)
		@Test
		void switchedOffNothingIsQueuedForABankToWallet() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(serviceConfig.isUnsentSecondLegGiveBackEnabled()).thenReturn(false);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		// "Never left" is read from the LAST failure of a call. If a request may be sent more than once, an earlier
		// attempt may have reached the wallet — so nothing is given back, whatever the switch says.
		@Test
		void whileARequestMayBeSentMoreThanOnceNothingIsGivenBack() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(neverLeftProof.holds()).thenReturn(false);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void whileARequestMayBeSentMoreThanOnceNoWalletDebitIsGivenBackEither() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(neverLeftProof.holds()).thenReturn(false);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		// ---- a reply that carries no response code is no answer ----
		// TransactionDto ignores fields it does not know, so any JSON at all parses into one: a gateway's own error
		// page arrives as a reply with nothing in it. The upstream was handed the request either way.

		private TransactionDto noCode() {
			return TransactionDto.builder().responseDescription("Bad gateway").build();
		}

		// The dangerous one. The wallet is debited, the bank's reply to the credit has no code. Read as a refusal
		// with no code — which is how back office's own verdict is passed — the wallet debit was given back,
		// although the bank may have credited the account.
		@Test
		void aBankCreditAnsweredWithNoCodeIsHeldAndTheWalletDebitIsNotGivenBack() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenReturn(noCode());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verifyNoInteractions(safTransactionService);
		}

		// It used to finish COMPLETED with no code at all: neither paid nor failed, and nothing told anyone.
		@Test
		void aWalletCreditAnsweredWithNoCodeIsHeld() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenReturn(noCode());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			assertThat(result.getResponseCode()).isEqualTo("009");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aWalletDebitAnsweredWithNoCodeIsHeldAndTheBankIsNeverCredited() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(noCode());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.WALLET_DEBIT_UNCONFIRMED);
			verify(bankClient, never()).postTransaction(any());
		}

		@Test
		void aBankDebitAnsweredWithNoCodeIsHeldAndTheWalletIsNeverCredited() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
			when(bankClient.postTransaction(any())).thenReturn(noCode());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.BANK_DEBIT_UNCONFIRMED);
			verify(walletClient, never()).postTransaction(any());
			verifyNoInteractions(safTransactionService);
		}

		// The same for a transfer that is one request: an internal transfer the bank answers with no code.
		@Test
		void anInternalTransferAnsweredWithNoCodeIsHeld() {
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
			when(bankClient.postTransaction(any())).thenReturn(noCode());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.SingleLegOutcome.isHeld(result)).isTrue();
			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.BANK_TRANSFER_UNCONFIRMED);
		}

		// With holding switched off such a transfer is marked failed at once, as every unanswered one is.
		@Test
		void withHoldingSwitchedOffATransferAnsweredWithNoCodeIsMarkedFailed() {
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenReturn(noCode());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getResponseCode()).isEqualTo("006");
		}

		// A request that left and was not answered may have been carried out. That is a hold, never a refund.
		@Test
		void aWalletCreditThatWasSentAndNotAnsweredIsHeldAndNothingIsGivenBack() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(sentAndNotAnswered());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			verifyNoInteractions(safTransactionService);
		}

		// A reply with nothing in it is no answer at all: the platform was handed the credit and may have made it.
		// It used to be read as a failure of our own, and the transfer shown failed.
		@Test
		void anEmptyReplyToTheWalletCreditIsHeldNotFailed() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenReturn(null);

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			verifyNoInteractions(safTransactionService);
		}

		// The debit itself never left: nothing was taken, nothing is owed.
		@Test
		void aBankDebitThatNeverLeftOwesNothing() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verify(walletClient, never()).postTransaction(any());
			verifyNoInteractions(safTransactionService);
		}

		// Something of our own fails after the debit and before the credit is sent — here, putting the debit on
		// record. The wallet was never asked, so the debit is given back just the same.
		@Test
		void aFailureOfOurOwnBetweenTheDebitAndTheCreditGivesTheDebitBack() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			var failedOnce = new java.util.concurrent.atomic.AtomicBoolean();
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(save -> {
				Transaction saved = save.getArgument(0);
				if ("000".equals(saved.getDebitResponseCode()) && failedOnce.compareAndSet(false, true)) {
					throw new IllegalStateException("database away");
				}
				return saved;
			});
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));

			Transaction result = service.processApprovedTransaction(tx);

			assertFailedNotHeld(result);
			verify(walletClient, never()).postTransaction(any());
			assertThat(queuedRow().getType())
					.isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
		}

		// A batch entry was paid for by its basket's debit. Its share comes back from the bulk pool — while
		// entries are refunded one by one, and not otherwise.
		@Test
		void aBatchEntryWhoseWalletCreditCouldNotBeSentHasItsShareHandedBack() {
			Transaction tx = batchEntry(ExtendedType.BANK_TO_WALLET);
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(walletClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			Transaction result = service.processApprovedTransaction(tx);

			assertFailedNotHeld(result);
			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.BULK_DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			verifyNoInteractions(bankClient);
		}

		@Test
		void aBatchEntryIsLeftToBackOfficeWhileEntriesAreNotRefundedOneByOne() {
			Transaction tx = batchEntry(ExtendedType.BANK_TO_WALLET);
			when(walletClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		// ---- wallet to bank: the wallet has been debited, the bank is never asked ----

		private void walletGiveBackIs(boolean on) {
			lenient().when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(on);
		}

		@org.junit.jupiter.params.ParameterizedTest(name = "{0}")
		@org.junit.jupiter.params.provider.MethodSource("neverLeftCauses")
		void aBankCreditThatCouldNotBeSentGivesTheWalletDebitBack(Exception cause) {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft(cause));

			Transaction result = service.processApprovedTransaction(tx);

			assertFailedNotHeld(result);
			assertThat(result.getDebitResponseCode()).isEqualTo("000");
			assertThat(result.getCreditResponseCode()).isNull();
			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(row.getTransaction().getId()).isEqualTo(tx.getId());
		}

		// The wallet debit is given back by asking the wallet platform to reverse it, which it has to support
		// first. While that is switched off (as it ships) the refund stays back office's, as for a refusal.
		@Test
		void withTheWalletGiveBackOffTheWalletDebitIsLeftToBackOffice() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(false);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void switchedOffNothingIsQueuedForAWalletToBank() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(serviceConfig.isUnsentSecondLegGiveBackEnabled()).thenReturn(false);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		// A batch line's reference is the whole basket's, so a reversal by reference cannot name one line.
		@Test
		void aBatchLinesWalletDebitIsLeftToBackOffice() {
			Transaction tx = batchEntry(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft(new ConnectException("Connection refused")));

			assertFailedNotHeld(service.processApprovedTransaction(tx));
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aBankCreditThatWasSentAndNotAnsweredIsHeldAndNothingIsGivenBack() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(sentAndNotAnswered());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void anEmptyReplyToTheBankCreditIsHeldNotFailed() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			walletGiveBackIs(true);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenReturn(null);

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verifyNoInteractions(safTransactionService);
		}

		// The same for the FIRST leg: an empty reply to the wallet debit means the wallet may have been debited.
		// Held for an answer, and the bank is never credited on the strength of it.
		@Test
		void anEmptyReplyToTheWalletDebitIsHeldAndTheBankIsNeverCredited() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(null);

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.WalletLegOutcome.isHeld(result)).isTrue();
			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.WALLET_DEBIT_UNCONFIRMED);
			verify(bankClient, never()).postTransaction(any());
			verifyNoInteractions(safTransactionService);
		}
	}

	/** Every record about a refund that was published, in order (audit/RefundAudit). */
	private List<AuditEvent> refundRecords() {
		var events = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher, org.mockito.Mockito.atLeast(0)).publish(events.capture());
		return events.getAllValues().stream()
				.filter(event -> event != null && event.getAction().name().startsWith("TRANSACTION_REFUND_"))
				.toList();
	}

	/** The one record that says nothing gives this payment's money back by itself. */
	private AuditEvent theOneRefundRecord(Transaction about) {
		assertThat(refundRecords()).hasSize(1);
		AuditEvent record = refundRecords().get(0);
		assertThat(record.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC);
		assertThat(record.getResult()).isEqualTo(AuditResult.FAILURE);
		assertThat(record.getResourceType()).isEqualTo("Transaction");
		assertThat(record.getResourceId()).isEqualTo(about.getId());
		return record;
	}

	// What becomes of the money a failed payment had already taken is put on the payment's own audit trail. A
	// refund that IS queued is recorded with its row (SafTransactionServiceImpl.post — a mock here); these are
	// the cases with NO row, where the log used to be the only witness.
	//
	// The rule every reason is held to: "owed" only where the second step is KNOWN not to have happened. A refund
	// made by hand on top of a payment that did arrive pays the customer twice, so everywhere else the record
	// says whose records to check first.
	@Nested
	@DisplayName("the audit trail says when a failed payment's money will NOT come back by itself")
	class RefundDecisionsAreAudited {

		private Transaction approved(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			lenient().when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		private Transaction batchEntry(ExtendedType type) {
			Transaction tx = approved(type);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			return tx;
		}

		private TransactionDto answered(String code) {
			return TransactionDto.builder().responseCode(code).upstreamReference("UP-" + code).build();
		}

		private RuntimeException neverLeft() {
			return new RuntimeException("no connection", new ConnectException("Connection refused"));
		}

		/** A request is sent once here, so a request that "never left" really was never seen by the upstream. */
		private void aRequestIsSentOnce() {
			lenient().when(neverLeftProof.holds()).thenReturn(true);
		}

		/** The one record of a refund that was to be queued and whose row could not be written. */
		private AuditEvent theOneFailedQueueing(Transaction about) {
			assertThat(refundRecords()).hasSize(1);
			AuditEvent record = refundRecords().get(0);
			assertThat(record.getAction()).isEqualTo(AuditAction.TRANSACTION_REFUND_QUEUED);
			assertThat(record.getResult()).isEqualTo(AuditResult.FAILURE);
			assertThat(record.getResourceId()).isEqualTo(about.getId());
			return record;
		}

		// ---- bank to wallet: the bank is debited, the wallet says no ----

		// The wallet answers with something nobody listed. After such an answer the credit may still have landed,
		// so the record says what to CHECK and must not say a refund is owed.
		@Test
		void aWalletAnswerNobodyListedIsRecordedAsSomethingToCheck() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenReturn(answered("096"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("096").contains("Check")
					.contains("only if the wallet was NOT credited");
			verifyNoInteractions(safTransactionService);
		}

		// A refund that is queued is recorded with its row, by whoever writes the row. Saying it here as well
		// would record one decision twice — and saying "not automatic" would be untrue.
		@Test
		void aRefundThatIsQueuedIsNotRecordedFromHere() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			verify(safTransactionService).post(any());
			assertThat(refundRecords()).isEmpty();
		}

		// The row could not be written. That is a failed attempt to QUEUE the refund — the failed-transfers job
		// queues it seconds later for a transfer captured in the last two hours — so it is not filed with the
		// payments nothing refunds, where an officer might act on it in between. The reason says when it IS owed.
		@Test
		void aReversalThatCouldNotBeQueuedIsRecordedAsAFailedQueueing() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenReturn(answered("051"));
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			service.processApprovedTransaction(tx);

			assertThat(theOneFailedQueueing(tx).getFailureReason()).contains("could not be queued")
					.contains("if no reversal appears, the customer is owed a manual refund");
		}

		// ---- bank to wallet: the wallet credit could not be sent at all ----

		// The give-back is switched off (the mock's default), and a request is sent once: the credit cannot have
		// happened, so the refund IS owed.
		@Test
		void aBankDebitNothingGivesBackIsRecordedAsOwed() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			aRequestIsSentOnce();
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(neverLeft());

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("wallet credit could not be sent")
					.contains("owed a manual refund");
		}

		// The give-back refuses to act BECAUSE a request may be sent more than once, so "could not be sent" says
		// nothing about an earlier try. The record must not then say what the system has just declined to
		// believe: it says to check.
		@Test
		void whileARequestMayBeSentTwiceTheSameFailureIsRecordedAsSomethingToCheck() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			lenient().when(serviceConfig.isUnsentSecondLegGiveBackEnabled()).thenReturn(true);
			lenient().when(neverLeftProof.holds()).thenReturn(false);
			lenient().when(neverLeftProof.doubt()).thenReturn("a retry is configured");
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(neverLeft());

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("may be sent more than once").contains("Check the wallet platform's records")
					.contains("only if the wallet was NOT credited").doesNotContain("is owed a manual refund");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aBatchEntrysShareNothingHandsBackIsRecordedAsOwed() {
			Transaction tx = batchEntry(ExtendedType.BANK_TO_WALLET);
			aRequestIsSentOnce();
			when(walletClient.postTransaction(any())).thenThrow(neverLeft());

			service.processApprovedTransaction(tx);

			AuditEvent record = theOneRefundRecord(tx);
			assertThat(record.getFailureReason()).contains("batch entry").contains("owed a manual refund of it");
			assertThat(record.getDetails()).containsEntry("batchId", "batch-1");
		}

		// ---- wallet to bank: the wallet is debited, the bank says no ----

		// As it ships: wallet refunds are off and no bank answer is listed as "definitely not credited". So no
		// refusal proves the account was not credited, and the record says to check. Until this was fixed it said
		// "owed a manual refund" after ANY refusal — after 096, "outcome unknown", too.
		@Test
		void aBankRefusalThatDoesNotSayIsRecordedAsSomethingToCheck() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenReturn(answered("096"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("the bank answered the credit 096")
					.contains("Check the bank's records").contains("only if the bank account was NOT credited")
					.doesNotContain("is owed a manual refund");
			verifyNoInteractions(safTransactionService);
		}

		// The bank's answer IS one that means "not credited", and wallet refunds are switched off: now it is owed.
		@Test
		void aBankRefusalThatMeansNotCreditedIsRecordedAsOwedWhileWalletRefundsAreOff() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of("051"));
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("The wallet was debited but the bank declined the credit (051)")
					.contains("owed a manual refund");
		}

		@Test
		void aWalletRefundThatIsQueuedIsNotRecordedFromHere() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of("051"));
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			verify(safTransactionService).post(any());
			assertThat(refundRecords()).isEmpty();
		}

		// There is no net under a wallet refund: nothing else will queue it, so this one IS owed.
		@Test
		void aWalletReversalThatCouldNotBeQueuedIsRecordedAsAFailedQueueing() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of("051"));
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			service.processApprovedTransaction(tx);

			assertThat(theOneFailedQueueing(tx).getFailureReason())
					.contains("the wallet debit's reversal could not be queued").contains("owed a manual refund");
		}

		// ---- wallet to bank: the bank credit could not be sent at all ----

		@Test
		void aWalletDebitNothingGivesBackIsRecordedAsOwed() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			aRequestIsSentOnce();
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft());

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("The wallet was debited but the bank credit could not be sent")
					.contains("owed a manual refund");
		}

		@Test
		void whileARequestMayBeSentTwiceAnUnsentBankCreditIsRecordedAsSomethingToCheck() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			lenient().when(serviceConfig.isUnsentSecondLegGiveBackEnabled()).thenReturn(true);
			lenient().when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			lenient().when(neverLeftProof.doubt()).thenReturn("a retry is configured");
			when(walletClient.postTransaction(any())).thenReturn(answered("000"));
			when(bankClient.postTransaction(any())).thenThrow(neverLeft());

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("may be sent more than once").contains("Check the bank's records")
					.contains("only if the bank account was NOT credited").doesNotContain("is owed a manual refund");
			verifyNoInteractions(safTransactionService);
		}

		// ---- payments that have not failed, or took nothing ----

		// A payment that is held has not failed: there is nothing to say about its refund yet.
		@Test
		void aPaymentThatIsHeldRecordsNothingAboutARefund() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));
			when(walletClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			service.processApprovedTransaction(tx);

			assertThat(refundRecords()).isEmpty();
		}

		// A payment that was refused before any money moved owes nobody anything.
		@Test
		void aPaymentThatTookNoMoneyRecordsNothingAboutARefund() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			assertThat(refundRecords()).isEmpty();
		}

		// ---- a batch entry the BANK was asked to pay out of the pool ----

		private void entriesAreRefundedOn(String... bankAnswers) {
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getBulkEntryRefundResponseCodes()).thenReturn(List.of(bankAnswers));
		}

		// Refused with an answer nobody listed as "definitely not paid": nothing is queued, because the payout
		// may still have been made. Until now that entry ended unpaid without a word anywhere, its share still
		// in the pool. It is said — as something to check, never as a refund to make.
		@Test
		void aPayoutRefusedWithAnAnswerNobodyListedIsRecordedAsSomethingToCheck() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			entriesAreRefundedOn("051");
			when(bankClient.postTransaction(any())).thenReturn(answered("096"));

			service.processApprovedTransaction(tx);

			AuditEvent record = theOneRefundRecord(tx);
			assertThat(record.getFailureReason()).contains("096").contains("Check the bank's records")
					.contains("only if the payout was NOT made");
			assertThat(record.getDetails()).containsEntry("batchId", "batch-1");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aPayoutRefusedWithAListedAnswerIsRecordedByItsRowAlone() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			entriesAreRefundedOn("051");
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			verify(safTransactionService).post(any());
			assertThat(refundRecords()).isEmpty();
		}

		@Test
		void aBatchEntrysRefundThatCouldNotBeQueuedIsRecordedAsAFailedQueueing() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			entriesAreRefundedOn("051");
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));
			when(safTransactionService.post(any())).thenThrow(new IllegalStateException("database away"));

			service.processApprovedTransaction(tx);

			assertThat(theOneFailedQueueing(tx).getFailureReason()).contains("its refund could not be queued")
					.contains("owed a manual refund of it");
		}

		// Off — as it ships — nothing is queued and nothing is logged, as nothing ever was. But the entry's share
		// has left the customer's account and is still with the bank, and its audit trail now says so. With no
		// answer listed, none proves the payout was not made: it is something to check.
		@Test
		void whileEntriesAreNotRefundedARefusedPayoutIsStillRecordedAsSomethingToCheck() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("051")
					.contains("not handed back automatically").contains("only if the payout was NOT made");
			verifyNoInteractions(safTransactionService);
		}

		// Still off — but the bank's "definitely not paid" answers ARE listed (a switch turned off again, say).
		// Then the answer does prove the payout was not made, and the record says so: owed, as the wallet's twin
		// says of a listed wallet answer.
		@Test
		void whileEntriesAreNotRefundedAPayoutRefusedWithAListedAnswerIsRecordedAsOwed() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			when(serviceConfig.getBulkEntryRefundResponseCodes()).thenReturn(List.of("051"));
			when(bankClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("The bank refused the batch entry's payout (051)").contains("owed a manual refund of it");
			verifyNoInteractions(safTransactionService);
		}

		// A payout the bank did not answer is held, and a held entry has not failed.
		@Test
		void aPayoutThatIsHeldRecordsNothing() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			entriesAreRefundedOn("051");
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.SingleLegOutcome.isHeld(result)).isTrue();
			assertThat(refundRecords()).isEmpty();
		}

		@Test
		void aPayoutThatWentThroughRecordsNothing() {
			Transaction tx = batchEntry(ExtendedType.INTERNAL);
			entriesAreRefundedOn("051");
			when(bankClient.postTransaction(any())).thenReturn(answered("000"));

			service.processApprovedTransaction(tx);

			assertThat(refundRecords()).isEmpty();
		}

		// A transfer debited on its own and refused was refused its ONLY movement: nothing was taken.
		@Test
		void aTransferDebitedOnItsOwnAndRefusedRecordsNothing() {
			Transaction tx = approved(ExtendedType.INTERNAL);
			entriesAreRefundedOn("051");
			when(bankClient.postTransaction(any())).thenReturn(answered("096"));

			service.processApprovedTransaction(tx);

			assertThat(refundRecords()).isEmpty();
		}

		// ---- a batch entry whose credit is the WALLET platform's ----

		// A bank-to-wallet entry's credit is the wallet platform's, and what becomes of its money is decided once,
		// where the wallet's answer arrives. It leaves by the same door as a bank payout, and must not be spoken
		// for a second time there.
		@Test
		void aBankToWalletEntryIsSpokenForOnce() {
			Transaction tx = batchEntry(ExtendedType.BANK_TO_WALLET);
			entriesAreRefundedOn("051");
			lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(walletClient.postTransaction(any())).thenReturn(answered("096"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("The wallet platform answered the credit 096");
		}

		// Off — as it ships. The failed-transfers job writes such an entry's row off only for a batch uploaded in
		// the last two hours, and until now a batch approved later than that left no trace of the entry's money
		// at all. It is recorded here, as the wallet's answer arrives, whenever the batch was uploaded.
		@Test
		void whileEntriesAreNotRefundedADeclinedWalletCreditIsRecordedAsOwed() {
			Transaction tx = batchEntry(ExtendedType.BANK_TO_WALLET);
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(walletClient.postTransaction(any())).thenReturn(answered("051"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("The wallet platform declined the batch entry's credit (051)")
					.contains("owed a manual refund of it");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void whileEntriesAreNotRefundedAWalletAnswerNobodyListedIsRecordedAsSomethingToCheck() {
			Transaction tx = batchEntry(ExtendedType.BANK_TO_WALLET);
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(walletClient.postTransaction(any())).thenReturn(answered("096"));

			service.processApprovedTransaction(tx);

			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("096")
					.contains("Check the wallet platform's records").contains("only if the wallet was NOT credited")
					.doesNotContain("is owed a manual refund");
		}
	}

	@Nested
	@DisplayName("processApprovedTransaction() — a wallet leg with an unknown outcome is held")
	class WalletLegHold {

		private Transaction approved(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		private Transaction bulkBankToWalletChild() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			return tx;
		}

		private void assertHeldQuietly(Transaction result) {
			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getProcessed()).isNotNull();
			assertThat(zw.co.innbucks.online.banking.util.WalletLegOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(notificationService);
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		@Test
		void aBulkChildWhoseCreditIsInProgressEndsHeldNotCompleted() {
			Transaction tx = bulkBankToWalletChild();
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("009").responseDescription("Request is still being processed")
					.upstreamReference("consent-123").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			// The consent rides the references the code already writes...
			assertThat(result.getCreditReference()).isEqualTo("consent-123");
			assertThat(result.getUpstreamReference()).isEqualTo("consent-123");
			// ...and never the basket debit's reference, which ties the child back to its funding.
			assertThat(result.getDebitReference()).isEqualTo("BULK-DEBIT-REF");
		}

		// "002" is an ordinary answer, not "still being processed": the line ends as it did before holds existed.
		@Test
		void aCreditAnswered002IsNotHeld() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000").build());
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("002").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("002");
		}

		@Test
		void aWalletDebitAnswered002IsNotHeldAndTheBankIsNeverCredited() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("002").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("002");
			verify(bankClient, never()).postTransaction(any());
		}

		@Test
		void aWalletDebitThatTimedOutIsHeldAndTheBankIsNeverCredited() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			assertThat(result.getDebitResponseCode()).isNull();
			assertThat(result.getDebitReference()).isNull();
			verify(bankClient, never()).postTransaction(any());
		}

		@Test
		void aDefinitiveCreditFailureStillEndsCompletedWithItsCode() {
			Transaction tx = bulkBankToWalletChild();
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("004").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("004");
		}

		// bankers-realm's own "002" on the bank debit: nothing was sent to the wallet, today's handling.
		@Test
		void aBankDebitAnsweringAnInProgressCodeIsNotHeld() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("002").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("002");
			verify(walletClient, never()).postTransaction(any());
		}

		@Test
		void aBankCreditAnsweringAnInProgressCodeIsNotHeld() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000").build());
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("009").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("009");
		}

		// The wallet is debited and the credit may have landed: failing it would invite a re-upload that debits
		// the wallet again. Held for back office to settle against the bank.
		@Test
		void aBankCreditThatTimedOutIsHeldAwaitingTheBank() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000")
					.upstreamReference("DEBIT-REF").build());
			when(bankClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getDebitResponseCode()).isEqualTo("000");
			assertThat(HeldWalletState.of(result)).isEqualTo(HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verify(bankClient, org.mockito.Mockito.times(1)).postTransaction(any());
		}

		@Test
		void aBankCreditThatNeverLeftIsAnOrdinaryFailure() {
			Transaction tx = approved(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000").build());
			when(bankClient.postTransaction(any())).thenThrow(new RuntimeException("refused",
					new ConnectException("Connection refused")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(HeldWalletState.of(result)).isNull();
		}
	}

	// Settling a held line (WalletLegOutcome): every write is one guarded repository UPDATE, so these tests
	// assert WHICH write is issued with WHAT, and the side effects that follow only when it lands.
	@Nested
	@DisplayName("settleHeldWalletLeg() / reconcileHeldWalletTransaction() — a held wallet line's outcome")
	class HeldWalletSettlement {

		private static final String CONSENT = "consent-1";

		private Transaction held(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			tx.setReference("OB-REF");
			tx.setUpstreamReference(CONSENT);
			if (ExtendedType.BANK_TO_WALLET == type) {
				tx.setDebitResponseCode("000");
				tx.setCreditResponseCode("009");
				tx.setCreditReference(CONSENT);
			} else {
				tx.setDebitResponseCode("009");
				tx.setDebitReference(CONSENT);
			}
			return tx;
		}

		private Transaction bulk(Transaction tx) {
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			return tx;
		}

		private Transaction claimed(Transaction tx) {
			tx.setDebitResponseCode("000");
			tx.setCreditResponseCode("009");
			return tx;
		}

		// The row as the guarded UPDATE left it, which the service reloads for its audit record and email.
		private Transaction settled(Transaction held, String code) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setId(held.getId());
			tx.setExtendedType(held.getExtendedType());
			tx.setBatchId(held.getBatchId());
			tx.setReference(held.getReference());
			tx.setStatus(TranStatus.COMPLETED);
			tx.setResponseCode(code);
			return tx;
		}

		private void loads(Transaction... versions) {
			var rest = java.util.Arrays.stream(versions).skip(1).map(Optional::of).toArray(Optional[]::new);
			when(repository.findById(versions[0].getId())).thenReturn(Optional.of(versions[0]), rest);
		}

		private TransactionDto answer(String code, String reference) {
			return TransactionDto.builder().responseCode(code).responseDescription("Answered " + code)
					.upstreamReference(reference).build();
		}

		private void verifyAudited(AuditAction action) {
			verify(auditEventPublisher).publish(argThat(event -> event.getAction() == action));
		}

		// ---- bank-to-wallet ----

		@Test
		void aPaidBankToWalletIsCompletedAuditedAndConfirmed() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx, settled(tx, "000"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("000"), eq("Approved"), eq(CONSENT + ".17"), any()))
					.thenReturn(1);

			var result = service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT + ".17", "Approved");

			assertThat(result).map(Transaction::getStatus).contains(TranStatus.COMPLETED);
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
			verify(userService).get(tx.getInitiatedBy());               // the payment confirmation is sent
			verifyNoInteractions(safTransactionService, bankClient);
			verify(repository, never()).saveAndFlush(any());           // never a put() of a snapshot
		}

		@Test
		void aVerdictWithoutAReferenceOrWordingNeverBlanksTheConsent() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx, settled(tx, "000"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("000"), eq("Approved or completed successfully"),
					eq(CONSENT), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, " ", null)).isPresent();
		}

		@Test
		void aDeclinedIndividualBankToWalletRefundsTheBankDebitWithExactlyOneReversal() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx, settled(tx, "006"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("006"), eq("Unexpected error occurred processing request"),
					eq(CONSENT), any())).thenReturn(1);

			var result = service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, null, null);

			assertThat(result).map(Transaction::getResponseCode).contains("006");
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getValue().getTransaction().getId()).isEqualTo(tx.getId());
			// written with the outcome, in one transaction
			var inOrder = org.mockito.Mockito.inOrder(transactionManager, repository, safTransactionService);
			inOrder.verify(transactionManager).getTransaction(any());
			inOrder.verify(repository).settleHeldBankToWallet(any(), any(), any(), any(), any());
			inOrder.verify(safTransactionService).post(any());
			inOrder.verify(transactionManager).commit(any());
			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());                   // no payment confirmation
		}

		@Test
		void aDeclinedBulkChildWritesTheAbortedBulkReversalAndUsesTheUpstreamsWording() {
			Transaction tx = bulk(held(ExtendedType.BANK_TO_WALLET));
			loads(tx, settled(tx, "006"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("006"), eq("Invalid wallet"), eq(CONSENT), any()))
					.thenReturn(1);

			service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, CONSENT, "Invalid wallet");

			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.BULK_DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(saf.getValue().getResponseDescription()).isEqualTo("Bulk debit reversals are disabled");
			// the basket debit's reference is not this write's to change
			assertThat(saf.getValue().getTransaction().getDebitReference()).isEqualTo("BULK-DEBIT-REF");
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		void aDeclineSomeoneElseAlreadySettledWritesNoReversalAndNoRecord() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx);
			when(repository.settleHeldBankToWallet(any(), any(), any(), any(), any())).thenReturn(0);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, CONSENT, null)).isEmpty();

			verifyNoInteractions(safTransactionService, auditEventPublisher);
		}

		@Test
		void aSecondSettleOfTheSameLineIsANoOp() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			Transaction done = settled(tx, "000");
			loads(tx, done, done);
			when(repository.settleHeldBankToWallet(any(), any(), any(), any(), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null)).isPresent();
			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, CONSENT, null)).isEmpty();

			verify(repository, org.mockito.Mockito.times(1)).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void inProgressWritesNothing() {
			assertThat(service.settleHeldWalletLeg("tx-1", WalletLegVerdict.IN_PROGRESS, CONSENT, null)).isEmpty();
			assertThat(service.settleHeldWalletLeg("tx-1", null, CONSENT, null)).isEmpty();

			verifyNoInteractions(repository, safTransactionService, bankClient, walletClient, auditEventPublisher);
		}

		// ---- wallet-to-bank ----

		@Test
		void aDeclinedWalletDebitCompletesWithNoReversalAndNoBankCall() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx, settled(tx, "006"));
			when(repository.settleHeldWalletToBankDebit(eq(tx.getId()), eq("006"), eq("Insufficient funds"), eq(CONSENT),
					any())).thenReturn(1);

			var result = service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, null, "Insufficient funds");

			assertThat(result).map(Transaction::getResponseCode).contains("006");
			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verifyNoInteractions(bankClient, safTransactionService);
		}

		@Test
		void aPaidWalletDebitClaimsAndSendsTheBankCreditOnceAsTheDispatchWould() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			tx.setBeneficiaryDetailsOnStatement(true);
			tx.setImttWaived(true);
			loads(tx, settled(tx, "000"));
			when(repository.claimHeldWalletToBankCredit(eq(tx.getId()), eq("Approved"), eq(CONSENT + ".17"), any()))
					.thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("000", "BR-REF"));
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("000"), eq("Answered 000"), eq("BR-REF"),
					eq("BR-REF"), any())).thenReturn(1);

			var result = service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT + ".17", "Approved");

			assertThat(result).map(Transaction::getStatus).contains(TranStatus.COMPLETED);
			var credit = ArgumentCaptor.forClass(TransactionDto.class);
			verify(bankClient, org.mockito.Mockito.times(1)).postTransaction(credit.capture());
			assertThat(credit.getValue().getReference()).isEqualTo("OB-REF");
			assertThat(credit.getValue().getSourceAccount()).isNull();
			assertThat(credit.getValue().getDestinationAccount()).isEqualTo(tx.getBeneficiaryAccount());
			assertThat(credit.getValue().getChannel()).isEqualTo(zw.co.innbucks.core.dto.enums.Channel.WEB);
			assertThat(credit.getValue().getAdditionalData()).isEmpty();
			assertThat(credit.getValue().getNarration()).isEqualTo("Test transfer - Jane Doe");
			assertThat(credit.getValue().getTransactionType()).isEqualTo(TransactionTypeDto.TRANSFER);
			assertThat(credit.getValue().getExtendedType()).isEqualTo(ExtendedTypeDto.WALLET_TO_BANK);
			assertThat(credit.getValue().getAmount())
					.isEqualTo(zw.co.innbucks.core.util.TransactionUtil.getAmountInMinorCurrency(tx.getAmount()));
			// claimed before the credit is sent, settled after it answers
			var inOrder = org.mockito.Mockito.inOrder(repository, bankClient);
			inOrder.verify(repository).claimHeldWalletToBankCredit(any(), any(), any(), any());
			inOrder.verify(bankClient).postTransaction(any());
			inOrder.verify(repository).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			verifyNoInteractions(walletClient);                       // never a second wallet debit
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
			verify(userService).get(tx.getInitiatedBy());
		}

		@Test
		void aLostCreditClaimSendsNothing() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx);
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(0);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null)).isEmpty();

			verifyNoInteractions(bankClient, auditEventPublisher);
		}

		@Test
		void aBankCreditThatThrowsLeavesTheLineClaimedAndUnsent() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			Transaction stillClaimed = claimed(held(ExtendedType.WALLET_TO_BANK));
			stillClaimed.setId(tx.getId());
			loads(tx, stillClaimed);
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out"));

			var result = service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null);

			assertThat(result).map(Transaction::getStatus).contains(TranStatus.PROCESSING);
			verify(bankClient, org.mockito.Mockito.times(1)).postTransaction(any());
			verify(repository, never()).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			verifyNoInteractions(auditEventPublisher);
		}

		@Test
		void aBankDeclineOfTheResumedCreditSettlesWithTheBanksCodeAndNoConfirmation() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx, settled(tx, "051"));
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("051", null));
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("051"), eq("Answered 051"), eq(null),
					eq(CONSENT), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null))
					.map(Transaction::getResponseCode).contains("051");

			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());
		}

		@Test
		void aBankAnswerAfterTheLineWasSettledElsewhereWritesNothingMore() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx, settled(tx, "000"));
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("000", "BR-REF"));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(0);

			service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null);

			verifyNoInteractions(auditEventPublisher);
		}

		@Test
		void aClaimedCreditConfirmedByHandCompletesWithoutCallingTheBank() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, settled(tx, "000"));
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("000"), eq("Credit confirmed"), eq("BR-9"),
					eq("BR-9"), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, "BR-9", "Credit confirmed"))
					.isPresent();

			verifyNoInteractions(bankClient, walletClient);
			verify(repository, never()).claimHeldWalletToBankCredit(any(), any(), any(), any());
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
		}

		@Test
		void aClaimedCreditDeclinedByHandStoresTheHouseFailureWordingNotTheRefundNote() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, settled(tx, "006"));
			// The description is customer-visible: the refund owed is back office's, not the customer's to read.
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("006"),
					eq("Unexpected error occurred processing request"), any(), any(), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, null, "whatever"))
					.isPresent();

			verifyNoInteractions(bankClient, safTransactionService);
			verifyAudited(AuditAction.TRANSACTION_FAILED);
		}

		// ---- the wallet debit of a wallet-to-bank whose bank credit did not happen ----

		private void giveBackSwitchedOnTrusting(String... bankAnswers) {
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of(bankAnswers));
		}

		private void verifyOneReversalWrittenWithTheOutcome(Transaction tx) {
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getValue().getTransaction().getId()).isEqualTo(tx.getId());
			// The refund exists the moment the failure is visible, or neither does.
			var inOrder = org.mockito.Mockito.inOrder(transactionManager, repository, safTransactionService);
			inOrder.verify(transactionManager).getTransaction(any());
			inOrder.verify(repository).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			inOrder.verify(safTransactionService).post(any());
			inOrder.verify(transactionManager).commit(any());
		}

		@Test
		void aResumedCreditTheBankRefusesWithATrustedAnswerRefundsTheWalletWithTheOutcome() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx, settled(tx, "051"));
			giveBackSwitchedOnTrusting("051");
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("051", null));
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("051"), eq("Answered 051"), eq(null),
					eq(CONSENT), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null))
					.map(Transaction::getResponseCode).contains("051");

			verifyOneReversalWrittenWithTheOutcome(tx);
		}

		@Test
		void aResumedCreditRefusedWithAnAnswerNobodyListedRefundsNothing() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx, settled(tx, "096"));
			giveBackSwitchedOnTrusting("051");
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("096", null));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null);

			verifyNoInteractions(safTransactionService);
		}

		// Back office looked at the bank's records: there is no bank answer to weigh, so no list applies.
		@Test
		void aClaimedCreditDeclinedByHandRefundsTheWalletWithTheOutcomeWhenSwitchedOn() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, settled(tx, "006"));
			giveBackSwitchedOnTrusting();
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("006"),
					eq("Unexpected error occurred processing request"), any(), any(), any())).thenReturn(1);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, null, "whatever")).isPresent();

			verifyOneReversalWrittenWithTheOutcome(tx);
			verifyNoInteractions(bankClient);
		}

		@Test
		void aDeclineSomeoneElseAlreadySettledRefundsNothing() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, tx);
			giveBackSwitchedOnTrusting();
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(0);

			service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, null, null);

			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aClaimedBatchLineDeclinedByHandIsNeverRefundedAutomatically() {
			Transaction tx = bulk(claimed(held(ExtendedType.WALLET_TO_BANK)));
			loads(tx, settled(tx, "006"));
			giveBackSwitchedOnTrusting();
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, null, null);

			verifyNoInteractions(safTransactionService);
		}

		// The audit record is where a refund is kept. Queued or owed by hand, never both and never neither —
		// and the screen is told, so an officer is not asked to refund by hand what is already on its way.
		@Test
		void aBankCreditDeclinedByHandRecordsItsRefundAsQueuedAndTellsTheScreen() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			Transaction failed = settled(tx, "006");
			failed.setDebitResponseCode("000");
			loads(tx, tx, failed);
			giveBackSwitchedOnTrusting();
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the bank statement", true, HeldWalletState.BANK_CREDIT_UNCONFIRMED);

			assertThat(result.isWalletRefundAutomatic()).isTrue();
			assertThat(auditedSettle()).containsEntry("refundQueued", true).doesNotContainKey("owedManualRefund");
			// As the audit trail STORES it: a detail whose name looks like an account or a credential is masked,
			// and a masked "true" reads "****" — which would leave the record saying nothing.
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("refundQueued", true);
			verify(safTransactionService).post(any());
		}

		@Test
		void switchedOffABankCreditDeclinedByHandIsStillOwedByHand() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			Transaction failed = settled(tx, "006");
			failed.setDebitResponseCode("000");
			loads(tx, tx, failed);
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the bank statement", true, HeldWalletState.BANK_CREDIT_UNCONFIRMED);

			assertThat(result.isWalletRefundAutomatic()).isFalse();
			// back office itself established that the credit did not happen: that IS knowing, so it is owed
			assertThat(result.isRefundToCheckFirst()).isFalse();
			assertThat(auditedSettle()).containsEntry("owedManualRefund", true)
					.doesNotContainKeys("refundQueued", "refundToCheckFirst");
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("owedManualRefund", true);
			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("The wallet was debited but the bank credit did not happen").contains("owed a manual refund");
			verifyNoInteractions(safTransactionService);
		}

		// After a wallet debit confirmed by hand, the bank's own refusal of the resumed credit decides.
		@Test
		void aResumedCreditRefusedAfterAHandSettleRecordsTheQueuedRefundOnlyForATrustedAnswer() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			Transaction declined = settled(tx, "051");
			declined.setDebitResponseCode("000");
			loads(tx, tx, declined);
			giveBackSwitchedOnTrusting("051");
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("051", null));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Debited", true,
					HeldWalletState.WALLET_DEBIT_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("051");
			assertThat(result.isWalletRefundAutomatic()).isTrue();
			assertThat(auditedSettle()).containsEntry("refundQueued", true).doesNotContainKey("owedManualRefund");
		}

		// The screen words "the bank account was not credited" from this, before the officer chooses.
		@Test
		void theQueueSaysWhichUncreditedWalletToBankWouldBeRefundedAutomatically() {
			Transaction single = claimed(held(ExtendedType.WALLET_TO_BANK));
			Transaction batchLine = bulk(claimed(held(ExtendedType.WALLET_TO_BANK)));
			Transaction otherWay = held(ExtendedType.BANK_TO_WALLET);
			when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);
			when(repository.findHeldPayments(any())).thenReturn(
					new org.springframework.data.domain.PageImpl<>(List.of(single, batchLine, otherWay)));

			var rows = service.getHeldWalletTransfers(org.springframework.data.domain.PageRequest.of(0, 10)).getContent();

			assertThat(rows).extracting(zw.co.innbucks.online.banking.domain.dto.HeldWalletTransferDto::isWalletRefundAutomatic)
					.containsExactly(true, false, false);
		}

		@Test
		void aLineThatIsNoLongerHeldIsNeverWritten() {
			Transaction tx = settled(held(ExtendedType.BANK_TO_WALLET), "000");
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			loads(tx);

			assertThat(service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.DECLINED, CONSENT, null)).isEmpty();

			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService, auditEventPublisher);
		}

		// ---- by hand: the back-office queue ----

		@SuppressWarnings("unchecked")
		private java.util.Map<String, Object> auditedSettle() {
			ArgumentCaptor<java.util.Map<String, Object>> details = ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.WALLET_OUTCOME_SETTLED), eq("Transaction"),
					any(), details.capture());
			return details.getValue();
		}

		@Test
		void aHandSettleWithoutAVerdictOrAReasonIsRefusedBeforeAnythingIsRead() {
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand("tx-1", WalletLegVerdict.IN_PROGRESS, "checked", true, null))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class);
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand("tx-1", null, "checked", true, null))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class);
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand("tx-1", WalletLegVerdict.PAID, "  ", true, null))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("reason is required");
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand("tx-1", WalletLegVerdict.PAID, "x".repeat(501), true, null))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("500 characters");

			verifyNoInteractions(repository, auditEventPublisher);
		}

		// Nothing in the system knows the outcome (that is why the line is in the queue), so a verdict given
		// without looking is refused, and the refusal is recorded BEFORE the throw.
		@Test
		void anUnverifiedHandSettleIsAuditedAsDeniedAndWritesNothing() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED, "checked", false, HeldWalletState.WALLET_CREDIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("wallet platform");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.WALLET_OUTCOME_SETTLED), any(),
					argThat(details -> details.get("state") == zw.co.innbucks.online.banking.util.HeldWalletState.WALLET_CREDIT_UNCONFIRMED
							&& "checked".equals(details.get("reason"))));
			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verify(auditEventPublisher, never()).publishSuccess(any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void anUnverifiedSettleOfAClaimedBankCreditPointsTheOfficerAtTheBank() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "checked", false, HeldWalletState.BANK_CREDIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("bank's records");
			verify(repository, never()).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
		}

		@Test
		void aHandSettleOfALineNoLongerHeldIsRefused() {
			Transaction tx = settled(held(ExtendedType.BANK_TO_WALLET), "000");
			tx.setExtendedType(ExtendedType.BANK_TO_WALLET);
			loads(tx);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "checked", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This transfer is no longer awaiting an outcome");
			verifyNoInteractions(auditEventPublisher);
		}

		// Two officers, or the enquiry and an officer, on the same line: the guarded write lets one through.
		@Test
		void aHandSettleThatLosesTheRaceIsRefusedAndNotAudited() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx, tx);
			when(repository.settleHeldBankToWallet(any(), any(), any(), any(), any())).thenReturn(0);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "checked", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This transfer is no longer awaiting an outcome");
			verify(auditEventPublisher, never()).publishSuccess(any(), any(), any(), any());
		}

		@Test
		void aWalletCreditConfirmedByHandCompletesTheLineAndRecordsWhoDecidedAndWhy() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			tx.setReconciliationAttempts(45);
			loads(tx, tx, settled(tx, "000"));
			// the house wording, never the officer's reason: the customer sees this description
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("000"), eq("Approved or completed successfully"),
					eq(CONSENT), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "  Seen on the wallet platform ", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED);

			assertThat(result.getState()).as("settled, so no longer held").isNull();
			assertThat(result.getResponseCode()).isEqualTo("000");
			var details = auditedSettle();
			assertThat(details).containsEntry("verdict", WalletLegVerdict.PAID)
					.containsEntry("reason", "Seen on the wallet platform")
					.containsEntry("verified", true)
					.containsEntry("state", zw.co.innbucks.online.banking.util.HeldWalletState.WALLET_CREDIT_UNCONFIRMED)
					.containsEntry("reference", "OB-REF")
					.containsEntry("amount", tx.getAmount())
					.containsEntry("currency", tx.getCurrency())
					.containsEntry("clientId", tx.getClientId())
					.containsEntry("enquiryAttempts", 45)
					.containsEntry("outcomeCode", "000")
					.containsEntry("stillHeld", false);
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);            // the settle's own outcome record
		}

		@Test
		void aWalletDebitDeclinedByHandFailsTheLineAndNamesItsState() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			loads(tx, tx, settled(tx, "006"));
			when(repository.settleHeldWalletToBankDebit(eq(tx.getId()), eq("006"),
					eq("Unexpected error occurred processing request"), eq(CONSENT), any())).thenReturn(1);

			service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED, "Not on the wallet platform", true, HeldWalletState.WALLET_DEBIT_UNCONFIRMED);

			assertThat(auditedSettle()).containsEntry("state",
					zw.co.innbucks.online.banking.util.HeldWalletState.WALLET_DEBIT_UNCONFIRMED);
			verifyNoInteractions(bankClient, safTransactionService);
		}

		@Test
		void aBankCreditConfirmedByHandNamesItsStateAndNeverCallsTheBank() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, tx, settled(tx, "000"));
			when(repository.settleWalletToBankCredit(eq(tx.getId()), eq("000"), eq("Approved or completed successfully"),
					any(), any(), any())).thenReturn(1);

			service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "On the bank statement", true, HeldWalletState.BANK_CREDIT_UNCONFIRMED);

			assertThat(auditedSettle()).containsEntry("state",
					zw.co.innbucks.online.banking.util.HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verifyNoInteractions(bankClient);
		}

		// A confirmed wallet debit sends the bank credit at once; with no answer the line stays held, now on the
		// bank, and the officer is told so rather than seeing it "settled".
		@Test
		void aWalletDebitConfirmedByHandWhoseBankCreditGetsNoAnswerComesBackAwaitingTheBank() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			Transaction stillClaimed = claimed(held(ExtendedType.WALLET_TO_BANK));
			stillClaimed.setId(tx.getId());
			loads(tx, tx, stillClaimed);
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out"));

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Debited", true, HeldWalletState.WALLET_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isEqualTo(zw.co.innbucks.online.banking.util.HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			assertThat(auditedSettle()).containsEntry("stillHeld", true)
					.containsEntry("state", zw.co.innbucks.online.banking.util.HeldWalletState.WALLET_DEBIT_UNCONFIRMED);
		}

		// The bank declined the resumed credit: settled, but the wallet was debited. The screen reads the final
		// code off the answer; what becomes of the wallet debit is in the audit trail, never on the customer's
		// transaction. As it ships no bank answer is listed as "definitely not credited", so a refusal does not
		// show whether the account was credited: the answer, the settle's record and the payment's own trail all
		// say to CHECK. They used to say "owed" — after "outcome unknown" too.
		@Test
		void aWalletDebitConfirmedByHandWhoseBankCreditIsDeclinedReturnsTheBanksCodeAndSaysToCheck() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			Transaction declined = settled(tx, "051");
			declined.setDebitResponseCode("000");
			loads(tx, tx, declined);
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("051", null));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Debited", true,
					HeldWalletState.WALLET_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isNull();
			assertThat(result.getResponseCode()).isEqualTo("051");
			assertThat(result.isWalletRefundAutomatic()).isFalse();
			assertThat(result.isRefundToCheckFirst()).isTrue();
			assertThat(auditedSettle()).containsEntry("refundToCheckFirst", true).containsEntry("stillHeld", false)
					.doesNotContainKeys("owedManualRefund", "refundQueued");
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("refundToCheckFirst", true);
			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("the bank answered the credit 051")
					.contains("only if the bank account was NOT credited").doesNotContain("is owed a manual refund");
		}

		// The bank's answer IS one listed as "definitely not credited" (wallet refunds themselves are off): now
		// the refund is owed, and all three say so.
		@Test
		void aBankAnswerThatMeansNotCreditedLeavesTheRefundOwedByHand() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			Transaction declined = settled(tx, "051");
			declined.setDebitResponseCode("000");
			loads(tx, tx, declined);
			when(serviceConfig.getReverseWalletDebitResponseCodes()).thenReturn(List.of("051"));
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(answer("051", null));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Debited", true,
					HeldWalletState.WALLET_DEBIT_UNCONFIRMED);

			assertThat(result.isRefundToCheckFirst()).isFalse();
			assertThat(auditedSettle()).containsEntry("owedManualRefund", true)
					.doesNotContainKeys("refundToCheckFirst", "refundQueued");
			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("the bank declined the credit (051)").contains("owed a manual refund");
		}

		// A reply with no result code says neither yes nor no. Read as a refusal it would refund the wallet —
		// "no code" is what the refund rule takes for back office having established the outcome — on a credit
		// the bank may well have made. It is no answer: the line stays claimed, for back office to confirm.
		@Test
		void aBankReplyWithNoCodeToTheResumedCreditIsNoAnswerAndRefundsNothing() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			Transaction stillClaimed = claimed(held(ExtendedType.WALLET_TO_BANK));
			stillClaimed.setId(tx.getId());
			loads(tx, tx, stillClaimed);
			lenient().when(serviceConfig.isWalletDebitReversalEnabled()).thenReturn(true);   // the refund it must not start
			when(repository.claimHeldWalletToBankCredit(any(), any(), any(), any())).thenReturn(1);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().build());

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Debited", true,
					HeldWalletState.WALLET_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isEqualTo(zw.co.innbucks.online.banking.util.HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verify(repository, never()).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
			assertThat(refundRecords()).isEmpty();
			assertThat(auditedSettle()).containsEntry("stillHeld", true)
					.doesNotContainKeys("refundQueued", "owedManualRefund", "refundToCheckFirst");
		}

		@Test
		void aBankCreditPaidByHandOwesNoRefund() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			Transaction paid = settled(tx, "000");
			paid.setDebitResponseCode("000");
			loads(tx, tx, paid);
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "On the bank statement", true,
					HeldWalletState.BANK_CREDIT_UNCONFIRMED);

			assertThat(auditedSettle()).doesNotContainKey("owedManualRefund");
		}

		// The officer checked the wallet for its debit; meanwhile the debit was confirmed and the bank credit is
		// now the question. Their PAID must not be applied to a bank credit nobody checked.
		@Test
		void aHandSettleOfAPaymentWhoseStateMovedSinceItWasCheckedIsRefusedAndAuditedAsDenied() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Debited",
					true, HeldWalletState.WALLET_DEBIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This payment has changed since you opened it. Reload and check it again.");

			verify(auditEventPublisher).publishDenied(eq(AuditAction.WALLET_OUTCOME_SETTLED), any(),
					argThat(details -> details.get("state") == HeldWalletState.BANK_CREDIT_UNCONFIRMED
							&& details.get("expectedState") == HeldWalletState.WALLET_DEBIT_UNCONFIRMED));
			verify(repository, never()).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			verifyNoInteractions(bankClient);
		}

		@Test
		void aHandSettleOfThePaymentInTheStateTheOfficerCheckedProceeds() {
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, tx, settled(tx, "000"));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);

			service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "On the bank statement", true,
					HeldWalletState.BANK_CREDIT_UNCONFIRMED);

			assertThat(auditedSettle()).containsEntry("expectedState", HeldWalletState.BANK_CREDIT_UNCONFIRMED);
			verify(auditEventPublisher, never()).publishDenied(any(), any(), any());
		}

		// While the enquiry still asks, "not on the wallet platform" can be true only for now.
		@Test
		void aWalletLineTheJobIsStillCheckingCannotBeSettledByHand() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			tx.setReconciliationAttempts(3);
			loads(tx);
			when(serviceConfig.isWalletOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the wallet platform", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This payment is still being checked automatically. It can be settled here once "
							+ "those checks stop.");

			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService, auditEventPublisher);
		}

		@Test
		void theQueueMarksTheWalletLinesTheJobIsStillChecking() {
			Transaction checked = held(ExtendedType.BANK_TO_WALLET);
			checked.setReconciliationAttempts(3);
			Transaction pastCap = held(ExtendedType.BANK_TO_WALLET);
			pastCap.setReconciliationAttempts(45);
			Transaction noConsent = held(ExtendedType.BANK_TO_WALLET);
			noConsent.setUpstreamReference(null);
			Transaction claimedCredit = claimed(held(ExtendedType.WALLET_TO_BANK));
			Transaction debitQuestion = held(ExtendedType.WALLET_TO_BANK);
			when(repository.findHeldPayments(any())).thenReturn(new org.springframework.data.domain.PageImpl<>(
					List.of(checked, pastCap, noConsent, claimedCredit, debitQuestion)));
			when(serviceConfig.isWalletOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);

			var page = service.getHeldWalletTransfers(org.springframework.data.domain.PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(dto -> dto.isCheckingAutomatically())
					.containsExactly(true, false, false, false, true);
		}

		@Test
		void withTheWalletEnquiryOffNoWalletLineIsBeingChecked() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			when(repository.findHeldPayments(any())).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(tx)));

			var page = service.getHeldWalletTransfers(org.springframework.data.domain.PageRequest.of(0, 10));

			assertThat(page.getContent().get(0).isCheckingAutomatically()).isFalse();
		}

		// A receipt settled by back office is the CLIENT's: named after the client, never the bank, and the
		// officer is not copied on the customer's email.
		@Test
		void aHandSettledReceiptNamesTheClientAndDoesNotCopyTheOfficer() {
			MockSecurityContext.setCurrentUser(officer("officer@bank.example", "bank-participant"));
			Transaction tx = claimed(held(ExtendedType.WALLET_TO_BANK));
			loads(tx, tx, settled(tx, "000"));
			when(repository.settleWalletToBankCredit(any(), any(), any(), any(), any(), any())).thenReturn(1);
			stubReceiptRecipients();

			service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "On the bank statement", true,
					HeldWalletState.BANK_CREDIT_UNCONFIRMED);

			var cc = ArgumentCaptor.forClass(String[].class);
			var subject = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(eq(new String[]{"initiator@client.example"}), cc.capture(), any(),
					subject.capture(), any(), any(), any());
			assertThat(cc.getValue()).doesNotContain("officer@bank.example");
			assertThat(subject.getValue()).endsWith("| Acme Holdings").doesNotContain("Bank Of Innbucks");
		}

		@Test
		void anApproverOfTheSameClientIsStillCopiedOnTheReceipt() {
			MockSecurityContext.setCurrentUser(officer("approver@client.example", TestFixtures.CLIENT_ID));
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx, settled(tx, "000"));
			when(repository.settleHeldBankToWallet(any(), any(), any(), any(), any())).thenReturn(1);
			stubReceiptRecipients();

			service.settleHeldWalletLeg(tx.getId(), WalletLegVerdict.PAID, CONSENT, null);

			var cc = ArgumentCaptor.forClass(String[].class);
			verify(notificationService).sendEmail(eq(new String[]{"initiator@client.example"}), cc.capture(), any(),
					any(), any(), any(), any());
			assertThat(cc.getValue()).contains("approver@client.example");
		}

		private zw.co.innbucks.online.banking.domain.model.AuthenticatedUser officer(String email, String participantId) {
			var user = TestFixtures.authenticatedUser();
			user.setEmail(email);
			user.setParticipantId(participantId);
			user.setParticipantName("Bank Of Innbucks");
			return user;
		}

		private void stubReceiptRecipients() {
			var initiator = TestFixtures.user();
			initiator.setEmail("initiator@client.example");
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.of(initiator));
			Participant client = new Participant();
			client.setName("Acme Holdings");
			when(participantService.get(TestFixtures.CLIENT_ID)).thenReturn(Optional.of(client));
		}

		@Test
		void theQueueCarriesEachLinesStateAndItsClientsNameReadOncePerClient() {
			Transaction credit = held(ExtendedType.BANK_TO_WALLET);
			Transaction debit = held(ExtendedType.WALLET_TO_BANK);
			debit.setId("tx-2");
			when(repository.findHeldPayments(any())).thenReturn(
					new org.springframework.data.domain.PageImpl<>(List.of(credit, debit)));
			Participant client = new Participant();
			client.setName("Acme Holdings");
			when(participantService.get(credit.getClientId())).thenReturn(Optional.of(client));

			var page = service.getHeldWalletTransfers(org.springframework.data.domain.PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(dto -> dto.getStateLabel())
					.containsExactly("Wallet credit not confirmed", "Wallet debit not confirmed");
			assertThat(page.getContent()).extracting(dto -> dto.getClientName())
					.containsOnly("Acme Holdings");
			verify(participantService, org.mockito.Mockito.times(1)).get(credit.getClientId());
		}

		// ---- the enquiry ----

		@Test
		void theBankToWalletEnquiryAsksForThisConsentAndSettlesOnItsVerdict() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			loads(tx, settled(tx, "000"));
			when(serviceConfig.getBankToWalletSuspense()).thenReturn("B2W-SUSPENSE");
			when(walletClient.postTransaction(any())).thenReturn(answer("000", CONSENT + ".17"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("000"), eq("Answered 000"), eq(CONSENT + ".17"),
					any())).thenReturn(1);

			assertThat(service.reconcileHeldWalletTransaction(tx)).isPresent();

			var enquiry = ArgumentCaptor.forClass(TransactionDto.class);
			verify(walletClient).postTransaction(enquiry.capture());
			var sent = enquiry.getValue();
			assertThat(sent.getTransactionType()).isEqualTo(TransactionTypeDto.ENQUIRY);
			assertThat(sent.getExtendedType()).isEqualTo(ExtendedTypeDto.TRANSACTION);
			assertThat(sent.getMessageType()).isEqualTo(zw.co.innbucks.core.dto.enums.MessageType.REQUEST);
			assertThat(sent.getChannel()).isEqualTo(zw.co.innbucks.core.dto.enums.Channel.WEB);
			assertThat(sent.getReference()).isEqualTo("OB-REF");
			assertThat(sent.getOriginalReference()).isEqualTo("OB-REF");
			assertThat(sent.getOriginalUpstreamReference()).isEqualTo(CONSENT);
			assertThat(sent.getSourceAccount()).isEqualTo("B2W-SUSPENSE");
			assertThat(sent.getDestinationAccount()).isEqualTo(tx.getBeneficiaryAccount());
			assertThat(sent.getAmount())
					.isEqualTo(zw.co.innbucks.core.util.TransactionUtil.getAmountInMinorCurrency(tx.getAmount()));
			assertThat(sent.getAdditionalData()).isEmpty();
		}

		@Test
		void theWalletToBankEnquiryCarriesTheWalletAccountAndParticipant() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			when(serviceConfig.getWalletToBankParticipantId()).thenReturn("wtb-participant");
			when(walletClient.postTransaction(any())).thenReturn(answer("009", CONSENT));

			assertThat(service.reconcileHeldWalletTransaction(tx)).isEmpty();

			var enquiry = ArgumentCaptor.forClass(TransactionDto.class);
			verify(walletClient).postTransaction(enquiry.capture());
			assertThat(enquiry.getValue().getSourceAccount()).isEqualTo(tx.getSourceAccount());
			assertThat(enquiry.getValue().getParticipantId()).isEqualTo("wtb-participant");
			verifyNoInteractions(repository);                          // still in progress: nothing read or written
		}

		@Test
		void anAnswerAboutAnotherLineOrAFailedEnquiryLeavesTheLineHeld() {
			Transaction tx = held(ExtendedType.BANK_TO_WALLET);
			when(walletClient.postTransaction(any()))
					.thenReturn(answer("000", "consent-OTHER.17"))
					.thenThrow(new RuntimeException("Read timed out"));

			assertThat(service.reconcileHeldWalletTransaction(tx)).isEmpty();
			assertThat(service.reconcileHeldWalletTransaction(tx)).isEmpty();

			verifyNoInteractions(repository, safTransactionService);
		}

		// The enquiry's verdict is the WALLET's. A credit claimed meanwhile (back office acting on the same
		// line) is in flight at the bank: the wallet's PAID must not be read as the bank credit's.
		@Test
		void theEnquiryNeverSettlesACreditClaimedMeanwhile() {
			Transaction tx = held(ExtendedType.WALLET_TO_BANK);
			when(walletClient.postTransaction(any())).thenReturn(answer("000", CONSENT));
			Transaction claimedNow = claimed(held(ExtendedType.WALLET_TO_BANK));
			claimedNow.setId(tx.getId());
			when(repository.findById(tx.getId())).thenReturn(Optional.of(claimedNow));

			assertThat(service.reconcileHeldWalletTransaction(tx)).isEmpty();

			verify(repository, never()).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			verify(repository, never()).claimHeldWalletToBankCredit(any(), any(), any(), any());
			verifyNoInteractions(bankClient);
		}
	}

	private static Transaction utilityPayment() {
		Transaction tx = TestFixtures.transferTransaction();
		tx.setType(TranType.UTILITY);
		tx.setExtendedType(ExtendedType.PAYMENT);
		tx.setProvider("Econet");
		tx.setProviderProduct("AIRTIME");
		tx.setBeneficiaryAccount("0772000000");
		return tx;
	}

	// A transfer that is ONE request to the bank (or, paid from a wallet, to the wallet platform) and that the
	// upstream never answered. It may have gone through, and nothing here can ask afterwards — so it is held
	// (SingleLegOutcome), never called failed: "failed" is what makes a customer, a batch re-upload or a
	// standing-order retry pay a second time.
	@Nested
	@DisplayName("processApprovedTransaction() — a transfer the bank was sent and never answered is held")
	class UnansweredTransferHold {

		private Transaction approved(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		private void holdSwitchedOn() {
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
		}

		// What Feign throws when the request was written and no reply came back in time.
		private RuntimeException timedOut() {
			return new RuntimeException("Read timed out", new java.net.SocketTimeoutException("Read timed out"));
		}

		// What it throws when no connection was ever made: the request provably never left.
		private RuntimeException neverLeft() {
			return new RuntimeException("refused", new ConnectException("Connection refused"));
		}

		private void assertHeldQuietly(Transaction result, HeldWalletState state) {
			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			assertThat(result.getProcessed()).isNotNull();
			assertThat(HeldWalletState.of(result)).isEqualTo(state);
			// PROCESSING is not an outcome: no confirmation, no failure record, nothing refunded.
			verifyNoInteractions(notificationService, safTransactionService);
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		private void assertFailedAsBefore(Transaction result) {
			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(result.getResponseDescription()).isEqualTo("Unexpected error occurred processing request");
			assertThat(HeldWalletState.of(result)).isNull();
		}

		@ParameterizedTest
		@EnumSource(value = ExtendedType.class, names = {"INTERNAL", "OWN_ACCOUNT", "RTGS"})
		void aTransferTheBankNeverAnsweredIsHeldNotFailed(ExtendedType type) {
			holdSwitchedOn();
			Transaction tx = approved(type);
			when(bankClient.postTransaction(any())).thenThrow(timedOut());

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);
			assertThat(zw.co.innbucks.online.banking.util.SingleLegOutcome.isHeld(result)).isTrue();
			// Sent once. Sending it again is a second payment.
			verify(bankClient, org.mockito.Mockito.times(1)).postTransaction(any());
			// An RTGS nobody has confirmed must not tell the receiving bank to credit anyone.
			assertThat(result.getNotificationStatus()).isNotEqualTo(NotificationStatus.PENDING);
		}

		// A wallet-to-wallet transfer is one request too — to the wallet platform, whose records hold the answer.
		@Test
		void aWalletToWalletTransferTheWalletPlatformNeverAnsweredIsHeldAgainstTheWallet() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.INTERNAL);
			tx.setSourceAccount("2001000002");
			when(walletClient.postTransaction(any())).thenThrow(timedOut());

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result, HeldWalletState.WALLET_TRANSFER_UNCONFIRMED);
			verifyNoInteractions(bankClient);
		}

		// A batch payout shown as failed lands in the Failed Payments file, and a re-upload of that file pays the
		// beneficiary again. Held, it keeps the shared basket reference and keeps its batch open.
		@Test
		void aBatchPayoutTheBankNeverAnsweredIsHeld() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.INTERNAL);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			when(bankClient.postTransaction(any())).thenThrow(timedOut());

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);
			assertThat(result.getReference()).isEqualTo("BULK-DEBIT-REF");
		}

		// Nothing is in flight when no connection was ever made, so there is nothing to hold: holding it would
		// show the customer a payment "being processed" that the bank never heard of.
		@Test
		void aTransferThatNeverLeftIsStillAnOrdinaryFailure() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenThrow(neverLeft());

			assertFailedAsBefore(service.processApprovedTransaction(tx));
			verify(auditEventPublisher).publish(argThat(event -> event.getAction() == AuditAction.TRANSACTION_FAILED));
		}

		// A connection that timed out being OPENED wrote nothing, exactly like one that was refused: a dead
		// instance still in the registry looks like this. Held, every transfer attempted while the bank's service
		// restarts would land on a person's desk.
		@Test
		void aConnectionThatTimedOutBeingOpenedIsStillAnOrdinaryFailure() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenThrow(new RuntimeException("Connect timed out",
					new java.net.SocketTimeoutException("Connect timed out")));

			assertFailedAsBefore(service.processApprovedTransaction(tx));
		}

		// A reply with nothing in it: the bank received the request and said nothing usable about it.
		@Test
		void anEmptyReplyIsNoAnswerAndIsHeld() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenReturn(null);

			assertHeldQuietly(service.processApprovedTransaction(tx), HeldWalletState.BANK_TRANSFER_UNCONFIRMED);
		}

		// The kill switch: off, an unanswered transfer is marked failed at once, exactly as before this existed.
		@Test
		void withTheHoldSwitchedOffAnUnansweredTransferFailsAsItDidBefore() {
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(false);
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenThrow(timedOut());

			assertFailedAsBefore(service.processApprovedTransaction(tx));
		}

		// What goes wrong BEFORE the request is handed to the bank cannot have moved money. Here the RTGS
		// setting cannot be read, which the dispatch does first on purpose.
		@Test
		void aFailureBeforeTheRequestIsSentIsNeverHeld() {
			lenient().when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
			Transaction tx = approved(ExtendedType.RTGS);
			when(systemSettingService.isRtgsNotificationsEnabled()).thenThrow(new IllegalStateException("settings unavailable"));

			assertFailedAsBefore(service.processApprovedTransaction(tx));
			verifyNoInteractions(bankClient, walletClient);
		}

		// The bank ANSWERING "still being processed" is an answer, and ends the transfer as it always has:
		// COMPLETED with that code. Only silence is held.
		@Test
		void theBanksOwnStillProcessingAnswerIsNotHeld() {
			lenient().when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
			Transaction tx = approved(ExtendedType.INTERNAL);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("009").responseDescription("In progress at the bank").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(HeldWalletState.of(result)).isNull();
		}

		// ---- a bank-to-wallet's FIRST step: the bank debit ----

		// The bank may have debited the account. The wallet must NOT be credited on the strength of a debit
		// nobody has confirmed, so the line is held with our own mark on the debit and back office looks first.
		@Test
		void aBankDebitTheBankNeverAnsweredIsHeldAndTheWalletIsNotCredited() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenThrow(timedOut());

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result, HeldWalletState.BANK_DEBIT_UNCONFIRMED);
			assertThat(result.getDebitResponseCode()).isEqualTo("009");
			assertThat(result.getDebitResponseDescription()).isEqualTo("Bank debit in progress");
			assertThat(result.getDebitReference()).isNull();
			assertThat(result.getCreditResponseCode()).isNull();
			verify(bankClient, org.mockito.Mockito.times(1)).postTransaction(any());
			verifyNoInteractions(walletClient);
		}

		@Test
		void aBankDebitThatNeverLeftIsStillAnOrdinaryFailure() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenThrow(neverLeft());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(result.getDebitResponseCode()).isNull();
			assertThat(HeldWalletState.of(result)).isNull();
			verifyNoInteractions(walletClient);
		}

		@Test
		void aBankDebitWhoseConnectionTimedOutBeingOpenedIsStillAnOrdinaryFailure() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenThrow(new RuntimeException("Connect timed out",
					new java.net.SocketTimeoutException("Connect timed out")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(HeldWalletState.of(result)).isNull();
			verifyNoInteractions(walletClient);
		}

		@Test
		void anEmptyReplyToTheBankDebitIsNoAnswerAndIsHeld() {
			holdSwitchedOn();
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(null);

			Transaction result = service.processApprovedTransaction(tx);

			assertHeldQuietly(result, HeldWalletState.BANK_DEBIT_UNCONFIRMED);
			verifyNoInteractions(walletClient);
		}

		@Test
		void withTheHoldSwitchedOffAnUnansweredBankDebitFailsAsItDidBefore() {
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(false);
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenThrow(timedOut());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(result.getResponseDescription()).isEqualTo("Error processing request");
			assertThat(result.getDebitResponseCode()).isNull();
			assertThat(HeldWalletState.of(result)).isNull();
			verifyNoInteractions(walletClient);
		}

		// The bank's OWN "009" on the debit carries the bank's wording, not our mark: an answer, not a hold.
		@Test
		void theBanksOwnStillProcessingAnswerToTheDebitIsNotHeld() {
			Transaction tx = approved(ExtendedType.BANK_TO_WALLET);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("009").responseDescription("In progress at the bank").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(HeldWalletState.of(result)).isNull();
			verifyNoInteractions(walletClient);
		}
	}

	// Back office settling what the hold above leaves: one guarded repository UPDATE per step, so these tests
	// assert WHICH write is issued with WHAT. The upstream that never answered is never called again; the only
	// call made from here is a bank-to-wallet's wallet credit, once its bank debit has been confirmed.
	@Nested
	@DisplayName("settleHeldWalletLegByHand() — a transfer or a bank debit the bank never answered")
	class UnansweredBankStepSettlement {

		private Transaction heldTransfer(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			tx.setProcessed(java.time.LocalDateTime.now());
			tx.setReference("OB-REF");
			return tx;
		}

		// A bank-to-wallet whose bank debit got no answer: our mark on the debit, nothing sent to the wallet.
		private Transaction heldBankDebit() {
			Transaction tx = heldTransfer(ExtendedType.BANK_TO_WALLET);
			tx.setDebitResponseCode("009");
			tx.setDebitResponseDescription("Bank debit in progress");
			return tx;
		}

		// The row as a guarded UPDATE left it, which the service reloads.
		private Transaction as(Transaction held, TranStatus status, String code) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setId(held.getId());
			tx.setExtendedType(held.getExtendedType());
			tx.setReference(held.getReference());
			tx.setProcessed(held.getProcessed());
			tx.setStatus(status);
			tx.setResponseCode(code);
			return tx;
		}

		private Transaction settled(Transaction held, String code) {
			return as(held, TranStatus.COMPLETED, code);
		}

		// Still held, the debit now confirmed: an ordinary bank-to-wallet awaiting its wallet credit.
		private Transaction awaitingWalletCredit(Transaction held) {
			Transaction tx = as(held, TranStatus.PROCESSING, "009");
			tx.setDebitResponseCode("000");
			return tx;
		}

		private void loads(Transaction... versions) {
			var rest = java.util.Arrays.stream(versions).skip(1).map(Optional::of).toArray(Optional[]::new);
			when(repository.findById(versions[0].getId())).thenReturn(Optional.of(versions[0]), rest);
		}

		private TransactionDto walletAnswers(String code, String description, String reference) {
			var answer = TransactionDto.builder().responseCode(code).responseDescription(description)
					.upstreamReference(reference).build();
			when(walletClient.postTransaction(any())).thenReturn(answer);
			return answer;
		}

		private void debitClaimed(Transaction tx) {
			when(repository.claimHeldBankToWalletCredit(eq(tx.getId()), eq("Approved or completed successfully"), any()))
					.thenReturn(1);
		}

		@SuppressWarnings("unchecked")
		private java.util.Map<String, Object> auditedSettle() {
			ArgumentCaptor<java.util.Map<String, Object>> details = ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.WALLET_OUTCOME_SETTLED), eq("Transaction"),
					any(), details.capture());
			return details.getValue();
		}

		private void verifyAudited(AuditAction action) {
			verify(auditEventPublisher).publish(argThat(event -> event.getAction() == action));
		}

		private HeldWalletTransferDto settle(Transaction tx, WalletLegVerdict verdict, HeldWalletState state) {
			return service.settleHeldWalletLegByHand(tx.getId(), verdict, "Checked against the bank's records", true, state);
		}

		// ---- a single-request transfer ----

		// Recorded as the dispatch records a success. The bank is NOT called: the transfer was sent once already.
		// (The hold switch is off in this test, as in every test here: it decides what a dispatch does next,
		// never whether what is already held can be settled.)
		@Test
		void aTransferTheBankCarriedOutIsCompletedAuditedAndConfirmed() {
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			loads(tx, settled(tx, "000"));
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), eq("Approved or completed successfully"),
					eq(NotificationStatus.NOT_REQUIRED), any())).thenReturn(1);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(result.getState()).as("settled, so no longer held").isNull();
			assertThat(result.getResponseCode()).isEqualTo("000");
			assertThat(auditedSettle()).containsEntry("verdict", WalletLegVerdict.PAID)
					.containsEntry("state", HeldWalletState.BANK_TRANSFER_UNCONFIRMED)
					.containsEntry("reason", "Checked against the bank's records")
					.containsEntry("outcomeCode", "000")
					.containsEntry("stillHeld", false)
					.doesNotContainKeys("refundQueued", "owedManualRefund");
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
			verify(userService).get(tx.getInitiatedBy());               // the payment confirmation is sent
			verifyNoInteractions(bankClient, walletClient, safTransactionService, systemSettingService);
			verify(repository, never()).saveAndFlush(any());           // never a put() of a snapshot
		}

		// An RTGS is two halves: the debit, and the notice that tells the receiving bank to credit. Confirming
		// the debit by hand queues the notice exactly as a successful dispatch does — or the money sits in suspense.
		@Test
		void anRtgsConfirmedByHandHasItsNoticeQueued() {
			Transaction tx = heldTransfer(ExtendedType.RTGS);
			loads(tx, settled(tx, "000"));
			when(systemSettingService.isRtgsNotificationsEnabled()).thenReturn(true);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), any(), eq(NotificationStatus.PENDING), any()))
					.thenReturn(1);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("000");
			verifyNoInteractions(bankClient);
		}

		@Test
		void anRtgsConfirmedByHandQueuesNoNoticeWhileNoticesAreSwitchedOff() {
			Transaction tx = heldTransfer(ExtendedType.RTGS);
			loads(tx, settled(tx, "000"));
			when(systemSettingService.isRtgsNotificationsEnabled()).thenReturn(false);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), any(), eq(NotificationStatus.NOT_REQUIRED), any()))
					.thenReturn(1);

			assertThat(settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_TRANSFER_UNCONFIRMED).getResponseCode())
					.isEqualTo("000");
		}

		// Not carried out: nothing moved, so the transfer is failed and nothing is refunded or notified.
		@Test
		void aTransferTheBankDidNotCarryOutIsFailedAndNothingIsRefunded() {
			Transaction tx = heldTransfer(ExtendedType.RTGS);
			loads(tx, settled(tx, "006"));
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("006"),
					eq("Unexpected error occurred processing request"), eq(NotificationStatus.NOT_REQUIRED), any()))
					.thenReturn(1);

			var result = settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(result.getState()).isNull();
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(auditedSettle()).containsEntry("verdict", WalletLegVerdict.DECLINED)
					.containsEntry("outcomeCode", "006").doesNotContainKeys("refundQueued", "owedManualRefund");
			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());                    // no confirmation for a failed transfer
			verifyNoInteractions(bankClient, walletClient, safTransactionService, systemSettingService);
		}

		@Test
		void aWalletToWalletTransferIsSettledAgainstTheWalletPlatform() {
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setSourceAccount("2001000002");
			Transaction paid = settled(tx, "000");
			paid.setSourceAccount("2001000002");
			loads(tx, paid);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), any(), eq(NotificationStatus.NOT_REQUIRED), any()))
					.thenReturn(1);

			settle(tx, WalletLegVerdict.PAID, HeldWalletState.WALLET_TRANSFER_UNCONFIRMED);

			assertThat(auditedSettle()).containsEntry("state", HeldWalletState.WALLET_TRANSFER_UNCONFIRMED);
			verifyNoInteractions(walletClient, bankClient);
		}

		// Two officers on one transfer: the guarded write lets one through.
		@Test
		void aTransferSettleThatLosesTheRaceIsRefusedAndNotAudited() {
			Transaction tx = heldTransfer(ExtendedType.OWN_ACCOUNT);
			loads(tx);
			when(repository.settleHeldSingleLeg(any(), any(), any(), any(), any())).thenReturn(0);

			assertThatThrownBy(() -> settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_TRANSFER_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This transfer is no longer awaiting an outcome");
			verify(auditEventPublisher, never()).publishSuccess(any(), any(), any(), any());
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		// Nothing in this system knows the outcome, so a verdict given without looking is refused — and the
		// refusal names the system that holds the answer.
		@Test
		void anUnverifiedSettlePointsTheOfficerAtTheSystemThatHoldsTheAnswer() {
			Transaction toBank = heldTransfer(ExtendedType.INTERNAL);
			loads(toBank);
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(toBank.getId(), WalletLegVerdict.PAID, "checked",
					false, HeldWalletState.BANK_TRANSFER_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("Check the bank's records for this transfer, then confirm to settle.");

			Transaction toWallet = heldTransfer(ExtendedType.INTERNAL);
			toWallet.setSourceAccount("2001000002");
			loads(toWallet);
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(toWallet.getId(), WalletLegVerdict.PAID, "checked",
					false, HeldWalletState.WALLET_TRANSFER_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("Check the wallet platform for this transfer, then confirm to settle.");

			Transaction debit = heldBankDebit();
			loads(debit);
			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(debit.getId(), WalletLegVerdict.PAID, "checked",
					false, HeldWalletState.BANK_DEBIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("Check the bank's records for this debit, then confirm to settle.");

			verify(auditEventPublisher, org.mockito.Mockito.times(3))
					.publishDenied(eq(AuditAction.WALLET_OUTCOME_SETTLED), any(), any());
			verify(repository, never()).settleHeldSingleLeg(any(), any(), any(), any(), any());
			verify(repository, never()).claimHeldBankToWalletCredit(any(), any(), any());
			verifyNoInteractions(walletClient, bankClient);
		}

		// ---- a bank-to-wallet whose bank debit was never answered ----

		// Never debited: nothing moved. No wallet credit, and — unlike a declined WALLET credit — no refund,
		// because there is no debit to give back.
		@Test
		void aBankDebitThatNeverHappenedFailsTheTransferAndRefundsNothing() {
			Transaction tx = heldBankDebit();
			loads(tx, tx, settled(tx, "006"));
			when(repository.settleHeldBankToWalletDebit(eq(tx.getId()), eq("006"),
					eq("Unexpected error occurred processing request"), any())).thenReturn(1);

			var result = settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isNull();
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(auditedSettle()).containsEntry("state", HeldWalletState.BANK_DEBIT_UNCONFIRMED)
					.doesNotContainKeys("refundQueued", "owedManualRefund");
			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verifyNoInteractions(walletClient, bankClient, safTransactionService);
			verify(repository, never()).claimHeldBankToWalletCredit(any(), any(), any());
			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
		}

		// Debited: the wallet credit is owed, and is sent now — once, by the caller whose claim landed, and as
		// the very request a dispatch would have sent.
		@Test
		void aConfirmedBankDebitSendsTheWalletCreditOnceAndItsSuccessCompletesTheTransfer() {
			Transaction tx = heldBankDebit();
			loads(tx, tx, settled(tx, "000"));
			debitClaimed(tx);
			when(serviceConfig.getBankToWalletSuspense()).thenReturn("BW-SUSPENSE");
			walletAnswers("000", "Credited", "VG-77");
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("000"), eq("Credited"), eq("VG-77"), any()))
					.thenReturn(1);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isNull();
			assertThat(result.getResponseCode()).isEqualTo("000");
			assertThat(result.isBankRefundAutomatic()).isFalse();
			var sent = ArgumentCaptor.forClass(TransactionDto.class);
			verify(walletClient, org.mockito.Mockito.times(1)).postTransaction(sent.capture());
			assertThat(sent.getValue().getTransactionType()).isEqualTo(zw.co.innbucks.core.dto.enums.TransactionTypeDto.DEPOSIT);
			assertThat(sent.getValue().getExtendedType()).isEqualTo(zw.co.innbucks.core.dto.enums.ExtendedTypeDto.BANK_TO_WALLET);
			assertThat(sent.getValue().getSourceAccount()).isEqualTo("BW-SUSPENSE");
			assertThat(sent.getValue().getDestinationAccount()).isEqualTo(tx.getBeneficiaryAccount());
			assertThat(sent.getValue().getReference()).isEqualTo("OB-REF");
			assertThat(sent.getValue().getChannel()).isEqualTo(zw.co.innbucks.core.dto.enums.Channel.WEB);
			assertThat(sent.getValue().getAmount())
					.isEqualTo(zw.co.innbucks.core.util.TransactionUtil.getAmountInMinorCurrency(tx.getAmount()));
			// claimed BEFORE it is sent: a second officer's claim misses, so a second credit is never sent
			var inOrder = org.mockito.Mockito.inOrder(repository, walletClient);
			inOrder.verify(repository).claimHeldBankToWalletCredit(any(), any(), any());
			inOrder.verify(walletClient).postTransaction(any());
			inOrder.verify(repository).settleHeldBankToWallet(any(), any(), any(), any(), any());
			assertThat(auditedSettle()).containsEntry("outcomeCode", "000").containsEntry("stillHeld", false)
					.doesNotContainKeys("refundQueued", "owedManualRefund");
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
			verifyNoInteractions(bankClient, safTransactionService);    // the bank is never called again
		}

		// Another officer (or node) confirmed it first: their claim landed, ours does not, and we send nothing.
		@Test
		void aConfirmationThatLosesTheClaimSendsNoWalletCredit() {
			Transaction tx = heldBankDebit();
			loads(tx, tx);
			when(repository.claimHeldBankToWalletCredit(any(), any(), any())).thenReturn(0);

			assertThatThrownBy(() -> settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This transfer is no longer awaiting an outcome");
			verifyNoInteractions(walletClient);
			verify(auditEventPublisher, never()).publishSuccess(any(), any(), any(), any());
		}

		// The wallet credit got no answer either. It is NOT sent again; the line stays in the queue, now as any
		// bank-to-wallet awaiting its wallet credit, and the officer is told which question is open now.
		@Test
		void aWalletCreditThatGetsNoAnswerLeavesTheLineHeldAwaitingTheWallet() {
			Transaction tx = heldBankDebit();
			loads(tx, tx, awaitingWalletCredit(tx));
			debitClaimed(tx);
			when(walletClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			assertThat(result.isCheckingAutomatically()).isFalse();
			assertThat(auditedSettle()).containsEntry("stillHeld", true)
					.doesNotContainKeys("refundQueued", "owedManualRefund");
			verify(walletClient, org.mockito.Mockito.times(1)).postTransaction(any());
			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));   // no outcome yet
			verifyNoInteractions(safTransactionService);
		}

		// A reply with no code says neither yes nor no. Treating it as a refusal would fail a transfer the wallet
		// may have credited, so it is no answer: held, never re-sent.
		@Test
		void aWalletReplyWithNoCodeIsNoAnswerAndLeavesTheLineHeld() {
			Transaction tx = heldBankDebit();
			loads(tx, tx, awaitingWalletCredit(tx));
			debitClaimed(tx);
			walletAnswers(" ", "Something went wrong", "VG-1");

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verify(repository, never()).holdBankToWalletCredit(any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
		}

		// The wallet credited, but between the claim and the write another officer settled the line some other
		// way. That is said out loud for back office; the officer is shown the row as it now stands.
		@Test
		void aWalletCreditThatFindsTheLineSettledElsewhereIsNotWrittenTwice() {
			Transaction tx = heldBankDebit();
			loads(tx, tx, settled(tx, "006"));
			debitClaimed(tx);
			walletAnswers("000", "Credited", "VG-77");
			when(repository.settleHeldBankToWallet(any(), any(), any(), any(), any())).thenReturn(0);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("006");
			verify(walletClient, org.mockito.Mockito.times(1)).postTransaction(any());
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));   // this call settled nothing
			verify(userService, never()).get(any());                               // and confirms nothing
		}

		// The wallet platform's own "still being processed": its consent id is kept where a dispatch keeps it,
		// so the wallet enquiry takes over — and the officer cannot settle it again while that is still asking.
		@Test
		void aWalletCreditStillBeingProcessedKeepsItsConsentAndIsHandedToTheEnquiry() {
			Transaction tx = heldBankDebit();
			Transaction waiting = awaitingWalletCredit(tx);
			waiting.setCreditResponseCode("009");
			waiting.setUpstreamReference("consent-7");
			loads(tx, tx, waiting);
			debitClaimed(tx);
			walletAnswers("009", null, "consent-7");
			when(serviceConfig.isWalletOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getWalletOutcomeEnquiryMaxAttempts()).thenReturn(45);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			verify(repository).holdBankToWalletCredit(eq(tx.getId()), eq("consent-7"),
					eq("Request is still being processed"), any());
			assertThat(result.getState()).isEqualTo(HeldWalletState.WALLET_CREDIT_UNCONFIRMED);
			assertThat(result.isCheckingAutomatically()).isTrue();
			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
		}

		// The wallet REFUSED the credit with an answer the failed-transfers job refunds: the bank debit's
		// reversal is written WITH the outcome (that job only looks back two hours), and everyone is told.
		@Test
		void aRefusedWalletCreditGivesTheConfirmedBankDebitBackByTheUsualRule() {
			Transaction tx = heldBankDebit();
			Transaction failed = settled(tx, "051");
			failed.setCreditResponseCode("051");
			loads(tx, tx, failed);
			debitClaimed(tx);
			walletAnswers("051", "Wallet limit exceeded", "VG-D1");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("051"), eq("Wallet limit exceeded"), eq("VG-D1"), any()))
					.thenReturn(1);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getState()).isNull();
			assertThat(result.getResponseCode()).isEqualTo("051");
			assertThat(result.isBankRefundAutomatic()).isTrue();
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			assertThat(saf.getValue().getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.DEBIT_REVERSAL);
			assertThat(saf.getValue().getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getValue().getTransaction().getId()).isEqualTo(tx.getId());
			// the refund exists the moment the failure is visible, or neither does
			var inOrder = org.mockito.Mockito.inOrder(transactionManager, repository, safTransactionService);
			inOrder.verify(transactionManager).getTransaction(any());
			inOrder.verify(repository).settleHeldBankToWallet(any(), any(), any(), any(), any());
			inOrder.verify(safTransactionService).post(any());
			inOrder.verify(transactionManager).commit(any());
			assertThat(auditedSettle()).containsEntry("refundQueued", true).doesNotContainKey("owedManualRefund");
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("refundQueued", true);
			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());                    // no confirmation
		}

		// An answer that is not on the list is not refunded automatically — the same rule a dispatch gets. Such an
		// answer does not show the wallet was not credited, so nobody is told a refund is owed: the answer, the
		// settle's record and the payment's own trail all say to check the wallet platform first.
		@Test
		void aRefusalThatIsNotOnTheListLeavesTheRefundToBackOffice() {
			Transaction tx = heldBankDebit();
			Transaction failed = settled(tx, "096");
			failed.setCreditResponseCode("096");
			loads(tx, tx, failed);
			debitClaimed(tx);
			walletAnswers("096", null, null);
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("096"),
					eq("Unexpected error occurred processing request"), any(), any())).thenReturn(1);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("096");
			assertThat(result.isBankRefundAutomatic()).isFalse();
			assertThat(result.isRefundToCheckFirst()).isTrue();
			assertThat(auditedSettle()).containsEntry("refundToCheckFirst", true)
					.doesNotContainKeys("refundQueued", "owedManualRefund");
			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("096")
					.contains("only if the wallet was NOT credited");
			verifyNoInteractions(safTransactionService);
		}

		// The wallet refused, but someone settled the line in the meantime: nothing is written twice, and no
		// refund is queued on the strength of an outcome that did not land.
		@Test
		void aRefusalThatFindsTheLineSettledElsewhereWritesNothing() {
			Transaction tx = heldBankDebit();
			loads(tx, tx, settled(tx, "000"));
			debitClaimed(tx);
			walletAnswers("051", "Wallet limit exceeded", "VG-D1");
			when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of("051"));
			when(repository.settleHeldBankToWallet(any(), any(), any(), any(), any())).thenReturn(0);

			var result = settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_DEBIT_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("000");
			assertThat(result.isBankRefundAutomatic()).isFalse();
			verifyNoInteractions(safTransactionService);
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		// ---- "it did not go through" has to wait; an answer is about one question only ----

		// Straight after a send, finding nothing proves nothing: a colleague's wallet credit may be seconds into
		// its 90, or the bank may not have finished. Declined now, a credit that lands a moment later is paid
		// AND refunded. So "not received" waits; the same row can be confirmed PAID at once, because that is
		// something the officer saw.
		@Test
		void notReceivedCannotBeAnsweredMomentsAfterThePaymentWasLastSent() {
			when(serviceConfig.getHeldDeclineGraceSeconds()).thenReturn(180);
			Transaction tx = awaitingWalletCredit(heldBankDebit());        // claimed 30 s ago: the credit may be in flight
			tx.setUpdated(java.time.LocalDateTime.now().minusSeconds(30));
			loads(tx);

			assertThatThrownBy(() -> settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.WALLET_CREDIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("may still go through");

			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
			verify(auditEventPublisher, never()).publishSuccess(any(), any(), any(), any());
		}

		@Test
		void notReceivedCannotBeAnsweredMomentsAfterATransferWasHeldEither() {
			when(serviceConfig.getHeldDeclineGraceSeconds()).thenReturn(180);
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setUpdated(java.time.LocalDateTime.now().minusSeconds(5));
			loads(tx);

			assertThatThrownBy(() -> settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_TRANSFER_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessageContaining("may still go through");
			verify(repository, never()).settleHeldSingleLeg(any(), any(), any(), any(), any());
		}

		@Test
		void itWentThroughNeedsNoWaitBecauseItIsSomethingSeen() {
			lenient().when(serviceConfig.getHeldDeclineGraceSeconds()).thenReturn(180);
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setUpdated(java.time.LocalDateTime.now().minusSeconds(5));
			loads(tx, settled(tx, "000"));
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), any(), any(), any())).thenReturn(1);

			assertThat(settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_TRANSFER_UNCONFIRMED).getResponseCode())
					.isEqualTo("000");
		}

		@Test
		void notReceivedCanBeAnsweredOnceTheWaitIsOver() {
			when(serviceConfig.getHeldDeclineGraceSeconds()).thenReturn(180);
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setUpdated(java.time.LocalDateTime.now().minusSeconds(181));
			loads(tx, settled(tx, "006"));
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			assertThat(settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_TRANSFER_UNCONFIRMED).getResponseCode())
					.isEqualTo("006");
		}

		// The officer was asked about the BANK DEBIT and answered "not debited". Between their look and the
		// write a colleague confirmed the debit, and its wallet credit is now in flight. Applied to the line as it
		// now stands, the same words would mean "the wallet was not credited" — and refund a debit whose credit is
		// on its way. Nothing is written; the officer is sent back to look again.
		@Test
		void anAnswerAboutTheBankDebitIsNeverAppliedToTheWalletCreditThatFollowedIt() {
			Transaction asked = heldBankDebit();
			Transaction movedOn = awaitingWalletCredit(asked);
			loads(asked, movedOn, movedOn);

			assertThatThrownBy(() -> settle(asked, WalletLegVerdict.DECLINED, HeldWalletState.BANK_DEBIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This payment has changed since you opened it. Reload and check it again.");

			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verify(repository, never()).settleHeldBankToWalletDebit(any(), any(), any(), any());
			verifyNoInteractions(safTransactionService, walletClient);
			verify(auditEventPublisher, never()).publishSuccess(any(), any(), any(), any());
		}

		// The same protection for the wallet-to-bank that held lines began with: "the wallet was not debited",
		// arriving after the enquiry confirmed the debit and claimed the bank credit, must not be read as "the
		// bank account was not credited" — with the give-back on, that would refund a wallet whose credit is in flight.
		@Test
		void anAnswerAboutTheWalletDebitIsNeverAppliedToTheBankCreditThatFollowedIt() {
			Transaction asked = heldTransfer(ExtendedType.WALLET_TO_BANK);
			Transaction movedOn = as(asked, TranStatus.PROCESSING, "009");
			movedOn.setDebitResponseCode("000");
			movedOn.setCreditResponseCode("009");
			loads(asked, movedOn, movedOn);

			assertThatThrownBy(() -> settle(asked, WalletLegVerdict.DECLINED, HeldWalletState.WALLET_DEBIT_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class)
					.hasMessage("This payment has changed since you opened it. Reload and check it again.");

			verify(repository, never()).settleWalletToBankCredit(any(), any(), any(), any(), any(), any());
			verify(repository, never()).settleHeldWalletToBankDebit(any(), any(), any(), any(), any());
			verifyNoInteractions(safTransactionService, bankClient);
		}

		// ---- what "not carried out" leaves owing ----

		// A batch line paid from the batch's one debit was paid for, into the bank's pool, whether or not the
		// bank then paid it out. "Nothing moved" would be untrue: that line's money is owed back by hand.
		@Test
		void aBatchLineSettledAsNotCarriedOutIsRecordedAsOwedBackByHand() {
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			Transaction failed = settled(tx, "006");
			failed.setDebitMode(DebitMode.BULK);
			failed.setBatchId("batch-1");
			loads(tx, failed);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			var result = settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(result.isBulkDebit()).isTrue();
			assertThat(auditedSettle()).containsEntry("owedManualRefund", true);
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("owedManualRefund", true);
			// ... and on the line's own trail, where it is found without knowing who settled it
			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("settled as not carried out")
					.contains("owed a manual refund of it");
		}

		@Test
		void anOrdinaryTransferSettledAsNotCarriedOutOwesNothing() {
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			loads(tx, settled(tx, "006"));
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(auditedSettle()).doesNotContainKeys("owedManualRefund", "standingOrderId");
		}

		// A standing order moved on when its payment was held, because a retry could have paid twice. Settled as
		// NOT paid, nothing will pay it again — so the record names the standing order, for someone to act on.
		@Test
		void aStandingOrderPaymentSettledAsNotPaidIsRecordedAgainstItsStandingOrder() {
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setStandingOrderId("so-7");
			Transaction failed = settled(tx, "006");
			failed.setStandingOrderId("so-7");
			loads(tx, failed);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			var result = settle(tx, WalletLegVerdict.DECLINED, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(result.isStandingOrder()).isTrue();
			assertThat(auditedSettle()).containsEntry("standingOrderId", "so-7");
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("standingOrderId", "so-7");
		}

		@Test
		void aStandingOrderPaymentConfirmedAsPaidNeedsNoSuchNote() {
			Transaction tx = heldTransfer(ExtendedType.INTERNAL);
			tx.setStandingOrderId("so-7");
			Transaction paid = settled(tx, "000");
			paid.setStandingOrderId("so-7");
			loads(tx, paid);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), any(), any(), any())).thenReturn(1);

			settle(tx, WalletLegVerdict.PAID, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(auditedSettle()).doesNotContainKey("standingOrderId");
		}

		// The enquiry's verdict is the WALLET's. A line whose bank debit is still the question has not reached
		// the wallet at all, so a wallet verdict — were one ever to arrive — settles nothing.
		@Test
		void aWalletVerdictNeverSettlesALineAwaitingItsBankDebit() {
			Transaction tx = heldBankDebit();
			tx.setUpstreamReference("consent-1");
			loads(tx);
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("000")
					.upstreamReference("consent-1").build());

			assertThat(service.reconcileHeldWalletTransaction(tx)).isEmpty();

			verify(repository, never()).claimHeldBankToWalletCredit(any(), any(), any());
			verify(repository, never()).settleHeldBankToWallet(any(), any(), any(), any(), any());
			verify(repository, never()).settleHeldBankToWalletDebit(any(), any(), any(), any());
			verifyNoInteractions(safTransactionService);
		}
	}

	// One batch entry's share of its batch's single debit, handed back when the entry is known NOT to have been
	// paid out (BulkEntryRefund). These tests are about WHEN its refund row is written — and when it must not be.
	// What the bank is then asked for, and that it is asked once, is TransactionProcessorTest's.
	@Nested
	@DisplayName("a batch entry that was paid for and not paid out has its refund queued")
	class BulkEntryRefunds {

		private Transaction bulkEntry(ExtendedType type) {
			Transaction tx = TestFixtures.transferTransaction();        // paid from bank account 1000000001
			tx.setExtendedType(type);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			return tx;
		}

		private Transaction dispatched(Transaction tx) {
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		private void entriesMayBeRefundedOn(String... bankAnswers) {
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getBulkEntryRefundResponseCodes()).thenReturn(List.of(bankAnswers));
		}

		private zw.co.innbucks.online.banking.domain.model.SafTransaction queuedRow() {
			var saf = ArgumentCaptor.forClass(zw.co.innbucks.online.banking.domain.model.SafTransaction.class);
			verify(safTransactionService, org.mockito.Mockito.times(1)).post(saf.capture());
			return saf.getValue();
		}

		private void bankAnswersThePayout(String code) {
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode(code)
					.responseDescription("Answered " + code).build());
		}

		// ---- at dispatch: the bank refuses the payout ----

		@Test
		void aPayoutTheBankRefusesWithAnAnswerOnTheListHasItsRefundQueued() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.INTERNAL));
			entriesMayBeRefundedOn("051", "014");
			bankAnswersThePayout("051");

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("051");
			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.BULK_DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(row.getTransaction().getId()).isEqualTo(tx.getId());
		}

		// After an answer that is not on the list — "outcome unknown" above all — the payout may still have
		// landed. A refund on top of it pays twice, so nothing is queued and the entry stays a person's to check.
		@Test
		void anAnswerThatIsNotOnTheListQueuesNothing() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.INTERNAL));
			entriesMayBeRefundedOn("051");
			bankAnswersThePayout("096");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("096");
			verifyNoInteractions(safTransactionService);
		}

		// A reply with no code is no answer at all: the bank was handed the payout, and what it did is not known.
		// The entry is held for back office, never called refused — so nothing is queued on the strength of it.
		@Test
		void aReplyWithNoCodeIsNoAnswerSoTheEntryIsHeldAndNothingIsQueued() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.INTERNAL));
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getBulkEntryRefundResponseCodes()).thenReturn(List.of("051"));
			when(serviceConfig.isUnansweredTransferHoldEnabled()).thenReturn(true);
			when(bankClient.postTransaction(any())).thenReturn(TransactionDto.builder().build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.SingleLegOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(safTransactionService);
		}

		// Off — as it ships — a refused payout leaves the entry exactly as it always has.
		@Test
		void whileEntriesMayNotBeRefundedARefusedPayoutQueuesNothing() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.INTERNAL));
			bankAnswersThePayout("051");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("051");
			verifyNoInteractions(safTransactionService);
		}

		@Test
		void aPayoutThatWentThroughQueuesNothing() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.INTERNAL));
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getBulkEntryRefundResponseCodes()).thenReturn(List.of("000", "051"));
			bankAnswersThePayout("000");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("000");
			verifyNoInteractions(safTransactionService);
		}

		// A transfer debited on its own was refused its ONLY movement: nothing was taken, nothing is owed.
		@Test
		void aTransferDebitedOnItsOwnAndRefusedOwesNothing() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			dispatched(tx);
			entriesMayBeRefundedOn("051");
			bankAnswersThePayout("051");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("051");
			verifyNoInteractions(safTransactionService);
		}

		// ---- at dispatch: the wallet platform declines a bank-to-wallet entry's credit ----
		// Its refund is queued as the answer arrives — not left to the failed-transfers job, which looks back two
		// hours from when the batch was UPLOADED and so never finds an entry of a batch approved later than that.

		private void walletAnswersTheCredit(String code) {
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode(code)
					.responseDescription("Answered " + code).build());
		}

		private void walletDeclinesThatAreRefunded(String... walletAnswers) {
			lenient().when(serviceConfig.getReverseDebitOnlyResponseCodes()).thenReturn(List.of(walletAnswers));
		}

		@Test
		void aBankToWalletEntryTheWalletDeclinesHasItsRefundQueuedBeforeTheAnswerIsSaved() {
			Transaction tx = bulkEntry(ExtendedType.BANK_TO_WALLET);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			// The failed-transfers job finds a declined credit by its SAVED answer. The refund row has to exist
			// before that answer is saved, or the job can see the entry without its row and write a second one.
			var answerSaved = new java.util.concurrent.atomic.AtomicBoolean();
			var rowWrittenFirst = new java.util.concurrent.atomic.AtomicBoolean();
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(save -> {
				Transaction saved = save.getArgument(0);
				if ("051".equals(saved.getCreditResponseCode())) {
					answerSaved.set(true);
				}
				return saved;
			});
			when(safTransactionService.post(any())).thenAnswer(row -> {
				rowWrittenFirst.set(!answerSaved.get());
				return row.getArgument(0);
			});
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			walletDeclinesThatAreRefunded("051");
			walletAnswersTheCredit("051");

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("051");
			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.BULK_DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(row.getTransaction().getId()).isEqualTo(tx.getId());
			assertThat(rowWrittenFirst).as("the refund row is written before the wallet's answer is saved").isTrue();
			assertThat(answerSaved).isTrue();
			verifyNoInteractions(bankClient);   // a batch entry has no bank debit of its own
		}

		// The wallet's answer is judged on the list that decides a single bank-to-wallet's refund. After any
		// other answer the credit may still land, and a refund on top of it pays twice.
		@Test
		void aWalletAnswerThatIsNotOnTheListQueuesNothing() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.BANK_TO_WALLET));
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			walletDeclinesThatAreRefunded("051");
			walletAnswersTheCredit("096");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("096");
			verifyNoInteractions(safTransactionService);
		}

		// The bank's "not paid" answers are for a payout the BANK refuses. They say nothing about a wallet credit.
		@Test
		void theBanksListDoesNotDecideAWalletCredit() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.BANK_TO_WALLET));
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			lenient().when(serviceConfig.getBulkEntryRefundResponseCodes()).thenReturn(List.of("051"));
			walletDeclinesThatAreRefunded("004");
			walletAnswersTheCredit("051");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("051");
			verifyNoInteractions(safTransactionService);
		}

		// Off — as it ships — the dispatch queues nothing, and the failed-transfers job writes the entry off as
		// it always has. What is new is that the entry's own audit trail says its share is owed back by hand.
		@Test
		void whileEntriesMayNotBeRefundedADeclinedWalletCreditQueuesNothing() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.BANK_TO_WALLET));
			walletDeclinesThatAreRefunded("051");
			walletAnswersTheCredit("051");

			assertThat(service.processApprovedTransaction(tx).getResponseCode()).isEqualTo("051");
			verifyNoInteractions(safTransactionService);
			assertThat(theOneRefundRecord(tx).getFailureReason())
					.contains("declined the batch entry's credit (051)").contains("owed a manual refund of it");
		}

		// "Still being processed" is not a refusal, whatever the list says: the entry is held, and its credit may
		// yet land. A refund queued now would be paid out the moment the entry was settled as paid.
		@Test
		void anEntryTheWalletIsStillProcessingQueuesNothingEvenIfThatAnswerIsOnTheList() {
			Transaction tx = dispatched(bulkEntry(ExtendedType.BANK_TO_WALLET));
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			walletDeclinesThatAreRefunded("009", "051");
			when(walletClient.postTransaction(any())).thenReturn(TransactionDto.builder().responseCode("009")
					.upstreamReference("consent-1").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(zw.co.innbucks.online.banking.util.WalletLegOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(safTransactionService);
		}

		// ---- at a hand settle: back office finds a held entry was not paid ----

		private Transaction held(Transaction entry) {
			entry.setStatus(TranStatus.PROCESSING);
			entry.setResponseCode("009");
			entry.setProcessed(java.time.LocalDateTime.now());
			entry.setReference("BULK-DEBIT-REF");
			return entry;
		}

		// The row as the guarded UPDATE left it, which the service reloads.
		private Transaction settledAs(Transaction held, String code) {
			Transaction tx = bulkEntry(held.getExtendedType());
			tx.setId(held.getId());
			tx.setReference(held.getReference());
			tx.setDebitResponseCode(held.getDebitResponseCode());
			tx.setStatus(TranStatus.COMPLETED);
			tx.setResponseCode(code);
			return tx;
		}

		private void loads(Transaction... versions) {
			var rest = java.util.Arrays.stream(versions).skip(1).map(Optional::of).toArray(Optional[]::new);
			when(repository.findById(versions[0].getId())).thenReturn(Optional.of(versions[0]), rest);
		}

		@SuppressWarnings("unchecked")
		private java.util.Map<String, Object> auditedSettle() {
			ArgumentCaptor<java.util.Map<String, Object>> details = ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.WALLET_OUTCOME_SETTLED), eq("Transaction"),
					any(), details.capture());
			return details.getValue();
		}

		// The refund row commits WITH the outcome: the entry never reads "failed" without its money on the way back.
		@Test
		void aHeldEntrySettledAsNotCarriedOutHasItsRefundWrittenWithTheOutcome() {
			Transaction tx = held(bulkEntry(ExtendedType.INTERNAL));
			loads(tx, settledAs(tx, "006"));
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the bank statement", true, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.BULK_DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			var inOrder = org.mockito.Mockito.inOrder(transactionManager, repository, safTransactionService);
			inOrder.verify(transactionManager).getTransaction(any());
			inOrder.verify(repository).settleHeldSingleLeg(any(), any(), any(), any(), any());
			inOrder.verify(safTransactionService).post(any());
			inOrder.verify(transactionManager).commit(any());
			assertThat(result.isBankRefundAutomatic()).isTrue();
			assertThat(auditedSettle()).containsEntry("refundQueued", true).doesNotContainKey("owedManualRefund");
			assertThat(AuditSanitizer.sanitize(auditedSettle())).containsEntry("refundQueued", true);
		}

		// A colleague settled it first: this write lands on nothing, and no refund is queued on the strength of it.
		@Test
		void aSettleThatLosesTheRaceQueuesNoRefund() {
			Transaction tx = held(bulkEntry(ExtendedType.INTERNAL));
			loads(tx);
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(repository.settleHeldSingleLeg(any(), any(), any(), any(), any())).thenReturn(0);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the bank statement", true, HeldWalletState.BANK_TRANSFER_UNCONFIRMED))
					.isInstanceOf(zw.co.innbucks.core.exception.ValidationException.class);
			verifyNoInteractions(safTransactionService);
		}

		// An entry confirmed as PAID owes nothing back.
		@Test
		void aHeldEntrySettledAsPaidQueuesNoRefund() {
			Transaction tx = held(bulkEntry(ExtendedType.INTERNAL));
			loads(tx, settledAs(tx, "000"));
			lenient().when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(repository.settleHeldSingleLeg(eq(tx.getId()), eq("000"), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID,
					"On the bank statement", true, HeldWalletState.BANK_TRANSFER_UNCONFIRMED);

			assertThat(result.isBankRefundAutomatic()).isFalse();
			verifyNoInteractions(safTransactionService);
			assertThat(auditedSettle()).doesNotContainKeys("refundQueued", "owedManualRefund");
		}

		// A bank-to-wallet entry whose wallet credit back office found was never made. Its row used to be written
		// off (ABORTED) because reversing a basket's debit unwinds the basket; refunded on its own, it waits.
		@Test
		void aBankToWalletEntryDeclinedByHandWaitsForItsOwnRefund() {
			Transaction tx = held(bulkEntry(ExtendedType.BANK_TO_WALLET));
			tx.setDebitResponseCode("000");
			loads(tx, tx, settledAs(tx, "006"));
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the wallet platform", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED);

			var row = queuedRow();
			assertThat(row.getType()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.SafType.BULK_DEBIT_REVERSAL);
			assertThat(row.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(result.isBankRefundAutomatic()).isTrue();
			assertThat(auditedSettle()).containsEntry("refundQueued", true).doesNotContainKey("owedManualRefund");
		}

		@Test
		void whileEntriesMayNotBeRefundedThatRowIsWrittenOffAndTheRefundIsOwedByHand() {
			Transaction tx = held(bulkEntry(ExtendedType.BANK_TO_WALLET));
			tx.setDebitResponseCode("000");
			loads(tx, tx, settledAs(tx, "006"));
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the wallet platform", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED);

			var row = queuedRow();
			assertThat(row.getStatus()).isEqualTo(TranStatus.ABORTED);
			assertThat(row.getResponseDescription()).isEqualTo("Bulk debit reversals are disabled");
			assertThat(result.isBankRefundAutomatic()).isFalse();
			assertThat(auditedSettle()).containsEntry("owedManualRefund", true).doesNotContainKey("refundQueued");
			// The written-off row says nothing by itself, so the settle puts it on the entry's trail — and only
			// once its transaction has committed: said from inside, a settle that was then rolled back would
			// leave "a refund is owed" on an entry that is still held, and may yet be paid.
			assertThat(theOneRefundRecord(tx).getFailureReason()).contains("settled as not made")
					.contains("owed a manual refund of it");
			var order = org.mockito.Mockito.inOrder(transactionManager, auditEventPublisher);
			order.verify(transactionManager).commit(any());
			order.verify(auditEventPublisher).publish(argThat(record -> record != null
					&& record.getAction() == AuditAction.TRANSACTION_REFUND_NOT_AUTOMATIC));
		}

		// A settle that does not land has decided nothing: no row, and nothing on the trail.
		@Test
		void aSettleOfAWrittenOffEntryThatLosesTheRaceRecordsNothing() {
			Transaction tx = held(bulkEntry(ExtendedType.BANK_TO_WALLET));
			tx.setDebitResponseCode("000");
			loads(tx, tx);
			when(repository.settleHeldBankToWallet(eq(tx.getId()), eq("006"), any(), any(), any())).thenReturn(0);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not on the wallet platform", true, HeldWalletState.WALLET_CREDIT_UNCONFIRMED))
					.isInstanceOf(ValidationException.class);

			verifyNoInteractions(safTransactionService);
			assertThat(refundRecords()).isEmpty();
		}

		// ---- the queue says beforehand which it will be ----

		@Test
		void theQueueTellsTheOfficerWhetherABatchEntrysRefundWillBeAutomatic() {
			Transaction entry = held(bulkEntry(ExtendedType.INTERNAL));
			Transaction onItsOwn = TestFixtures.transferTransaction();
			held(onItsOwn);
			when(serviceConfig.isBulkEntryRefundEnabled()).thenReturn(true);
			var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
			when(repository.findHeldPayments(pageable))
					.thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(entry, onItsOwn)));

			var rows = service.getHeldWalletTransfers(pageable).getContent();

			assertThat(rows.get(0).isBulkDebit()).isTrue();
			assertThat(rows.get(0).isBankRefundAutomatic()).isTrue();
			assertThat(rows.get(1).isBankRefundAutomatic()).isFalse();
		}
	}

	@Nested
	@DisplayName("processApprovedTransaction() — a utility payment the provider has not confirmed is held")
	class UtilityPaymentHold {

		private Transaction approved() {
			Transaction tx = utilityPayment();
			tx.setStatus(TranStatus.AUTH_APPROVED);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		@Test
		void anInProgressAnswerIsHeldAndItsDebitReferenceIsNeverShownAsAReceipt() {
			Transaction tx = approved();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("009").responseDescription("Request is still being processed")
					.upstreamReference("DEBIT-REF-1").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getDebitReference()).isEqualTo("DEBIT-REF-1");
			assertThat(result.getUpstreamReference()).as("the receipt the customer sees").isNull();
			assertThat(zw.co.innbucks.online.banking.util.UtilityPaymentOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(notificationService);
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		@Test
		void aCallThatTimedOutAfterLeavingIsHeld() {
			Transaction tx = approved();
			when(utilityAggregatorClient.postTransaction(any())).thenThrow(new RuntimeException("Read timed out",
					new java.net.SocketTimeoutException("Read timed out")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getResponseCode()).isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		@Test
		void aCallThatNeverLeftIsAnOrdinaryFailure() {
			Transaction tx = approved();
			when(utilityAggregatorClient.postTransaction(any())).thenThrow(new RuntimeException("refused",
					new ConnectException("Connection refused")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getResponseCode()).isEqualTo("006");
			verifyAudited(AuditAction.TRANSACTION_FAILED);
		}

		@Test
		void aSuccessKeepsItsReceipt() {
			Transaction tx = approved();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("000").upstreamReference("RECEIPT-1").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getUpstreamReference()).isEqualTo("RECEIPT-1");
			assertThat(result.getDebitReference()).isNull();
		}

		// 096 is the aggregator's "outcome unknown" (its own debit call may have timed out with the money moved):
		// held exactly as a 009, so the enquiry, not the customer, finds out what happened.
		@Test
		void anOutcomeUnknownAnswerIsHeldAsAnInProgressOne() {
			Transaction tx = approved();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode("096").responseDescription("System error").upstreamReference("DEBIT-REF-1").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getResponseCode()).as("the one held predicate's code").isEqualTo("009");
			assertThat(result.getResponseDescription()).isEqualTo("Request is still being processed");
			assertThat(result.getDebitReference()).isEqualTo("DEBIT-REF-1");
			assertThat(result.getUpstreamReference()).as("the receipt the customer sees").isNull();
			assertThat(zw.co.innbucks.online.banking.util.UtilityPaymentOutcome.isHeld(result)).isTrue();
			verifyNoInteractions(notificationService);
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		// Every other answer is stored exactly as before holds existed.
		@org.junit.jupiter.params.ParameterizedTest
		@org.junit.jupiter.params.provider.ValueSource(strings = {"09", "025", "051"})
		void anyOtherAnswerFinishesAsBefore(String code) {
			Transaction tx = approved();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(TransactionDto.builder()
					.responseCode(code).upstreamReference("REF").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo(code);
			assertThat(result.getUpstreamReference()).isEqualTo("REF");
		}

		private void verifyAudited(AuditAction action) {
			verify(auditEventPublisher).publish(argThat(event -> event.getAction() == action));
		}
	}

	// Every write is one guarded repository UPDATE: these tests assert which write is issued with what, and the
	// side effects that follow only when it lands.
	@Nested
	@DisplayName("reconcileHeldUtilityPayment() / hand settle — a held utility payment's outcome")
	class HeldUtilityPaymentSettlement {

		private static final int MAX = 432;

		private Transaction held() {
			Transaction tx = utilityPayment();
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");
			tx.setReference("OB-UTIL-REF");
			tx.setDebitReference("DEBIT-REF-1");
			return tx;
		}

		private Transaction settled(Transaction held, TranStatus status, String code) {
			Transaction tx = utilityPayment();
			tx.setId(held.getId());
			tx.setReference(held.getReference());
			tx.setStatus(status);
			tx.setResponseCode(code);
			return tx;
		}

		private TransactionDto answer(String code, String description, String reference) {
			return TransactionDto.builder().responseCode(code).responseDescription(description)
					.upstreamReference(reference).build();
		}

		private void verifyAudited(AuditAction action) {
			verify(auditEventPublisher).publish(argThat(event -> event.getAction() == action));
		}

		@Test
		void theEnquiryAsksAboutThePaymentAndNeverRepostsIt() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("009", null, null));

			assertThat(service.reconcileHeldUtilityPayment(tx)).isEmpty();

			var enquiry = ArgumentCaptor.forClass(TransactionDto.class);
			verify(utilityAggregatorClient).postTransaction(enquiry.capture());
			var sent = enquiry.getValue();
			assertThat(sent.getMessageType()).isEqualTo(zw.co.innbucks.core.dto.enums.MessageType.REQUEST);
			assertThat(sent.getTransactionType()).isEqualTo(TransactionTypeDto.ENQUIRY);
			assertThat(sent.getExtendedType()).isEqualTo(ExtendedTypeDto.TRANSACTION);
			assertThat(sent.getReference()).isEqualTo("OB-UTIL-REF");
			assertThat(sent.getOriginalReference()).isEqualTo("OB-UTIL-REF");
			assertThat(sent.getProvider()).isEqualTo("Econet");
			assertThat(sent.getProviderProduct()).isEqualTo("AIRTIME");
			assertThat(sent.getChannel()).isEqualTo(zw.co.innbucks.core.dto.enums.Channel.WEB);
			assertThat(sent.getCurrency()).isEqualTo(tx.getCurrency());
			assertThat(sent.getAdditionalData()).isEmpty();
			verifyNoInteractions(repository, auditEventPublisher, bankClient, walletClient);
		}

		@Test
		void paidCompletesWithTheReceiptAuditsAndConfirms() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("000", "Paid", "RECEIPT-9"));
			when(repository.settleHeldUtilityPayment(eq(tx.getId()), eq(TranStatus.COMPLETED), eq("000"), eq("Paid"),
					eq("RECEIPT-9"), any())).thenReturn(1);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(settled(tx, TranStatus.COMPLETED, "000")));

			assertThat(service.reconcileHeldUtilityPayment(tx)).map(Transaction::getStatus).contains(TranStatus.COMPLETED);

			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
			verify(userService).get(tx.getInitiatedBy());                // the payment confirmation is sent
			verify(repository, never()).saveAndFlush(any());             // never a put() of a snapshot
		}

		@Test
		void paidWithoutAReceiptOrWordingNeverBlanksOne() {
			Transaction tx = held();
			tx.setUpstreamReference("EARLIER-RECEIPT");
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("000", " ", null));
			when(repository.settleHeldUtilityPayment(eq(tx.getId()), eq(TranStatus.COMPLETED), eq("000"),
					eq("Approved or completed successfully"), eq("EARLIER-RECEIPT"), any())).thenReturn(1);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(settled(tx, TranStatus.COMPLETED, "000")));

			assertThat(service.reconcileHeldUtilityPayment(tx)).isPresent();
		}

		@Test
		void notFoundIsAFinalFailureStoredAsANeverReceivedPayment() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any()))
					.thenReturn(answer("025", "Unable to locate original request", null));
			when(repository.settleHeldUtilityPayment(eq(tx.getId()), eq(TranStatus.ERROR), eq("025"),
					eq("Unexpected error occurred processing request"), any(), any())).thenReturn(1);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(settled(tx, TranStatus.ERROR, "025")));

			assertThat(service.reconcileHeldUtilityPayment(tx)).map(Transaction::getStatus).contains(TranStatus.ERROR);

			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());                     // no payment confirmation
		}

		@Test
		void anotherCodeIsADeclineWithTheAggregatorsReason() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("051", "Insufficient funds", null));
			when(repository.settleHeldUtilityPayment(eq(tx.getId()), eq(TranStatus.COMPLETED), eq("051"),
					eq("Insufficient funds"), any(), any())).thenReturn(1);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(settled(tx, TranStatus.COMPLETED, "051")));

			assertThat(service.reconcileHeldUtilityPayment(tx)).map(Transaction::getResponseCode).contains("051");

			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());
		}

		@Test
		void stillInProgressABlankCodeOrAFailedEnquiryKeepPolling() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any()))
					.thenReturn(answer("009", null, null))
					.thenReturn(answer(" ", null, null))
					.thenReturn(null)
					.thenThrow(new RuntimeException("Read timed out"));

			for (int i = 0; i < 4; i++) {
				assertThat(service.reconcileHeldUtilityPayment(tx)).isEmpty();
			}

			verifyNoInteractions(repository, auditEventPublisher);
		}

		// The retired "no record" answer cannot be told from "not saved yet": no verdict, so nothing is written.
		@Test
		void aRetired004AnswerLeavesThePaymentHeldAndWritesNothing() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("004", "Invalid transaction", null));

			assertThat(service.reconcileHeldUtilityPayment(tx)).isEmpty();

			verifyNoInteractions(repository, auditEventPublisher, notificationService);
		}

		// The aggregator's stored "unknown" will not change by itself: one more enquiry, then the cap.
		@Test
		void outcomeUnknownLeavesExactlyOneMoreEnquiry() {
			Transaction tx = held();
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("096", "Outcome unknown", null));

			assertThat(service.reconcileHeldUtilityPayment(tx)).isEmpty();

			verify(repository).raiseHeldUtilityPaymentAttempts(tx.getId(), MAX - 1);
			verify(repository, never()).settleHeldUtilityPayment(any(), any(), any(), any(), any(), any());
			verifyNoInteractions(auditEventPublisher);
		}

		@Test
		void aSettleSomeoneElseAlreadyMadeRecordsNothing() {
			Transaction tx = held();
			when(utilityAggregatorClient.postTransaction(any())).thenReturn(answer("000", "Paid", "RECEIPT-9"));
			when(repository.settleHeldUtilityPayment(any(), any(), any(), any(), any(), any())).thenReturn(0);

			assertThat(service.reconcileHeldUtilityPayment(tx)).isEmpty();

			verifyNoInteractions(auditEventPublisher);
			verify(userService, never()).get(any());
		}

		@Test
		void theCandidatesAndTheClaimCarryTheCap() {
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);
			var heldBefore = java.time.LocalDateTime.now().minusMinutes(10);
			var updatedBefore = java.time.LocalDateTime.now().minusMinutes(5);
			var now = java.time.LocalDateTime.now();

			service.getHeldUtilityPayments(heldBefore, updatedBefore, 50);
			service.claimHeldUtilityEnquiry("tx-1", heldBefore, updatedBefore, now);

			verify(repository).findHeldUtilityPaymentsToEnquire(eq(heldBefore), eq(updatedBefore), eq(MAX), any());
			verify(repository).claimHeldUtilityPaymentForEnquiry("tx-1", heldBefore, updatedBefore, MAX, now);
		}

		// ---- by hand ----

		@Test
		void paidByHandCompletesWithoutCallingTheAggregator() {
			Transaction tx = held();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx),
					Optional.of(settled(tx, TranStatus.COMPLETED, "000")));
			when(repository.settleHeldUtilityPayment(eq(tx.getId()), eq(TranStatus.COMPLETED), eq("000"),
					eq("Approved or completed successfully"), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "Seen at the provider", true, HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED);

			assertThat(result.getState()).isNull();
			assertThat(result.getResponseCode()).isEqualTo("000");
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.WALLET_OUTCOME_SETTLED), eq("Transaction"),
					eq(tx.getId()), argThat(details ->
							details.get("state") == zw.co.innbucks.online.banking.util.HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED
									&& Boolean.FALSE.equals(details.get("stillHeld"))));
			verifyAudited(AuditAction.TRANSACTION_COMPLETED);
			verify(userService).get(tx.getInitiatedBy());
			verifyNoInteractions(utilityAggregatorClient, bankClient, walletClient, safTransactionService);
		}

		@Test
		void declinedByHandFailsWithTheHouseCodeAndWording() {
			Transaction tx = held();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx),
					Optional.of(settled(tx, TranStatus.COMPLETED, "006")));
			when(repository.settleHeldUtilityPayment(eq(tx.getId()), eq(TranStatus.COMPLETED), eq("006"),
					eq("Unexpected error occurred processing request"), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED, "Not at the provider", true, HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("006");
			verifyAudited(AuditAction.TRANSACTION_FAILED);
			verify(userService, never()).get(any());
			verifyNoInteractions(utilityAggregatorClient, safTransactionService);
		}

		@Test
		void anUnverifiedHandSettlePointsTheOfficerAtTheProvider() {
			Transaction tx = held();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.PAID, "checked", false, HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("provider");
			verify(repository, never()).settleHeldUtilityPayment(any(), any(), any(), any(), any(), any());
		}

		// The officer's "not at the provider" is true only for now while the enquiry still asks: a customer told
		// it failed pays again, and the enquiry then finds the first payment made.
		@Test
		void aPaymentTheJobIsStillCheckingCannotBeSettledByHand() {
			Transaction tx = held();
			tx.setReconciliationAttempts(3);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(serviceConfig.isUtilityOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);

			assertThatThrownBy(() -> service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED,
					"Not at the provider", true, HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("still being checked automatically");

			verify(repository, never()).settleHeldUtilityPayment(any(), any(), any(), any(), any(), any());
			verifyNoInteractions(auditEventPublisher);
		}

		@Test
		void theQueueMarksThePaymentsTheJobIsStillChecking() {
			Transaction checked = held();
			checked.setReconciliationAttempts(3);
			Transaction atCap = held();
			atCap.setReconciliationAttempts(MAX);
			when(repository.findHeldPayments(any()))
					.thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(checked, atCap)));
			when(serviceConfig.isUtilityOutcomeEnquiryEnabled()).thenReturn(true);
			when(serviceConfig.getUtilityOutcomeEnquiryMaxAttempts()).thenReturn(MAX);

			var page = service.getHeldWalletTransfers(org.springframework.data.domain.PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(dto -> dto.isCheckingAutomatically()).containsExactly(true, false);
		}

		@Test
		void withTheUtilityEnquiryOffAPaymentIsTheOfficersToSettle() {
			Transaction tx = held();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx),
					Optional.of(settled(tx, TranStatus.COMPLETED, "006")));
			when(repository.settleHeldUtilityPayment(any(), any(), any(), any(), any(), any())).thenReturn(1);

			var result = service.settleHeldWalletLegByHand(tx.getId(), WalletLegVerdict.DECLINED, "Not at the provider",
					true, HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED);

			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(result.isCheckingAutomatically()).isFalse();
		}

		@Test
		void theQueueNamesAHeldUtilityPayment() {
			Transaction tx = held();
			when(repository.findHeldPayments(any())).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(tx)));

			var page = service.getHeldWalletTransfers(org.springframework.data.domain.PageRequest.of(0, 10));

			var row = page.getContent().get(0);
			assertThat(row.getState()).isEqualTo(zw.co.innbucks.online.banking.util.HeldWalletState.UTILITY_PAYMENT_UNCONFIRMED);
			assertThat(row.getStateLabel()).isEqualTo("Utility payment not confirmed");
			assertThat(row.getProvider()).isEqualTo("Econet");
			assertThat(row.getBeneficiaryAccount()).isEqualTo("0772000000");
		}
	}

	@Nested
	@DisplayName("getProcessedTransactions() — the daily recon extract")
	class ProcessedTransactionsExtract {

		// REGRESSION GUARD (asserted at the SERVICE, not the repository). The daily extract must carry the
		// FAILED transfers, not just the settled ones: a ZIPIT that failed on its way out (004, or a send
		// that never reached zimswitch) lands ERROR, and its money can be sitting in a suspense GL —
		// recon is who finds that money and it cannot find what it is never shown. The repository test pins
		// its own hardcoded status list, and ReportsProcessor mocks this method, so ONLY this test catches a
		// revert to the old COMPLETED-only query, which would silently drop every failed transfer from recon.
		@Test
		@DisplayName("queries completed, errored AND in-flight rows, so failed and unconfirmed transfers reach recon")
		void includesErrorRowsNotJustCompleted() {
			var start = java.time.LocalDateTime.now().minusDays(1);
			var end = java.time.LocalDateTime.now();
			when(repository.findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(any(), any(), any()))
					.thenReturn(List.of());

			service.getProcessedTransactions(start, end);

			@SuppressWarnings("unchecked")
			ArgumentCaptor<java.util.Collection<TranStatus>> statuses =
					ArgumentCaptor.forClass(java.util.Collection.class);
			verify(repository).findAllByStatusInAndProcessedBetweenOrderByProcessedAsc(
					statuses.capture(), eq(start), eq(end));
			assertThat(statuses.getValue())
					.containsExactlyInAnyOrder(TranStatus.COMPLETED, TranStatus.ERROR, TranStatus.PROCESSING);
		}
	}

	@Nested
	@DisplayName("wallet-to-wallet transfers")
	class WalletToWalletTransfer {

		// TRANSFER + INTERNAL is the standard spelling every service is converging on. The old
		// PAYMENT + NONE remap must stay gone: veengu keys its rollout switch on the type token it
		// receives, so a silently rewritten shape would take a different rail from the one configured.
		@Test
		@DisplayName("dispatch sends a wallet-sourced INTERNAL transfer to veengu as TRANSFER + INTERNAL, unrewritten")
		void walletSourcedInternalTransferKeepsItsShape() {
			var request = TransactionDto.builder()
					.transactionType(TransactionTypeDto.TRANSFER)
					.extendedType(ExtendedTypeDto.INTERNAL)
					.sourceAccount("2000000001")
					.destinationAccount("2000000002")
					.build();
			when(walletClient.postTransaction(any())).thenReturn(
					TransactionDto.builder().responseCode("000").build());

			var result = service.processRequest(request, Optional.empty());

			assertThat(result.getResponseCode()).isEqualTo("000");
			var sent = ArgumentCaptor.forClass(TransactionDto.class);
			verify(walletClient).postTransaction(sent.capture());
			assertThat(sent.getValue().getTransactionType()).isEqualTo(TransactionTypeDto.TRANSFER);
			assertThat(sent.getValue().getExtendedType()).isEqualTo(ExtendedTypeDto.INTERNAL);
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}
	}

	@Nested
	@DisplayName("ZIPIT transfers")
	class ZipitTransfer {

		private Transaction zipitTx() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setStatus(TranStatus.PROCESSING);
			tx.setReference("ZIP-REF-1");
			return tx;
		}

		private TransactionDto response(String code) {
			return TransactionDto.builder().responseCode(code).build();
		}

		@Test
		@DisplayName("dispatch routes ZIPIT to ZimSwitch, never to core banking")
		void dispatchRoutesToZimSwitch() {
			var request = TransactionDto.builder()
					.transactionType(TransactionTypeDto.TRANSFER)
					.extendedType(ExtendedTypeDto.ZIPIT)
					.sourceAccount("0011")
					.build();
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("000"));

			var result = service.processRequest(request, Optional.empty());

			assertThat(result.getResponseCode()).isEqualTo("000");
			verify(zimSwitchClient).postTransaction(any(TransactionDto.class));
			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
		}

		@Test
		@DisplayName("resolveZipitStatus: the switch answered → COMPLETED (code says paid or not); 009/096/094 → PROCESSING")
		void resolveStatus() {
			assertThat((TranStatus) ReflectionTestUtils.invokeMethod(service, "resolveZipitStatus", "000"))
					.isEqualTo(TranStatus.COMPLETED);
			// Only genuinely-ambiguous outcomes stay PROCESSING for the reconciliation job.
			assertThat((TranStatus) ReflectionTestUtils.invokeMethod(service, "resolveZipitStatus", "009"))
					.isEqualTo(TranStatus.PROCESSING);
			assertThat((TranStatus) ReflectionTestUtils.invokeMethod(service, "resolveZipitStatus", "096"))
					.isEqualTo(TranStatus.PROCESSING);
			// 094 duplicate must never go terminal — reconciled, not failed
			assertThat((TranStatus) ReflectionTestUtils.invokeMethod(service, "resolveZipitStatus", "094"))
					.isEqualTo(TranStatus.PROCESSING);
			// A DECLINE IS AN ANSWER, NOT AN ERROR. 006 (declined) and 051 (insufficient funds) are terminal
			// COMPLETED carrying a non-"000" code — exactly as a declined RTGS or internal transfer lands, so
			// the UI paints "TRAN FAILED" and the audit records a FAILURE (both read the CODE). ERROR is for
			// when an error actually happened and there is NO verdict: unreachable, threw, or never received.
			assertThat((TranStatus) ReflectionTestUtils.invokeMethod(service, "resolveZipitStatus", "006"))
					.isEqualTo(TranStatus.COMPLETED);
			assertThat((TranStatus) ReflectionTestUtils.invokeMethod(service, "resolveZipitStatus", "051"))
					.isEqualTo(TranStatus.COMPLETED);
		}

		@Test
		@DisplayName("reconcile: ENQUIRY 000 settles a PROCESSING send to COMPLETED")
		void reconcileSettles() {
			Transaction tx = zipitTx();
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("000"));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(any())).thenReturn(Optional.empty());   // skip confirmation email

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("000");
		}

		@Test
		@DisplayName("reconcile: ENQUIRY 006 settles a declined send as COMPLETED with the failing code")
		void reconcileFails() {
			Transaction tx = zipitTx();
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("006"));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.reconcileZipitTransaction(tx);

			// A decline is an ANSWER: terminal-COMPLETED, and the non-"000" code is what makes it a failure —
			// the same shape a declined RTGS or internal transfer takes, so the UI and the audit trail (which
			// both read the code) treat every rail's decline identically.
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
		}

		@Test
		@DisplayName("reconcile: ENQUIRY 025 (never received) fails to ERROR")
		void reconcileNotReceived() {
			Transaction tx = zipitTx();
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("025"));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.TRAN_ORIGINAL_NOT_FOUND);
			assertThat(result.getReconciliationAttempts()).isZero();
			// A failure reads like every other failed transfer. WHICH of our services could not reach which
			// other one is plumbing — it belongs in the logs and the audit trail, not on the customer's screen.
			assertThat(result.getResponseDescription())
					.as("no ZIPIT-specific wording leaks to the customer")
					.isEqualTo("Unexpected error occurred processing request")
					.doesNotContainIgnoringCase("switch")
					.doesNotContainIgnoringCase("zipit");
		}

		// ...but when the upstream DID say why, that reason always wins — "Invalid account" tells the customer
		// what to fix, where a house string tells them nothing.
		@Test
		@DisplayName("reconcile: a declined send keeps the upstream's own reason")
		void reconcileDeclinedKeepsUpstreamReason() {
			Transaction tx = zipitTx();
			var declined = TransactionDto.builder()
					.responseCode("006")
					.responseDescription("Invalid account at POSB")
					.build();
			when(zimSwitchClient.postTransaction(any())).thenReturn(declined);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);   // answered, and the answer was no
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(result.getResponseDescription()).isEqualTo("Invalid account at POSB");
		}

		// "Never received" is 025 and nothing else: 004 is not a verdict, so the send stays in flight.
		@Test
		@DisplayName("reconcile: ENQUIRY 004 is not a verdict — the send stays PROCESSING and the attempt is counted")
		void reconcile004KeepsPolling() {
			Transaction tx = zipitTx();
			tx.setProcessed(java.time.LocalDateTime.now());
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("004"));
			when(serviceConfig.getZipitReconciliationMaxAttempts()).thenReturn(1440);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getReconciliationAttempts()).isEqualTo(1);
			verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
		}

		@Test
		@DisplayName("reconcile: ENQUIRY 009 leaves the send PROCESSING and counts the attempt")
		void reconcileStillProcessing() {
			Transaction tx = zipitTx();
			tx.setProcessed(java.time.LocalDateTime.now());
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("009"));
			when(serviceConfig.getZipitReconciliationMaxAttempts()).thenReturn(1440);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			// The attempt MUST be persisted, not just held in memory — it is the only thing that stops an
			// unresolvable row (zimswitch answers 009 forever for DEBIT_FAILED) being enquired for eternity.
			assertThat(result.getReconciliationAttempts()).isEqualTo(1);
			verify(repository).saveAndFlush(any(Transaction.class));
		}

		// REGRESSION: zimswitch answers 009 indefinitely for a DEBIT_FAILED send, and the poller query is
		// oldest-first with a page limit — so an unresolvable row used to sit at the head of the queue for
		// ever, re-enquired every cycle, and would eventually starve newer PROCESSING sends. Once the row
		// exhausts its attempts it is parked: still PROCESSING (that IS the truth — money may have moved),
		// but out of the poller's query so back office can settle it by hand.
		@Test
		@DisplayName("reconcile: an unresolvable send is parked once it exhausts its enquiry attempts")
		void reconcileParksAfterMaxAttempts() {
			Transaction tx = zipitTx();
			tx.setProcessed(java.time.LocalDateTime.now());
			tx.setReconciliationAttempts(9);
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("009"));
			when(serviceConfig.getZipitReconciliationMaxAttempts()).thenReturn(10);
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getReconciliationAttempts()).isEqualTo(10);
			// Parked, NOT failed — the outcome is genuinely unknown, so we must not tell the customer it failed.
			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
		}

		@Test
		@DisplayName("poller query: parked rows (attempts at the cap) are excluded")
		void pollerQueryExcludesParkedRows() {
			when(serviceConfig.getZipitReconciliationMaxAttempts()).thenReturn(1440);

			service.getProcessingZipitTransactions(java.time.LocalDateTime.now(), 200);

			verify(repository).findAllByStatusAndExtendedTypeAndUpdatedBeforeAndReconciliationAttemptsLessThanOrderByUpdatedAsc(
					eq(TranStatus.PROCESSING), eq(ExtendedType.ZIPIT), any(java.time.LocalDateTime.class), eq(1440),
					any());
		}

		// REGRESSION: a send that timed out never got an RRN back, so the ENQUIRY response is the only place
		// the switch reference can be captured. Without this, a poller-settled ZIPIT lands COMPLETED with no
		// reference at all and treasury has nothing to reconcile the leg against.
		@Test
		@DisplayName("reconcile: ENQUIRY 000 persists the switch reference returned by zimswitch")
		void reconcilePersistsUpstreamReference() {
			Transaction tx = zipitTx();
			when(zimSwitchClient.postTransaction(any()))
					.thenReturn(TransactionDto.builder().responseCode("000").upstreamReference("RRN-9911").build());
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(any())).thenReturn(Optional.empty());   // skip confirmation email

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getUpstreamReference()).isEqualTo("RRN-9911");
		}

		@Test
		@DisplayName("reconcile: a reference-less ENQUIRY response never blanks a reference we already hold")
		void reconcileKeepsExistingUpstreamReference() {
			Transaction tx = zipitTx();
			tx.setUpstreamReference("RRN-FROM-SEND");
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("000"));
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(any())).thenReturn(Optional.empty());

			Transaction result = service.reconcileZipitTransaction(tx);

			assertThat(result.getUpstreamReference()).isEqualTo("RRN-FROM-SEND");
		}

		// REGRESSION: a Feign timeout on the send is the ambiguous case the reconciliation poller exists
		// for — the transfer may already have moved money. The poller settles it by ENQUIRY, and zimswitch
		// matches that ENQUIRY against the reference WE sent (it persists our reference verbatim). The
		// reference was previously only written back on the success path, so a timeout left it null and the
		// row could never be settled. Assert the persisted reference IS the one that went on the wire.
		@Test
		@DisplayName("dispatch timeout: parks PROCESSING and persists the reference actually sent")
		void timeoutPersistsTheReferenceThatWasSent() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setReference(null);

			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(zimSwitchClient.postTransaction(any()))
					.thenThrow(new RuntimeException("Read timed out executing POST /api/transactions"));

			Transaction result = service.processApprovedTransaction(tx);

			var sent = org.mockito.ArgumentCaptor.forClass(TransactionDto.class);
			verify(zimSwitchClient).postTransaction(sent.capture());

			assertThat(result.getStatus())
					.as("ambiguous outcome must park in PROCESSING, never ERROR — the send may have settled")
					.isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getReference())
					.as("the poller's ENQUIRY is matched by zimswitch on this reference — it cannot be null")
					.isNotNull()
					.isEqualTo(sent.getValue().getReference());
		}

		// A send that NEVER LEFT US is not ambiguous: zimswitch never saw it, so no money moved and nothing
		// is in flight. Parking it PROCESSING told the customer a payment was "awaiting settlement" that was
		// never sent, and handed the poller a reference zimswitch has never heard of. Only zimswitch itself
		// can put a ZIPIT in flight. (Found in live QA with zimswitch down: "No servers available for
		// service: zimswitch-integration" -> UnknownHostException -> a PROCESSING row for a dead transfer.)
		@Test
		@DisplayName("zimswitch unreachable: definitive ERROR, never PROCESSING — the send never left us")
		void unreachableZimSwitchFailsDefinitively() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setStatus(TranStatus.AUTH_APPROVED);

			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(zimSwitchClient.postTransaction(any())).thenThrow(new RuntimeException(
					"zimswitch-integration executing POST /api/transactions",
					new UnknownHostException("zimswitch-integration")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus())
					.as("the request never reached zimswitch, so the transfer definitively did not happen")
					.isEqualTo(TranStatus.ERROR);
		}

		@Test
		@DisplayName("connection refused: definitive ERROR — nothing was dispatched")
		void refusedConnectionFailsDefinitively() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setStatus(TranStatus.AUTH_APPROVED);

			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(zimSwitchClient.postTransaction(any())).thenThrow(
					new RuntimeException("connect failed", new ConnectException("Connection refused")));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
		}

		private Transaction zipitBulkChild() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");   // stamped on every child when the basket debit lands
			tx.setReference(null);
			return tx;
		}

		private TransactionDto captureSentZipit(Transaction tx) {
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(zimSwitchClient.postTransaction(any())).thenReturn(response("000"));
			when(userService.get(any())).thenReturn(Optional.empty());

			service.processApprovedTransaction(tx);

			var sent = org.mockito.ArgumentCaptor.forClass(TransactionDto.class);
			verify(zimSwitchClient).postTransaction(sent.capture());
			return sent.getValue();
		}

		// REGRESSION — the trap that would silently lose money. Non-ZIPIT bulk children all share the ONE
		// bulk-debit reference. ZIPIT must NOT: zimswitch deduplicates preApproved sends on the reference we
		// give it, so a shared reference would make every child after the first look like a duplicate of the
		// first, and only ONE beneficiary in the whole basket would ever be credited.
		@Test
		@DisplayName("bulk child: each ZIPIT child sends its OWN reference, never the shared bulk-debit one")
		void zipitBulkChildGetsItsOwnReference() {
			Transaction tx = zipitBulkChild();

			TransactionDto sent = captureSentZipit(tx);

			assertThat(sent.getReference())
					.as("a shared reference would be deduped by zimswitch — only the first child would pay")
					.isNotNull()
					.isNotEqualTo("BULK-DEBIT-REF");
			assertThat(sent.getUpstreamReference())
					.as("zimswitch dedups preApproved sends on this — it must be the child's own reference")
					.isEqualTo(sent.getReference());
		}

		@Test
		@DisplayName("bulk child: sent preApproved, carrying the basket debit as the additional reference")
		void zipitBulkChildIsPreApproved() {
			Transaction tx = zipitBulkChild();

			TransactionDto sent = captureSentZipit(tx);

			// The basket was already debited to the ZimSwitch suspense — zimswitch must credit only, or the
			// customer is debited a second time.
			assertThat(sent.isPreApproved()).isTrue();
			assertThat(sent.getAdditionalUpstreamReference()).isEqualTo("BULK-DEBIT-REF");
		}

		@Test
		@DisplayName("individual child: NOT preApproved — zimswitch still owns both legs")
		void zipitIndividualChildIsNotPreApproved() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setDebitMode(DebitMode.INDIVIDUAL);
			tx.setBatchId("batch-1");

			TransactionDto sent = captureSentZipit(tx);

			assertThat(sent.isPreApproved())
					.as("an INDIVIDUAL child has NOT been debited yet — zimswitch must run the debit leg")
					.isFalse();
		}

		// The rule: a basket's children may share the ONE bulk-debit reference only when no leg is deduplicated
		// downstream on the reference we send — INTERNAL (stays in the BR ledger) and the two in-InnBucks
		// wallet crossings (safe while Veengu validateDuplicates is off). This pins the INTERNAL case.
		@Test
		@DisplayName("bulk child: an INTERNAL child still sends the shared bulk-debit reference")
		void internalBulkChildStillSharesTheBulkReference() {
			Transaction tx = bulkChild(ExtendedType.INTERNAL);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(bankClient.postTransaction(any())).thenReturn(response("000"));

			service.processApprovedTransaction(tx);

			var sent = org.mockito.ArgumentCaptor.forClass(TransactionDto.class);
			verify(bankClient).postTransaction(sent.capture());
			assertThat(sent.getValue().getReference()).isEqualTo("BULK-DEBIT-REF");
		}

		// A BANK_TO_WALLET basket stays inside InnBucks and crosses only into Veengu, whose reference dedup
		// (processDeposit) is gated OFF by validateDuplicates for our wallet participants. So — like INTERNAL —
		// its children reuse the ONE bulk-debit reference, which is what lets recon tie every wallet credit
		// back to the single bank debit. (A bulk child's bank debit is skipped — the basket already funded it
		// — so only the wallet credit leg goes out, carrying the shared reference.)
		@Test
		@DisplayName("bulk child: a BANK_TO_WALLET child sends the shared bulk-debit reference to the wallet")
		void bankToWalletBulkChildSharesTheBulkReference() {
			Transaction tx = bulkChild(ExtendedType.BANK_TO_WALLET);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(walletClient.postTransaction(any())).thenReturn(response("000"));

			service.processApprovedTransaction(tx);

			var sent = org.mockito.ArgumentCaptor.forClass(TransactionDto.class);
			verify(walletClient).postTransaction(sent.capture());
			assertThat(sent.getValue().getReference())
					.as("with Veengu validateDuplicates off, a bank-to-wallet basket shares one reference")
					.isEqualTo("BULK-DEBIT-REF");
		}

		// ...but anything leaving us for ANOTHER bank must carry its OWN reference: every downstream keys
		// duplicate detection off the reference we send, so a shared reference across an outbound basket
		// makes each child after the first look like a retry of the first — and only ONE beneficiary in the
		// basket is ever paid. Holds for RTGS exactly as it does for ZIPIT.
		// An RTGS bulk child never posts to the bank (it is already funded), so its reference goes upstream
		// later, on the Trustlink notification — which is built from the PERSISTED reference
		// (TransactionProcessor.processPendingSwiftTransactions). That persisted value is therefore what has
		// to be unique: share it across the basket and the other bank sees every child after the first as a
		// duplicate of the first.
		@Test
		@DisplayName("bulk child: an RTGS child keeps its OWN reference, never the shared bulk-debit one")
		void rtgsBulkChildGetsItsOwnReference() {
			Transaction tx = bulkChild(ExtendedType.RTGS);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(systemSettingService.isRtgsNotificationsEnabled()).thenReturn(true);

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getReference())
					.as("a shared reference would be deduped upstream — only the first child would be paid")
					.isNotNull()
					.isNotEqualTo("BULK-DEBIT-REF");
			assertThat(result.getDebitReference())
					.as("the basket debit stays linked to the child for reconciliation")
					.isEqualTo("BULK-DEBIT-REF");
		}

		// THE double-debit guard. An RTGS bulk child is already funded — the basket total was debited to the
		// RTGS suspense in one go — so it must NOT be posted to bankers-realm, which would debit the customer
		// a second time. Only the debit lives at the bank; the credit to the other bank is a Trustlink
		// notification, sent per child by processPendingSwiftTransactions off its own reference. So the child
		// must come back successful (000) and PENDING notification, having touched no bank client at all.
		@Test
		@DisplayName("bulk child: an RTGS child skips the bank debit — the basket already paid for it")
		void rtgsBulkChildIsNotDebitedAgain() {
			Transaction tx = bulkChild(ExtendedType.RTGS);
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(systemSettingService.isRtgsNotificationsEnabled()).thenReturn(true);

			Transaction result = service.processApprovedTransaction(tx);

			verify(bankClient, never()).postTransaction(any(TransactionDto.class));
			verify(zimSwitchClient, never()).postTransaction(any(TransactionDto.class));
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("000");
			// PENDING is what puts it in front of the Trustlink poller — without it the beneficiary at the
			// other bank is never credited and the money simply sits in the RTGS suspense.
			assertThat(result.getNotificationStatus()).isEqualTo(NotificationStatus.PENDING);
		}

		@Test
		@DisplayName("individual child: an RTGS child IS debited at the bank, as always")
		void rtgsIndividualChildIsStillDebited() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.RTGS);
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setDebitMode(DebitMode.INDIVIDUAL);
			tx.setBatchId("batch-1");
			when(repository.findById(anyString())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(bankClient.postTransaction(any())).thenReturn(response("000"));

			service.processApprovedTransaction(tx);

			verify(bankClient).postTransaction(any(TransactionDto.class));
		}

		private Transaction bulkChild(ExtendedType extendedType) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(extendedType);
			tx.setStatus(TranStatus.BULK_DEBIT_APPROVED);
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");
			tx.setDebitReference("BULK-DEBIT-REF");
			return tx;
		}

		@Test
		@DisplayName("basket debit: goes to bankers-realm (the suspense), never to zimswitch")
		void zipitBulkDebitGoesToBankersRealm() {
			var request = TransactionDto.builder()
					.transactionType(TransactionTypeDto.TRANSFER)
					.extendedType(ExtendedTypeDto.ZIPIT)
					.build();
			when(bankClient.postTransaction(any())).thenReturn(response("000"));

			service.postZipitBulkDebit(request);

			// processRequest would have routed this ZIPIT to zimswitch — correct for a child send, wrong for
			// the basket debit, which must fund the ZimSwitch suspense on the bank side.
			verify(bankClient).postTransaction(any(TransactionDto.class));
			verify(zimSwitchClient, never()).postTransaction(any(TransactionDto.class));
		}
	}

	@Nested
	@DisplayName("processApproval() — partial approval")
	class ProcessApproval {

		// REGRESSION: a partial ("01") approval must move the transaction itself to PARTIALLY_APPROVED, not
		// leave it sitting in INITIATED. Applies to every multi-approval auth type (EXTENDED, TIERED).
		@Test
		void partialApprovalMarksTransactionPartiallyApproved() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.INITIATED);
			tx.setApprovedBy(new java.util.ArrayList<>());
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.TIERED, "initiator-user");

			when(actionService.get(any())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId(any(), any())).thenReturn(Optional.of(tx));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01")
							.responseDescription("Request is partially approved").build());
			when(repository.findById(any())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.processApproval(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED));

			assertThat(result.getStatus()).isEqualTo(TranStatus.PARTIALLY_APPROVED);
			assertThat(result.getResponseCode()).isEqualTo("01");
			// Viewer-neutral: stored and shown to every viewer of the details page, so it must
			// not address the acting approver ("from another user" misleads the final approver).
			assertThat(result.getResponseDescription())
					.isEqualTo("Transaction partially approved and pending final authorization");
		}

		// Guards the rejectedBy bug: a rejection must record only the rejecter, NOT carry over prior
		// approvers (the old code did rejectedBy.addAll(getApprovedBy())). Red before the fix.
		@Test
		void rejectionRecordsOnlyTheRejecterNotPriorApprovers() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.PARTIALLY_APPROVED);
			tx.setApprovedBy(new java.util.ArrayList<>(java.util.List.of("Prior Approver")));
			tx.setRejectedBy(new java.util.ArrayList<>());
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.EXTENDED, "initiator-user");

			ActionApprovalRequest req = TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.REJECTED);
			req.setResourceId(tx.getId());
			req.setMessage("Wrong beneficiary");

			when(actionService.getActionByResource(any(), any())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId(any(), any())).thenReturn(Optional.of(tx));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02")
							.responseDescription("Request was rejected").build());
			when(repository.findById(any())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.get(any())).thenReturn(Optional.empty());   // skip rejection email

			service.processApproval(req);

			assertThat(tx.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(tx.getRejectedBy())
					.as("rejectedBy must contain only the rejecter, not prior approvers")
					.hasSize(1)
					.doesNotContain("Prior Approver");
		}

		// A transaction CLAIMED by an in-flight dispatch (PROCESSING) must not be
		// approvable again — the eligibility gate fires before authorizeAction.
		@Test
		void processingTransactionIsNotEligibleForApproval() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.PROCESSING);
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-user");

			when(actionService.get(any())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId(any(), any())).thenReturn(Optional.of(tx));

			Transaction result = service.processApproval(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED));

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("no longer eligible");
			verify(authorizationService, never()).authorizeAction(any(), any());
		}
	}

	/**
	 * P1-1: initiate() with an id re-initiates an EXISTING transaction. The id path must be
	 * scoped to the signed-in client AND gated to a re-initiable (PENDING draft) status —
	 * otherwise an initiator could POST the id of a settled/terminal transaction (or another
	 * client's) and have it reset to INITIATED and re-queued for a second money movement.
	 */
	@Nested
	@DisplayName("initiate() — id re-initiation guard")
	class InitiateReplay {

		/** Builds a client-initiated transfer carrying an id (the row to be re-initiated). RTGS so
		 *  the INTERNAL-only mapTransferType path is skipped; sourceAccountId drives the account load. */
		private Transaction replayRequest() {
			Transaction request = TestFixtures.transferTransaction();
			request.setClientId(TestFixtures.PARTICIPANT_ID);   // matches the signed-in user's participant
			request.setExtendedType(ExtendedType.RTGS);
			request.setSourceAccountId("acct-1");
			request.setBeneficiaryBankId("600001");             // on the RTGS list stubbed below
			return request;                                     // id already stamped by the fixture
		}

		private void stubClientAndAccount() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "acct-1"))
					.thenReturn(Optional.of(TestFixtures.clientAccount("1000000001", Currency.ZWG)));
			// An RTGS is only accepted for a bank on the RTGS list (validateBeneficiaryBank).
			when(authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS)))
					.thenReturn(List.of(BankDto.builder().bin("600001").name("Acacia Bank").build()));
		}

		@Test
		void completedTransactionCannotBeReInitiated() {
			Transaction request = replayRequest();
			stubClientAndAccount();

			Transaction settled = TestFixtures.transferTransaction();
			settled.setStatus(TranStatus.COMPLETED);
			when(repository.findFirstByIdAndClientId(request.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(settled));
			// The old unscoped get() (repository.findById) WOULD have loaded and re-initiated this
			// settled row — stub it so the guard is proven; lenient because the fix never calls it.
			org.mockito.Mockito.lenient().when(repository.findById(request.getId()))
					.thenReturn(Optional.of(settled));

			ActionResponseDto response = service.initiate(request);

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(settled.getStatus())
					.as("a settled transaction must not be reset to INITIATED")
					.isEqualTo(TranStatus.COMPLETED);
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void foreignTransactionIdIsNotFound() {
			Transaction request = replayRequest();
			stubClientAndAccount();

			// Scoped lookup for another client's id returns empty — no mutation, no re-queue.
			when(repository.findFirstByIdAndClientId(request.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());
			// The old unscoped get() WOULD have resolved (and re-initiated) the foreign row — stub it
			// so the cross-client guard is proven; lenient because the fix never calls findById.
			Transaction foreign = TestFixtures.transferTransaction();
			foreign.setStatus(TranStatus.PENDING);
			org.mockito.Mockito.lenient().when(repository.findById(request.getId()))
					.thenReturn(Optional.of(foreign));

			ActionResponseDto response = service.initiate(request);

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void pendingDraftStillInitiates() {
			Transaction request = replayRequest();
			stubClientAndAccount();

			Transaction draft = TestFixtures.transferTransaction();
			draft.setStatus(TranStatus.PENDING);
			when(repository.findFirstByIdAndClientId(request.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(draft));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(authorizationService.initiateActionApproval(any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(request);

			// The PENDING draft passed the gate and was queued for authorization.
			verify(authorizationService).initiateAction(any(), any(), any());
		}
	}

	// RTGS and ZIPIT name the receiving bank by its BIN. The screens only offer banks on the list, but a
	// request that named any other value used to be accepted: the customer was debited, and for an RTGS a
	// notification went out with no bank's SWIFT code on it. initiate() now refuses it before anything is saved.
	@Nested
	@DisplayName("initiate() — the receiving bank of an RTGS or ZIPIT")
	class BeneficiaryBank {

		private static final String ACCOUNT_ID = "acct-1";

		private Transaction payment(ExtendedType rail, String bankId) {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setId(null);                                      // a brand-new payment
			tx.setClientId(TestFixtures.PARTICIPANT_ID);
			tx.setExtendedType(rail);
			tx.setSourceAccountId(ACCOUNT_ID);
			tx.setBeneficiaryBankId(bankId);
			return tx;
		}

		private BankDto bank(String bin) {
			return BankDto.builder().bin(bin).name("Bank " + bin).build();
		}

		@BeforeEach
		void aClientWithALinkedBankAccount() {
			when(participantService.get(TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.SIMPLE)));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, ACCOUNT_ID))
					.thenReturn(Optional.of(TestFixtures.clientAccount("1000000001", Currency.ZWG)));
		}

		private void assertRefused(Transaction tx, String message) {
			assertThatThrownBy(() -> service.initiate(tx))
					.isInstanceOf(ValidationException.class)
					.hasMessage(message);
			verify(repository, never()).saveAndFlush(any(Transaction.class));
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void anRtgsToABankThatIsNotOnTheListIsRefused() {
			when(authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS)))
					.thenReturn(List.of(bank("600001"), bank("600002")));

			assertRefused(payment(ExtendedType.RTGS, "772f70f6-579d-38ad-95a2-bd99123c1a87"),
					"Beneficiary bank is not available for RTGS transfers");
		}

		// Each rail has its own list: a bank that takes RTGS need not take ZIPIT.
		@Test
		void aZipitToABankThatOnlyTakesRtgsIsRefused() {
			when(authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT)))
					.thenReturn(List.of(bank("600001"), bank("600003")));

			assertRefused(payment(ExtendedType.ZIPIT, "600002"),
					"Beneficiary bank is not available for ZIPIT transfers");
		}

		@Test
		void anRtgsThatNamesNoBankIsRefusedWithoutAskingForTheList() {
			assertRefused(payment(ExtendedType.RTGS, " "), "Beneficiary bank is required for RTGS transfers");

			verifyNoInteractions(authProfileService);
		}

		// If the list cannot be had, nothing can be checked against it — and the payment does not go.
		@Test
		void anEmptyBankListRefusesRatherThanLetsThrough() {
			when(authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT))).thenReturn(List.of());

			assertRefused(payment(ExtendedType.ZIPIT, "600003"),
					"Beneficiary bank is not available for ZIPIT transfers");
		}

		@Test
		void aZipitToABankOnTheZipitListGoesAhead() {
			Transaction request = payment(ExtendedType.ZIPIT, "600003");
			request.setId("draft-1");                            // re-initiating a draft keeps the stubbing small
			Transaction draft = payment(ExtendedType.ZIPIT, "600003");
			draft.setId("draft-1");
			draft.setStatus(TranStatus.PENDING);
			when(authProfileService.getBanksByTranType(Optional.of(BankTranType.ZIPIT)))
					.thenReturn(List.of(bank("600001"), bank("600003")));
			when(repository.findFirstByIdAndClientId("draft-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(draft));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(authorizationService.initiateActionApproval(any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(request);

			verify(authorizationService).initiateAction(any(), any(), any());
		}

		// Only the two rails that name another bank are checked; an internal transfer has no bank to look up.
		@Test
		void anInternalTransferNeverConsultsTheBankList() {
			Transaction request = payment(ExtendedType.INTERNAL, null);
			request.setId("draft-2");
			when(repository.findFirstByIdAndClientId("draft-2", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			service.initiate(request);

			verifyNoInteractions(authProfileService);
		}
	}
	/**
	 * Claim/call/record: the approval path commits a PROCESSING claim BEFORE the
	 * core-banking dispatch. A crash mid-call therefore parks the row in PROCESSING
	 * for back-office reconciliation (no automatic retry) instead of erasing all
	 * evidence of a transfer that may have happened.
	 */
	@Nested
	@DisplayName("processApprovedTransaction() — claim/call/record")
	class ClaimCallRecord {

		private java.util.List<TranStatus> recordSavedStatuses(Transaction tx) {
			java.util.List<TranStatus> savedStatuses = new java.util.ArrayList<>();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
				Transaction saved = i.getArgument(0);
				savedStatuses.add(saved.getStatus());   // snapshot — the instance mutates later
				return saved;
			});
			return savedStatuses;
		}

		@Test
		void claimsProcessingBeforeDispatchThenRecordsOutcome() {
			Transaction tx = TestFixtures.transferTransaction();   // INTERNAL, INDIVIDUAL
			var savedStatuses = recordSavedStatuses(tx);
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder()
							.responseCode("006").responseDescription("insufficient funds").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(savedStatuses.get(0))
					.as("the PROCESSING claim must persist before the core-banking call")
					.isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("006");
			assertThat(result.getProcessed()).isNotNull();
		}

		@Test
		void confirmationEmailStillSendsOnScheduledThreadWithNoSecurityContext() {
			// Recurring standing-order payments run with NO security context. The old eager
			// requireNonNull(WebUtil.getCurrentUser()) NPE'd and the swallowing catch silently
			// dropped the customer's confirmation + PDF receipt. The initiator is the real TO.
			MockSecurityContext.clear();   // simulate the scheduled job thread

			Transaction tx = TestFixtures.transferTransaction();   // INTERNAL, non-batch
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder().responseCode("000").build());
			when(userService.get(tx.getInitiatedBy())).thenReturn(Optional.of(TestFixtures.user()));
			when(fileExportService.generateTransactionConfirmation(any(Transaction.class)))
					.thenReturn(new ByteArrayInputStream(new byte[0]));
			when(actionService.getActionByResource(tx.getId(), tx.getClientId()))
					.thenReturn(Optional.empty());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getResponseCode()).isEqualTo("000");
			verify(notificationService).sendEmail(
					argThat(to -> to != null && to.length == 1 && "john.smith@example.com".equals(to[0])),
					any(), any(), anyString(), anyString(), any(), anyString());
		}

		@Test
		void propagatesSourceAndDestinationBranchToCoreBanking() {
			// GL-to-GL internal transfers fail at BankersRealm without both branch codes; the outbound
			// request must carry the source AND destination branch persisted on the transaction.
			Transaction tx = TestFixtures.transferTransaction();   // INTERNAL, INDIVIDUAL
			tx.setBatchId("batch-1");                              // suppress the per-transaction notification
			tx.setSourceAccountBranch("BR01");
			tx.setBeneficiaryAccountBranch("BR02");
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			service.processApprovedTransaction(tx);

			verify(bankClient).postTransaction(argThat(dto ->
					"BR01".equals(dto.getSourceAccountBranch())
							&& "BR02".equals(dto.getDestinationAccountBranch())));
		}

		@Test
		void dispatchExceptionRecordsErrorAfterTheClaim() {
			Transaction tx = TestFixtures.transferTransaction();
			var savedStatuses = recordSavedStatuses(tx);
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenThrow(new RuntimeException("bank down"));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(savedStatuses.get(0)).isEqualTo(TranStatus.PROCESSING);
			assertThat(savedStatuses.get(savedStatuses.size() - 1)).isEqualTo(TranStatus.ERROR);
			// A TRANSACTION carries the three-char core-banking family, so a definitive failure is "006".
			// "96" is the two-char approval-workflow code and does not belong on a transaction.
			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.TRAN_PROCESSING_ERROR);
		}

		// REGRESSION — recon ties a basket entry back to its single bulk debit by the shared reference. The
		// outgoing reference is written to our row BEFORE dispatch, so a transport error (Feign timeout /
		// unreachable bank) that jumps to the catch cannot strand the ERRORed child with the STAN it was
		// minted at initiation. Without the pre-dispatch write the failed child keeps its own reference and
		// recon can no longer match it to the debit. Fails before the pre-dispatch write, passes after.
		@Test
		@DisplayName("bulk child: a dispatch that THROWS still records the shared bulk-debit reference")
		void internalBulkChildKeepsBulkReferenceWhenDispatchThrows() {
			Transaction tx = TestFixtures.transferTransaction();   // INTERNAL
			tx.setDebitMode(DebitMode.BULK);
			tx.setBatchId("batch-1");                              // suppress the per-transaction notification
			tx.setDebitReference("BULK-DEBIT-REF");   // stamped on every child when the basket debit lands
			tx.setReference("OWN-INIT-STAN");         // initiation STAN — must be overwritten before dispatch
			recordSavedStatuses(tx);
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenThrow(new RuntimeException("bank down"));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getReference())
					.as("a failed INTERNAL bulk child must still carry the shared bulk-debit reference")
					.isEqualTo("BULK-DEBIT-REF");
		}

		// End-to-end through processApproval: hook records the approver, the claim
		// commits PROCESSING, then dispatch and the final record. Locks the full chain
		// the user-approval request travels.
		@Test
		void fullApprovalThroughProcessApprovalClaimsAndCompletes() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setStatus(TranStatus.INITIATED);
			tx.setApprovedBy(new java.util.ArrayList<>());
			QueuedAction qa = TestFixtures.queuedAction(Action.TRANSACTION, AuthType.BASIC, "initiator-user");

			var savedStatuses = recordSavedStatuses(tx);
			when(actionService.get(any())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId(any(), any())).thenReturn(Optional.of(tx));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(bankClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder()
							.responseCode("006").responseDescription("insufficient funds").build());

			Transaction result = service.processApproval(
					TestFixtures.approvalRequest(qa.getId(), ApprovalStatus.APPROVED));

			assertThat(savedStatuses).contains(TranStatus.PROCESSING);
			assertThat(savedStatuses.indexOf(TranStatus.PROCESSING))
					.as("the claim must persist before the final record")
					.isLessThan(savedStatuses.lastIndexOf(TranStatus.COMPLETED));
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getApprovedBy()).isNotEmpty();
		}
	}

	@Nested
	@DisplayName("telegraphic transfers")
	class TelegraphicTransfer {

		private Transaction newTelegraphicTransaction() {
			return Transaction.builder()
					.type(TranType.TRANSFER)
					.extendedType(ExtendedType.TELEGRAPHIC)
					.amount(new BigDecimal("1500"))
					// Denominated per the basis: BENEFICIARY_AMOUNT below, so the destination currency.
					.currency(Currency.USD)
					.clientId("participant-1")
					.sourceAccountId("ACC-001")
					.beneficiaryName("Global Supplier Ltd")
					.beneficiaryAccount("GB29NWBK60161331926819")
					.beneficiaryBankName("Barclays Bank")
					.beneficiaryBankSwiftCode("BARCGB22")
					.telegraphicTransferRequest(TelegraphicTransferRequest.builder()
							.beneficiaryCountry("GB")
							.beneficiaryTown("London")
							// Every address component is mandatory — International Banking sends the full
							// structured address to SWIFT.
							.beneficiaryStreet("10 Downing Street")
							.beneficiaryBuildingName("Barclays House")
							.beneficiarySuburb("Westminster")
							.purposeOfPayment(PurposeOfPayment.GOODS)
							.chargeType(ChargeType.OUR)
							// Advance payment is the wizard's default — carries the full/part split,
							// an invoice and a delivery period.
							.paymentBasis(PaymentBasis.ADVANCE_PAYMENT)
							.paymentType(PaymentType.FULL)
							.invoiceNo("INV-2026-001")
							.deliveryPeriodDays(30)
							.destinationCurrency("USD")
							.sourceOfFunds(SourceOfFunds.FCA_NOSTRO_FUNDS)
							.amountBasis(AmountBasis.BENEFICIARY_AMOUNT)
							.build())
					.attachmentSessionIds(List.of("session-1", "session-2"))
					.build();
		}

		private Participant simpleAuthParticipant() {
			var participant = new Participant();
			participant.setName("Acme Ltd");
			participant.setAuthType(AuthType.SIMPLE);
			return participant;
		}

		/** Routes initiate() down the non-client branch (no account lookup) with TT config stubbed. */
		private void stubInitiateScaffolding() {
			MockSecurityContext.setUserWithPermissions(); // no ROLE_CLIENT — back-office style path
			lenient().when(participantService.get("participant-1"))
					.thenReturn(Optional.of(simpleAuthParticipant()));
			lenient().when(serviceConfig.getTelegraphicTransferSupportedCurrencies()).thenReturn(List.of("USD", "GBP"));
			// TT is gated by the client-feature matrix; the validation tests below are about the OTHER rules,
			// so they run with it on (the @BeforeEach lenient default). telegraphicRejectedWhenFeatureOff covers off.
		}

		@Nested
		@DisplayName("initiate() validation")
		class InitiateValidation {

			// Outbound international payments are gated per client type: with the feature off, a forged API
			// request must be refused even though the UI hides the nav link and blocks the view.
			@Test
			void telegraphicRejectedWhenFeatureOff() {
				MockSecurityContext.setUserWithPermissions();
				lenient().when(participantService.get("participant-1"))
						.thenReturn(Optional.of(simpleAuthParticipant()));
				when(clientFeatureService.isEnabled(eq(ClientFeature.TELEGRAPHIC_TRANSFER), any(Participant.class)))
						.thenReturn(false);

				var response = service.initiate(newTelegraphicTransaction());

				assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
				assertThat(response.getResponseDescription()).contains("not available on this profile");
				verify(repository, never()).saveAndFlush(any(Transaction.class));
			}

			@Test
			void rejectsMissingTtDetails() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setTelegraphicTransferRequest(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("details are required");
			}

			// An account pasted from a spreadsheet in scientific notation ("9.14E+12") has already lost
			// digits; it used to go all the way to the receiving bank, which rejected it after the
			// client had been debited. Every transfer rail refuses it at initiation instead. (A
			// repairable ".00" is cleaned by normalizeBeneficiaryAccount — see AccountNumbersTest.)
			@Test
			void rejectsSpreadsheetFormattedBeneficiaryAccount() {
				stubInitiateScaffolding();
				var tx = Transaction.builder()
						.type(TranType.TRANSFER)
						.extendedType(ExtendedType.RTGS)
						.amount(new BigDecimal("1594.78"))
						.currency(Currency.USD)
						.clientId("participant-1")
						.sourceAccountId("ACC-001")
						.beneficiaryName("Rollett Bradley")
						.beneficiaryAccount("9.14E+12")
						.beneficiaryBankName("Stanbic")
						.build();

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Beneficiary account '9.14E+12'")
						.hasMessageContaining("Enter the full account number");
				verify(repository, never()).saveAndFlush(any(Transaction.class));
			}

			@Test
			void rejectsInvalidSwiftCode() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setBeneficiaryBankSwiftCode("NOT-A-SWIFT");

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("8 or 11 characters");
			}

			@Test
			void rejectsUnsupportedDestinationCurrency() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setDestinationCurrency("JPY");

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("currency is not supported");
			}

			@Test
			void rejectsMissingStructuredAddress() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setBeneficiaryTown(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("country and town");
			}

			@Test
			void rejectsMissingStreet() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setBeneficiaryStreet(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Beneficiary street is required");
			}

			@Test
			void rejectsMissingBuildingName() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setBeneficiaryBuildingName("   ");

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Beneficiary building name is required");
			}

			@Test
			void rejectsMissingSuburb() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setBeneficiarySuburb(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Beneficiary suburb is required");
			}

			@Test
			void rejectsMissingSupportingDocuments() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setAttachmentSessionIds(List.of());

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("supporting document");
			}

			@Test
			void rejectsMissingSourceOfFunds() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setSourceOfFunds(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Source of funds is required");
			}

			// Purpose is a fixed goods/services choice — a request without one gives International
			// Banking no exchange-control classification to report the wire under.
			@Test
			void rejectsMissingPurposeOfPayment() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setPurposeOfPayment(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Purpose of payment is required");
			}

			// Without the basis nobody can tell whether the amount is what leaves the account or
			// what the beneficiary receives — the wire would be ambiguous by exactly one FX spread.
			@Test
			void rejectsMissingAmountBasis() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setAmountBasis(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Amount basis is required");
			}

			// Every downstream surface (approvals, BO review, PDF, CSV, IB emails) reads
			// amount + currency together — a currency that contradicts the basis produces an
			// internally inconsistent instruction record, so the server refuses it even though
			// the honest UI can never send one.
			@Test
			void rejectsMissingCurrency() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setCurrency(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Amount currency is required");
			}

			@Test
			void rejectsBeneficiaryAmountCurrencyThatIsNotTheTransferCurrency() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				// basis BENEFICIARY_AMOUNT with destinationCurrency USD, but the amount labelled GBP
				tx.setCurrency(Currency.GBP);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("must match the transfer currency");
			}

			@Test
			void rejectsDebitAmountCurrencyThatIsNotTheSourceAccountCurrency() {
				// Client branch — the loaded account supplies the source-side currency to check against.
				MockSecurityContext.setDefaultUser();
				lenient().when(serviceConfig.getTelegraphicTransferSupportedCurrencies())
						.thenReturn(List.of("USD", "GBP"));
				when(participantService.get("participant-1"))
						.thenReturn(Optional.of(simpleAuthParticipant()));
				when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "ACC-001"))
						.thenReturn(Optional.of(TestFixtures.clientAccount("1000000001", Currency.ZWG)));
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setAmountBasis(AmountBasis.DEBIT_AMOUNT);
				tx.setCurrency(Currency.USD);   // ZWG account, USD-labelled debit amount

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("must match the source account currency");
			}

			@Test
			void acceptsDebitAmountInTheSourceAccountCurrency() {
				MockSecurityContext.setDefaultUser();
				lenient().when(serviceConfig.getTelegraphicTransferSupportedCurrencies())
						.thenReturn(List.of("USD", "GBP"));
				when(participantService.get("participant-1"))
						.thenReturn(Optional.of(simpleAuthParticipant()));
				when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "ACC-001"))
						.thenReturn(Optional.of(TestFixtures.clientAccount("1000000001", Currency.ZWG)));
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setAmountBasis(AmountBasis.DEBIT_AMOUNT);
				tx.setCurrency(Currency.ZWG);           // matches the ZWG account
				tx.setAttachmentSessionIds(List.of());  // fail on the LATER attachment rule instead

				// Failing on the attachment check proves the currency cross-check let a
				// consistent debit-side amount through.
				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("supporting document");
			}

			@Test
			void rejectsIntermediarySameAsBeneficiaryBank() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setHasIntermediaryBank(true);
				tx.getTelegraphicTransferRequest().setIntermediaryBankName("Barclays Bank");
				tx.getTelegraphicTransferRequest().setIntermediaryBankSwiftCode("BARCGB22");

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("must differ");
			}

			@Test
			void rejectsIbanWithBadCheckDigits() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setBeneficiaryAccount("GB28NWBK60161331926819"); // valid is GB29… — tampered check digits

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("IBAN is invalid");
			}

			@Test
			void acceptsPlainAccountNumberThatIsNotIbanShaped() {
				// A non-IBAN account must NOT trip the mod-97 check — it should pass validation
				// (proven by reaching the persist path rather than throwing a ValidationException).
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setBeneficiaryAccount("0123456789");
				when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
					Transaction t = i.getArgument(0);
					if (t.getId() == null) t.setId("tx-telegraphic-plain");
					return t;
				});
				when(telegraphicTransferRequestRepository.findFirstByTransactionId("tx-telegraphic-plain")).thenReturn(Optional.empty());
				when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
						.thenReturn(ActionResponseDto.builder().responseCode("00").build());
				when(authorizationService.initiateActionApproval(any(QueuedAction.class)))
						.thenReturn(ActionResponseDto.builder().responseCode("00").build());

				service.initiate(tx); // does not throw

				verify(telegraphicTransferRequestRepository).saveAndFlush(any(TelegraphicTransferRequest.class));
			}

			@Test
			void stripsWhitespaceAndInvisibleCharactersFromBeneficiaryAccount() {
				// A beneficiary account pasted with a leading space reached FBC verbatim and bounced
				// AFTER approval ("Invalid account"). initiate() must strip every space — visible,
				// non-breaking or zero-width, edge or interior — before validation and persist.
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.setBeneficiaryAccount(" 4827 5238​0076\t2 ");
				when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
					Transaction t = i.getArgument(0);
					if (t.getId() == null) t.setId("tx-normalized-account");
					return t;
				});
				when(telegraphicTransferRequestRepository.findFirstByTransactionId("tx-normalized-account"))
						.thenReturn(Optional.empty());
				when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
						.thenReturn(ActionResponseDto.builder().responseCode("00").build());
				when(authorizationService.initiateActionApproval(any(QueuedAction.class)))
						.thenReturn(ActionResponseDto.builder().responseCode("00").build());

				service.initiate(tx);

				var captor = org.mockito.ArgumentCaptor.forClass(Transaction.class);
				verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(captor.capture());
				assertThat(captor.getAllValues().get(0).getBeneficiaryAccount())
						.isEqualTo("4827523800762");
			}
		}

		@Nested
		@DisplayName("payment basis rules")
		class PaymentBasisRules {

			/** Stubs the persist path so a VALID request reaches saveAndFlush and can be captured. */
			private TelegraphicTransferRequest initiateAndCaptureSavedRequest(Transaction tx) {
				when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
					Transaction t = i.getArgument(0);
					if (t.getId() == null) t.setId("tx-basis-1");
					return t;
				});
				when(telegraphicTransferRequestRepository.findFirstByTransactionId("tx-basis-1")).thenReturn(Optional.empty());
				when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
						.thenReturn(ActionResponseDto.builder().responseCode("00").build());
				when(authorizationService.initiateActionApproval(any(QueuedAction.class)))
						.thenReturn(ActionResponseDto.builder().responseCode("00").build());

				service.initiate(tx);

				var captor = org.mockito.ArgumentCaptor.forClass(TelegraphicTransferRequest.class);
				verify(telegraphicTransferRequestRepository).saveAndFlush(captor.capture());
				return captor.getValue();
			}

			/** Swaps the fixture's advance-payment defaults for a complete credit-terms request. */
			private Transaction newCreditTermsTransaction() {
				var tx = newTelegraphicTransaction();
				var request = tx.getTelegraphicTransferRequest();
				request.setPaymentBasis(PaymentBasis.CREDIT_TERMS);
				request.setPaymentType(null);
				request.setDeliveryPeriodDays(null);
				request.setBillOfEntryNo("BOE-2026-001");
				return tx;
			}

			@Test
			void rejectsMissingPaymentBasis() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setPaymentBasis(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Payment basis is required");
			}

			@Test
			void advancePaymentRejectsMissingPaymentType() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setPaymentType(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Payment type is required for advance payments");
			}

			@Test
			void advancePaymentRejectsMissingInvoiceNumber() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setInvoiceNo("  ");

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Invoice number is required for advance payments");
			}

			@Test
			void advancePaymentRejectsMissingDeliveryPeriod() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setDeliveryPeriodDays(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Delivery period is required for advance payments");
			}

			@Test
			void advancePaymentRejectsNonPositiveDeliveryPeriod() {
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setDeliveryPeriodDays(0);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Delivery period must be greater than 0");
			}

			@Test
			void creditTermsRejectsMissingInvoiceNumber() {
				stubInitiateScaffolding();
				var tx = newCreditTermsTransaction();
				tx.getTelegraphicTransferRequest().setInvoiceNo(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Invoice number is required for credit terms");
			}

			@Test
			void creditTermsRejectsMissingBillOfEntry() {
				stubInitiateScaffolding();
				var tx = newCreditTermsTransaction();
				tx.getTelegraphicTransferRequest().setBillOfEntryNo(null);

				assertThatThrownBy(() -> service.initiate(tx))
						.isInstanceOf(ValidationException.class)
						.hasMessageContaining("Bill of Entry number is required for credit terms");
			}

			@Test
			void advancePaymentPersistsItsOwnReferencesAndDropsTheBillOfEntry() {
				// A client who typed a BOE, then switched to advance payment, must not have it persisted —
				// International Banking would read a Bill of Entry on goods not yet delivered.
				stubInitiateScaffolding();
				var tx = newTelegraphicTransaction();
				tx.getTelegraphicTransferRequest().setBillOfEntryNo("BOE-STALE-001");

				var saved = initiateAndCaptureSavedRequest(tx);

				assertThat(saved.getPaymentBasis()).isEqualTo(PaymentBasis.ADVANCE_PAYMENT);
				assertThat(saved.getPaymentType()).isEqualTo(PaymentType.FULL);
				assertThat(saved.getInvoiceNo()).isEqualTo("INV-2026-001");
				assertThat(saved.getDeliveryPeriodDays()).isEqualTo(30);
				assertThat(saved.getBillOfEntryNo()).as("stale credit-terms reference must be dropped").isNull();
			}

			@Test
			void creditTermsPersistsItsOwnReferencesAndDropsAdvanceOnlyFields() {
				stubInitiateScaffolding();
				var tx = newCreditTermsTransaction();
				tx.getTelegraphicTransferRequest().setPaymentType(PaymentType.PART);      // stale
				tx.getTelegraphicTransferRequest().setDeliveryPeriodDays(45);             // stale

				var saved = initiateAndCaptureSavedRequest(tx);

				assertThat(saved.getPaymentBasis()).isEqualTo(PaymentBasis.CREDIT_TERMS);
				assertThat(saved.getInvoiceNo()).isEqualTo("INV-2026-001");
				assertThat(saved.getBillOfEntryNo()).isEqualTo("BOE-2026-001");
				assertThat(saved.getPaymentType()).as("full/part belongs to advance payments only").isNull();
				assertThat(saved.getDeliveryPeriodDays()).as("delivery period belongs to advance payments only").isNull();
			}
		}

		@Test
		void initiatePersistsFormDataAndBindsDocumentsAtomically() {
			stubInitiateScaffolding();
			var tx = newTelegraphicTransaction();

			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
				Transaction t = i.getArgument(0);
				if (t.getId() == null) {
					t.setId("tx-telegraphic-1");
				}
				return t;
			});
			when(telegraphicTransferRequestRepository.findFirstByTransactionId("tx-telegraphic-1")).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(authorizationService.initiateActionApproval(any(QueuedAction.class)))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(tx);

			var telegraphicTransferCaptor = org.mockito.ArgumentCaptor.forClass(TelegraphicTransferRequest.class);
			verify(telegraphicTransferRequestRepository).saveAndFlush(telegraphicTransferCaptor.capture());
			assertThat(telegraphicTransferCaptor.getValue().getTransactionId()).isEqualTo("tx-telegraphic-1");
			verify(attachmentService).completeSession("session-1", OwnerType.TRANSACTION, "tx-telegraphic-1");
			verify(attachmentService).completeSession("session-2", OwnerType.TRANSACTION, "tx-telegraphic-1");
		}

		@Nested
		@DisplayName("processApprovedTransaction() routing")
		class ApprovedRouting {

			@Test
			void approvedTtOpensReviewInsteadOfCoreBanking() {
				var tx = newTelegraphicTransaction();
				tx.setId("tx-telegraphic-9");
				when(repository.findById("tx-telegraphic-9")).thenReturn(Optional.of(tx));
				when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
				when(participantService.get("participant-1"))
						.thenReturn(Optional.of(simpleAuthParticipant()));
				when(systemSettingService.isTelegraphicTransferNotificationsEnabled()).thenReturn(true);
				when(systemSettingService.getRecipients(RecipientList.TELEGRAPHIC_TRANSFER_NOTIFICATION))
						.thenReturn(new NotificationRecipients(List.of("intlbanking@innbucks.co.zw"), List.of()));

				var result = service.processApprovedTransaction(tx);

				assertThat(result.getStatus()).isEqualTo(TranStatus.AUTH_APPROVED);
				assertThat(result.getReference()).isNotBlank();
				verify(reviewService).openReview(eq(ReviewResourceType.TELEGRAPHIC_TRANSFER),
						eq("tx-telegraphic-9"), eq("participant-1"), eq("Acme Ltd"), any());
				verify(notificationService).sendEmail(any(String[].class), any(String[].class),
						any(String.class), any(String.class), eq(true));
				// the wire itself is manual — core banking must never be touched
				verifyNoInteractions(bankClient, walletClient);
			}

			@Test
			void approvedTtEmailsOnlyAfterTheReviewIsQueued() {
				// The status write + review-open are one atomic unit; a review-open failure must
				// bubble up with NO back-office email claiming a request that was never queued.
				var tx = newTelegraphicTransaction();
				tx.setId("tx-telegraphic-11");
				when(repository.findById("tx-telegraphic-11")).thenReturn(Optional.of(tx));
				when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
				when(participantService.get("participant-1"))
						.thenReturn(Optional.of(simpleAuthParticipant()));
				org.mockito.Mockito.doThrow(new RuntimeException("review subsystem down"))
						.when(reviewService).openReview(any(), any(), any(), any(), any());

				assertThatThrownBy(() -> service.processApprovedTransaction(tx))
						.isInstanceOf(RuntimeException.class);

				verifyNoInteractions(notificationService);
			}

			@Test
			void approvedTtSkipsEmailWhenNotificationsDisabled() {
				var tx = newTelegraphicTransaction();
				tx.setId("tx-telegraphic-10");
				when(repository.findById("tx-telegraphic-10")).thenReturn(Optional.of(tx));
				when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
				when(participantService.get("participant-1"))
						.thenReturn(Optional.of(simpleAuthParticipant()));
				when(systemSettingService.isTelegraphicTransferNotificationsEnabled()).thenReturn(false);

				service.processApprovedTransaction(tx);

				verify(reviewService).openReview(any(), any(), any(), any(), any());
				verifyNoInteractions(notificationService);
			}
		}
	}

	/**
	 * COMPLETED means "finished", not "worked".
	 *
	 * processApprovedTransaction sets COMPLETED on every non-ZIPIT dispatch that did not throw — a
	 * bank DECLINE lands here as COMPLETED with a non-"000" response code, which is why the UI paints
	 * it red as "TRAN FAILED". An audit trail that reads the status alone calls that a successful
	 * payment: the one question it exists to answer, answered wrongly and invisibly.
	 */
	@Nested
	@DisplayName("Audited transaction outcome")
	class TransactionOutcomeAudit {

		private AuditEvent recordOutcome(TranStatus status, String responseCode) {

			var transaction = TestFixtures.transferTransaction();
			transaction.setStatus(status);
			transaction.setResponseCode(responseCode);
			transaction.setResponseDescription("Insufficient funds");

			ReflectionTestUtils.invokeMethod(service, "recordTransactionOutcome", transaction);

			var captor = org.mockito.ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());
			return captor.getValue();
		}

		@Test
		@DisplayName("a DECLINED payment that finished as COMPLETED is audited as FAILED, not SUCCESS")
		void aDeclinedPaymentIsAuditedAsFailed() {

			var event = recordOutcome(TranStatus.COMPLETED, "116");

			assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_FAILED);
			assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
			assertThat(event.getFailureReason())
					.as("a failure with no reason tells the investigator nothing")
					.isEqualTo("Insufficient funds");
		}

		@Test
		@DisplayName("a payment the bank actually made is audited as COMPLETED / SUCCESS")
		void aSuccessfulPaymentIsAuditedAsCompleted() {

			var event = recordOutcome(TranStatus.COMPLETED, "000");

			assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_COMPLETED);
			assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
			assertThat(event.getFailureReason()).isNull();
		}

		@Test
		@DisplayName("an ERROR transaction is audited as FAILED")
		void anErroredPaymentIsAuditedAsFailed() {

			var event = recordOutcome(TranStatus.ERROR, "009");

			assertThat(event.getAction()).isEqualTo(AuditAction.TRANSACTION_FAILED);
			assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
		}

		@Test
		@DisplayName("a transaction still in flight is not an outcome — nothing is recorded")
		void doesNotRecordATransactionStillInFlight() {

			var transaction = TestFixtures.transferTransaction();
			transaction.setStatus(TranStatus.PROCESSING);

			ReflectionTestUtils.invokeMethod(service, "recordTransactionOutcome", transaction);

			verifyNoInteractions(auditEventPublisher);
		}
	}

	// A job's queued save is a SNAPSHOT of the row from seconds or minutes earlier. Core's put() overlays
	// every non-null field of that snapshot onto the live row, and inside a transaction its version check
	// is inert — so, unguarded, a stale snapshot silently wins. That is how a completed, bank-answered
	// batch child was found sitting in PROCESSING (prod, 2026-08-28): the failed-transaction sweeper had
	// snapshotted it mid-dispatch and its save ran 14 s later. The save now confirms the row is still in
	// the state the caller last saw, under a write lock, or drops the write.
	@Nested
	@DisplayName("updateTransactionAsync() — a queued snapshot must not regress a row that moved on")
	class UpdateTransactionAsync {

		@Test
		@DisplayName("row still in the expected state → the snapshot is saved")
		void savesWhenTheRowIsStillWhereTheCallerLeftIt() {
			Transaction row = TestFixtures.transferTransaction();
			row.setStatus(TranStatus.PROCESSING);            // claimed by the dispatcher
			Transaction snapshot = TestFixtures.transferTransaction();
			snapshot.setId(row.getId());
			snapshot.setStatus(TranStatus.COMPLETED);        // the validation-failure outcome
			snapshot.setResponseCode("004");
			when(repository.lockById(row.getId())).thenReturn(Optional.of(row));
			when(repository.findById(row.getId())).thenReturn(Optional.of(row));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			service.updateTransactionAsync(snapshot, TranStatus.PROCESSING);

			var saved = ArgumentCaptor.forClass(Transaction.class);
			verify(repository).saveAndFlush(saved.capture());
			assertThat(saved.getValue().getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saved.getValue().getResponseCode()).isEqualTo("004");
		}

		@Test
		@DisplayName("the incident: PROCESSING snapshot arrives after the row completed → dropped, row keeps 004")
		void dropsAStaleSnapshotThatWouldRegressACompletedRow() {
			Transaction row = TestFixtures.transferTransaction();
			row.setStatus(TranStatus.COMPLETED);
			row.setResponseCode("004");
			Transaction snapshot = TestFixtures.transferTransaction();
			snapshot.setId(row.getId());
			snapshot.setStatus(TranStatus.PROCESSING);       // taken mid-dispatch, before the bank answered
			snapshot.setResponseCode(null);
			when(repository.lockById(row.getId())).thenReturn(Optional.of(row));

			service.updateTransactionAsync(snapshot, TranStatus.PROCESSING);

			verify(repository, never()).saveAndFlush(any());
			assertThat(row.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(row.getResponseCode()).isEqualTo("004");
		}

		@Test
		@DisplayName("verification snapshot (INITIATED) arriving after the initiator cancelled → dropped")
		void dropsAVerificationSnapshotThatWouldUndoACancellation() {
			Transaction row = TestFixtures.transferTransaction();
			row.setStatus(TranStatus.CANCELLED);
			Transaction snapshot = TestFixtures.transferTransaction();
			snapshot.setId(row.getId());
			snapshot.setStatus(TranStatus.INITIATED);
			when(repository.lockById(row.getId())).thenReturn(Optional.of(row));

			service.updateTransactionAsync(snapshot, TranStatus.PENDING_VERIFICATION);

			verify(repository, never()).saveAndFlush(any());
			assertThat(row.getStatus()).isEqualTo(TranStatus.CANCELLED);
		}

		@Test
		void dropsTheSaveWhenTheRowNoLongerExists() {
			Transaction snapshot = TestFixtures.transferTransaction();
			when(repository.lockById(snapshot.getId())).thenReturn(Optional.empty());

			service.updateTransactionAsync(snapshot, TranStatus.PROCESSING);

			verify(repository, never()).saveAndFlush(any());
		}
	}

	/**
	 * A ZIMRA domestic-tax payment may only be made from an account the corporate nominated, to the TIN
	 * it registered. The page's account list is convenience; these are the server's two checks — at
	 * capture (a direct POST) and again at dispatch (a payment that waited on approvers while the client
	 * changed its registration). The aggregator never sees the client's source account, so this is the
	 * only per-account control there is.
	 */
	@Nested
	@DisplayName("ZIMRA domestic tax — registered account, registered TIN")
	class ZimraDomesticTax {

		private static final String TIN = "1001129313";

		private Participant   corporate;
		private ClientAccount account;

		@BeforeEach
		void registered() {
			corporate = TestFixtures.participant(AuthType.SIMPLE);
			corporate.setTin(TIN);
			corporate.setTaxpayerName("Acme Corp (Pvt) Ltd");
			account = TestFixtures.clientAccount("1000000001", Currency.USD);
			account.setZimraTaxAccount(true);
			lenient().when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(corporate));
			lenient().when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "acct-1"))
					.thenReturn(Optional.of(account));
		}

		private Transaction domesticTax(String tin) {
			return Transaction.builder()
					.type(TranType.UTILITY)
					.extendedType(ExtendedType.PAYMENT)
					.provider("ZIMRA")
					.providerProduct("DOMESTIC_TAX")
					.amount(BigDecimal.valueOf(50))
					.currency(Currency.USD)
					.clientId(TestFixtures.PARTICIPANT_ID)
					.sourceAccountId("acct-1")
					.beneficiaryAccount(tin)
					.beneficiaryName("Whatever The Browser Sent")
					.debitMode(DebitMode.INDIVIDUAL)
					.build();
		}

		private void queueAccepts() {
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(TestFixtures.assignIdOnSave("tx-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(authorizationService.initiateActionApproval(any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		}

		private void assertRefusedAtCapture(Transaction tx, String reason) {
			ActionResponseDto response = service.initiate(tx);

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(response.getResponseDescription()).isEqualTo(reason);
			verify(authorizationService, never()).initiateAction(any(), any(), any());
			verify(repository, never()).saveAndFlush(any());
			verify(auditEventPublisher).publishDenied(eq(AuditAction.TRANSACTION_INITIATED), eq(reason), any());
		}

		@Test
		void unregisteredSourceAccountIsRefusedAtCapture() {
			account.setZimraTaxAccount(false);

			assertRefusedAtCapture(domesticTax(TIN), "This account is not registered for ZIMRA tax payments");
		}

		@Test
		void anotherTinIsRefusedAtCapture() {
			assertRefusedAtCapture(domesticTax("9999999999"), "Tax can only be paid to your registered TIN");
		}

		@Test
		void unregisteredParticipantIsRefusedAtCapture() {
			corporate.setTin(null);

			assertRefusedAtCapture(domesticTax(TIN), "Register your ZIMRA tax accounts first");
		}

		@Test
		void registeredAccountToTheRegisteredTinPassesAndCarriesTheRegisteredTaxpayerName() {
			queueAccepts();

			ActionResponseDto response = service.initiate(domesticTax(" " + TIN + " "));

			assertThat(response.getResponseCode()).isEqualTo("00");
			var captor = ArgumentCaptor.forClass(Transaction.class);
			verify(repository).saveAndFlush(captor.capture());
			// The narration and the beneficiary name come from the REGISTRATION, not the browser.
			assertThat(captor.getValue().getBeneficiaryName()).isEqualTo("Acme Corp (Pvt) Ltd");
			assertThat(captor.getValue().getNarration()).isEqualTo(TIN + " Acme Corp (Pvt) Ltd Domestic Tax");
			verify(auditEventPublisher, never()).publishDenied(any(), any(), any());
		}

		@Test
		void customsDutyFromAnUnregisteredAccountStillPasses() {
			account.setZimraTaxAccount(false);
			corporate.setTin(null);
			queueAccepts();
			var customs = domesticTax("C237-ZWBB-2026");
			customs.setProviderProduct("CUSTOMS_DUTY");

			ActionResponseDto response = service.initiate(customs);

			assertThat(response.getResponseCode()).isEqualTo("00");
			verify(auditEventPublisher, never()).publishDenied(any(), any(), any());
		}

		/** An approved domestic-tax payment as it rests before dispatch: sourceAccountId is transient and gone. */
		private Transaction approved() {
			var tx = domesticTax(TIN);
			tx.setId("tx-approved");
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setSourceAccountId(null);
			tx.setSourceAccount("1000000001");
			tx.setBatchId("batch-1");   // suppress the per-transaction confirmation email
			return tx;
		}

		private java.util.List<TranStatus> recordSavedStatuses(Transaction tx) {
			java.util.List<TranStatus> savedStatuses = new java.util.ArrayList<>();
			when(repository.findById(tx.getId())).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> {
				Transaction saved = i.getArgument(0);
				savedStatuses.add(saved.getStatus());
				return saved;
			});
			return savedStatuses;
		}

		private void assertRefusedAtDispatch(Transaction tx, java.util.List<TranStatus> savedStatuses, String reason) {
			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.TRAN_PROCESSING_ERROR);
			assertThat(result.getResponseDescription()).isEqualTo(reason);
			assertThat(result.getProcessed()).isNotNull();
			assertThat(savedStatuses).as("refused BEFORE the PROCESSING claim").containsExactly(TranStatus.ERROR);
			verify(utilityAggregatorClient, never()).postTransaction(any());
			// The same record every failed dispatch gets — through recordTransactionOutcome, not a second publish.
			verify(auditEventPublisher).publish(argThat(event ->
					event.getAction() == AuditAction.TRANSACTION_FAILED && event.getResult() == AuditResult.FAILURE));
		}

		@Test
		void accountDeNominatedAfterCaptureFailsAtDispatchWithoutReachingTheAggregator() {
			var tx = approved();
			var savedStatuses = recordSavedStatuses(tx);
			account.setZimraTaxAccount(false);
			when(accountService.getClientAccountByNumber(TestFixtures.PARTICIPANT_ID, "1000000001"))
					.thenReturn(Optional.of(account));

			assertRefusedAtDispatch(tx, savedStatuses, "This account is not registered for ZIMRA tax payments");
		}

		@Test
		void tinChangedAfterCaptureFailsAtDispatch() {
			var tx = approved();
			var savedStatuses = recordSavedStatuses(tx);
			corporate.setTin("2002002002");
			when(accountService.getClientAccountByNumber(TestFixtures.PARTICIPANT_ID, "1000000001"))
					.thenReturn(Optional.of(account));

			assertRefusedAtDispatch(tx, savedStatuses, "Tax can only be paid to your registered TIN");
		}

		@Test
		void stillRegisteredAtDispatchIsSentToTheAggregator() {
			var tx = approved();
			var savedStatuses = recordSavedStatuses(tx);
			when(accountService.getClientAccountByNumber(TestFixtures.PARTICIPANT_ID, "1000000001"))
					.thenReturn(Optional.of(account));
			when(utilityAggregatorClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder().responseCode("000").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(savedStatuses.get(0)).isEqualTo(TranStatus.PROCESSING);
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			verify(utilityAggregatorClient).postTransaction(any(TransactionDto.class));
		}
	}

	/**
	 * The bank paying its OWN ZIMRA domestic tax: a domestic-tax payment owned by the back-office
	 * participant. Same Transaction path as every other payment; what differs is who may capture and
	 * cancel it, where its source account comes from, and the action it is queued under.
	 */
	@Nested
	@DisplayName("bank tax payment — the back office paying the bank's own domestic tax")
	class BankTax {

		private static final String TIN = "1001129313";

		private Participant   bank;
		private ClientAccount account;

		@BeforeEach
		void registeredBank() {
			bank = TestFixtures.participant(AuthType.BASIC);
			bank.setParticipantType(zw.co.innbucks.online.banking.domain.enums.ParticipantType.BACK_OFFICE);
			bank.setName("InnBucks Back Office");
			bank.setTin(TIN);
			bank.setTaxpayerName("InnBucks MicroBank Ltd");
			account = TestFixtures.clientAccount("1000000001", Currency.USD);
			account.setZimraTaxAccount(true);
			lenient().when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(bank));
			lenient().when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "acct-1"))
					.thenReturn(Optional.of(account));
			asMaker();
		}

		private void asMaker() {
			MockSecurityContext.setUserWithPermissions(
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_INITIATE);
		}

		/** An ordinary RTGS names a bank on the RTGS list, or initiate() refuses it (validateBeneficiaryBank). */
		private void toAListedBank(Transaction rtgs) {
			rtgs.setBeneficiaryBankId("600001");
			when(authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS)))
					.thenReturn(List.of(BankDto.builder().bin("600001").name("Acacia Bank").build()));
		}

		private void asTeller() {
			MockSecurityContext.setUserWithPermissions(
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_INITIATE,
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_APPROVE,
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_PROCESS);
		}

		private Transaction bankTax() {
			return Transaction.builder()
					.type(TranType.UTILITY)
					.extendedType(ExtendedType.PAYMENT)
					.provider("ZIMRA")
					.providerProduct("DOMESTIC_TAX")
					.amount(BigDecimal.valueOf(5000))
					.currency(Currency.USD)
					.clientId(TestFixtures.PARTICIPANT_ID)
					.sourceAccountId("acct-1")
					.sourceAccount("9999999999")            // what a forged body would carry
					.sourceAccountBranch("004")             // likewise
					.beneficiaryAccount(TIN)
					.debitMode(DebitMode.INDIVIDUAL)
					.build();
		}

		private void queueAccepts() {
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(TestFixtures.assignIdOnSave("tx-1"));
			lenient().when(repository.findById("tx-1")).thenAnswer(i -> Optional.of(Transaction.builder().build()));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		}

		private QueuedAction queuedAction() {
			var captor = ArgumentCaptor.forClass(QueuedAction.class);
			verify(authorizationService).initiateAction(captor.capture(), any(), any());
			return captor.getValue();
		}

		private Transaction firstSave() {
			var captor = ArgumentCaptor.forClass(Transaction.class);
			verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(captor.capture());
			return captor.getAllValues().get(0);
		}

		private void assertRefused(Transaction tx, String code, String reason) {
			ActionResponseDto response = service.initiate(tx);

			assertThat(response.getResponseCode()).isEqualTo(code);
			assertThat(response.getResponseDescription()).isEqualTo(reason);
			verify(authorizationService, never()).initiateAction(any(), any(), any());
			verify(repository, never()).saveAndFlush(any());
			verify(auditEventPublisher).publishDenied(eq(AuditAction.TRANSACTION_INITIATED), eq(reason), any());
		}

		// ----- who may capture -----

		@Test
		void aTellerHoldingTheWholeTransferPairCannotCaptureTheBanksTax() {
			asTeller();

			assertRefused(bankTax(), ResponseCodes.FORBIDDEN, TransactionServiceImpl.BANK_TAX_FORBIDDEN);
			verify(accountService, never()).getClientAccount(anyString(), anyString());
		}

		@Test
		void theBankOwnsNoOtherPayment() {
			var customs = bankTax();
			customs.setProviderProduct("CUSTOMS_DUTY");
			customs.setBeneficiaryAccount("C237-ZWBB-2026");
			assertRefused(customs, ResponseCodes.INVALID_REQUEST, TransactionServiceImpl.BACK_OFFICE_PAYMENT_ONLY);
		}

		@Test
		void airtimeOwnedByTheBankIsRefused() {
			var airtime = bankTax();
			airtime.setProvider(null);
			airtime.setProviderProduct(null);
			airtime.setBeneficiaryAccount("0771234567");
			assertRefused(airtime, ResponseCodes.INVALID_REQUEST, TransactionServiceImpl.BACK_OFFICE_PAYMENT_ONLY);
		}

		/** Typed as a TRANSFER it would skip the utility enrichment and go down the transfer rail. */
		@Test
		void aDomesticTaxBodyTypedAsATransferIsRefused() {
			var disguised = bankTax();
			disguised.setType(TranType.TRANSFER);
			assertRefused(disguised, ResponseCodes.INVALID_REQUEST, TransactionServiceImpl.BACK_OFFICE_PAYMENT_ONLY);
		}

		// ----- what a capture carries -----

		@Test
		void isQueuedUnderItsOwnActionWithEveryMoneyFieldSetByTheServer() {
			queueAccepts();

			ActionResponseDto response = service.initiate(bankTax());

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.TRAN_PENDING_AUTHORIZATION);
			var queued = queuedAction();
			assertThat(queued.getAction()).isEqualTo(Action.BANK_TAX_PAYMENT);
			assertThat(queued.getClientId()).isEqualTo(TestFixtures.PARTICIPANT_ID);

			var saved = firstSave();
			assertThat(saved.getSourceAccount()).as("from the linked row, not the body").isEqualTo("1000000001");
			assertThat(saved.getSourceAccountBranch()).as("a customer account sends no branch").isNull();
			assertThat(saved.getSourceAccountName()).isEqualTo("InnBucks MicroBank Ltd");
			assertThat(saved.getBeneficiaryName()).isEqualTo("InnBucks MicroBank Ltd");

			@SuppressWarnings("unchecked")
			ArgumentCaptor<java.util.Map<String, Object>> details = ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.TRANSACTION_INITIATED), eq("Transaction"),
					eq("tx-1"), details.capture());
			assertThat(details.getValue()).containsEntry("bankTaxPayment", true);
		}

		@Test
		void aGeneralLedgerSourceCarriesTheBranchItWasRegisteredWith() {
			account.setAccountNumber("333103");
			account.setBranchId("007");
			queueAccepts();

			service.initiate(bankTax());

			assertThat(firstSave().getSourceAccount()).isEqualTo("333103");
			assertThat(firstSave().getSourceAccountBranch()).as("the row's, never the body's 004").isEqualTo("007");
		}

		@Test
		void aGeneralLedgerRegisteredWithNoBranchSendsNone() {
			account.setAccountNumber("333103");
			account.setBranchId(null);
			queueAccepts();

			service.initiate(bankTax());

			assertThat(firstSave().getSourceAccountBranch()).isNull();
		}

		@Test
		void theCurrencyIsTheAccountsWhateverTheBodySaid() {
			account.setCurrency(Currency.ZWG);
			queueAccepts();

			service.initiate(bankTax());   // the body says USD

			assertThat(firstSave().getCurrency()).isEqualTo(Currency.ZWG);
		}

		// ----- the account and TIN rule, unchanged, now applied to the bank -----

		@Test
		void anAccountThatIsNotTheBanksLinkedAccountIsRefused() {
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "acct-1")).thenReturn(Optional.empty());

			ActionResponseDto response = service.initiate(bankTax());

			assertThat(response.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(response.getResponseDescription()).isEqualTo("Failed to locate linked account");
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		void aReadOnlyAccountIsRefused() {
			account.setReadOnlyAccount(true);

			ActionResponseDto response = service.initiate(bankTax());

			assertThat(response.getResponseDescription()).contains("read-only");
			verify(repository, never()).saveAndFlush(any());
		}

		@Test
		void anAccountThatIsNotNominatedIsRefused() {
			account.setZimraTaxAccount(false);
			assertRefused(bankTax(), ResponseCodes.INVALID_REQUEST, "This account is not registered for ZIMRA tax payments");
		}

		@Test
		void aTinThatIsNotTheBanksIsRefused() {
			var tx = bankTax();
			tx.setBeneficiaryAccount("9999999999");
			assertRefused(tx, ResponseCodes.INVALID_REQUEST, "Tax can only be paid to your registered TIN");
		}

		/** No TIN on the back-office participant: an ordinary PAYMENT by product, so still the bank's tax, and refused. */
		@Test
		void anUnregisteredBankCannotPay() {
			bank.setTin(null);
			assertRefused(bankTax(), ResponseCodes.INVALID_REQUEST, "Register your ZIMRA tax accounts first");
		}

		// ----- who is told -----

		@Test
		void theTaxApproversAreNotifiedNeverTheTransferSupervisors() {
			queueAccepts();
			var checker = zw.co.innbucks.online.banking.domain.model.User.builder().email("checker@bank.test").build();
			when(userService.getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_APPROVE))
					.thenReturn(List.of(checker));

			service.initiate(bankTax());

			verify(notificationService).sendEmail(eq(new String[]{"checker@bank.test"}), anyString(), anyString(), eq(true));
			verify(userService, never()).getClientUsersByPermission(anyString(),
					eq(zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_APPROVE));
		}

		@Test
		void withSegregationOnOnlyTheMakersDepartmentIsNotified() {
			queueAccepts();
			MockSecurityContext.setUserWithPermissions(
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_INITIATE)
					.setGroupId("dept-finance");
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);

			service.initiate(bankTax());

			verify(userService).getClientUsersByPermissionAndGroup(TestFixtures.PARTICIPANT_ID,
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_APPROVE, "dept-finance");
		}

		// ----- the paths this must not disturb -----

		@Test
		void anOrdinaryBackOfficeTransferStillTakesItsHandTypedSourceUnderTheTransactionAction() {
			asTeller();
			queueAccepts();
			Transaction transfer = TestFixtures.transferTransaction();
			transfer.setId(null);
			transfer.setClientId(TestFixtures.PARTICIPANT_ID);
			transfer.setExtendedType(ExtendedType.RTGS);
			transfer.setSourceAccountId("4000000004");
			toAListedBank(transfer);

			service.initiate(transfer);

			assertThat(queuedAction().getAction()).isEqualTo(Action.TRANSACTION);
			assertThat(firstSave().getSourceAccount()).isEqualTo("4000000004");
			verify(accountService, never()).getClientAccount(anyString(), anyString());
			verify(userService).getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_APPROVE);
		}

		@Test
		void aCorporatesDomesticTaxIsStillAnOrdinaryTransaction() {
			bank.setParticipantType(zw.co.innbucks.online.banking.domain.enums.ParticipantType.CORPORATE);
			MockSecurityContext.setDefaultUser();
			queueAccepts();

			service.initiate(bankTax());

			assertThat(queuedAction().getAction()).isEqualTo(Action.TRANSACTION);
			assertThat(service.isBankTaxPayment(bankTax())).isFalse();
		}

		/** The action follows the row that is queued: an ordinary body cannot re-queue a tax draft as a transfer. */
		@Test
		void aReInitiatedTaxDraftIsQueuedAsTaxWhateverTheBodyLookedLike() {
			asTeller();
			Transaction body = TestFixtures.transferTransaction();
			body.setClientId(TestFixtures.PARTICIPANT_ID);
			body.setExtendedType(ExtendedType.RTGS);
			body.setSourceAccountId("4000000004");
			toAListedBank(body);
			var draft = bankTax();
			draft.setId(body.getId());
			draft.setStatus(TranStatus.PENDING);
			when(repository.findFirstByIdAndClientId(body.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(draft));
			// The engine refuses the teller for this action; that refusal is what this test hands back.
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("03").build());
			lenient().when(repository.findById(body.getId())).thenReturn(Optional.of(draft));
			lenient().when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto response = service.initiate(body);

			assertThat(queuedAction().getAction()).isEqualTo(Action.BANK_TAX_PAYMENT);
			assertThat(response.getResponseCode()).isEqualTo("03");
		}

		// ----- cancel -----

		private Transaction captured() {
			var tx = bankTax();
			tx.setId("tx-tax");
			tx.setStatus(TranStatus.INITIATED);
			when(repository.findFirstByIdAndClientId("tx-tax", TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(tx));
			return tx;
		}

		@Test
		void aTellerCannotCancelTheBanksTaxPayment() {
			var tx = captured();
			asTeller();

			assertThatThrownBy(() -> service.cancelTransaction("tx-tax"))
					.isInstanceOf(ValidationException.class)
					.hasMessage(TransactionServiceImpl.BANK_TAX_FORBIDDEN);

			assertThat(tx.getStatus()).isEqualTo(TranStatus.INITIATED);
			verify(repository, never()).saveAndFlush(any());
			verify(actionService, never()).getActionByResource(anyString(), anyString());
			verify(auditEventPublisher).publishDenied(eq(AuditAction.TRANSACTION_CANCELLED),
					eq(TransactionServiceImpl.BANK_TAX_FORBIDDEN), any());
		}

		@Test
		void theMakerCancelsIt() {
			captured();
			when(repository.findById("tx-tax")).thenAnswer(i -> Optional.of(Transaction.builder().build()));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource("tx-tax", TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.empty());

			Transaction result = service.cancelTransaction("tx-tax");

			assertThat(result.getStatus()).isEqualTo(TranStatus.CANCELLED);
		}

		// ----- after approval -----

		@Test
		void anAccountDroppedFromTheRegistrationWhileThePaymentWaitedFailsAtDispatch() {
			var tx = bankTax();
			tx.setId("tx-approved");
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setSourceAccountId(null);
			tx.setSourceAccount("1000000001");
			tx.setBatchId("batch-1");
			account.setZimraTaxAccount(false);
			when(accountService.getClientAccountByNumber(TestFixtures.PARTICIPANT_ID, "1000000001"))
					.thenReturn(Optional.of(account));
			when(repository.findById("tx-approved")).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.ERROR);
			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.TRAN_PROCESSING_ERROR);
			assertThat(result.getResponseDescription()).isEqualTo("This account is not registered for ZIMRA tax payments");
			verify(utilityAggregatorClient, never()).postTransaction(any());
			verify(auditEventPublisher).publish(argThat(event ->
					event.getAction() == AuditAction.TRANSACTION_FAILED && event.getResult() == AuditResult.FAILURE));
		}

		/** An approved payment from a general-ledger account, dispatched in the CHECKER's session. */
		private Transaction approvedFromGeneralLedger() {
			MockSecurityContext.setUserWithIdAndPermissions("checker",
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_APPROVE);
			account.setAccountNumber("333103");
			account.setBranchId("007");
			var tx = bankTax();
			tx.setId("tx-approved");
			tx.setStatus(TranStatus.AUTH_APPROVED);
			tx.setSourceAccountId(null);
			tx.setSourceAccount("333103");
			tx.setSourceAccountBranch("007");
			tx.setBatchId("batch-1");   // suppress the per-transaction confirmation email
			when(accountService.getClientAccountByNumber(TestFixtures.PARTICIPANT_ID, "333103"))
					.thenReturn(Optional.of(account));
			when(repository.findById("tx-approved")).thenReturn(Optional.of(tx));
			when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
			return tx;
		}

		@Test
		void anApprovedPaymentReachesTheAggregatorWithTheRowsAccountAndBranch() {
			var tx = approvedFromGeneralLedger();
			when(utilityAggregatorClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder().responseCode("000").upstreamReference("ZM-RECEIPT").build());

			Transaction result = service.processApprovedTransaction(tx);

			var sent = ArgumentCaptor.forClass(TransactionDto.class);
			verify(utilityAggregatorClient).postTransaction(sent.capture());
			assertThat(sent.getValue().getSourceAccount()).isEqualTo("333103");
			assertThat(sent.getValue().getSourceAccountBranch()).isEqualTo("007");
			assertThat(result.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(result.getResponseCode()).isEqualTo("000");
			// Money left the bank's account for ZIMRA: never by way of core banking's transfer rail.
			verifyNoInteractions(bankClient);
		}

		@Test
		void aPaymentZimraHasNotConfirmedIsHeldNotFailed() {
			var tx = approvedFromGeneralLedger();
			when(utilityAggregatorClient.postTransaction(any(TransactionDto.class)))
					.thenReturn(TransactionDto.builder().responseCode("009").build());

			Transaction result = service.processApprovedTransaction(tx);

			assertThat(result.getStatus()).isEqualTo(TranStatus.PROCESSING);
			assertThat(zw.co.innbucks.online.banking.util.UtilityPaymentOutcome.isHeld(result)).isTrue();
		}

		@Test
		void aHeldBankTaxPaymentIsHeldLikeAnyUtilityPaymentAndStillReadsAsTheBanksTax() {
			var tx = bankTax();
			tx.setStatus(TranStatus.PROCESSING);
			tx.setResponseCode("009");

			assertThat(zw.co.innbucks.online.banking.util.UtilityPaymentOutcome.isHeld(tx)).isTrue();
			assertThat(service.isBankTaxPayment(tx)).isTrue();
		}

		/** The one resolver the history and the detail page read: the bank's tax, or an ordinary transfer. */
		@Test
		void theKindResolverTellsTheBanksTaxFromEveryOtherBackOfficeTransaction() {
			var kind = zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind.class;

			assertThat(service.backOfficeKindOf(bankTax()))
					.isEqualTo(zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind.BANK_TAX);
			assertThat(service.backOfficeKindOf(TestFixtures.transferTransaction()))
					.isEqualTo(zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind.TRANSFER);

			// The owner decides, not the shape of the row: the same payment owned by a corporate is not the bank's tax.
			bank.setParticipantType(zw.co.innbucks.online.banking.domain.enums.ParticipantType.CORPORATE);
			assertThat(service.backOfficeKindOf(bankTax()))
					.isEqualTo(zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind.TRANSFER);
			assertThat(kind.getEnumConstants()).hasSize(2);
		}
	}
}
