package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeReviewMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.service.BackOfficeTelegraphicTransferService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeTelegraphicTransferApiControllerTest {

	@Mock private BackOfficeTelegraphicTransferService service;
	@Mock private BackOfficeReviewMapper reviewMapper;
	@Mock private SystemSettingService systemSettingService;

	private MockMvc mockMvc;

	private BackOfficeReview review;
	private BackOfficeReviewDto reviewRow;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new BackOfficeTelegraphicTransferApiController(service, reviewMapper, systemSettingService)).build();
		// The download's range ceiling is read live; lenient — only the download tests hit it.
		Mockito.lenient().when(systemSettingService.getTelegraphicTransferMaxRangeDays()).thenReturn(92);

		review = BackOfficeReview.builder()
				.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
				.resourceId("tx-1")
				.participantId("participant-1")
				.participantName("Acme Ltd")
				.reference("TT-0001")
				.status(BackOfficeReviewStatus.PENDING_PROCESSING)
				.build();
		review.setId("review-1");

		reviewRow = BackOfficeReviewDto.builder()
				.resourceId("tx-1")
				.participantName("Acme Ltd")
				.reference("TT-0001")
				.amount(new BigDecimal("1500"))
				.currency("USD")
				.status(BackOfficeReviewStatus.PENDING_PROCESSING)
				.build();
		reviewRow.setId("review-1");
	}

	@Test
	void listBuildsDataTableRowsWithoutTouchingTheEventTrail() throws Exception {
		when(service.findReviews(eq(EnumSet.of(BackOfficeReviewStatus.PENDING_PROCESSING)),
				isNull(), isNull(), isNull(), isNull(), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(review)));
		when(service.toDisplayRows(List.of(review))).thenReturn(List.of(reviewRow));

		mockMvc.perform(get("/api/back-office/transactions/telegraphic-transfer")
						.param("draw", "1").param("start", "0").param("length", "10")
						.param("status", "PENDING_PROCESSING"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].reference").value("TT-0001"))
				.andExpect(jsonPath("$.data[0].participantName").value("Acme Ltd"))
				.andExpect(jsonPath("$.data[0].resourceId").value("tx-1"))
				.andExpect(jsonPath("$.data[0].amount").value(1500))
				.andExpect(jsonPath("$.data[0].currency").value("USD"))
				.andExpect(jsonPath("$.recordsTotal").value(1));
	}

	@Test
	void searchFallsBackToClientNameWhenReferenceFindsNothing() throws Exception {
		when(service.findReviews(isNull(), eq("acme"), isNull(), isNull(), isNull(), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of()));
		when(service.findReviews(isNull(), isNull(), eq("acme"), isNull(), isNull(), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(review)));
		when(service.toDisplayRows(List.of(review))).thenReturn(List.of(reviewRow));

		mockMvc.perform(get("/api/back-office/transactions/telegraphic-transfer")
						.param("draw", "1").param("start", "0").param("length", "10")
						.param("search", "acme"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].participantName").value("Acme Ltd"));
	}

	@Test
	void downloadsTheApplicationPdfWithAReferenceBasedFilename() throws Exception {
		when(service.reviewFor("tx-1")).thenReturn(review);
		when(service.generateApplicationPdf("tx-1"))
				.thenReturn(new ByteArrayInputStream("PDF".getBytes(StandardCharsets.UTF_8)));

		mockMvc.perform(get("/api/back-office/transactions/telegraphic-transfer/tx-1/telegraphic-transfer-application"))
				.andExpect(status().isOk())
				.andExpect(content().contentType(MediaType.APPLICATION_PDF))
				.andExpect(header().string("Content-Disposition",
						containsString("Telegraphic-Transfer-Application-TT-0001.pdf")));

		verify(service).generateApplicationPdf("tx-1");
	}

	@Test
	void processDelegatesWithTheComment() throws Exception {
		mockMvc.perform(post("/api/back-office/transactions/telegraphic-transfer/tx-1/process")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"comment\":\"docs verified\"}"))
				.andExpect(status().isOk());

		verify(service).process("tx-1", "docs verified");
	}

	@Test
	void rejectDelegatesWithTheReason() throws Exception {
		mockMvc.perform(post("/api/back-office/transactions/telegraphic-transfer/tx-1/reject")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"insufficient documentation\"}"))
				.andExpect(status().isOk());

		verify(service).reject("tx-1", "insufficient documentation");
	}

	@Test
	void noteVisibilityDefaultsToInternal() throws Exception {
		mockMvc.perform(post("/api/back-office/transactions/telegraphic-transfer/tx-1/notes")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"note\":\"called the client\"}"))
				.andExpect(status().isOk());

		verify(service).addNote("tx-1", "called the client", ReviewVisibility.INTERNAL);
	}

	@Test
	void clientVisibleNoteIsPassedThrough() throws Exception {
		mockMvc.perform(post("/api/back-office/transactions/telegraphic-transfer/tx-1/notes")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"note\":\"please expect a call\",\"visibility\":\"CLIENT_VISIBLE\"}"))
				.andExpect(status().isOk());

		verify(service).addNote("tx-1", "please expect a call", ReviewVisibility.CLIENT_VISIBLE);
	}
}
