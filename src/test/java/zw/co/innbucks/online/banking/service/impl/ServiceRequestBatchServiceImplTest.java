package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;
import zw.co.innbucks.online.banking.repository.ServiceRequestBatchRepository;
import zw.co.innbucks.online.banking.repository.ServiceRequestRepository;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for Batch Cash Requests. Lock in the load-bearing behaviour: ONE QueuedAction governs the
 * whole batch (never one per child), the basket total drives tier routing, full approval flips every
 * child to COMPLETED via a single bulk update + one consolidated notification, and rejection/cancel
 * fan out to the children too. Uses the real {@link ApprovalDelegator} so the approval flow is exercised
 * end-to-end (mirrors {@code ServiceRequestServiceImplTest}).
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class ServiceRequestBatchServiceImplTest {

	@Mock private ServiceRequestBatchRepository repository;
	@Mock private ServiceRequestRepository serviceRequestRepository;
	@Mock private ServiceConfig serviceConfig;
	@Mock private UserService userService;
	@Mock private ActionService actionService;
	@Mock private ClientAccountService accountService;
	@Mock private NotificationService notificationService;
	@Mock private AuthorizationService authorizationService;
	@Mock private FileExportService fileExportService;
	@Mock private ClientFeatureService clientFeatureService;

	@Mock private AuditEventPublisher auditEventPublisher;
	@Mock private SystemSettingService systemSettingService;

	private ServiceRequestBatchServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ServiceRequestBatchServiceImpl(repository, serviceRequestRepository, serviceConfig,
				userService, actionService, accountService, notificationService, authorizationService,
				fileExportService, new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				clientFeatureService, auditEventPublisher, systemSettingService);
		// Cash request batches are on for this client unless a test says otherwise — a bare mock would
		// return false and trip the feature gate before any behaviour under test runs.
		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.CASH_REQUEST_BATCHES), anyString()))
				.thenReturn(true);
		// Mirror the baseline eligibility rule (custodial only, USD widening off) — the rule's own
		// matrix is pinned in ClientAccountServiceImplTest; here it just keeps the fixtures flowing.
		lenient().when(accountService.isCashRequestEligible(any(ClientAccount.class)))
				.thenAnswer(i -> ((ClientAccount) i.getArgument(0)).isReadOnlyAccount());
	}

	private ClientAccount custodialAccount(String number) {
		ClientAccount a = ClientAccount.builder()
				.name("Custodial Account").accountNumber(number).currency(Currency.USD)
				.participantId(TestFixtures.PARTICIPANT_ID).accountType("CUSTODIAL").readOnlyAccount(true).build();
		a.setId(UUID.randomUUID().toString());
		return a;
	}

	private ClientAccount fullAccount(String number) {
		ClientAccount a = ClientAccount.builder()
				.name("Fee Account").accountNumber(number).currency(Currency.USD)
				.participantId(TestFixtures.PARTICIPANT_ID).accountType("CURRENT").readOnlyAccount(false).build();
		a.setId(UUID.randomUUID().toString());
		return a;
	}

	private MockMultipartFile csv(String body) {
		return new MockMultipartFile("batchFile", "instructions.csv", "text/csv",
				body.getBytes(StandardCharsets.UTF_8));
	}

	private static final String VALID_CSV =
			"amount,narration,details\n" +
			"500.00,Magya withdrawal,ref 0012\n" +
			"1000.00,Magya withdrawal,ref 0013\n";

	private ServiceRequestBatch batch(TranStatus status) {
		ServiceRequestBatch b = ServiceRequestBatch.builder()
				.clientId(TestFixtures.PARTICIPANT_ID)
				.reference("Magya 25-Jun")
				.currency(Currency.USD)
				.status(status)
				.sourceAccount("2637000001")
				.feeAccount("1009000001")
				.initiatedBy(TestFixtures.USER_ID)
				.initiatorName("John Smith")
				.notificationEmails(new ArrayList<>())
				.approvedBy(new ArrayList<>())
				.rejectedBy(new ArrayList<>())
				.build();
		b.setId("batch-1");
		return b;
	}

	@Nested
	@DisplayName("processBatchUpload()")
	class Upload {

		@Test
		void createsChildrenUnderOneQueuedActionWithBasketTotal() {
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(custodialAccount("2637000001")));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fullAccount("1009000001")));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)).thenReturn(List.of());

			var response = service.processBatchUpload(csv(VALID_CSV), "Magya 25-Jun", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("00");
			assertThat(response.getResourceId()).isEqualTo("batch-1");

			// exactly ONE queued action for the whole batch — never one per instruction
			ArgumentCaptor<BigDecimal> totalCaptor = ArgumentCaptor.forClass(BigDecimal.class);
			verify(authorizationService, times(1))
					.initiateAction(any(QueuedAction.class), totalCaptor.capture(), eq(Currency.USD));
			assertThat(totalCaptor.getValue()).isEqualByComparingTo("1500.00");

			// two child cash instructions, all inheriting the batch source/fee + carrying the batchId
			@SuppressWarnings("unchecked")
			ArgumentCaptor<List<ServiceRequest>> childrenCaptor = ArgumentCaptor.forClass(List.class);
			verify(serviceRequestRepository).saveAll(childrenCaptor.capture());
			List<ServiceRequest> children = childrenCaptor.getValue();
			assertThat(children).hasSize(2);
			assertThat(children).allSatisfy(child -> {
				assertThat(child.getType()).isEqualTo(RequestType.CASH_INSTRUCTION);
				assertThat(child.getStatus()).isEqualTo(TranStatus.INITIATED);
				assertThat(child.getBatchId()).isEqualTo("batch-1");
				assertThat(child.getSourceAccount()).isEqualTo("2637000001");
				assertThat(child.getFeeAccount()).isEqualTo("1009000001");
				assertThat(child.getReference()).isNotBlank();
			});
		}

		@Test
		void uploadIsRecordedInTheAuditTrail() {
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(custodialAccount("2637000001")));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fullAccount("1009000001")));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)).thenReturn(List.of());

			service.processBatchUpload(csv(VALID_CSV), "Magya 25-Jun", "src", "fee", List.of());

			// A CSV of cash instructions entering the bank MUST leave a record of who put it there.
			@SuppressWarnings("unchecked")
			ArgumentCaptor<Map<String, Object>> detailsCaptor = ArgumentCaptor.forClass(Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.SERVICE_REQUEST_BATCH_UPLOADED),
					eq("ServiceRequestBatch"), eq("batch-1"), detailsCaptor.capture());

			var details = detailsCaptor.getValue();
			assertThat(details).containsEntry("reference", "Magya 25-Jun");
			assertThat(details).containsEntry("entryCount", 2);
			assertThat(details).containsEntry("currency", Currency.USD);
			assertThat(details).containsEntry("sourceAccount", "2637000001");
			assertThat((BigDecimal) details.get("totalAmount")).isEqualByComparingTo("1500.00");
		}

		@Test
		void basketThatCannotBeQueuedIsRecordedAsAFailure() {
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(custodialAccount("2637000001")));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fullAccount("1009000001")));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			// the ERROR branch re-saves via put(), which reads the entity back first
			when(repository.findById(anyString())).thenAnswer(i -> {
				var existing = ServiceRequestBatch.builder().reference("Magya 25-Jun").build();
				existing.setId("batch-1");
				return Optional.of(existing);
			});
			// e.g. a TIERED client whose basket total is above the top tier's ceiling
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("96")
							.responseDescription("Approval tier could not be determined").build());

			var response = service.processBatchUpload(csv(VALID_CSV), "Magya 25-Jun", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("96");
			// the refusal is recorded too — otherwise a rejected basket leaves only an ERROR row nobody reads
			verify(auditEventPublisher).publishFailure(eq(AuditAction.SERVICE_REQUEST_BATCH_UPLOADED),
					eq("Approval tier could not be determined"), anyMap());
			verify(auditEventPublisher, never()).publishSuccess(eq(AuditAction.SERVICE_REQUEST_BATCH_UPLOADED),
					any(), any(), any());
		}

		@Test
		void rejectsIneligibleSourceAccount() {
			// full-access account with the USD widening off (the setUp default) — refused at the gate
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(fullAccount("2637000001")));

			var response = service.processBatchUpload(csv(VALID_CSV), "ref", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("not available for the selected account");
			verify(serviceRequestRepository, never()).saveAll(anyList());
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void acceptsFullAccessUsdSourceAccountWhenWideningEnabled() {
			// ClientFeature.USD_CASH_REQUESTS on → a full-access USD (FCA) account may source the batch
			var usdSource = fullAccount("2637000001");
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(usdSource));
			when(accountService.isCashRequestEligible(usdSource)).thenReturn(true);
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fullAccount("1009000001")));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)).thenReturn(List.of());

			var response = service.processBatchUpload(csv(VALID_CSV), "Magya 25-Jun", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("00");
			verify(serviceRequestRepository).saveAll(anyList());
		}

		@Test
		void rejectsMissingSourceAccount() {
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src")).thenReturn(Optional.empty());

			var response = service.processBatchUpload(csv(VALID_CSV), "ref", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("06");
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void rejectsNonCsvFile() {
			var notCsv = new MockMultipartFile("batchFile", "instructions.txt", "text/plain",
					VALID_CSV.getBytes(StandardCharsets.UTF_8));

			var response = service.processBatchUpload(notCsv, "ref", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("CSV");
		}

		@Test
		void rejectsFileWithNoValidRows() {
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(custodialAccount("2637000001")));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fullAccount("1009000001")));
			// header + a row missing the (required) narration → no valid entries
			var emptyish = csv("amount,narration,details\n,,\n");

			var response = service.processBatchUpload(emptyish, "ref", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("06");
			verify(serviceRequestRepository, never()).saveAll(anyList());
			verify(authorizationService, never()).initiateAction(any(), any(), any());
		}

		@Test
		void mixedFileKeepsOnlyValidRowsAndBasketTotalReflectsThem() {
			// Mixed-success batch (CLAUDE.md): a file with valid AND invalid rows proceeds on the valid
			// subset — the invalid rows are silently dropped (mirrors the batch-payments guard). Pins that
			// exactly the valid rows become children AND that the basket total driving tier routing sums
			// only those rows, never the dropped one.
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "src"))
					.thenReturn(Optional.of(custodialAccount("2637000001")));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "fee"))
					.thenReturn(Optional.of(fullAccount("1009000001")));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class)))
					.thenAnswer(TestFixtures.assignIdOnSave("batch-1"));
			when(authorizationService.initiateAction(any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(userService.getClientUsersByPermission(TestFixtures.PARTICIPANT_ID,
					SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION)).thenReturn(List.of());

			// 2 valid rows + 1 invalid (blank narration) sandwiched between them
			var mixed = csv("amount,narration,details\n"
					+ "500.00,Magya withdrawal,ref 0012\n"
					+ "250.00,,ref 0013\n"                          // invalid: required narration blank → dropped
					+ "1000.00,Magya withdrawal,ref 0014\n");

			var response = service.processBatchUpload(mixed, "Magya 25-Jun", "src", "fee", List.of());

			assertThat(response.getResponseCode()).isEqualTo("00");

			// only the 2 valid rows become children — the blank-narration row is dropped
			@SuppressWarnings("unchecked")
			ArgumentCaptor<List<ServiceRequest>> childrenCaptor = ArgumentCaptor.forClass(List.class);
			verify(serviceRequestRepository).saveAll(childrenCaptor.capture());
			assertThat(childrenCaptor.getValue()).hasSize(2);

			// basket total = 500 + 1000 only; the dropped 250 is NOT counted
			ArgumentCaptor<BigDecimal> totalCaptor = ArgumentCaptor.forClass(BigDecimal.class);
			verify(authorizationService).initiateAction(any(QueuedAction.class), totalCaptor.capture(),
					eq(Currency.USD));
			assertThat(totalCaptor.getValue()).isEqualByComparingTo("1500.00");
		}
	}

	@Nested
	@DisplayName("processApproval()")
	class ProcessApproval {

		private QueuedAction action() {
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, AuthType.BASIC, "user-2");
			qa.setResourceId("batch-1");
			return qa;
		}

		@Test
		void fullApprovalCompletesBatchAndAllChildren() {
			ServiceRequestBatch b = batch(TranStatus.INITIATED);
			QueuedAction qa = action();

			when(actionService.get(qa.getId())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById("batch-1")).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(serviceRequestRepository.findAllByBatchIdOrderByCreatedAsc("batch-1")).thenReturn(List.of());
			when(systemSettingService.getRecipients(RecipientList.SERVICE_REQUEST_NOTIFICATION))
					.thenReturn(NotificationRecipients.NONE);
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.empty());
			when(fileExportService.generateServiceRequestBatchConfirmation(anyString(), anyString()))
					.thenReturn(new ByteArrayInputStream(new byte[0]));

			var response = service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId("batch-1")
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(response.getResponseCode()).isEqualTo("00");
			assertThat(b.getStatus()).isEqualTo(TranStatus.COMPLETED);
			// every child flipped to COMPLETED in ONE bulk statement
			verify(serviceRequestRepository).approveByBatchId(eq("batch-1"), anyList(), eq(TranStatus.COMPLETED));
		}

		@Test
		void fullApprovalSendsConsolidatedEmailWithCombinedPdfToCashManagement() {
			// Marquee feature: on full approval the Cash Management team receives ONE consolidated email
			// carrying ONE combined PDF confirmation. fullApprovalCompletesBatchAndAllChildren stubs every
			// recipient empty, so neither send branch fires there — this variant configures a real
			// notification recipient and asserts the email + PDF attachment actually go out, guarding the
			// headline against a silent regression.
			ServiceRequestBatch b = batch(TranStatus.INITIATED);
			QueuedAction qa = action();

			when(actionService.get(qa.getId())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById("batch-1")).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(serviceRequestRepository.findAllByBatchIdOrderByCreatedAsc("batch-1")).thenReturn(List.of());
			when(systemSettingService.getRecipients(RecipientList.SERVICE_REQUEST_NOTIFICATION))
					.thenReturn(new NotificationRecipients(List.of("cashmanagement@innbucks.co.zw"), List.of()));
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.empty());
			when(fileExportService.generateServiceRequestBatchConfirmation(anyString(), anyString()))
					.thenReturn(new ByteArrayInputStream(new byte[0]));

			service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId("batch-1")
					.status(ApprovalStatus.APPROVED).token("123456").build());

			// the combined PDF confirmation is generated for this batch...
			verify(fileExportService).generateServiceRequestBatchConfirmation(TestFixtures.PARTICIPANT_ID, "batch-1");
			// ...and sent in ONE email (7-arg attachment overload) to the configured Cash Management recipient
			ArgumentCaptor<String[]> toCaptor = ArgumentCaptor.forClass(String[].class);
			verify(notificationService).sendEmail(toCaptor.capture(), any(String[].class), any(String[].class),
					contains("Approved"), anyString(), any(ByteArrayInputStream.class), endsWith(".pdf"));
			assertThat(toCaptor.getValue()).containsExactly("cashmanagement@innbucks.co.zw");
		}

		@Test
		void partialApprovalParksBatchPartiallyApproved() {
			ServiceRequestBatch b = batch(TranStatus.INITIATED);
			QueuedAction qa = action();

			when(actionService.get(qa.getId())).thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById("batch-1")).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01").build());

			service.processApproval(ActionApprovalRequest.builder()
					.actionId(qa.getId()).resourceId("batch-1")
					.status(ApprovalStatus.APPROVED).token("123456").build());

			assertThat(b.getStatus()).isEqualTo(TranStatus.PARTIALLY_APPROVED);
			// children must NOT be touched until the batch is fully approved
			verify(serviceRequestRepository, never()).approveByBatchId(anyString(), anyList(), any());
		}

		@Test
		void rejectionRejectsBatchAndChildrenAndEmailsInitiator() {
			ServiceRequestBatch b = batch(TranStatus.INITIATED);
			QueuedAction qa = action();

			when(actionService.getActionByResource("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));
			when(repository.findFirstByIdAndClientId("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById("batch-1")).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02").responseDescription("rejected").build());
			when(userService.get(TestFixtures.USER_ID)).thenReturn(Optional.of(TestFixtures.user()));

			service.processApproval(ActionApprovalRequest.builder()
					.resourceId("batch-1").message("Wrong details")
					.status(ApprovalStatus.REJECTED).build());

			assertThat(b.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(b.getRejectedReason()).isEqualTo("Wrong details");
			verify(serviceRequestRepository).rejectByBatchId(eq("batch-1"), anyList(), eq("Wrong details"));
			verify(notificationService).sendEmail(any(String[].class), anyString(), anyString(), eq(true));
		}
	}

	@Nested
	@DisplayName("cancelRequest()")
	class Cancel {

		@Test
		void cancelsBatchChildrenAndQueuedAction() {
			ServiceRequestBatch b = batch(TranStatus.INITIATED);
			QueuedAction qa = TestFixtures.queuedAction(Action.SERVICE_REQUEST_BATCH, AuthType.BASIC, "user-2");
			qa.setResourceId("batch-1");

			when(repository.findFirstByIdAndClientId("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findFirstByIdAndClientId("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(b));
			when(repository.findById("batch-1")).thenReturn(Optional.of(b));
			when(repository.saveAndFlush(any(ServiceRequestBatch.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource("batch-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(qa));

			var result = service.cancelRequest("batch-1");

			assertThat(result.getStatus()).isEqualTo(TranStatus.CANCELLED);
			verify(serviceRequestRepository).cancelByBatchId("batch-1");
			assertThat(qa.getStatus()).isEqualTo(zw.co.innbucks.online.banking.domain.enums.ActionStatus.CANCELLED);
			verify(actionService).put(qa);
		}
	}
}
