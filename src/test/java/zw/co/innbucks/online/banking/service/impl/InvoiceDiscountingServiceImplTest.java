package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.dto.BrDiscountingDetailsDto;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BankersRealmDiscountingService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.service.ActionService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvoiceDiscountingServiceImplTest {

	@Mock private InvoiceRepository    repository;
	@Mock private ServiceConfig        serviceConfig;
	@Mock private SystemSettingService systemSettingService;
	@Mock private UserService          userService;
	@Mock private ActionService        actionService;
	@Mock private ClientAccountService accountService;
	@Mock private ParticipantService   participantService;
	@Mock private NotificationService  notificationService;
	@Mock private AuthorizationService authorizationService;
	@Mock private AttachmentService    attachmentService;
	@Mock private BankersRealmDiscountingService bankersRealmDiscountingService;

	private InvoiceDiscountingServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new InvoiceDiscountingServiceImpl(repository, serviceConfig, systemSettingService,
				userService, actionService, accountService, participantService, notificationService,
				authorizationService, attachmentService, bankersRealmDiscountingService);
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	// ─── Recourse terms acceptance ───────────────────────────────────────

	@Nested
	class RecourseTerms {

		@Test
		void initiateRejectsWhenTermsNotAccepted() {

			Invoice invoice = Invoice.builder()
					.attachmentSessionId("session-1")
					.recourseTermsAccepted(false)
					.build();

			var response = service.initiate(invoice);

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription())
					.contains("accept the recourse terms");
		}

		@Test
		void approveRejectsWhenTermsNotAccepted() {

			var request = ActionApprovalRequest.builder()
					.actionId("action-1")
					.reference("REF1")
					.status(ApprovalStatus.APPROVED)
					.build();

			var result = service.processClientApproval(request);

			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription())
					.contains("accept the recourse terms");
		}

		@Test
		void finalApprovalSnapshotsTermsAcceptedByFinalApprover() {

			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(BigDecimal.TEN)
					.status(InvoiceStatus.PARTIALLY_APPROVED)
					.reference("REF1")
					// @SuperBuilder skips field initializers — JPA's no-arg path sets these
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");

			QueuedAction queuedAction = QueuedAction.builder()
					.resourceId("invoice-1")
					.clientId(TestFixtures.PARTICIPANT_ID)
					.build();

			when(actionService.get("action-1")).thenReturn(Optional.of(queuedAction));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			// the binding wording is whatever the setting holds at FINAL approval time
			when(systemSettingService.getInvoiceDiscountingRecourseTerms())
					.thenReturn("BINDING RECOURSE WORDING v2");

			var request = ActionApprovalRequest.builder()
					.actionId("action-1")
					.reference("REF1")
					.status(ApprovalStatus.APPROVED)
					.recourseTermsAccepted(true)
					.build();

			var result = service.processClientApproval(request);

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.APPROVED);
			assertThat(result.getRecourseTerms()).isEqualTo("BINDING RECOURSE WORDING v2");
		}

		@Test
		void partialApprovalDoesNotSnapshotTerms() {

			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(BigDecimal.TEN)
					.status(InvoiceStatus.INITIATED)
					.reference("REF1")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");

			QueuedAction queuedAction = QueuedAction.builder()
					.resourceId("invoice-1")
					.clientId(TestFixtures.PARTICIPANT_ID)
					.build();

			when(actionService.get("action-1")).thenReturn(Optional.of(queuedAction));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("01").build());

			var request = ActionApprovalRequest.builder()
					.actionId("action-1")
					.reference("REF1")
					.status(ApprovalStatus.APPROVED)
					.recourseTermsAccepted(true)
					.build();

			var result = service.processClientApproval(request);

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.PARTIALLY_APPROVED);
			assertThat(result.getRecourseTerms()).isNull();
		}
	}

	@Nested
	class SupportingDocuments {

		@Test
		void initiateRejectsWhenNoDocumentAttached() {

			Invoice invoice = Invoice.builder()
					.recourseTermsAccepted(true)
					.build();

			var response = service.initiate(invoice);

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription())
					.contains("At least one supporting document");
		}

		@Test
		void initiateRejectsWhenMoreThanFiveDocuments() {

			Invoice invoice = Invoice.builder()
					.attachmentSessionIds(java.util.List.of("s1", "s2", "s3", "s4", "s5", "s6"))
					.recourseTermsAccepted(true)
					.build();

			var response = service.initiate(invoice);

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription())
					.contains("at most " + InvoiceDiscountingServiceImpl.MAX_SUPPORTING_DOCUMENTS);
		}
	}

	// ─── BR disbursement pipeline ────────────────────────────────────────

	@Nested
	class DisbursementPipeline {

		private Invoice boApprovedInvoice() {
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(new BigDecimal("100.00"))
					.approvedAmount(new BigDecimal("80.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.dueDate(java.time.LocalDate.now().plusDays(30))
					.settlementAccount("010050122160001")
					.status(InvoiceStatus.BANK_APPROVED)
					.reference("REF1")
					.initiatedBy("user-1")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");
			return invoice;
		}

		private Participant brSupplier() {
			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			supplier.setBankClientId("012216");
			return supplier;
		}

		private void stubQueue(Invoice invoice) {
			when(repository.findAllByStatusInOrderByCreatedAsc(any())).thenReturn(java.util.List.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
		}

		@Test
		void disbursesApprovedInvoiceWithLowerApprovedAmount() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));

			var response = new TransactionDto();
			response.setResponseCode("000");
			response.setUpstreamReference("778899:42");
			when(bankersRealmDiscountingService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(bankersRealmDiscountingService.readDetails(response)).thenReturn(Optional.of(
					BrDiscountingDetailsDto.builder()
							.applicationId("2026000178")
							.loanAccountId("010050122160002")
							.sanctioned(true)
							.build()));
			when(userService.get("user-1")).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.DISBURSED);
			assertThat(invoice.getDisbursedAmount()).isEqualByComparingTo("80.00");
			assertThat(invoice.getDisbursementReference()).isEqualTo("778899:42");
			assertThat(invoice.getExternalReference()).isEqualTo("2026000178");
			assertThat(invoice.getLoanAccount()).isEqualTo("010050122160002");
			assertThat(invoice.getExternalStatus())
					.isEqualTo(InvoiceDiscountingServiceImpl.BR_STAGE_SANCTIONED);
			assertThat(invoice.getDisbursementAttempts()).isEqualTo(1);
		}

		@Test
		void failureKeepsResumeStateForRetry() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			response.setResponseDescription("BR timeout at sanction");
			when(bankersRealmDiscountingService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(bankersRealmDiscountingService.readDetails(response)).thenReturn(Optional.of(
					BrDiscountingDetailsDto.builder().applicationId("2026000178").sanctioned(false).build()));

			service.processPendingDisbursements();

			// stays SUBMITTED with resume ids so the next tick skips the application stage
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			assertThat(invoice.getExternalReference()).isEqualTo("2026000178");
			assertThat(invoice.getExternalStatus())
					.isEqualTo(InvoiceDiscountingServiceImpl.BR_STAGE_APPLIED);
			assertThat(invoice.getResponseDescription()).contains("BR timeout");
		}

		@Test
		void exhaustedAttemptsLandInError() {

			var invoice = boApprovedInvoice();
			invoice.setDisbursementAttempts(4); // claim makes this attempt 5 of 5
			stubQueue(invoice);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			when(bankersRealmDiscountingService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(bankersRealmDiscountingService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
			assertThat(invoice.getDisbursementAttempts()).isEqualTo(5);
		}

		@Test
		void missingBankClientIdRecordsFailureWithoutCallingBr() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			var supplier = brSupplier();
			supplier.setBankClientId(null);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.BANK_APPROVED);
			assertThat(invoice.getResponseDescription()).contains("BR client ID");
			org.mockito.Mockito.verify(bankersRealmDiscountingService,
					org.mockito.Mockito.never()).disburse(any(), any());
		}
	}
}
