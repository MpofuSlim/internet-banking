package zw.co.innbucks.online.banking.controller.api.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeReviewMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.BackOfficeTelegraphicTransferService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientTransactionApiControllerTest {

	@Mock private TransactionMapper mapper;
	@Mock private FileExportService fileExportService;
	@Mock private TransactionService transactionService;
	@Mock private AuthorizationService authorizationService;
	@Mock private BackOfficeReviewService reviewService;
	@Mock private BackOfficeReviewMapper reviewMapper;
	@Mock private BackOfficeTelegraphicTransferService telegraphicTransferService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		ClientTransactionApiController controller = new ClientTransactionApiController(
				mapper, fileExportService, transactionService, authorizationService,
				reviewService, reviewMapper, telegraphicTransferService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("POST /initiate")
	class Initiate {

		@Test
		void happyPathReturnsActionResponse() throws Exception {
			TransactionDto dto = new TransactionDto();
			Transaction domain = TestFixtures.transferTransaction();
			when(mapper.mapToDomain(any())).thenReturn(domain);
			when(transactionService.initiate(domain)).thenReturn(
					ActionResponseDto.builder().responseCode("00").responseDescription("ok").build());

			mockMvc.perform(post("/api/client/transaction/initiate")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(dto)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value("00"));

			verify(transactionService).initiate(domain);
		}
	}

	@Nested
	@DisplayName("POST /approve")
	class Approve {

		@Test
		void forcesApprovalStatusAndReturnsMappedTransaction() throws Exception {
			ActionApprovalRequest request = ActionApprovalRequest.builder()
					.actionId("12345678-1234-1234-1234-1234567890ab")
					.reference("REF001").token("123456")
					.status(ApprovalStatus.REJECTED)   // should be overridden to APPROVED
					.build();

			Transaction domain = TestFixtures.transferTransaction();
			TransactionDto response = new TransactionDto();
			response.setReference(domain.getReference());

			when(transactionService.processApproval(any())).thenReturn(domain);
			when(mapper.mapFromDomain(domain)).thenReturn(response);

			mockMvc.perform(post("/api/client/transaction/approve")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(request)))
					.andExpect(status().isOk());

			verify(transactionService).processApproval(org.mockito.ArgumentMatchers.argThat(
					r -> r.getStatus() == ApprovalStatus.APPROVED));
		}

		@Test
		void invalidActionIdReturns400() throws Exception {
			ActionApprovalRequest request = ActionApprovalRequest.builder()
					.actionId("not-a-uuid")
					.reference("REF").token("123456")
					.status(ApprovalStatus.APPROVED)
					.build();

			mockMvc.perform(post("/api/client/transaction/approve")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(request)))
					.andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("POST /cancel")
	class Cancel {

		@Test
		void cancelsTransactionAndReturnsDto() throws Exception {
			ActionRequestDto request = new ActionRequestDto();
			request.setRequestId("tx-1");

			Transaction domain = TestFixtures.transferTransaction();
			TransactionDto response = new TransactionDto();

			when(transactionService.cancelTransaction("tx-1")).thenReturn(domain);
			when(mapper.mapFromDomain(domain)).thenReturn(response);

			mockMvc.perform(post("/api/client/transaction/cancel")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(request)))
					.andExpect(status().isOk());
		}
	}

	@Nested
	@DisplayName("POST /reject")
	class Reject {

		@Test
		void rejectsWithMessageAndReturnsDto() throws Exception {
			String body = "{\"requestId\":\"tx-1\",\"message\":\"Incorrect amount\"}";

			Transaction domain = TestFixtures.transferTransaction();
			when(transactionService.processApproval(any())).thenReturn(domain);
			when(mapper.mapFromDomain(domain)).thenReturn(new TransactionDto());

			mockMvc.perform(post("/api/client/transaction/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body))
					.andExpect(status().isOk());

			verify(transactionService).processApproval(org.mockito.ArgumentMatchers.argThat(
					r -> r.getStatus() == ApprovalStatus.REJECTED
							&& "Incorrect amount".equals(r.getMessage())));
		}
	}

	@Nested
	@DisplayName("POST /resendToken")
	class ResendToken {

		@Test
		void primaryChannelCallsResendWithFalse() throws Exception {
			String body = "{\"actionId\":\"12345678-1234-1234-1234-1234567890ab\",\"reference\":\"REF1\"}";
			when(authorizationService.resendActionToken(any(), org.mockito.ArgumentMatchers.eq(false)))
					.thenReturn(ActionResponseDto.builder().responseCode("000").build());

			mockMvc.perform(post("/api/client/transaction/resendToken")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value("000"));
		}

		@Test
		void alternateChannelCallsResendWithTrue() throws Exception {
			String body = "{\"actionId\":\"12345678-1234-1234-1234-1234567890ab\",\"reference\":\"REF1\"}";
			when(authorizationService.resendActionToken(any(), org.mockito.ArgumentMatchers.eq(true)))
					.thenReturn(ActionResponseDto.builder().responseCode("000").build());

			mockMvc.perform(post("/api/client/transaction/resendToken/alternateChannel")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body))
					.andExpect(status().isOk());
		}
	}

	@Nested
	@DisplayName("GET /{id}/review")
	class TtReview {

		@Test
		void returnsClientVisibleTimelineForOwnedTransaction() throws Exception {
			Transaction tx = TestFixtures.transferTransaction();
			var review = BackOfficeReview.builder()
					.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
					.resourceId(tx.getId())
					.status(BackOfficeReviewStatus.PENDING_PROCESSING)
					.build();
			review.setId("review-1");

			when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId()))
					.thenReturn(java.util.Optional.of(tx));
			when(reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, tx.getId()))
					.thenReturn(java.util.Optional.of(review));
			when(reviewMapper.mapFromDomain(review)).thenReturn(BackOfficeReviewDto.builder()
					.status(BackOfficeReviewStatus.PENDING_PROCESSING).build());
			when(reviewService.timeline("review-1", false)).thenReturn(java.util.List.of());
			when(reviewMapper.mapEvents(java.util.List.of())).thenReturn(java.util.List.of());

			mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
							.get("/api/client/transaction/" + tx.getId() + "/review"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("PENDING_PROCESSING"));

			// internal events must never reach the client audience
			verify(reviewService).timeline("review-1", false);
		}

		@Test
		void foreignTransactionIsRefusedBeforeTheReviewIsTouched() {
			when(transactionService.getClientTransaction(anyString(), anyString()))
					.thenReturn(java.util.Optional.empty());

			org.assertj.core.api.Assertions.assertThatThrownBy(() ->
							mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
									.get("/api/client/transaction/tx-foreign/review")))
					.hasCauseInstanceOf(zw.co.innbucks.core.exception.ResourceNotFoundException.class);

			org.mockito.Mockito.verifyNoInteractions(reviewService);
		}
	}

	@Nested
	@DisplayName("TT PDF type guards")
	class TelegraphicTransferPdfGuards {

		@Test
		void applicationPdfIsRefusedForNonTelegraphicTransactions() {
			// Without the guard any owned transaction could mint a bank-branded TT document.
			Transaction tx = TestFixtures.transferTransaction(); // INTERNAL
			when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId()))
					.thenReturn(java.util.Optional.of(tx));

			org.assertj.core.api.Assertions.assertThatThrownBy(() ->
							mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
									.get("/api/client/transaction/" + tx.getId() + "/telegraphic-transfer-application")))
					.hasCauseInstanceOf(zw.co.innbucks.core.exception.ValidationException.class);

			org.mockito.Mockito.verifyNoInteractions(fileExportService);
		}

		@Test
		void advicePdfIsRefusedForNonTelegraphicTransactions() {
			Transaction tx = TestFixtures.transferTransaction(); // INTERNAL
			tx.setStatus(zw.co.innbucks.online.banking.domain.enums.TranStatus.COMPLETED);
			when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId()))
					.thenReturn(java.util.Optional.of(tx));

			org.assertj.core.api.Assertions.assertThatThrownBy(() ->
							mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
									.get("/api/client/transaction/" + tx.getId() + "/telegraphic-transfer-advice")))
					.hasCauseInstanceOf(zw.co.innbucks.core.exception.ValidationException.class);

			org.mockito.Mockito.verifyNoInteractions(fileExportService);
		}
	}

	@Nested
	@DisplayName("POST /{id}/respond")
	class TelegraphicTransferRespond {

		@Test
		void ownedTransactionAwaitingClientActionAcceptsTheResponse() throws Exception {
			Transaction tx = TestFixtures.transferTransaction();
			var review = BackOfficeReview.builder()
					.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
					.resourceId(tx.getId())
					.status(BackOfficeReviewStatus.PENDING_CLIENT_ACTION)
					.build();
			review.setId("review-1");

			when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId()))
					.thenReturn(java.util.Optional.of(tx));
			when(reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, tx.getId()))
					.thenReturn(java.util.Optional.of(review));

			mockMvc.perform(post("/api/client/transaction/" + tx.getId() + "/respond")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"message\":\"here are the documents\",\"attachmentSessionIds\":[\"sess-1\"]}"))
					.andExpect(status().isOk());

			verify(telegraphicTransferService).respondToInfo(
					tx.getId(), "here are the documents", java.util.List.of("sess-1"));
		}

		@Test
		void reviewNotAwaitingTheClientIsRefused() {
			Transaction tx = TestFixtures.transferTransaction();
			var review = BackOfficeReview.builder()
					.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
					.resourceId(tx.getId())
					.status(BackOfficeReviewStatus.PENDING_PROCESSING)
					.build();
			review.setId("review-1");

			when(transactionService.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId()))
					.thenReturn(java.util.Optional.of(tx));
			when(reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, tx.getId()))
					.thenReturn(java.util.Optional.of(review));

			org.assertj.core.api.Assertions.assertThatThrownBy(() ->
							mockMvc.perform(post("/api/client/transaction/" + tx.getId() + "/respond")
									.contentType(MediaType.APPLICATION_JSON)
									.content("{\"message\":\"too late?\"}")))
					.hasCauseInstanceOf(zw.co.innbucks.core.exception.ValidationException.class);

			org.mockito.Mockito.verifyNoInteractions(telegraphicTransferService);
		}

		@Test
		void blankMessageFailsValidation() throws Exception {
			mockMvc.perform(post("/api/client/transaction/tx-1/respond")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"message\":\"\"}"))
					.andExpect(status().isBadRequest());

			org.mockito.Mockito.verifyNoInteractions(telegraphicTransferService);
		}
	}
}
