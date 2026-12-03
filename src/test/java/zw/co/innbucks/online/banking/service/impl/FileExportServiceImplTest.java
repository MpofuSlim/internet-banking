package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import com.itextpdf.text.Document;
import com.itextpdf.text.Paragraph;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ReportType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.CacheService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;
import zw.co.innbucks.online.banking.util.FileUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Statement downloads are fetched from the Hazelcast cache by reference ALONE — these
 * tests lock in the owner check that stops one client downloading another client's
 * statement by replaying a leaked or guessed reference.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class FileExportServiceImplTest {

	@Mock private CacheService cacheService;
	@Mock private BatchService batchService;
	@Mock private TransactionService transactionService;
	@Mock private ParticipantService participantService;
	@Mock private ServiceRequestService serviceRequestService;
	@Mock private ServiceRequestBatchService serviceRequestBatchService;
	@Mock private ApprovalTierService approvalTierService;

	private FileExportServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new FileExportServiceImpl(cacheService, batchService, transactionService,
				participantService, serviceRequestService, serviceRequestBatchService, approvalTierService);
	}

	@Nested
	@DisplayName("generateAccountStatement() ownership")
	class StatementOwnership {

		private StatementDto statement(String ownerParticipantId) {
			var accountDetails = new AccountDetailsDto();
			accountDetails.setAccountNumber("1000000001");
			accountDetails.setMobileNumber("");
			accountDetails.setFirstName("John");
			accountDetails.setLastName("Smith");
			accountDetails.setCurrency(Currency.ZWG);

			Map<String, Object> additionalData = new HashMap<>();
			if (ownerParticipantId != null) {
				additionalData.put(CacheService.STATEMENT_OWNER_TAG, ownerParticipantId);
			}

			return StatementDto.builder()
					.reference("ref-1")
					.startDate(LocalDateTime.now().minusDays(7))
					.endDate(LocalDateTime.now())
					.generatedDate(LocalDateTime.now())
					.transactions(new ArrayList<>())
					.additionalData(additionalData)
					.accountDetails(accountDetails)
					.build();
		}

		@Test
		void ownerCanDownloadTheirStatement() {
			when(cacheService.getFullStatement("ref-1"))
					.thenReturn(Optional.of(statement(TestFixtures.PARTICIPANT_ID)));

			var stream = service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV);

			assertThat(stream).isNotNull();
		}

		@Test
		void anotherParticipantsStatementIsRejected() {
			when(cacheService.getFullStatement("ref-1"))
					.thenReturn(Optional.of(statement("someone-else")));

			assertThatThrownBy(() -> service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV))
					.isInstanceOf(ResponseStatusException.class)
					.hasMessageContaining("Failed to locate requested statement");
		}

		// Statements cached before the owner tag existed carry no owner — reject them too
		// (secure default; regenerating the statement re-caches it with the tag).
		@Test
		void untaggedStatementIsRejected() {
			when(cacheService.getFullStatement("ref-1"))
					.thenReturn(Optional.of(statement(null)));

			assertThatThrownBy(() -> service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV))
					.isInstanceOf(ResponseStatusException.class);
		}

		@Test
		void missingStatementIsRejected() {
			when(cacheService.getFullStatement("ref-1")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV))
					.isInstanceOf(ResponseStatusException.class);
		}
	}

	/**
	 * The pre-approval "Download Entries" CSV (internal batches only) must surface the verification
	 * outcome — the resolved beneficiary name plus a status that distinguishes verified entries from
	 * those whose account lookup failed — while carrying NO post-processing columns, since nothing
	 * has been processed yet at the approval stage.
	 */
	@Nested
	@DisplayName("generateBatchEntriesReport()")
	class BatchEntriesReport {

		@Test
		void showsResolvedNameAndDistinguishesVerifiedFromFailedEntries() {
			var batch = TestFixtures.batch();

			// verified: account looked up, name resolved, advanced to INITIATED (joins the approval)
			var verified = TestFixtures.transferTransaction();
			verified.setStatus(TranStatus.INITIATED);

			// failed verification: parked at COMPLETED, name never resolved, stamped with the reason
			var failed = TestFixtures.transferTransaction();
			failed.setStatus(TranStatus.COMPLETED);
			failed.setBeneficiaryAccount("9999999999");
			failed.setBeneficiaryName(null);
			failed.setResponseDescription("Beneficiary account: Account not found");

			when(batchService.getClientBatch(batch.getClientId(), batch.getId()))
					.thenReturn(Optional.of(batch));
			when(transactionService.getClientBatchTransactions(batch.getClientId(), batch.getId()))
					.thenReturn(List.of(verified, failed));

			var stream = service.generateBatchEntriesReport(batch.getClientId(), batch.getId());
			var csv = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

			// resolved name column present and populated for the verified entry
			assertThat(csv).contains("beneficiary_account", "beneficiary_name", "narration", "amount",
					"verification_status");
			assertThat(csv).contains("2000000002", "Jane Doe", "Verified");
			// the failed entry is shown, not hidden, and clearly flagged with the redundant
			// "Beneficiary account:" prefix stripped from the reason
			assertThat(csv).contains("9999999999", "Not verified - account not found");
			// post-processing columns deliberately absent at the approval stage
			assertThat(csv).doesNotContain("processed_on", "response_description");
		}

		// Live QA surfaced an entry that verified (resolved its name, advanced to INITIATED) yet still
		// carried a stale downstream error description. Status — not the description — decides the label.
		@Test
		void initiatedEntryReadsVerifiedEvenWhenCarryingAStaleDescription() {
			var batch = TestFixtures.batch();
			var entry = TestFixtures.transferTransaction();
			entry.setStatus(TranStatus.INITIATED);
			entry.setResponseDescription("An error occurred while verifying account details");

			when(batchService.getClientBatch(batch.getClientId(), batch.getId()))
					.thenReturn(Optional.of(batch));
			when(transactionService.getClientBatchTransactions(batch.getClientId(), batch.getId()))
					.thenReturn(List.of(entry));

			var stream = service.generateBatchEntriesReport(batch.getClientId(), batch.getId());
			var csv = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

			assertThat(csv).contains("Verified");
			assertThat(csv).doesNotContain("Not verified");
		}

		@Test
		void missingBatchIsRejected() {
			when(batchService.getClientBatch("client-1", "batch-1")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.generateBatchEntriesReport("client-1", "batch-1"))
					.isInstanceOf(ResponseStatusException.class)
					.hasMessageContaining("Failed to locate requested batch");
		}

		// Client free-text (here the narration) reaches a CSV the back office opens in Excel. A cell
		// beginning with =,+,-,@ is run as a formula on open (CSV/spreadsheet formula injection), so the
		// export must neutralise it by prefixing a single quote — without mangling legitimate values.
		@Test
		void neutralisesFormulaInjectionInFreeTextCells() {
			var batch = TestFixtures.batch();
			var entry = TestFixtures.transferTransaction();
			entry.setStatus(TranStatus.INITIATED);
			entry.setNarration("=2+5+cmd|' /C calc'!A0");   // classic formula-injection payload

			when(batchService.getClientBatch(batch.getClientId(), batch.getId()))
					.thenReturn(Optional.of(batch));
			when(transactionService.getClientBatchTransactions(batch.getClientId(), batch.getId()))
					.thenReturn(List.of(entry));

			var stream = service.generateBatchEntriesReport(batch.getClientId(), batch.getId());
			var csv = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

			// the payload is rendered as inert text (leading apostrophe), never as a live formula cell
			assertThat(csv).contains("'=2+5+cmd");
			assertThat(csv).doesNotContain(",=2+5+cmd");
		}
	}

	/**
	 * The consolidated approval PDF is the proof the Cash Management team acts from — it must list ONLY
	 * the instructions that were actually approved (COMPLETED). Any instruction rejected during review is
	 * not being processed and must be left out, so the count/total never overstate what is being paid.
	 */
	@Nested
	@DisplayName("generateServiceRequestBatchConfirmation() — rejected instructions left out")
	class BatchConfirmationPdf {

		private ServiceRequest instruction(TranStatus status, String reference, BigDecimal amount) {
			ServiceRequest sr = ServiceRequest.builder()
					.status(status).reference(reference).amount(amount).build();
			sr.setId(reference);
			return sr;
		}

		@Test
		void confirmationListsOnlyCompletedInstructions() {
			ServiceRequestBatch batch = ServiceRequestBatch.builder()
					.clientId("client-1").reference("Magya 25-Jun").currency(Currency.USD)
					.sourceAccount("2637000001").initiatorName("John Smith")
					.approvedBy(new ArrayList<>()).build();
			batch.setId("batch-1");

			var completed = instruction(TranStatus.COMPLETED, "INSTR-OK", new BigDecimal("500.00"));
			var rejected = instruction(TranStatus.REJECTED, "INSTR-REJECTED", new BigDecimal("250.00"));

			when(serviceRequestBatchService.getClientBatch("client-1", "batch-1"))
					.thenReturn(Optional.of(batch));
			when(serviceRequestBatchService.listBatchInstructions("batch-1"))
					.thenReturn(List.of(completed, rejected));
			when(participantService.get("client-1"))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));

			try (MockedStatic<FileUtils> mocked = mockStatic(FileUtils.class)) {
				mocked.when(() -> FileUtils.getFile(anyString())).thenReturn(new byte[0]);
				@SuppressWarnings("unchecked")
				ArgumentCaptor<List<ServiceRequest>> captor = ArgumentCaptor.forClass(List.class);
				// keep the document non-empty so iText can close it; capture the filtered instruction list
				mocked.when(() -> FileUtils.addServiceRequestBatchDetails(any(Document.class), any(), any(),
						captor.capture()))
						.thenAnswer(inv -> {
							inv.getArgument(0, Document.class).add(new Paragraph("content"));
							return null;
						});

				service.generateServiceRequestBatchConfirmation("client-1", "batch-1");

				// the rejected instruction is filtered out — only the COMPLETED one reaches the PDF
				assertThat(captor.getValue()).containsExactly(completed);
			}
		}
	}

	@Nested
	@DisplayName("generateTransactionConfirmation() ownership")
	class ReceiptOwnership {

		// The receipt is looked up by id AND the signed-in profile: another client's transaction is simply not
		// found, with the same answer as an id that does not exist.
		@Test
		void anotherClientsReceiptIsRefused() {
			when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, "tx-of-another-client"))
					.thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.generateTransactionConfirmation("tx-of-another-client"))
					.isInstanceOf(ResponseStatusException.class)
					.hasMessageContaining("Failed to locate requested transaction");
			verify(transactionService, never()).get(anyString());
		}
	}
}
