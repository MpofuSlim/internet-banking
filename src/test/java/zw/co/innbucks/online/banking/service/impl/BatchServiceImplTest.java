package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLiveMultiSource;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.BatchRepository;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class BatchServiceImplTest {

	@Mock private BatchRepository repository;
	@Mock private ActionService actionService;
	@Mock private ClientAccountService accountService;
	@Mock private TransactionService transactionService;
	@Mock private AuthorizationService authorizationService;
	@Mock private SystemSettingService systemSettingService;
	@Mock private UserService userService;
	@Mock private NotificationService notificationService;
	@Mock private ServiceConfig serviceConfig;
	@Mock private ClientFeatureService clientFeatureService;

	@Mock private AuditEventPublisher auditEventPublisher;

	private BatchServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new BatchServiceImpl(repository, actionService, accountService, transactionService,
				authorizationService, systemSettingService,
				new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				userService, notificationService, serviceConfig, clientFeatureService, auditEventPublisher);
		// Batch payments AND every batch rail (RTGS/ZIPIT/internal) are on for this client unless a test
		// says otherwise — a bare mock returns false and trips a feature gate before the behaviour under
		// test runs. A specific test can still override one feature to false.
		lenient().when(clientFeatureService.isEnabled(any(ClientFeature.class), anyString()))
				.thenReturn(true);
	}

	private Batch batchWithStatus(TranStatus status, DebitMode debitMode) {
		Batch b = TestFixtures.batch();
		b.setStatus(status);
		b.setDebitMode(debitMode);
		b.setApprovedBy(new ArrayList<>());
		b.setRejectedBy(new ArrayList<>());
		return b;
	}

	private QueuedAction batchAction(Batch b) {
		QueuedAction qa = QueuedAction.builder()
				.action(Action.BATCH_PAYMENT)
				.status(ActionStatus.PENDING)
				.createdBy("initiator-user")
				.clientId(TestFixtures.PARTICIPANT_ID)
				.resourceId(b.getId()).build();
		qa.setId("action-b");
		return qa;
	}

	private MockMultipartFile csvFile(String content) {
		return new MockMultipartFile("batchFile", "transfers.csv", "text/csv", content.getBytes());
	}

	private ActionApprovalRequest approveBatch(Batch b) {
		return ActionApprovalRequest.builder()
				.actionId("action-b").resourceId(b.getId()).status(ApprovalStatus.APPROVED).build();
	}

	@Nested
	@DisplayName("cancelBatch()")
	class CancelBatch {

		@Test
		void pendingBatchCanBeCancelled() {
			Batch b = batchWithStatus(TranStatus.PENDING, DebitMode.INDIVIDUAL);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(actionService.getActionByResource(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(Batch.class))).thenAnswer(i -> i.getArgument(0));

			Batch result = service.cancelBatch(b.getId());

			assertThat(result.getStatus()).isEqualTo(TranStatus.CANCELLED);
			verify(transactionService).cancelBatchTransactions(b.getId());
		}

		@Test
		void approvedBatchCannotBeCancelled() {
			Batch b = batchWithStatus(TranStatus.AUTH_APPROVED, DebitMode.INDIVIDUAL);
			when(repository.findFirstByIdAndClientId(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));

			assertThatThrownBy(() -> service.cancelBatch(b.getId()))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("no longer eligible");

			verify(transactionService, never()).cancelBatchTransactions(anyString());
		}
	}

	@Nested
	@DisplayName("processApproval() — debit-mode routing + state transitions")
	class ProcessApproval {

		@BeforeEach
		void approverPermission() {
			MockSecurityContext.setUserWithPermissions(
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
		}

		@Test
		void fullApprovalBulkDebitSetsPendingBulkDebit() {
			Batch b = batchWithStatus(TranStatus.INITIATED, DebitMode.BULK);
			QueuedAction qa = batchAction(b);

			when(actionService.get("action-b")).thenReturn(Optional.of(qa));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").responseDescription("ok").build());
			when(repository.saveAndFlush(any(Batch.class))).thenAnswer(i -> i.getArgument(0));

			service.processApproval(approveBatch(b));

			assertThat(b.getStatus()).isEqualTo(TranStatus.PENDING_BULK_DEBIT);
			verify(transactionService, times(1)).syncBatchApproval(b);
		}

		@Test
		void fullApprovalIndividualDebitSetsAuthApproved() {
			Batch b = batchWithStatus(TranStatus.INITIATED, DebitMode.INDIVIDUAL);
			QueuedAction qa = batchAction(b);

			when(actionService.get("action-b")).thenReturn(Optional.of(qa));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(repository.saveAndFlush(any(Batch.class))).thenAnswer(i -> i.getArgument(0));

			service.processApproval(approveBatch(b));

			assertThat(b.getStatus()).isEqualTo(TranStatus.AUTH_APPROVED);
		}

		// REGRESSION: a partial ("01") approval marks the batch PARTIALLY_APPROVED — it must NOT advance to a
		// processing status (AUTH_APPROVED / PENDING_BULK_DEBIT) nor sync to the child transactions yet.
		@Test
		void partialApprovalMarksBatchPartiallyApprovedAndDoesNotSync() {
			Batch b = batchWithStatus(TranStatus.INITIATED, DebitMode.BULK);
			QueuedAction qa = batchAction(b);

			when(actionService.get("action-b")).thenReturn(Optional.of(qa));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01")
							.responseDescription("partial").build());
			when(repository.saveAndFlush(any(Batch.class))).thenAnswer(i -> i.getArgument(0));

			ActionResponseDto result = service.processApproval(approveBatch(b));

			assertThat(b.getStatus()).isEqualTo(TranStatus.PARTIALLY_APPROVED);
			assertThat(result.getResponseCode()).isEqualTo("01");
			verify(transactionService, never()).syncBatchApproval(any());
		}

		@Test
		void rejectionTransitionsBatchToRejectedAndSyncs() {
			Batch b = batchWithStatus(TranStatus.INITIATED, DebitMode.INDIVIDUAL);
			QueuedAction qa = batchAction(b);

			when(actionService.getActionByResource(b.getId(), TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02")
							.responseDescription("rejected").build());
			when(repository.saveAndFlush(any(Batch.class))).thenAnswer(i -> i.getArgument(0));

			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("action-b").resourceId(b.getId()).status(ApprovalStatus.REJECTED)
					.message("Invalid details").build();

			service.processApproval(req);

			assertThat(b.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(b.getRejectedReason()).isEqualTo("Invalid details");
			verify(transactionService).syncBatchApproval(b);
		}

		@Test
		void missingActionReturnsErrorDto() {
			when(actionService.get(anyString())).thenReturn(Optional.empty());
			ActionApprovalRequest req = ActionApprovalRequest.builder()
					.actionId("missing").resourceId("r").status(ApprovalStatus.APPROVED).build();

			ActionResponseDto result = service.processApproval(req);

			assertThat(result.getResponseCode()).isEqualTo("04");
		}

		@Test
		void alreadyApprovedBatchIsNotReApprovable() {
			Batch b = batchWithStatus(TranStatus.AUTH_APPROVED, DebitMode.INDIVIDUAL);
			QueuedAction qa = batchAction(b);

			when(actionService.get("action-b")).thenReturn(Optional.of(qa));
			when(repository.findById(b.getId())).thenReturn(Optional.of(b));

			ActionResponseDto result = service.processApproval(approveBatch(b));

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("no longer eligible");
		}
	}

	@Nested
	@DisplayName("processBatchUpload() — CSV validation")
	class Upload {

		@Test
		void emptyFileRejected() {
			MockMultipartFile empty = new MockMultipartFile("batchFile", "t.csv", "text/csv", new byte[0]);

			ActionResponseDto result = service.processBatchUpload(empty, "REF", "acc-1", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.INDIVIDUAL,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.empty(), false);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("check the file");
		}

		@Test
		void nonCsvFileRejected() {
			MockMultipartFile pdf = new MockMultipartFile("batchFile", "upload.pdf", "application/pdf",
					"not a csv".getBytes());

			ActionResponseDto result = service.processBatchUpload(pdf, "REF", "acc-1", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.INDIVIDUAL,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.empty(), false);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("CSV");
		}

		@Test
		void missingLinkedAccountRejected() {
			MockMultipartFile csv = csvFile("beneficiaryAccount,narration,amount\n1111,test,100\n");
			when(accountService.getClientAccount(anyString(), anyString())).thenReturn(Optional.empty());

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "acc-1", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.INDIVIDUAL,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.empty(), false);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("linked account");
		}

		@Test
		void badCellRejectedWithRowSpecificMessage() {
			// A beneficiary name where the amount belongs — the shape of real client uploads with
			// shifted columns. The message must name the row so the uploader can fix the file.
			MockMultipartFile csv = csvFile(
					"beneficiaryAccount,narration,amount\n9140001,payment,NOKUTHULA NSIMBI\n");
			var account = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(accountService.getClientAccount(anyString(), anyString())).thenReturn(Optional.of(account));

			ActionResponseDto result = service.processBatchUpload(csv, "REF", account.getId(), "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.INDIVIDUAL,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.empty(), false);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription())
					.contains("Row 2")
					.contains("NOKUTHULA NSIMBI")
					.contains("amount");
		}

		@Test
		void emptyCsvAfterHeaderRejected() {
			MockMultipartFile csv = csvFile("beneficiaryAccount,narration,amount\n");
			var account = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(accountService.getClientAccount(anyString(), anyString())).thenReturn(Optional.of(account));

			ActionResponseDto result = service.processBatchUpload(csv, "REF", account.getId(), "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.INDIVIDUAL,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.empty(), false);

			assertThat(result.getResponseCode()).isEqualTo("06");
		}

		@Test
		void happyPathPostsBatchAndSchedulesAsyncProcessing() {
			MockMultipartFile csv = csvFile(
					"beneficiaryAccount,narration,amount\n2000000002,salary,100.00\n3000000003,rent,50.00\n");
			var account = TestFixtures.clientAccount("1000000001", Currency.ZWG);
			when(accountService.getClientAccount(anyString(), anyString())).thenReturn(Optional.of(account));

			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));

			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			ActionResponseDto result = service.processBatchUpload(csv, "REF", account.getId(), "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.empty(), false);

			assertThat(result.getResponseCode()).isEqualTo("00");
			assertThat(result.getResourceId()).isEqualTo("batch-1");
			verify(transactionService).postBatchTransactions(any(Batch.class), anyString(), any());
		}

		@Test
		void backOfficeUploadNotifiesOnlyApproversInTheInitiatorsDepartment() {
			MockMultipartFile csv = csvFile(
					"beneficiaryAccount,narration,amount\n2000000002,salary,100.00\n3000000003,rent,50.00\n");
			var initiator = MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);
			initiator.setGroupId("team-a");
			MockSecurityContext.setCurrentUser(initiator);

			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(systemSettingService.isDepartmentSegregationEnabled()).thenReturn(true);

			var approver = TestFixtures.user();
			approver.setEmail("team-a-approver@x.zw");
			when(userService.getClientUsersByPermissionAndGroup(
					anyString(), eq(SystemPermission.BATCH_APPROVE), eq("team-a")))
					.thenReturn(List.of(approver));

			service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false",
					Optional.of(Currency.ZWG), false);

			// Department-scoped query is used (not the unscoped one), and its result is emailed.
			verify(userService).getClientUsersByPermissionAndGroup(
					anyString(), eq(SystemPermission.BATCH_APPROVE), eq("team-a"));
			verify(userService, never()).getClientUsersByPermission(
					anyString(), eq(SystemPermission.BATCH_APPROVE));
			verify(notificationService).sendEmail(
					argThat(to -> to.length == 1 && "team-a-approver@x.zw".equals(to[0])),
					anyString(), anyString(), eq(true));
		}

		@Test
		void multiSourceAccountForcesIndividualDebit() {
			MockMultipartFile csv = csvFile(
					"source_account,beneficiary_account,narration,amount\n1000000001,2000000002,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false",
					Optional.of(Currency.ZWG), true);

			verify(repository).saveAndFlush(argThat(b -> b.getDebitMode() == DebitMode.INDIVIDUAL));
		}

		private void uploadZipitBatch() {
			MockMultipartFile csv = csvFile(
					"beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "607995,2000000002,Jane Doe,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(clientFeatureService.isEnabled(eq(ClientFeature.ZIPIT), anyString())).thenReturn(true);

			service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.ZIPIT_TRANSFER, "BANK", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false",
					Optional.of(Currency.USD), false);
		}

		// Bulk debit is available to every transfer type. The ZIPIT rollout flag gates the FEATURE, never the
		// debit mode — so a ZIPIT batch uploaded as BULK stays BULK.
		@Test
		void zipitBatchKeepsBulkDebit() {
			uploadZipitBatch();

			verify(repository).saveAndFlush(argThat(b -> b.getDebitMode() == DebitMode.BULK));
		}

		private void uploadRtgsBatch() {
			MockMultipartFile csv = csvFile(
					"beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "607995,2000000002,Jane Doe,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.RTGS_TRANSFER, "BANK", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false",
					Optional.of(Currency.USD), false);
		}

		@Test
		void rtgsBatchKeepsBulkDebit() {
			uploadRtgsBatch();

			verify(repository).saveAndFlush(argThat(b -> b.getDebitMode() == DebitMode.BULK));
		}

		// Multi-source still wins over BULK for every type: with many source accounts there is no single
		// account to debit the basket total from.
		@Test
		void multiSourceStillForcesIndividualDebitOnAnRtgsBatch() {
			MockMultipartFile csv = csvFile(
					"source_account,beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "1000000001,607995,2000000002,Jane Doe,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);
			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.RTGS_TRANSFER, "BANK", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false",
					Optional.of(Currency.USD), true);

			verify(repository).saveAndFlush(argThat(b -> b.getDebitMode() == DebitMode.INDIVIDUAL));
		}

		// A wallet source is debited by walletClient, which has no bulk path and cannot mark a child
		// already-funded: the basket debit AND every child would each hit the wallet, charging the customer
		// twice. So an RTGS batch from a wallet is refused outright — in BOTH debit modes, so that the guard
		// can't be sidestepped by unticking bulk and can't silently reappear if the dispatch path changes.
		private ActionResponseDto uploadRtgsBatchFromWallet(DebitMode debitMode) {
			MockMultipartFile csv = csvFile(
					"beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "607995,2000000002,Jane Doe,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_CLIENT);
			var wallet = TestFixtures.clientAccount("2630000000001", Currency.USD);
			wallet.setAccountType("WALLET");
			when(accountService.getClientAccount(anyString(), anyString())).thenReturn(Optional.of(wallet));

			return service.processBatchUpload(csv, "REF", wallet.getId(), "Main", null,
					BatchType.RTGS_TRANSFER, "None", debitMode,
					BatchEntryValidationMode.PRE_APPROVAL, "false",
					Optional.of(Currency.USD), false);
		}

		@Test
		void walletSourcedRtgsBulkBatchIsRejectedAndNeverPersisted() {
			ActionResponseDto result = uploadRtgsBatchFromWallet(DebitMode.BULK);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription()).contains("bank accounts only");
			// The decisive assertion: no batch is persisted, so nothing ever reaches the double-debit path.
			verify(repository, never()).saveAndFlush(any(Batch.class));
			verify(transactionService, never()).postBatchTransactions(any(), anyString(), any());
		}

		@Test
		void walletSourcedRtgsIndividualBatchIsRejectedToo() {
			ActionResponseDto result = uploadRtgsBatchFromWallet(DebitMode.INDIVIDUAL);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription()).contains("bank accounts only");
			verify(repository, never()).saveAndFlush(any(Batch.class));
		}

		@Test
		void bankSourcedRtgsBulkBatchStillUploads() {
			// The guard is about the SOURCE, not the type: a bank-sourced RTGS bulk batch is untouched.
			uploadRtgsBatch();

			verify(repository).saveAndFlush(argThat(b -> b.getDebitMode() == DebitMode.BULK));
		}

		@Test
		void multiSourceInternalCarriesOptionalBranchColumnsRegardlessOfOrder() {
			// Columns are bound by header NAME (Util.readCsvByHeader): branches appear in an arbitrary
			// order, and the account/amount columns still land correctly.
			MockMultipartFile csv = csvFile(
					"beneficiary_account,amount,source_account,narration,source_account_branch,beneficiary_account_branch\n"
							+ "110464,100.00,117006,salary,BR01,BR02\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);
			when(systemSettingService.getAccountBranches()).thenReturn(List.of(
					AccountBranchDto.builder().code("BR01").name("Branch 1").build(),
					AccountBranchDto.builder().code("BR02").name("Branch 2").build()));
			ArgumentCaptor<Batch> batchCaptor = ArgumentCaptor.forClass(Batch.class);
			when(repository.saveAndFlush(batchCaptor.capture()))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.ZWG), true);

			var entry = (TransferCsvLiveMultiSource) batchCaptor.getValue().getInternalTransferEntries().get(0);
			assertThat(entry.getSourceAccount()).isEqualTo("117006");
			assertThat(entry.getBeneficiaryAccount()).isEqualTo("110464");
			assertThat(entry.getSourceAccountBranch()).isEqualTo("BR01");
			assertThat(entry.getBeneficiaryAccountBranch()).isEqualTo("BR02");
		}

		@Test
		void unknownBranchCodeRejectsMultiSourceInternalUpload() {
			MockMultipartFile csv = csvFile(
					"source_account,beneficiary_account,narration,amount,source_account_branch\n"
							+ "117006,110464,salary,100.00,NOPE\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);
			when(systemSettingService.getAccountBranches()).thenReturn(List.of(
					AccountBranchDto.builder().code("BR01").name("Branch 1").build()));

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.ZWG), true);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription()).contains("NOPE");
			verify(transactionService, never()).postBatchTransactions(any(), any(), any());
		}

		// A salary file saved with the account column formatted as a number reached Nedbank as
		// ":59:/11992257670.00" and was rejected AFTER the client had been debited (26 Aug 2026). The
		// digits are intact, so the upload repairs it — along with stray spacing and a text marker — and
		// what is posted (and shown to the approver) is the clean number.
		@Test
		void spreadsheetDamageIsRepairedBeforePosting() {
			MockMultipartFile csv = csvFile(
					"beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "607995,11992257670.00,Rollett Bradley,salary,1594.78\n"
							+ "607995,9140000 996202,Jane Doe,salary,100.00\n"
							+ "607995,'8740103636800,John Doe,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);
			when(repository.saveAndFlush(any(Batch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			ArgumentCaptor<Batch> posted = ArgumentCaptor.forClass(Batch.class);

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.RTGS_TRANSFER, "BANK", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.USD), false);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.SUCCESS);
			verify(transactionService).postBatchTransactions(posted.capture(), any(), any());
			assertThat(posted.getValue().getRtgsTransferEntries())
					.extracting("beneficiaryAccount")
					.containsExactly("11992257670", "9140000996202", "8740103636800");
		}

		// Scientific notation has already lost digits — nothing can recover the account, so the file
		// goes back to the uploader with the row named. The upload is the only point before approval
		// where the person who can fix the file is on screen.
		@Test
		void scientificNotationAccountRejectsRtgsUploadNamingTheRow() {
			MockMultipartFile csv = csvFile(
					"beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "607995,0432617931220,Ncube Maud,salary,100.00\n"
							+ "607995,9.14E+12,Rollett Bradley,salary,1594.78\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.RTGS_TRANSFER, "BANK", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.USD), false);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription())
					.startsWith("Row 3: Beneficiary account '9.14E+12'")
					.contains("Format the account column as Text");
			verify(repository, never()).saveAndFlush(any(Batch.class));
			verify(transactionService, never()).postBatchTransactions(any(), any(), any());
		}

		// A name in the account column is a file whose columns are shifted. The repair step removes the
		// space first, so what the guard sees is "RollettBradley" — a plausible alphanumeric account
		// except that it has no digit, which is what refuses it.
		@Test
		void nameInTheAccountColumnRejectsTheUploadNamingTheRow() {
			MockMultipartFile csv = csvFile(
					"beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ "607995,Rollett Bradley,0432617931220,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.RTGS_TRANSFER, "BANK", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.USD), false);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription())
					.startsWith("Row 2: Beneficiary account 'RollettBradley' has no digits")
					.contains("template's order");
			verify(repository, never()).saveAndFlush(any(Batch.class));
			verify(transactionService, never()).postBatchTransactions(any(), any(), any());
		}

		// An amount in the account column (real decimals) is not repairable either. Internal batches are
		// covered the same as RTGS/ZIPIT.
		@Test
		void realDecimalsInAccountRejectInternalUpload() {
			MockMultipartFile csv = csvFile(
					"beneficiary_account,narration,amount\n"
							+ "287.5,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.INTERNAL_TRANSFER, "None", DebitMode.BULK,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.ZWG), false);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription()).startsWith("Row 2: Beneficiary account '287.5'");
			verify(transactionService, never()).postBatchTransactions(any(), any(), any());
		}

		// The source column on a multi-source file is an account too, and Excel mangles it the same way.
		@Test
		void mangledSourceAccountRejectsMultiSourceUpload() {
			MockMultipartFile csv = csvFile(
					"source_account,beneficiary_bank,beneficiary_account,beneficiary_name,narration,amount\n"
							+ ":0155578956601,607995,2000000002,Jane Doe,salary,100.00\n");
			MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_BACK_OFFICE);

			ActionResponseDto result = service.processBatchUpload(csv, "REF", "1000000001", "Main", null,
					BatchType.RTGS_TRANSFER, "BANK", DebitMode.INDIVIDUAL,
					BatchEntryValidationMode.PRE_APPROVAL, "false", Optional.of(Currency.USD), true);

			assertThat(result.getResponseCode()).isEqualTo(ResponseCodes.INVALID_REQUEST);
			assertThat(result.getResponseDescription())
					.startsWith("Row 2: Source account ':0155578956601'")
					.contains("characters that cannot be part of an account number");
			verify(transactionService, never()).postBatchTransactions(any(), any(), any());
		}
	}
}
