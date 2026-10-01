package zw.co.innbucks.online.banking.service.impl;

import zw.co.innbucks.online.banking.domain.enums.DisbursementStage;
import zw.co.innbucks.online.banking.domain.enums.InvoiceDecisionParty;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.support.InMemoryFacilityService;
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
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.User;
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
import zw.co.innbucks.online.banking.service.DebtorSupplierService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
	@Mock private zw.co.innbucks.online.banking.service.BackOfficeReviewService backOfficeReviewService;
	@Mock private DebtorSupplierService debtorSupplierService;

	private final InMemoryFacilityService facilities = new InMemoryFacilityService();

	private InvoiceDiscountingServiceImpl service;

	@BeforeEach
	void setUp() {
		// A REAL delegator over mocked collaborators — mocking it would stub out the very hooks the
		// approval flow now lives in, and the tests below would pass against nothing.
		service = new InvoiceDiscountingServiceImpl(repository, serviceConfig, systemSettingService,
				userService, actionService, accountService, participantService, notificationService,
				authorizationService, attachmentService, overdraftFacilityService,
				new ApprovalDelegator(actionService, authorizationService, auditEventPublisher),
				auditEventPublisher, clientFeatureService, hazelcastInstance, backOfficeReviewService,
				debtorSupplierService, facilities);
		MockSecurityContext.setDefaultUser();
		// Nobody is configured unless a test says otherwise — a bare mock would answer null for the record.
		lenient().when(systemSettingService.getRecipients(any(RecipientList.class)))
				.thenReturn(NotificationRecipients.NONE);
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
			// the supplier's final approval opens the DEBTOR's confirmation leg
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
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

			// the supplier's side is done; the invoice is the debtor's to confirm before the bank sees it
			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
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

		/**
		 * Everything initiate() must get past to reach the approval engine. No limits set — none apply.
		 * The supplier carries rates because every enabled supplier must (the config guard enforces it),
		 * so this is the realistic shape; returns it so a test can strip them to exercise a legacy row.
		 */
		private Participant stubSubmissionPath() {

			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			supplier.setName("Supplier Ltd");
			facilities.of(supplier.getId()).setSupplierEnabled(true);
			supplier.setAuthType(AuthType.BASIC);
			facilities.of(supplier.getId()).setDiscountRate(new BigDecimal("12.00"));
			facilities.of(supplier.getId()).setFeeRate(new BigDecimal("2.50"));

			var debtor = new Participant();
			debtor.setId("debtor-1");
			debtor.setName("Debtor Ltd");
			facilities.of(debtor.getId()).setDebtorEnabled(true);

			var settlement = new ClientAccount();
			settlement.setAccountNumber("010050122160001");
			settlement.setCurrency(zw.co.innbucks.core.dto.enums.Currency.USD);

			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(participantService.get("debtor-1")).thenReturn(Optional.of(debtor));
			// the anchor's approved supplier list names this supplier — the gate test flips it
			when(debtorSupplierService.isApprovedSupplier("debtor-1", TestFixtures.PARTICIPANT_ID)).thenReturn(true);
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

			return supplier;
		}

		/**
		 * The pricing the customer is quoted must survive on the invoice. Every one of these columns
		 * existed from the first build and NOTHING ever wrote them, so the customer's own invoice page
		 * showed no price at all — and, worse, a later change to the supplier's rates would have silently
		 * restated what an in-flight invoice appeared to cost.
		 */
		@Test
		void submissionSnapshotsTheSupplierPricingOntoTheInvoice() {

			stubSubmissionPath();
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(submittableInvoice());

			var saved = org.mockito.ArgumentCaptor.forClass(Invoice.class);
			verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(saved.capture());
			var persisted = saved.getAllValues().get(0);

			// 100.00 at 12% p.a. over 30 days = 0.986…, and a 2.5% flat fee = 2.50
			assertThat(persisted.getDiscountRate()).isEqualByComparingTo("12.00");
			assertThat(persisted.getFeeRate()).isEqualByComparingTo("2.50");
			assertThat(persisted.getTenorDays()).isEqualTo(30);
			assertThat(persisted.getDiscountAmount()).isEqualByComparingTo("0.99");
			assertThat(persisted.getFeeAmount()).isEqualByComparingTo("2.50");
			assertThat(persisted.getNetAmount()).isEqualByComparingTo("96.51");
		}

		/**
		 * A supplier enabled before rates were mandatory can still be rate-less. Recording no quote is
		 * the right answer there — an invented one would be worse — and it must not break the submission.
		 */
		@Test
		void submissionRecordsNoPricingWhenTheSupplierHasNoRates() {

			var supplier = stubSubmissionPath();
			facilities.of(supplier.getId()).setDiscountRate(null);
			facilities.of(supplier.getId()).setFeeRate(null);
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			var response = service.initiate(submittableInvoice());

			// "003" = submitted, pending authorization — a rate-less supplier must still be able to submit
			assertThat(response.getResponseCode()).isEqualTo("003");

			var saved = org.mockito.ArgumentCaptor.forClass(Invoice.class);
			verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(saved.capture());
			var persisted = saved.getAllValues().get(0);

			assertThat(persisted.getDiscountRate()).isNull();
			assertThat(persisted.getNetAmount()).isNull();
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
			facilities.of(supplier.getId()).setSupplierEnabled(true);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(clientFeatureService.isEnabled(eq(ClientFeature.INVOICE_DISCOUNTING), any(Participant.class)))
					.thenReturn(false);

			var response = service.initiate(submittableInvoice());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("not available");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class), any(), any());
		}

		/**
		 * Item F (BR-1 option 3, 2026-09-16): the supplier's OD (facility) account credit captured at setup
		 * is snapshotted onto the invoice at submission — it is what the disbursement raises the
		 * application on and pays OUT of, and it must be the account of record at the time, not whatever
		 * the participant holds when the payout finally runs.
		 */
		@Test
		void submissionSnapshotsTheFacilityAccount() {

			var supplier = stubSubmissionPath();
			facilities.of(supplier.getId()).setBankFacilityAccount("010060137450001");
			when(authorizationService.initiateAction(any(QueuedAction.class), any(BigDecimal.class), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			service.initiate(submittableInvoice());

			var saved = ArgumentCaptor.forClass(Invoice.class);
			verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(saved.capture());
			assertThat(saved.getAllValues().get(0).getLoanAccount()).isEqualTo("010060137450001");
		}

		/** An OD paying into itself is the self-transfer that has never paid a supplier — refused up front. */
		@Test
		void settlementAccountMayNotBeTheFacilityAccount() {

			// Stubbed minimally: the refusal fires with the settlement account check, before the tenor
			// rules, the duplicate check and the save are reached.
			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			facilities.of(supplier.getId()).setSupplierEnabled(true);
			facilities.of(supplier.getId()).setBankFacilityAccount("010050122160001");   // == the settlement account in the fixture
			var debtor = new Participant();
			debtor.setId("debtor-1");
			facilities.of(debtor.getId()).setDebtorEnabled(true);
			var settlement = new ClientAccount();
			settlement.setAccountNumber("010050122160001");
			settlement.setCurrency(zw.co.innbucks.core.dto.enums.Currency.USD);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(participantService.get("debtor-1")).thenReturn(Optional.of(debtor));
			when(debtorSupplierService.isApprovedSupplier("debtor-1", TestFixtures.PARTICIPANT_ID)).thenReturn(true);
			when(accountService.getClientAccount(TestFixtures.PARTICIPANT_ID, "010050122160001"))
					.thenReturn(Optional.of(settlement));

			var response = service.initiate(submittableInvoice());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("cannot be the facility account");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class), any(), any());
		}

		/**
		 * The anchor-led model: a debtor tells the bank which suppliers it will accept invoices from,
		 * and an invoice from anyone else is one the anchor never agreed to confirm. The picker only
		 * offers listed debtors, but the picker is not security — a hand-crafted submit naming an
		 * unlisted debtor must be refused here, before the approval engine and before any audit of
		 * an initiation that never happened.
		 */
		@Test
		void unlistedSupplierIsRefusedBeforeTheApprovalEngine() {

			// Stubbed minimally: the refusal fires straight after the debtor loads, so nothing
			// further (settlement account, tenor rules, duplicates) may be consulted.
			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			facilities.of(supplier.getId()).setSupplierEnabled(true);
			var debtor = new Participant();
			debtor.setId("debtor-1");
			facilities.of(debtor.getId()).setDebtorEnabled(true);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier));
			when(participantService.get("debtor-1")).thenReturn(Optional.of(debtor));
			when(debtorSupplierService.isApprovedSupplier("debtor-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(false);

			var response = service.initiate(submittableInvoice());

			assertThat(response.getResponseCode()).isEqualTo("06");
			assertThat(response.getResponseDescription()).contains("approved supplier list");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class), any(), any());
			verify(repository, never()).saveAndFlush(any(Invoice.class));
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
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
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

		/** The supplier's own approvers refusing is marked SUPPLIER — the debtor's decline is told apart by it. */
		@Test
		void supplierApproverRejectionIsMarkedAsTheSuppliers() {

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

			// a rejection resolves its action by the resource, not by an action id
			when(actionService.getActionByResource("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(queuedAction));
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02").build());

			var result = service.processClientApproval(ActionApprovalRequest.builder()
					.resourceId("invoice-1")
					.status(ApprovalStatus.REJECTED)
					.message("Wrong amount")
					.build());

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.REJECTED);
			assertThat(result.getRejectedByParty()).isEqualTo(InvoiceDecisionParty.SUPPLIER);
			assertThat(result.getRejectedReason()).isEqualTo("Wrong amount");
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
			facilities.of(supplier.getId()).setSupplierEnabled(supplierEnabled);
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
			facilities.of(debtor.getId()).setDebtorEnabled(true);
			facilities.of(debtor.getId()).setDebtorLimit(new BigDecimal("500000")); // must NOT reach the wire
			facilities.of(debtor.getId()).setBankClientId("012216");                           // must NOT reach the wire
			when(participantService.getEnabledDebtorsForClient(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.List.of(debtor));
			when(debtorSupplierService.getDebtorIdsListing(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Set.of("debtor-1"));

			var options = service.getDebtorOptions();

			assertThat(options).hasSize(1);
			assertThat(options.get(0).getId()).isEqualTo("debtor-1");
			assertThat(options.get(0).getName()).isEqualTo("Debtor Ltd");
			// the DTO TYPE is the guarantee — it has no limit/BR/contact fields to leak
		}

		/**
		 * The picker offers only the anchors whose approved supplier list names this supplier: initiate()
		 * refuses every other debtor, so offering one is offering a submission that cannot succeed.
		 */
		@Test
		void picksOnlyDebtorsWhoseListNamesTheSupplier() {

			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(supplier(true)));

			var listing = new Participant();
			listing.setId("debtor-1");
			listing.setName("Lists Us Ltd");
			var notListing = new Participant();
			notListing.setId("debtor-2");
			notListing.setName("Never Heard Of Us Ltd");
			when(participantService.getEnabledDebtorsForClient(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.List.of(listing, notListing));
			when(debtorSupplierService.getDebtorIdsListing(TestFixtures.PARTICIPANT_ID))
					.thenReturn(java.util.Set.of("debtor-1"));

			var options = service.getDebtorOptions();

			assertThat(options).extracting("id").containsExactly("debtor-1");
		}
	}

	// ─── The debtor's (anchor's) confirmation leg ────────────────────────

	@Nested
	class DebtorConfirmation {

		private static final String DEBTOR_ID = "debtor-1";

		private Invoice invoiceIn(InvoiceStatus status) {
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.initiatedBy("supplier-initiator")
					.supplierName("Supplier Ltd")
					.debtorParticipantId(DEBTOR_ID)
					.debtorName("Anchor Ltd")
					.invoiceNumber("INV-1")
					.amount(new BigDecimal("100.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.status(status)
					.reference("REF1")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.debtorConfirmedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");
			return invoice;
		}

		/** The supplier's FINAL approval, with the debtor leg's queueing stubbed to the given answer. */
		private Invoice supplierFinalApproval(ActionResponseDto debtorQueueAnswer) {

			var invoice = invoiceIn(InvoiceStatus.INITIATED);
			QueuedAction supplierAction = QueuedAction.builder()
					.resourceId("invoice-1").clientId(TestFixtures.PARTICIPANT_ID)
					.action(Action.INVOICE_DISCOUNTING).build();
			supplierAction.setId("action-1");

			when(actionService.get("action-1")).thenReturn(Optional.of(supplierAction));
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(systemSettingService.getInvoiceDiscountingRecourseTerms()).thenReturn("TERMS");
			if (debtorQueueAnswer != null) {
				when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
						.thenReturn(debtorQueueAnswer);
			}

			return service.processClientApproval(ActionApprovalRequest.builder()
					.actionId("action-1").reference("REF1").status(ApprovalStatus.APPROVED)
					.recourseTermsAccepted(true).build());
		}

		/**
		 * The whole point of the anchor-led model: the supplier's approval no longer puts the invoice in
		 * the bank's queue. It goes to the DEBTOR — queued against the debtor participant so the engine
		 * applies the debtor's own rules, with the supplier's initiator as maker so no debtor user can
		 * ever be refused as "the initiator", and system-initiated because the supplier's final approver
		 * (whose session this runs in) need not hold INITIATE_TRANSACTION.
		 */
		@Test
		void supplierFinalApprovalQueuesTheDebtorsConfirmationInsteadOfTheBankReview() {

			var result = supplierFinalApproval(ActionResponseDto.builder().responseCode("00").build());

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			assertThat(result.getResponseCode()).isEqualTo("003");
			// the marker that lets the anchor and the bank see it from here on
			assertThat(result.getSupplierApprovedAt()).isNotNull();

			var queued = ArgumentCaptor.forClass(QueuedAction.class);
			verify(authorizationService).initiateAction(queued.capture(),
					eq(new BigDecimal("100.00")), eq(zw.co.innbucks.core.dto.enums.Currency.USD));
			assertThat(queued.getValue().getAction()).isEqualTo(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION);
			assertThat(queued.getValue().getClientId()).isEqualTo(DEBTOR_ID);
			assertThat(queued.getValue().getCreatedBy()).isEqualTo("supplier-initiator");
			assertThat(queued.getValue().isSystemInitiated()).isTrue();

			// the bank is NOT told yet — its queue starts at the debtor's confirmation
			verify(systemSettingService, never()).getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION);
			verify(backOfficeReviewService, never()).openReview(any(), anyString(), anyString(), anyString(), anyString());
			verify(auditEventPublisher).publishSuccess(
					eq(AuditAction.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION_REQUESTED), eq("Invoice"), eq("invoice-1"), any());
		}

		/**
		 * Whoever can authorise the anchor's payments can confirm (the business's rule), and so can a
		 * CONFIRM_INVOICE holder; a user holding both is written to once.
		 */
		@Test
		void debtorConfirmersAreEmailedWhenTheLegOpens() {

			var signatory = new User();
			signatory.setId("u-cfo");
			signatory.setEmail("cfo@anchor.co.zw");
			var clerk = new User();
			clerk.setId("u-clerk");
			clerk.setEmail("payables@anchor.co.zw");
			when(userService.getClientUsersByPermission(DEBTOR_ID, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION))
					.thenReturn(java.util.List.of(signatory));
			when(userService.getClientUsersByPermission(DEBTOR_ID, SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE))
					.thenReturn(java.util.List.of(signatory, clerk));

			supplierFinalApproval(ActionResponseDto.builder().responseCode("00").build());

			var recipients = ArgumentCaptor.forClass(String[].class);
			verify(notificationService).sendEmail(recipients.capture(), anyString(), anyString(), eq(true));
			assertThat(recipients.getValue()).containsExactly("cfo@anchor.co.zw", "payables@anchor.co.zw");
		}

		/**
		 * A TIERED anchor whose tiers do not cover the amount: the engine refuses to queue. The invoice
		 * must rest where credit can re-drive it — NOT in the bank's queue (APPROVED would let credit
		 * review an invoice the debtor never saw) and NOT in ERROR (the supplier's approvers already
		 * signed; a resubmission would throw that away).
		 */
		@Test
		void refusalByTheDebtorsRulesParksTheInvoiceForTheBankToResend() {

			var result = supplierFinalApproval(ActionResponseDto.builder()
					.responseCode("06").responseDescription("Approval tier could not be determined").build());

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("Approval tier could not be determined");
			verify(auditEventPublisher).publishFailure(
					eq(AuditAction.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION_REQUESTED), anyString(), any());
			// credit and the supplier's initiator are told; the debtor's confirmers are not (nothing queued)
			verify(userService, never()).getClientUsersByPermission(anyString(),
					eq(SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE));
			verify(userService, never()).getClientUsersByPermission(anyString(),
					eq(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
		}

		/** The pending-action cap THROWS rather than answering; it must be treated as the same refusal. */
		@Test
		void aThrowFromTheEngineIsTreatedAsARefusalNotALostApproval() {

			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenThrow(new RuntimeException("You have reached the limit for pending requests"));

			var result = supplierFinalApproval(null);

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			assertThat(result.getResponseCode()).isEqualTo("06");
			assertThat(result.getResponseDescription()).contains("limit for pending requests");
		}

		private QueuedAction debtorAction() {
			QueuedAction action = QueuedAction.builder()
					.resourceId("invoice-1").clientId(DEBTOR_ID).createdBy("supplier-initiator")
					.action(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION).status(ActionStatus.PENDING).build();
			action.setId("debtor-action-1");
			return action;
		}

		/** The debtor's yes is what puts the invoice in the bank's queue. */
		@Test
		void debtorConfirmationMovesTheInvoiceToTheBanksQueue() {

			// the signed-in user is at the DEBTOR
			MockSecurityContext.setUserWithIdAndPermissions("anchor-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE);
			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			when(actionService.get("debtor-action-1")).thenReturn(Optional.of(debtorAction()));
			when(repository.findFirstByIdAndDebtorParticipantId(eq("invoice-1"), anyString()))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			var result = service.processDebtorConfirmation(ActionApprovalRequest.builder()
					.actionId("debtor-action-1").reference("REF1").status(ApprovalStatus.APPROVED).build());

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.APPROVED);
			assertThat(result.getDebtorConfirmedBy()).hasSize(1);
			// now, and only now, the bank's timeline opens and its mailbox is told
			verify(backOfficeReviewService).openReview(any(), eq("invoice-1"), anyString(), anyString(), anyString());
			verify(systemSettingService).getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION);
			// audited centrally by the delegator under the DEBTOR action's own mapping
			var audit = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(audit.capture());
			assertThat(audit.getValue().getAction()).isEqualTo(AuditAction.INVOICE_DISCOUNTING_DEBTOR_CONFIRMED);
		}

		/** The bank's review email prints the due date the way every other email does, not as ISO. */
		@Test
		void theBanksReviewEmailFormatsTheDueDate() {

			MockSecurityContext.setUserWithIdAndPermissions("anchor-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE);
			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			invoice.setDueDate(LocalDate.of(2026, 11, 29));
			when(actionService.get("debtor-action-1")).thenReturn(Optional.of(debtorAction()));
			when(repository.findFirstByIdAndDebtorParticipantId(eq("invoice-1"), anyString()))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());
			when(systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION))
					.thenReturn(new NotificationRecipients(java.util.List.of("creditoperations@innbucks.co.zw"),
							java.util.List.of()));

			service.processDebtorConfirmation(ActionApprovalRequest.builder()
					.actionId("debtor-action-1").reference("REF1").status(ApprovalStatus.APPROVED).build());

			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(any(String[].class), any(String[].class),
					eq("Invoice Discounting Pending Review - REF1"), body.capture(), eq(true));
			assertThat(body.getValue()).contains("Due Date: 29 Nov 2026").doesNotContain("2026-11-29");
		}

		/** A decline closes the invoice, named as the DEBTOR's refusal so the supplier can tell it apart. */
		@Test
		void debtorDeclineClosesTheInvoiceNamingTheDebtor() {

			MockSecurityContext.setUserWithIdAndPermissions("anchor-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE);
			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			when(actionService.getActionByResource(eq("invoice-1"), anyString())).thenReturn(Optional.of(debtorAction()));
			when(repository.findFirstByIdAndDebtorParticipantId(eq("invoice-1"), anyString()))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(authorizationService.authorizeAction(any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("02").build());
			var initiator = new User();
			initiator.setEmail("maker@supplier.co.zw");
			when(userService.get("supplier-initiator")).thenReturn(Optional.of(initiator));

			var result = service.processDebtorConfirmation(ActionApprovalRequest.builder()
					.resourceId("invoice-1").message("Goods not received").status(ApprovalStatus.REJECTED).build());

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.REJECTED);
			assertThat(result.getRejectedByParty()).isEqualTo(InvoiceDecisionParty.DEBTOR);
			// the decider is PREPENDED — the supplier's copy swaps that first entry for the company
			assertThat(result.getRejectedBy().get(0)).doesNotStartWith("Debtor: ");
			assertThat(result.getRejectedReason()).isEqualTo("Goods not received");
			verify(notificationService).sendEmail(eq(new String[]{"maker@supplier.co.zw"}),
					org.mockito.ArgumentMatchers.contains("Declined"), anyString(), eq(true));
		}

		/** An invoice raised against somebody else is simply never found for this debtor. */
		@Test
		void debtorCannotDecideAnotherDebtorsInvoice() {

			MockSecurityContext.setUserWithIdAndPermissions("anchor-user",
					SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE);
			when(actionService.get("debtor-action-1")).thenReturn(Optional.of(debtorAction()));
			when(repository.findFirstByIdAndDebtorParticipantId(eq("invoice-1"), anyString()))
					.thenReturn(Optional.empty());

			var result = service.processDebtorConfirmation(ActionApprovalRequest.builder()
					.actionId("debtor-action-1").reference("REF1").status(ApprovalStatus.APPROVED).build());

			assertThat(result.getResponseCode()).isEqualTo("06");
			verify(authorizationService, never()).authorizeAction(any(), any());
		}

		/**
		 * The debtor's action is queued against the DEBTOR participant, so the supplier-scoped lookup
		 * cancel() already does can never find it. Left alone it would sit live in the anchor's queue for
		 * an invoice that no longer exists.
		 */
		@Test
		void cancellingWhileTheDebtorHasItAlsoCancelsTheDebtorsAction() {

			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			invoice.setInitiatedBy(TestFixtures.USER_ID);   // the signed-in default user is the initiator
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			var debtorAction = debtorAction();
			when(actionService.getActionByResource("invoice-1", TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.empty());
			when(actionService.getActionByResource("invoice-1", DEBTOR_ID)).thenReturn(Optional.of(debtorAction));

			var confirmer = new User();
			confirmer.setId("u-cfo");
			confirmer.setEmail("cfo@anchor.co.zw");
			when(userService.getClientUsersByPermission(DEBTOR_ID, SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION))
					.thenReturn(java.util.List.of(confirmer));

			var result = service.cancel("invoice-1");

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.CANCELLED);
			assertThat(debtorAction.getStatus()).isEqualTo(ActionStatus.CANCELLED);
			verify(actionService).put(debtorAction);

			// the anchor's confirmers were asked to act on it, so they are told it is gone
			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(eq(new String[]{"cfo@anchor.co.zw"}),
					eq("Invoice Withdrawn by Supplier Ltd | REF1"), body.capture(), eq(true));
			assertThat(body.getValue()).contains("Supplier Ltd has withdrawn the invoice below");
		}

		/** Before the debtor leg opens the anchor was never asked, so a withdrawal tells it nothing. */
		@Test
		void cancellingBeforeTheDebtorHasItTellsTheDebtorNothing() {

			var invoice = invoiceIn(InvoiceStatus.INITIATED);
			invoice.setInitiatedBy(TestFixtures.USER_ID);
			when(repository.findFirstByIdAndClientId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			when(repository.findById(anyString())).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));

			service.cancel("invoice-1");

			verify(userService, never()).getClientUsersByPermission(eq(DEBTOR_ID), any());
			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(),
					org.mockito.ArgumentMatchers.anyBoolean());
		}

		@Test
		void resendRefusesWhileTheDebtorsActionIsStillLive() {

			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			when(actionService.getActionByResource("invoice-1", DEBTOR_ID)).thenReturn(Optional.of(debtorAction()));

			assertThatThrownBy(() -> service.resendToDebtor("invoice-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already queued");
			verify(authorizationService, never()).initiateAction(any(QueuedAction.class), any(), any());
		}

		@Test
		void resendReDrivesARefusedConfirmation() {

			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			invoice.setResponseCode("06");
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(actionService.getActionByResource("invoice-1", DEBTOR_ID)).thenReturn(Optional.empty());
			when(authorizationService.initiateAction(any(QueuedAction.class), any(), any()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			var result = service.resendToDebtor("invoice-1");

			assertThat(result.getStatus()).isEqualTo(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			assertThat(result.getResponseCode()).isEqualTo("003");
			var queued = ArgumentCaptor.forClass(QueuedAction.class);
			verify(authorizationService).initiateAction(queued.capture(), any(), any());
			assertThat(queued.getValue().getClientId()).isEqualTo(DEBTOR_ID);
		}

		/** The attachment id alone must never widen the debtor's read past its own invoice's documents. */
		@Test
		void debtorDocumentDownloadIsScopedToTheInvoice() {

			var invoice = invoiceIn(InvoiceStatus.PENDING_DEBTOR_APPROVAL);
			when(repository.findVisibleByIdAndDebtorParticipantId("invoice-1", TestFixtures.PARTICIPANT_ID))
					.thenReturn(Optional.of(invoice));
			var other = new zw.co.innbucks.online.banking.domain.model.Attachment();
			other.setOwnerType(zw.co.innbucks.online.banking.domain.enums.OwnerType.INVOICE);
			other.setOwnerId("somebody-elses-invoice");
			when(attachmentService.getForDownload("att-1", Optional.empty())).thenReturn(other);

			assertThatThrownBy(() -> service.getDebtorInvoiceDocument("invoice-1", "att-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("do not have access");
		}
	}

	// ─── Review is a viewer's sign-off ───────────────────────────────────

	@Nested
	class ReviewAsViewer {

		/**
		 * D3 (2026-09-14): credit's first look is approve / hold / reject only. Approve-at-a-lower-amount
		 * is gone — the debtor confirmed the invoice as raised and the bank's charge is applied at payout —
		 * so the review sets no approvedAmount and the second leg checks the raised amount.
		 */
		@Test
		void reviewApprovesAsRaisedAndSetsNoAmount() {

			MockSecurityContext.setUserWithIdAndPermissions("reviewer-1", SystemPermission.INVOICE_DISCOUNTING_PROCESS);
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID).invoiceNumber("INV-1")
					.amount(new BigDecimal("1500.00")).currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.status(InvoiceStatus.APPROVED).reference("REF1")
					.approvedBy(new ArrayList<>()).rejectedBy(new ArrayList<>()).build();
			invoice.setId("invoice-1");
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));

			var reviewed = service.boReview("invoice-1");

			assertThat(reviewed.getStatus()).isEqualTo(InvoiceStatus.PENDING_BANK_APPROVAL);
			assertThat(reviewed.getApprovedAmount()).isNull();
			assertThat(reviewed.getBoReviewedBy()).isEqualTo("reviewer-1");
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.INVOICE_DISCOUNTING_BANK_REVIEWED),
					eq("Invoice"), eq("invoice-1"), any());
		}

		/**
		 * The review no longer sets an approved amount, so the old "Approved Amount" row printed "- - -"
		 * in every customer's approval email.
		 */
		@Test
		void bankApprovalEmailShowsOneAmountAndWhenThePayoutComes() {

			MockSecurityContext.setUserWithIdAndPermissions("approver-1", SystemPermission.INVOICE_DISCOUNTING_APPROVE);
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID).invoiceNumber("INV-1").debtorName("Anchor Ltd")
					.amount(new BigDecimal("1500.00")).currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.status(InvoiceStatus.PENDING_BANK_APPROVAL).reference("REF1").initiatedBy("supplier-initiator")
					.boReviewedBy("reviewer-1").boReviewedByName("Reviewer One")
					.approvedBy(new ArrayList<>()).rejectedBy(new ArrayList<>()).build();
			invoice.setId("invoice-1");
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			var maker = new User();
			maker.setEmail("maker@supplier.co.zw");
			when(userService.get("supplier-initiator")).thenReturn(Optional.of(maker));

			service.boApprove("invoice-1");

			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(eq(new String[]{"maker@supplier.co.zw"}),
					eq("Your Invoice Has Been Approved | REF1"), body.capture(), eq(true));
			assertThat(body.getValue())
					.contains("Amount: USD 1,500.00")
					.contains("between 08:00 and 17:00")
					.doesNotContain("Approved Amount")
					.doesNotContain("- - -");
		}

		@Test
		void reviewIsRefusedOutsideTheReviewQueue() {

			Invoice invoice = Invoice.builder().status(InvoiceStatus.PENDING_DEBTOR_APPROVAL).build();
			invoice.setId("invoice-1");
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));

			assertThatThrownBy(() -> service.boReview("invoice-1"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not eligible for review");
		}
	}

	// ─── Daily disbursement register ─────────────────────────────────────

	@Nested
	class DisbursementRegister {

		/** Q4's columns, one row per payout, the charge derived from BR's balance — and formula-safe. */
		@Test
		void csvCarriesTheRegisterColumns() {

			Invoice paid = Invoice.builder()
					.supplierName("=Supplier Ltd").invoiceNumber("INV-9")
					.amount(new BigDecimal("1500.00")).currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.status(InvoiceStatus.DISBURSED)
					// v3: the bank's own charge is the register's figure; the account balance is NOT the net
					.bankChargeAmount(new BigDecimal("59.25")).bankAvailableBalance(new BigDecimal("9999.99"))
					.disbursedAmount(new BigDecimal("1440.75"))
					.disbursedAt(java.time.LocalDateTime.of(2026, 9, 16, 10, 30))
					.approvedBy(new ArrayList<>()).rejectedBy(new ArrayList<>()).build();

			var csv = new String(service.disbursementRegisterCsv(java.util.List.of(paid)),
					java.nio.charset.StandardCharsets.UTF_8);

			assertThat(csv).startsWith("Date,Supplier,Invoice Number,Amount Applied,Charge Deducted,Amount Paid,Currency,Status");
			assertThat(csv).contains("16 Sep 2026 10:30");
			// a supplier name starting with "=" is escaped, never executed when the sheet opens
			assertThat(csv).contains("'=Supplier Ltd");
			assertThat(csv).contains("INV-9,1500.00,59.25,1440.75,USD,DISBURSED");
		}

		/** A v2 read-back (no charge column) still infers the charge as applied less balance. */
		@Test
		void aV2ReadBackInfersTheCharge() {

			Invoice paid = Invoice.builder()
					.supplierName("Supplier Ltd").invoiceNumber("INV-8")
					.amount(new BigDecimal("1500.00")).currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.status(InvoiceStatus.DISBURSED)
					.bankAvailableBalance(new BigDecimal("1440.75")).disbursedAmount(new BigDecimal("1440.75"))
					.disbursedAt(java.time.LocalDateTime.of(2026, 9, 16, 10, 30))
					.approvedBy(new ArrayList<>()).rejectedBy(new ArrayList<>()).build();

			var csv = new String(service.disbursementRegisterCsv(java.util.List.of(paid)),
					java.nio.charset.StandardCharsets.UTF_8);

			assertThat(csv).contains("INV-8,1500.00,59.25,1440.75,USD,DISBURSED");
		}

		/** An empty day still produces a well-formed file: the header alone. */
		@Test
		void emptyWindowYieldsTheHeaderOnly() {

			var csv = new String(service.disbursementRegisterCsv(java.util.List.of()),
					java.nio.charset.StandardCharsets.UTF_8).trim();

			assertThat(csv).isEqualTo("Date,Supplier,Invoice Number,Amount Applied,Charge Deducted,Amount Paid,Currency,Status");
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
					.loanAccount("010060137450001")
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
			facilities.of(supplier.getId()).setBankClientId("012216");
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
			brSupplier(); // the disbursement reads the supplier's facility, not the participant

			var response = new TransactionDto();
			response.setResponseCode("000");
			response.setUpstreamReference("778899:42");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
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
			brSupplier(); // the disbursement reads the supplier's facility, not the participant

			var response = new TransactionDto();
			response.setResponseCode("999");
			response.setResponseDescription("BR unreachable");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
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

		/**
		 * D4 (2026-09-16): what was transferred is the per-application balance BR returned after its
		 * charge, never the gross. The read-back (approved limit, balance) is kept for the details pages.
		 * A legacy lower approvedAmount on the row no longer decides the payout figure.
		 */
		@Test
		void disbursedAmountIsTheNetBankersRealmReturned() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant

			var response = new TransactionDto();
			response.setResponseCode("000");
			response.setUpstreamReference("778899:42");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder()
							.applicationId("2026000178")
							.loanAccountId("010050122160002")
							.sanctioned(true)
							.approvedLimit(new BigDecimal("80.00"))
							// v3 (BR sample 2026-09-17): the transfer is THIS application's net, never the
							// account balance (account-level) — so the balance here is deliberately not the net
							.chargeAmount(new BigDecimal("3.16"))
							.netDisbursementAmount(new BigDecimal("76.84"))
							.availableBalance(new BigDecimal("9999.99"))
							.build()));
			when(userService.get("user-1")).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.DISBURSED);
			assertThat(invoice.getDisbursedAmount()).isEqualByComparingTo("76.84");
			assertThat(invoice.getBankApprovedLimit()).isEqualByComparingTo("80.00");
			assertThat(invoice.getBankChargeAmount()).isEqualByComparingTo("3.16");
			assertThat(invoice.resolveBankCharge()).isEqualByComparingTo("3.16");
			assertThat(invoice.getBankAvailableBalance()).isEqualByComparingTo("9999.99");
			assertThat(invoice.getBankNetDisbursementAmount()).isEqualByComparingTo("76.84");
			assertThat(invoice.getDisbursementReference()).isEqualTo("778899:42");
			assertThat(invoice.getBankApplicationId()).isEqualTo("2026000178");
			assertThat(invoice.getLoanAccount()).isEqualTo("010050122160002");
			assertThat(invoice.getDisbursementStage())
					.isEqualTo(DisbursementStage.SANCTIONED);
			assertThat(invoice.getDisbursementAttempts()).isEqualTo(1);
		}

		/** The supplier's email shows the payout as the bank made it, the same three figures as the page. */
		@Test
		void theDisbursedEmailShowsSanctionedChargeAndTransferred() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier();

			var response = new TransactionDto();
			response.setResponseCode("000");
			response.setUpstreamReference("778899:42");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder()
							.applicationId("2026000178").loanAccountId("010050122160002").sanctioned(true)
							.approvedLimit(new BigDecimal("80.00"))
							.chargeAmount(new BigDecimal("3.16"))
							.netDisbursementAmount(new BigDecimal("76.84"))
							.build()));
			var maker = new User();
			maker.setEmail("maker@supplier.co.zw");
			when(userService.get("user-1")).thenReturn(Optional.of(maker));

			service.processPendingDisbursements();

			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(eq(new String[]{"maker@supplier.co.zw"}),
					eq("Your Invoice Has Been Disbursed | REF1"), body.capture(), eq(true));
			assertThat(body.getValue())
					.contains("Sanctioned: USD 80.00")
					.contains("Charge Deducted: USD 3.16")
					.contains("Transferred to Settlement Account: USD 76.84");
		}

		/** A v2 integration returns only the account balance: that is what it transferred, so that is recorded. */
		@Test
		void aV2ReadBackRecordsTheBalanceItTransferred() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			var response = new TransactionDto();
			response.setResponseCode("000");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class))).thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder().sanctioned(true)
							.approvedLimit(new BigDecimal("80.00")).availableBalance(new BigDecimal("76.84")).build()));
			when(userService.get("user-1")).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			assertThat(invoice.getDisbursedAmount()).isEqualByComparingTo("76.84");
			assertThat(invoice.getBankChargeAmount()).isNull();
			assertThat(invoice.resolveBankCharge()).isEqualByComparingTo("3.16");
		}

		/** An integration that returns no balance (the pre-v3 shape) still pays the gross, as before. */
		@Test
		void withoutABalanceTheGrossIsRecorded() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			var response = new TransactionDto();
			response.setResponseCode("000");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class))).thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());
			when(userService.get("user-1")).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.DISBURSED);
			assertThat(invoice.getDisbursedAmount()).isEqualByComparingTo("80.00");
		}

		/**
		 * An invoice raised before the facility account was captured carries none. It takes the
		 * supplier's CURRENT account, or parks: sending nothing let the integration fall back to the
		 * settlement account — an OD paying into itself, the self-transfer that has never paid anyone.
		 */
		@Test
		void missingFacilityAccountIsResolvedFromTheSupplierOrParked() {

			var invoice = boApprovedInvoice();
			invoice.setLoanAccount(null);   // raised before the account was captured
			stubQueue(invoice);
			var supplier = brSupplier();
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			service.processPendingDisbursements();

			// nothing captured anywhere: parked, BR never called
			assertThat(invoice.getResponseDescription()).contains("Facility account not set");
			verify(overdraftFacilityService, never()).disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class));

			// captured since: the current account is used and BR is called
			facilities.of(supplier.getId()).setBankFacilityAccount("010060137450001");
			var response = new TransactionDto();
			response.setResponseCode("000");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class))).thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());
			when(userService.get("user-1")).thenReturn(Optional.empty());
			invoice.setStatus(InvoiceStatus.BANK_APPROVED);
			invoice.setResponseDescription("");

			service.processPendingDisbursements();

			assertThat(invoice.getLoanAccount()).isEqualTo("010060137450001");
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.DISBURSED);
		}

		@Test
		void failureKeepsResumeStateForRetry() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			response.setResponseDescription("BR timeout at sanction");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder().applicationId("2026000178").sanctioned(false).build()));

			service.processPendingDisbursements();

			// stays SUBMITTED with resume ids so the next tick skips the application stage
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			assertThat(invoice.getBankApplicationId()).isEqualTo("2026000178");
			assertThat(invoice.getDisbursementStage())
					.isEqualTo(DisbursementStage.APPLIED);
			assertThat(invoice.getResponseDescription()).contains("BR timeout");
		}

		/**
		 * The D14 path (2026-09-22): a transfer that fails AFTER the sanction must keep the net the bank
		 * returned, because the retry resumes past the sanction and pays whatever net it is handed —
		 * v3 reports the account balance as 0.00, so a retry without the net was refused for ever.
		 */
		@Test
		void sanctionedFailureKeepsTheBankNetForTheRetry() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			response.setResponseDescription("Insufficient Funds");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.of(
					OverdraftFacilityDetailsDto.builder()
							.applicationId("2026000226").sanctioned(true)
							.approvedLimit(new BigDecimal("2000.00"))
							.chargeAmount(new BigDecimal("89.40"))
							.netDisbursementAmount(new BigDecimal("1910.60"))
							.availableBalance(BigDecimal.ZERO)
							.build()));

			service.processPendingDisbursements();

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			assertThat(invoice.getDisbursementStage())
					.isEqualTo(DisbursementStage.SANCTIONED);
			assertThat(invoice.getBankNetDisbursementAmount()).isEqualByComparingTo("1910.60");
			assertThat(invoice.getBankChargeAmount()).isEqualByComparingTo("89.40");
			assertThat(invoice.resolveBankNet()).isEqualByComparingTo("1910.60");
		}

		@Test
		void exhaustedAttemptsLandInError() {

			var invoice = boApprovedInvoice();
			invoice.setDisbursementAttempts(4); // claim makes this attempt 5 of 5
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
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
			facilities.of(supplier.getId()).setBankClientId(null);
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
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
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

		// ─── Terminal-failure notification ───────────────────────────────

		/** Captures the HTML body of the single email the credit team is sent. */
		private String capturedFailureEmail() {
			var body = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(any(String[].class), anyString(), body.capture(),
					org.mockito.ArgumentMatchers.anyBoolean());
			return body.getValue();
		}

		@Test
		void exhaustedAttemptsTellTheCreditTeam() {

			var invoice = boApprovedInvoice();
			invoice.setDisbursementAttempts(4); // claim makes this attempt 5 of 5
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);
			when(systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION))
					.thenReturn(new NotificationRecipients(java.util.List.of("credit@innbucks.co.zw"), java.util.List.of()));

			var response = new TransactionDto();
			response.setResponseCode("002");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			// No clickable link: back-office staff are trained never to follow one in an email that
			// asks them to sign in, so the notice names the screen and prints the address as text.
			assertThat(capturedFailureEmail())
					.doesNotContain("<a href")
					.contains("login to the back office portal")
					.contains("<p>https://banking.innbucks.co.zw</p>");
		}

		@Test
		void parkedInvoiceTellsTheCreditTeam() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION))
					.thenReturn(new NotificationRecipients(java.util.List.of("credit@innbucks.co.zw"), java.util.List.of()));
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenThrow(new RuntimeException("read timeout"));

			service.processPendingDisbursements();

			assertThat(capturedFailureEmail()).contains("verify at BankersRealm");
		}

		@Test
		void retryableAttemptSendsNoEmail() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			response.setResponseDescription("BR timeout at sanction");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			// The job will try again by itself. An inbox that fills with "attempt 2 of 5 failed" is
			// an inbox nobody reads on the day the terminal one arrives.
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			verify(notificationService, never()).sendEmail(any(String[].class), anyString(), anyString(),
					org.mockito.ArgumentMatchers.anyBoolean());
		}

		@Test
		void failureNotificationDoesNotBreakTheMoneyPath() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(systemSettingService.getRecipients(RecipientList.INVOICE_REVIEW_NOTIFICATION))
					.thenReturn(new NotificationRecipients(java.util.List.of("credit@innbucks.co.zw"), java.util.List.of()));
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenThrow(new RuntimeException("read timeout"));
			org.mockito.Mockito.doThrow(new RuntimeException("mail server down"))
					.when(notificationService).sendEmail(any(String[].class), anyString(), anyString(),
							org.mockito.ArgumentMatchers.anyBoolean());

			service.processPendingDisbursements();

			// A refusing mail server must not abort the cycle for every invoice queued behind this one.
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
		}

		@Test
		void parkedInvoiceIsFlaggedOutcomeUnknown() {

			var invoice = boApprovedInvoice();
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenThrow(new RuntimeException("read timeout"));

			service.processPendingDisbursements();

			// A real column, not a phrase in responseDescription: this flag is what stands between a
			// retry and paying the supplier twice, and a reworded message must never disarm it.
			assertThat(invoice.isDisbursementOutcomeUnknown()).isTrue();
		}

		@Test
		void definitiveFailureIsNotFlaggedOutcomeUnknown() {

			var invoice = boApprovedInvoice();
			invoice.setDisbursementAttempts(4);
			stubQueue(invoice);
			brSupplier(); // the disbursement reads the supplier's facility, not the participant
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			// BR answered and said no - it is the authority that nothing moved, so this retry needs
			// only a reason, not a trip to BankersRealm.
			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
			assertThat(invoice.isDisbursementOutcomeUnknown()).isFalse();
		}
	}

	// --- Back-office disbursement retry ---

	@Nested
	class DisbursementRetry {

		private Invoice failedInvoice() {
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(new BigDecimal("100.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.settlementAccount("010050122160001")
					.status(InvoiceStatus.ERROR)
					.reference("REF1")
					// a payout only ever failed on an invoice the bank had approved
					.boApprovedBy("credit-supervisor")
					.disbursementAttempts(5)
					.responseDescription("BankersRealm disbursement failed")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");
			return invoice;
		}

		private void stubPersistence(Invoice invoice) {
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			lenient().when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
		}

		@Test
		void requeuesAFailedInvoice() {

			var invoice = failedInvoice();
			stubPersistence(invoice);

			var retried = service.retryDisbursement("invoice-1", "BR confirmed the account is open now", false);

			assertThat(retried.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			// the attempt budget is restored, or a retry of an invoice already at the cap is spent
			// before it has been tried even once
			assertThat(retried.getDisbursementAttempts()).isZero();
		}

		@Test
		void retryLeavesANonBlankResponseDescription() {

			var invoice = failedInvoice();
			stubPersistence(invoice);

			var retried = service.retryDisbursement("invoice-1", "supplier BR client id now set", false);

			// SUBMITTED + blank responseDescription is the fingerprint processDisbursement reads as
			// an attempt that died mid-call - a retry that clears it is instantly re-parked, and the
			// feature looks broken for a reason nobody can see.
			assertThat(retried.getResponseDescription()).isNotBlank();
			assertThat(retried.getResponseDescription()).contains("Retry requested by");
			assertThat(retried.getResponseDescription()).contains("supplier BR client id now set");
		}

		@Test
		void outcomeUnknownIsRefusedWithoutBankVerification() {

			var invoice = failedInvoice();
			invoice.setDisbursementOutcomeUnknown(true);
			stubPersistence(invoice);

			assertThatThrownBy(() -> service.retryDisbursement("invoice-1", "looks stuck", false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Verify at Bankers Realm");

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED), anyString(), any());
		}

		@Test
		void outcomeUnknownIsAllowedOnceVerifiedAtBank() {

			var invoice = failedInvoice();
			invoice.setDisbursementOutcomeUnknown(true);
			stubPersistence(invoice);

			var retried = service.retryDisbursement("invoice-1", "checked BR - no transfer posted", true);

			assertThat(retried.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
			// cleared, or the next failure inherits an attestation nobody gave for it
			assertThat(retried.isDisbursementOutcomeUnknown()).isFalse();
		}

		/**
		 * initiate() parks a submission the client's approval engine refused in ERROR as well — the
		 * same status a failed payout wears, but nobody has approved it. Re-driving that would pay
		 * out an invoice no client approver and no credit officer ever agreed to.
		 */
		@Test
		void anInvoiceThatWasNeverApprovedCannotBeRetried() {

			var invoice = failedInvoice();
			invoice.setBoApprovedBy(null);
			invoice.setDisbursementAttempts(0);
			invoice.setResponseDescription("Approval tier could not be determined");
			stubPersistence(invoice);

			assertThatThrownBy(() -> service.retryDisbursement("invoice-1", "looks stuck", false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("before it was approved");

			assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ERROR);
			verify(repository, never()).saveAndFlush(any(Invoice.class));
			verify(auditEventPublisher).publishDenied(
					eq(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED), anyString(), any());
		}

		@Test
		void onlyFailedInvoicesCanBeRetried() {

			var invoice = failedInvoice();
			invoice.setStatus(InvoiceStatus.DISBURSED);
			stubPersistence(invoice);

			assertThatThrownBy(() -> service.retryDisbursement("invoice-1", "just in case", false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Only failed invoices");
		}

		@Test
		void reasonIsMandatory() {

			var invoice = failedInvoice();
			stubPersistence(invoice);

			assertThatThrownBy(() -> service.retryDisbursement("invoice-1", "   ", false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("reason is required");
		}

		@Test
		void reasonIsLengthCapped() {

			var invoice = failedInvoice();
			stubPersistence(invoice);

			assertThatThrownBy(() -> service.retryDisbursement("invoice-1", "x".repeat(501), false))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("500 characters");
		}

		@Test
		void retryIsRecordedInTheAuditTrail() {

			var invoice = failedInvoice();
			stubPersistence(invoice);

			service.retryDisbursement("invoice-1", "BR outage resolved", false);

			@SuppressWarnings("unchecked")
			ArgumentCaptor<java.util.Map<String, Object>> details =
					ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(
					eq(AuditAction.INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED),
					eq("Invoice"), eq("invoice-1"), details.capture());

			// who re-drove this payment, why, and had they checked the bank - the whole question
			// this record exists to answer
			assertThat(details.getValue()).containsEntry("reason", "BR outage resolved");
			assertThat(details.getValue()).containsEntry("attemptsBefore", 5);
			assertThat(details.getValue()).containsEntry("verifiedAtBank", false);
		}

		@Test
		void unknownInvoiceIsRejected() {

			when(repository.findById("nope")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.retryDisbursement("nope", "retry", false))
					.isInstanceOf(ResourceNotFoundException.class);
		}
	}

	// --- Back-office CSV export ---

	@Nested
	class CsvExport {

		private final LocalDate FROM = LocalDate.of(2026, 8, 1);
		private final LocalDate TO   = LocalDate.of(2026, 8, 20);

		private Invoice invoice(String number, String supplier) {
			Invoice invoice = Invoice.builder()
					.invoiceNumber(number)
					.supplierName(supplier)
					.debtorName("Debtor Ltd")
					.amount(new BigDecimal("100.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.status(InvoiceStatus.DISBURSED)
					.dueDate(LocalDate.of(2026, 9, 1))
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-" + number);
			return invoice;
		}

		private String export(java.util.List<Invoice> rows) {
			when(repository.searchBackOffice(any(), any(), any(), any(), any()))
					.thenReturn(new org.springframework.data.domain.PageImpl<>(rows));
			return new String(service.exportCsv(null, null, FROM, TO), java.nio.charset.StandardCharsets.UTF_8);
		}

		@Test
		void writesTheHeaderAndOneRowPerInvoice() {

			var csv = export(java.util.List.of(invoice("INV-1", "Acme Ltd"), invoice("INV-2", "Beta Ltd")));

			assertThat(csv).contains("invoice_number");
			assertThat(csv).contains("INV-1").contains("INV-2").contains("Acme Ltd");
		}

		@Test
		void neutralisesSpreadsheetFormulas() {

			// A supplier name is client-entered free text; opened in Excel a leading = executes.
			var csv = export(java.util.List.of(invoice("INV-1", "=cmd|'/c calc'!A1")));

			assertThat(csv).doesNotContain(",=cmd").contains("'=cmd");
		}

		@Test
		void windowAndFiltersReachTheQuery() {

			when(repository.searchBackOffice(any(), any(), any(), any(), any()))
					.thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of()));

			service.exportCsv(InvoiceStatus.ERROR, "acme", FROM, TO);

			var status = ArgumentCaptor.forClass(InvoiceStatus.class);
			var search = ArgumentCaptor.forClass(String.class);
			var from = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			var to = ArgumentCaptor.forClass(java.time.LocalDateTime.class);
			verify(repository).searchBackOffice(status.capture(), search.capture(),
					from.capture(), to.capture(), any());

			assertThat(status.getValue()).isEqualTo(InvoiceStatus.ERROR);
			assertThat(search.getValue()).isEqualTo("acme");
			assertThat(from.getValue()).isEqualTo(FROM.atStartOfDay());
			// Half-open upper bound, or an invoice created at 14:30 on the last day of the window
			// silently falls out of its own export.
			assertThat(to.getValue()).isEqualTo(TO.plusDays(1).atStartOfDay());
		}

		@Test
		void exportIsRecordedInTheAuditTrail() {

			export(java.util.List.of(invoice("INV-1", "Acme Ltd")));

			@SuppressWarnings("unchecked")
			ArgumentCaptor<java.util.Map<String, Object>> details =
					ArgumentCaptor.forClass(java.util.Map.class);
			verify(auditEventPublisher).publishSuccess(eq(AuditAction.INVOICE_DISCOUNTING_EXPORTED),
					eq("Invoice"), eq(null), details.capture());

			// A copy of client names and settlement accounts now exists outside the system; the
			// record has to say who asked for what, and how much of it left.
			assertThat(details.getValue()).containsEntry("from", FROM);
			assertThat(details.getValue()).containsEntry("to", TO);
			assertThat(details.getValue()).containsEntry("rows", 1);
		}
	}

	// --- Review timeline ---

	@Nested
	class ReviewTimeline {

		private Invoice failedInvoice() {
			Invoice invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(new BigDecimal("100.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.settlementAccount("010050122160001")
					.loanAccount("010060137450001")
					.status(InvoiceStatus.ERROR)
					.reference("REF1")
					// a payout only ever failed on an invoice the bank had approved
					.boApprovedBy("credit-supervisor")
					.disbursementAttempts(5)
					.responseDescription("BankersRealm disbursement failed")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");
			return invoice;
		}

		@Test
		void retryAppendsARetryRequestedEvent() {

			var invoice = failedInvoice();
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			lenient().when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));

			service.retryDisbursement("invoice-1", "BR outage resolved", false);

			verify(backOfficeReviewService).recordEvent(
					eq(zw.co.innbucks.online.banking.domain.enums.ReviewResourceType.INVOICE_DISCOUNTING),
					eq("invoice-1"),
					eq(zw.co.innbucks.online.banking.domain.enums.ReviewEventType.RETRY_REQUESTED),
					eq("BR outage resolved"),
					eq(zw.co.innbucks.online.banking.domain.enums.ReviewVisibility.INTERNAL));
		}

		@Test
		void everyFailedAttemptIsOnTheTimeline() {

			var invoice = Invoice.builder()
					.clientId(TestFixtures.PARTICIPANT_ID)
					.invoiceNumber("INV-1")
					.amount(new BigDecimal("100.00"))
					.currency(zw.co.innbucks.core.dto.enums.Currency.USD)
					.settlementAccount("010050122160001")
					.loanAccount("010060137450001")
					.status(InvoiceStatus.BANK_APPROVED)
					.reference("REF1")
					.approvedBy(new ArrayList<>())
					.rejectedBy(new ArrayList<>())
					.build();
			invoice.setId("invoice-1");

			when(repository.findAllByStatusInOrderByCreatedAsc(any())).thenReturn(java.util.List.of(invoice));
			when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			when(repository.claimForDisbursement(eq("invoice-1"), eq(InvoiceStatus.SUBMITTED), any()))
					.thenAnswer(i -> {
						invoice.setStatus(InvoiceStatus.SUBMITTED);
						invoice.setDisbursementAttempts(invoice.getDisbursementAttempts() + 1);
						invoice.setResponseDescription(null);
						return 1;
					});
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));

			var supplier = new Participant();
			supplier.setId(TestFixtures.PARTICIPANT_ID);
			facilities.of(supplier.getId()).setBankClientId("012216");
			when(serviceConfig.getInvoiceDisbursementMaxAttempts()).thenReturn(5);

			var response = new TransactionDto();
			response.setResponseCode("002");
			response.setResponseDescription("BR timeout at sanction");
			when(overdraftFacilityService.disburse(any(Invoice.class), any(InvoiceDiscountingFacility.class)))
					.thenReturn(response);
			when(overdraftFacilityService.readDetails(response)).thenReturn(Optional.empty());

			service.processPendingDisbursements();

			// "the bank tried three times" cannot be reconstructed from a single terminal row
			var message = ArgumentCaptor.forClass(String.class);
			verify(backOfficeReviewService).recordEvent(any(), eq("invoice-1"),
					eq(zw.co.innbucks.online.banking.domain.enums.ReviewEventType.DISBURSEMENT_FAILED),
					message.capture(), any());
			assertThat(message.getValue()).isEqualTo("Attempt 1 of 5: BR timeout at sanction");
		}

		@Test
		void aFailingTimelineWriteDoesNotBreakTheMoneyPath() {

			var invoice = failedInvoice();
			when(repository.findById("invoice-1")).thenReturn(Optional.of(invoice));
			lenient().when(repository.saveAndFlush(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
			org.mockito.Mockito.doThrow(new RuntimeException("review row is gone"))
					.when(backOfficeReviewService).recordEvent(any(), anyString(), any(), any(), any());

			var retried = service.retryDisbursement("invoice-1", "BR outage resolved", false);

			// The retry itself must still stand — a timeline is a record of the work, never a
			// precondition for it.
			assertThat(retried.getStatus()).isEqualTo(InvoiceStatus.SUBMITTED);
		}
	}

	/**
	 * The bank sees an invoice only once the supplier's own approval chain has finished. An invoice still
	 * with the supplier's approvers is not found by id either — the list rule and the page rule agree.
	 */
	@Nested
	class BankVisibility {

		private Invoice withStatus(InvoiceStatus status) {
			return Invoice.builder().id("invoice-1").clientId(TestFixtures.PARTICIPANT_ID).status(status).build();
		}

		@Test
		void anInvoiceStillWithTheSuppliersApproversIsNotFound() {
			for (var status : List.of(InvoiceStatus.INITIATED, InvoiceStatus.PARTIALLY_APPROVED)) {
				when(repository.findById("invoice-1")).thenReturn(Optional.of(withStatus(status)));
				assertThat(service.getForBackOffice("invoice-1")).as(status.name()).isEmpty();
			}
		}

		@Test
		void everythingFromTheDebtorLegOnwardsIsVisible() {
			for (var status : List.of(InvoiceStatus.PENDING_DEBTOR_APPROVAL, InvoiceStatus.APPROVED,
					InvoiceStatus.ON_HOLD, InvoiceStatus.PENDING_BANK_APPROVAL, InvoiceStatus.BANK_APPROVED,
					InvoiceStatus.SUBMITTED, InvoiceStatus.DISBURSED, InvoiceStatus.ERROR)) {
				when(repository.findById("invoice-1")).thenReturn(Optional.of(withStatus(status)));
				assertThat(service.getForBackOffice("invoice-1")).as(status.name()).isPresent();
			}
		}

		/** A withdrawal or refusal from before the leg opened never left the supplier; one after it did. */
		@Test
		void aCancellationOrRejectionIsVisibleOnlyOnceTheSupplierHadApproved() {
			var early = withStatus(InvoiceStatus.CANCELLED);
			assertThat(InvoiceDiscountingServiceImpl.hasLeftSupplier(early)).isFalse();

			var late = withStatus(InvoiceStatus.CANCELLED);
			late.setSupplierApprovedAt(java.time.LocalDateTime.now());
			assertThat(InvoiceDiscountingServiceImpl.hasLeftSupplier(late)).isTrue();

			var refusedBySupplier = withStatus(InvoiceStatus.REJECTED);
			assertThat(InvoiceDiscountingServiceImpl.hasLeftSupplier(refusedBySupplier)).isFalse();

			// a bank rejection from before the marker existed is told apart by who rejected it
			var refusedByBank = withStatus(InvoiceStatus.REJECTED);
			refusedByBank.setBoRejectedBy("officer-1");
			assertThat(InvoiceDiscountingServiceImpl.hasLeftSupplier(refusedByBank)).isTrue();
		}
	}
}
