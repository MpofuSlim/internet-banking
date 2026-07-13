package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ChargeType;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.PaymentType;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.TelegraphicTransferRequestRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackOfficeTelegraphicTransferServiceImplTest {

	@Mock private BackOfficeReviewService reviewService;
	@Mock private TransactionService transactionService;
	@Mock private TransactionRepository transactionRepository;
	@Mock private TelegraphicTransferRequestRepository telegraphicTransferRequestRepository;
	@Mock private NotificationService notificationService;
	@Mock private UserService userService;
	@Mock private AttachmentService attachmentService;
	@Mock private ServiceConfig serviceConfig;

	private BackOfficeTelegraphicTransferServiceImpl service;

	private BackOfficeReview review;
	private Transaction transaction;

	@BeforeEach
	void setUp() {
		service = new BackOfficeTelegraphicTransferServiceImpl(reviewService, transactionService, transactionRepository,
				telegraphicTransferRequestRepository, notificationService, userService, attachmentService, serviceConfig);
		MockSecurityContext.setDefaultUser();

		review = BackOfficeReview.builder()
				.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
				.resourceId("tx-1")
				.participantId("participant-1")
				.participantName("Acme Ltd")
				.reference("TT-0001")
				.status(BackOfficeReviewStatus.PENDING_PROCESSING)
				.build();
		review.setId("review-1");

		transaction = Transaction.builder()
				.extendedType(ExtendedType.TELEGRAPHIC)
				.status(TranStatus.AUTH_APPROVED)
				.amount(new BigDecimal("1500"))
				.reference("TT-0001")
				.initiatedBy("user-1")
				.initiatorName("John Smith")
				.beneficiaryName("Global Supplier Ltd")
				.beneficiaryBankName("Barclays Bank")
				.beneficiaryBankSwiftCode("BARCGB22")
				.sourceAccount("0011223344")
				.telegraphicTransferRequest(TelegraphicTransferRequest.builder()
						.destinationCurrency("USD")
						.purposeOfPayment("Machinery import")
						.chargeType(ChargeType.OUR)
						.paymentType(PaymentType.FULL)
						.build())
				.build();
		transaction.setId("tx-1");

		lenient().when(reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, "tx-1"))
				.thenReturn(Optional.of(review));
		lenient().when(transactionService.get("tx-1")).thenReturn(Optional.of(transaction));
		// The TT form data attach is a pass-through in these tests — the fixture already carries it.
		lenient().when(transactionService.withTelegraphicTransferDetails(any(Transaction.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
		lenient().when(serviceConfig.isTelegraphicTransferNotificationsEnabled()).thenReturn(true);
		lenient().when(userService.get("user-1")).thenReturn(Optional.of(
				User.builder().email("initiator@acme.co.zw").build()));
	}

	@Nested
	class Approve {

		@Test
		void syncsTransactionToCompletedAndEmailsTheClient() {
			service.approve("tx-1", "all checks passed");

			verify(reviewService).approve("review-1", "all checks passed");
			assertThat(transaction.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(transaction.getProcessed()).isNotNull();
			// "000" is core-banking success; the client badge depends on COMPLETED + non-000
			assertThat(transaction.getResponseCode()).isNotEqualTo("000");
			verify(transactionService).put(transaction);
			verify(notificationService).sendEmail(
					eq(new String[]{"initiator@acme.co.zw"}), anyString(), anyString(), eq(true));
		}

		@Test
		void skipsEmailWhenNotificationsDisabled() {
			when(serviceConfig.isTelegraphicTransferNotificationsEnabled()).thenReturn(false);

			service.approve("tx-1", null);

			verify(transactionService).put(transaction);
			verifyNoInteractions(notificationService);
		}
	}

	@Nested
	class Reject {

		@Test
		void syncsTransactionToRejectedWithReasonAndEmailsTheClient() {
			service.reject("tx-1", "documents do not match");

			verify(reviewService).reject("review-1", "documents do not match");
			assertThat(transaction.getStatus()).isEqualTo(TranStatus.REJECTED);
			assertThat(transaction.getRejectedReason()).isEqualTo("documents do not match");
			assertThat(transaction.getRejectedBy()).isNotEmpty();
			verify(transactionService).put(transaction);
			verify(notificationService).sendEmail(
					eq(new String[]{"initiator@acme.co.zw"}), anyString(), anyString(), eq(true));
		}
	}

	@Test
	void processAdvancesTheReviewWithoutTouchingTheTransaction() {
		service.process("tx-1", "checked the documents");

		verify(reviewService).process("review-1", "checked the documents");
		assertThat(transaction.getStatus()).isEqualTo(TranStatus.AUTH_APPROVED);
		verifyNoInteractions(notificationService);
	}

	@Test
	void requestInfoParksTheReviewAndEmailsTheClient() {
		service.requestInfo("tx-1", "please send the bill of entry");

		verify(reviewService).requestClientAction("review-1", "please send the bill of entry");
		assertThat(transaction.getStatus()).isEqualTo(TranStatus.AUTH_APPROVED);
		verify(notificationService).sendEmail(
				eq(new String[]{"initiator@acme.co.zw"}), anyString(), anyString(), eq(true));
	}

	@Test
	void resumeRecordsAnOfflineClientResponseAsBackOffice() {
		service.resume("tx-1", "client emailed the documents");

		verify(reviewService).resume("review-1", "client emailed the documents", ReviewActorType.BACK_OFFICE);
		verifyNoInteractions(notificationService);
	}

	@Test
	void respondToInfoBindsDocumentsAndResumesAsClient() {
		service.respondToInfo("tx-1", "here are the documents", java.util.List.of("sess-a", "sess-b"));

		verify(attachmentService).completeSession("sess-a", OwnerType.TRANSACTION, "tx-1");
		verify(attachmentService).completeSession("sess-b", OwnerType.TRANSACTION, "tx-1");
		verify(reviewService).resume("review-1", "here are the documents", ReviewActorType.CLIENT);
	}

	@Test
	void addNoteDelegatesToTheSubsystem() {
		service.addNote("tx-1", "called the client", ReviewVisibility.INTERNAL);

		verify(reviewService).addNote("review-1", "called the client", ReviewVisibility.INTERNAL);
	}

	@Test
	void unknownTransactionIsNotFound() {
		when(reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, "missing"))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.process("missing", "x"))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void csvReportJoinsReviewsToTheirTransactions() throws Exception {
		review.setStatus(BackOfficeReviewStatus.APPROVED);
		when(reviewService.findReviews(eq(ReviewResourceType.TELEGRAPHIC_TRANSFER), any(), any(), any(),
				any(), any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(review)));
		when(transactionRepository.findAllById(List.of("tx-1"))).thenReturn(List.of(transaction));

		var stream = service.generateTelegraphicTransferCsvReport(
				LocalDateTime.now().minusDays(7), LocalDateTime.now());

		var out = new ByteArrayOutputStream();
		stream.transferTo(out);
		var csv = out.toString(StandardCharsets.UTF_8);
		// RTGS-style headers (lowercase_snake) + the joined data
		assertThat(csv).contains("system_reference", "client_name", "beneficiary_account",
				"TT-0001", "Acme Ltd", "Barclays Bank", "BARCGB22", "APPROVED");
	}

	@Test
	void csvReportNeutralisesFormulaInjectionInClientFreeText() throws Exception {
		// Client-controlled free text that Excel/Sheets would execute on open. Each must be rendered
		// inert (leading single-quote) so the International Banking team can't be attacked via the export.
		review.setStatus(BackOfficeReviewStatus.APPROVED);
		review.setParticipantName("-2+3+cmd|'/c calc'!A1");
		transaction.setBeneficiaryName("=HYPERLINK(\"http://evil\",\"click\")");
		transaction.setNarration("+1+1");
		transaction.getTelegraphicTransferRequest().setPurposeOfPayment("@SUM(A1:A9)");
		when(reviewService.findReviews(eq(ReviewResourceType.TELEGRAPHIC_TRANSFER), any(), any(), any(),
				any(), any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(review)));
		when(transactionRepository.findAllById(List.of("tx-1"))).thenReturn(List.of(transaction));

		var stream = service.generateTelegraphicTransferCsvReport(
				LocalDateTime.now().minusDays(7), LocalDateTime.now());

		var out = new ByteArrayOutputStream();
		stream.transferTo(out);
		var csv = out.toString(StandardCharsets.UTF_8);
		assertThat(csv).contains("'=HYPERLINK", "'@SUM", "'+1+1", "'-2+3");
		// genuine numeric amount is data, not a formula — must stay untouched
		assertThat(csv).contains("1500").doesNotContain("'1500");
	}
}
