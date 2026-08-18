package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.dto.OverdraftFacilityDetailsDto;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.OverdraftFacilityService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.lenient;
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
	@Mock private OverdraftFacilityService overdraftFacilityService;
	@Mock private AuditEventPublisher auditEventPublisher;
	@Mock private ClientFeatureService clientFeatureService;
	@Mock private com.hazelcast.core.HazelcastInstance hazelcastInstance;
	@Mock private com.hazelcast.cp.CPSubsystem cpSubsystem;
	@Mock private com.hazelcast.cp.lock.FencedLock fencedLock;

	private InvoiceDiscountingServiceImpl service;

	@BeforeEach
	void setUp() {
		// A REAL delegator over mocked collaborators — mocking it would stub out the very hooks the
		// approval flow now lives in, and the tests below would pass against nothing.
		service = new InvoiceDiscountingServiceImpl(repository, serviceConfig, systemSettingService,
				userService, actionService, accountService, participantService, notificationService,
				authorizationService, attachmentService, overdraftFacilityService,
				new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				auditEventPublisher, clientFeatureService, hazelcastInstance);
		MockSecurityContext.setDefaultUser();
		// The matrix defaults ON here so every existing path still reaches its own concern; the
		// feature-gate test overrides it. Lenient — early-refusal tests never get as far as the gate.
		lenient().when(clientFeatureService.isEnabled(eq(ClientFeature.INVOICE_DISCOUNTING), any(Participant.class)))
				.thenReturn(true);
		// This node wins the cluster-wide disbursement lock by default; the lock test overrides it.
		lenient().when(hazelcastInstance.getCPSubsystem()).thenReturn(cpSubsystem);
		lenient().when(cpSubsystem.getLock(anyString())).thenReturn(fencedLock);
		lenient().when(fencedLock.tryLock()).thenReturn(true);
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
			// the approval flow loads the invoice CLIENT-SCOPED, so another client's invoice is never
			// even fetched; findById still backs the put() that persists the decision
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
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
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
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

	/**
	 * The approval engine's contract, as seen from invoice discounting. These guard the two ways the
	 * feature was silently broken against the rest of the app: submitting without an amount (no tier can
	 * be derived, so a TIERED client can never raise an invoice at all), and hand-rolling the approval
	 * flow (so no approval is ever recorded).
	 */
	@Nested
	class ApprovalEngineContract {

		private Invoice submittableInvoice() {
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.debtorParticipantId("debtor-1")
					.invoiceNumber("INV-1")
					.amount(new BigDecimal("100.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.settlementAccount("010050122160001")
					.issueDate(java.time.LocalDate.now().minusDays(1))
					.dueDate(java.time.LocalDate.now().plusDays(30))
					.attachmentSessionIds(new ArrayList<>(java.util.List.of("session-1")))
					.recourseTermsAccepted(true)
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");
			return invoice;
		}

		/** Everything initiate() must get past to reach the approval engine. No limits set — none apply. */
		private void stubSubmissionPath() {

			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			supplier.setName("Supplier Ltd");
			supplier.setInvoiceDiscountingSupplierEnabled(true);
			supplier.setAuthType(AuthType.BASIC);

			var debtor = new Participant();
			debtor.setId("debtor-1");
			debtor.setName("Debtor Ltd");
			debtor.setInvoiceDiscountingDebtorEnabled(true);

			var settlement = new ClientAccount();
			settlement.setAccountNumber("010050122160001");
			settlement.setCurrency(zw.co.innbucks.core.dto.enums.Currency.USD);

			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(participantService.get("debtor-1")).thenReturn(Optional.of(debtor));
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "010050122160001"))
					.thenReturn(Optional.of(settlement));
			when(systemSettingService.getInvoiceDiscountingMinTenorDays()).thenReturn(7);
			// Explicit null = "no seasoning limit". Mockito hands back 0 for an unstubbed Integer (it
			// defaults wrapper types like primitives), and 0 here means "nothing older than today" —
			// which silently rejects every invoice before it ever reaches the approval engine.
			when(systemSettingService.getInvoiceDiscountingMaxInvoiceAgeDays()).thenReturn(null);
			when(repository.existsActiveByInvoiceNumberAndDebtorParticipantIdAndClientId(
					anyString(), anyString(), anyString(), any())).thenReturn(false);
			// initiate() persists a FRESH entity (client-supplied ids are discarded), so the save
			// stub assigns the id the way the real repository would generate one
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> {
				Invoice saved = i.getArgument(0);
				if (saved.getId() == null) {
					saved.setId("invoice-1");
				}
				return saved;
			});
			when(repository.findById(anyString())).thenAnswer(i -> Optional.of(submittableInvoice()));
		}

		@Test
		void featureOffRefusesSubmissionBeforeTheApprovalEngine() {

			// The client feature matrix is the type-level kill switch, and hiding pages is not
			// security — with the feature off, a hand-crafted submit must be refused server-side
			// before anything reaches the approval engine. In-flight invoices are deliberately
			// unaffected; only NEW submissions are gated. Stubbed minimally: the refusal fires
			// straight after the participant loads, so nothing further may be consulted.
			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			supplier.setInvoiceDiscountingSupplierEnabled(true);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(clientFeatureService.isEnabled(eq(ClientFeature.INVOICE_DISCOUNTING), any(Participant.class)))
					.thenReturn(false);

			var response = service.initiate(submittableInvoice());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("not available");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class), any(), any());
		}

		@Test
		void forgedPrivilegedFieldsAreDiscardedOnInitiate() {

			stubSubmissionPath();
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			// A hand-crafted POST carrying privileged fields: a non-blank id (which used to bypass
			// the mapper's stamping entirely), a forged BANK_APPROVED status that would reach the
			// disbursement job with every approval skipped, another client's id, and a self-set
			// approved amount. None of it may survive to persistence.
			var forged = submittableInvoice();
			forged.setId("attacker-chosen-id");
			forged.setStatus(InvoiceStatus.BANK_APPROVED);
			forged.setClientId("some-other-client");
			forged.setInitiatedBy("someone-else");
			forged.setApprovedAmount(new BigDecimal("999999.00"));
			forged.setDisbursedAmount(new BigDecimal("999999.00"));

			service.initiate(forged);

			var captor = ArgumentCaptor.forClass(Invoice.class);
			verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(captor.capture());
			var persisted = captor.getAllValues().get(0);

			assertThat(persisted.getStatus()).isEqualTo(InvoiceStatus.INITIATED);
			assertThat(persisted.getClientId()).isEqualTo(TestFixtures.PARTICIPANT_ID);
			assertThat(persisted.getApprovedAmount()).isNull();
			assertThat(persisted.getDisbursedAmount()).isNull();
			assertThat(persisted.getId()).isNotEqualTo("attacker-chosen-id");
		}

		@Test
		void submissionCarriesAmountAndCurrencySoATierCanBeDerived() {

			stubSubmissionPath();
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(submittableInvoice());

			// The amount-LESS overload cannot resolve an approval tier: at a TIERED participant every
			// invoice would be refused on submit and parked in ERROR. Passing amount + currency is what
			// makes invoice discounting work there at all.
			verify(authorizationService).initiateAction(any(QueuedAction.class),
					eq(new BigDecimal("100.00")), eq(zw.co.innbucks.core.dto.enums.Currency.USD));
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class));
		}

		@Test
		void submissionIsRecordedInTheAuditTrail() {

			stubSubmissionPath();
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(submittableInvoice());

			verify(auditEventPublisher).publishSuccess(eq(AuditAction.INVOICE_DISCOUNTING_INITIATED),
					eq("Invoice"), eq("invoice-1"), any());
		}

		@Test
		void refusedSubmissionIsRecordedAsAFailure() {

			stubSubmissionPath();
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder()
							.responseCode("06")
							.responseDescription("Approval tier could not be determined for this action")
							.build());

			var response = service.initiate(submittableInvoice());

			assertThat(response.getResponseCode()).isEqualTo("06");
			verify(auditEventPublisher).publishFailure(eq(AuditAction.INVOICE_DISCOUNTING_INITIATED),
					eq("Approval tier could not be determined for this action"), any());
		}

		@Test
		void approvalIsRecordedInTheAuditTrail() {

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
					.action(Action.INVOICE_DISCOUNTING)
					.build();
			queuedAction.setId("action-1");

			when(actionService.get("action-1")).thenReturn(Optional.of(queuedAction));
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(systemSettingService.getInvoiceDiscountingRecourseTerms()).thenReturn("TERMS");

			service.processClientApproval(ActionApprovalRequest.builder()
					.actionId("action-1")
					.reference("REF1")
					.status(ApprovalStatus.APPROVED)
					.recourseTermsAccepted(true)
					.build());

			// Published by ApprovalDelegator — which only happens because the flow goes THROUGH it.
			// Hand-roll the flow again and this test is the thing that notices.
			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());
			assertThat(captor.getValue().getAction()).isEqualTo(AuditAction.INVOICE_DISCOUNTING_APPROVED);
			assertThat(captor.getValue().getResourceId()).isEqualTo("invoice-1");
		}

		@Test
		void cancellationIsRecordedInTheAuditTrail() {

			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(BigDecimal.TEN)
					.status(InvoiceStatus.INITIATED)
					.reference("REF1")
					.initiatedBy(TestFixtures.USER_ID)
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");

			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.empty());

			service.cancel("invoice-1");

			verify(auditEventPublisher).publishSuccess(eq(AuditAction.INVOICE_DISCOUNTING_CANCELLED),
					eq("Invoice"), eq("invoice-1"), any());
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

	// ─── Debtor dropdown options (client wire) ───────────────────────────

	@Nested
	class DebtorOptions {

		private Participant supplier(boolean supplierEnabled) {
			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			supplier.setInvoiceDiscountingSupplierEnabled(supplierEnabled);
			return supplier;
		}

		@Test
		void featureOffRefusesDebtorEnumeration() {

			var supplier = supplier(true);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(clientFeatureService.isEnabled(eq(ClientFeature.INVOICE_DISCOUNTING), any(Participant.class)))
					.thenReturn(false);

			// the debtor list answers "which corporates does the bank lend against" — a client
			// outside the feature must not be able to enumerate it by direct GET
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getDebtorOptions())
					.hasMessageContaining("not available");
			verify(participantService, never()).getEnabledDebtorsForClient(anyString());
		}

		@Test
		void nonSupplierIsRefusedDebtorEnumeration() {

			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier(false)));

			org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getDebtorOptions())
					.hasMessageContaining("not enabled for your organisation");
			verify(participantService, never()).getEnabledDebtorsForClient(anyString());
		}

		@Test
		void returnsOnlyIdAndNamePerDebtor() {

			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier(true)));

			var debtor = new Participant();
			debtor.setId("debtor-1");
			debtor.setName("Debtor Ltd");
			debtor.setInvoiceDiscountingDebtorEnabled(true);
			debtor.setDiscountingDebtorLimit(new BigDecimal("500000")); // must NOT reach the wire
			debtor.setBankClientId("012216");                           // must NOT reach the wire
			when(participantService.getEnabledDebtorsForClient(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.List.of(debtor));

			var options = service.getDebtorOptions();

			assertThat(options).hasSize(1);
			assertThat(options.get(0).getId()).isEqualTo("debtor-1");
			assertThat(options.get(0).getName()).isEqualTo("Debtor Ltd");
			// the DTO TYPE is the guarantee — it has no limit/BR/contact fields to leak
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
			lenient().when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			// mirror what the committed claim UPDATE does on disk: SUBMITTED, attempts+1, outcome cleared
			lenient().when(repository.claimForDisbursement(eq(invoice.getId()),
							eq(InvoiceStatus.SUBMITTED), any()))
					.thenAnswer(i -> {
						invoice.setStatus(InvoiceStatus.SUBMITTED);
						invoice.setDisbursementAttempts(invoice.getDisbursementAttempts() + 1);
						invoice.setResponseDescription(null);
						return 1;
					});
			lenient().when(repository.findById(invoice.getId())).thenReturn(Optional.of(invoice));
		}

		@Test
		void disbursementIsRecordedInTheAuditTrail() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));

			var response = new TransactionDto();
			response.setResponseCode("000");
			response.setUpstreamReference("778899:42");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());

			var event = captor.getValue();
			assertThat(event.getAction()).isEqualTo(AuditAction.INVOICE_DISCOUNTING_DISBURSED);
			assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
			// The job thread has no logged-in user for the publisher to capture, so unless the client is
			// named explicitly the one record of money leaving the bank belongs to nobody.
			assertThat(event.getParticipantId()).isEqualTo(TestFixtures.PARTICIPANT_ID);
		}

		@Test
		void abandonedDisbursementIsRecordedAsAFailure() {

			var invoice = boApprovedInvoice();
			invoice.setDisbursementAttempts(4);
			stubQueue(invoice);
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));

			var response = new TransactionDto();
			response.setResponseCode("999");
			response.setResponseDescription("BR unreachable");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());

			var event = captor.getValue();
			assertThat(event.getAction()).isEqualTo(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_FAILED);
			assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
			assertThat(event.getFailureReason()).isEqualTo("BR unreachable");
			// the attempt cap is spent — this one is not coming back, and the record says so
			assertThat(event.getDetails()).containsEntry("abandoned", true);
		}

		@Test
		void disbursesApprovedInvoiceWithLowerApprovedAmount() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));

			var response = new TransactionDto();
			response.setResponseCode("000");
			response.setUpstreamReference("778899:42");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder()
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
			when(overdraftFacilityService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder().applicationId("2026000178").sanctioned(false).build()));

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
			when(overdraftFacilityService.disburse(any(Invoice.class), any(Participant.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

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

			// counts as an attempt (claimed before the supplier check), so a supplier that never
			// gets a BR client ID lands in terminal ERROR at the cap instead of retrying forever
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			assertThat(invoice.getDisbursementAttempts()).isEqualTo(1);
			assertThat(invoice.getResponseDescription()).contains("BR client ID");
			org.mockito.Mockito.verify(overdraftFacilityService,
					org.mockito.Mockito.never()).disburse(any(), any());
		}

		@Test
		void secondNodeSkipsTheCycleWhenTheLockIsHeld() {

			when(fencedLock.tryLock()).thenReturn(false);

			service.processPendingDisbursements();

			// this job moves money — a node that loses the cluster lock must not even read the queue
			verify(repository, never()).findAllByStatusInOrderByCreatedAsc(any());
			verify(overdraftFacilityService, never()).disburse(any(), any());
		}

		@Test
		void lostClaimSkipsTheInvoice() {

			var invoice = boApprovedInvoice();
			when(repository.findAllByStatusInOrderByCreatedAsc(any())).thenReturn(java.util.List.of(invoice));
			when(repository.claimForDisbursement(eq(invoice.getId()), eq(InvoiceStatus.SUBMITTED), any()))
					.thenReturn(0);

			service.processPendingDisbursements();

			verify(overdraftFacilityService, never()).disburse(any(), any());
			verify(auditEventPublisher, never()).publish(any());
		}

		@Test
		void noResponseParksTheInvoiceInsteadOfRetrying() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(brSupplier()));
			when(overdraftFacilityService.disburse(any(Invoice.class), any(Participant.class)))
					.thenThrow(new RuntimeException("read timeout"));

			service.processPendingDisbursements();

			// The one-call BR chain may have run to completion (including the settlement transfer)
			// with the answer lost — a retry risks paying the supplier twice. Terminal, even though
			// the attempt cap is not spent: the cap governs definitive failures, not ambiguity.
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
			assertThat(invoice.getResponseDescription()).contains("verify at BankersRealm");

			var captor = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(captor.capture());
			assertThat(captor.getValue().getAction())
					.isEqualTo(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_FAILED);
		}

		@Test
		void interruptedPreviousAttemptParksWithoutANewBrCall() {

			// SUBMITTED with a blank responseDescription is the fingerprint of an attempt that died
			// between its claim and recording an outcome — the transfer may already have executed.
			var invoice = boApprovedInvoice();
			invoice.setStatus(InvoiceStatus.SUBMITTED);
			invoice.setDisbursementAttempts(1);
			invoice.setResponseDescription(null);
			when(repository.findAllByStatusInOrderByCreatedAsc(any())).thenReturn(java.util.List.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
			assertThat(invoice.getResponseDescription()).contains("verify at BankersRealm");
			verify(repository, never()).claimForDisbursement(anyString(), any(), any());
			verify(overdraftFacilityService, never()).disburse(any(), any());
		}
	}
}
