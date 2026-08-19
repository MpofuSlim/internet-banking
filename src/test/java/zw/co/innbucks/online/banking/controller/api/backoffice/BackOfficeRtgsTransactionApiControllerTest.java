package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.BackOfficeRtgsService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeRtgsTransactionApiControllerTest {

	@Mock private BackOfficeRtgsService backOfficeRtgsService;
	@Mock private TransactionMapper transactionMapper;
	@Mock private TransactionRepository transactionRepository;
	@Mock private FileExportService fileExportService;
	@Mock private SystemSettingService systemSettingService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		BackOfficeRtgsTransactionApiController controller = new BackOfficeRtgsTransactionApiController(
				backOfficeRtgsService, transactionMapper, transactionRepository, fileExportService,
				systemSettingService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
		// The download's range ceiling is read live; lenient — only the download tests hit it.
		Mockito.lenient().when(systemSettingService.getRtgsReviewMaxRangeDays()).thenReturn(31);
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET / — status filter semantics")
	class ListRtgs {

		@Test
		void missingStatusDefaultsToStandardSet() throws Exception {
			when(backOfficeRtgsService.getRtgsTransactions(any(), any(), any(), any(), any()))
					.thenReturn(Page.empty());

			mockMvc.perform(get("/api/back-office/transactions/rtgs")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1));

			verify(backOfficeRtgsService).getRtgsTransactions(
					org.mockito.ArgumentMatchers.argThat((Collection<NotificationStatus> statuses) ->
							statuses.containsAll(List.of(
									NotificationStatus.PENDING,
									NotificationStatus.SUBMITTED,
									NotificationStatus.PENDING_REVIEW,
									NotificationStatus.NOT_REQUIRED,
									NotificationStatus.REVIEW_REJECTED))),
					any(), any(), any(), any());
		}

		@Test
		void explicitStatusFiltersToThatStatusOnly() throws Exception {
			when(backOfficeRtgsService.getRtgsTransactions(any(), any(), any(), any(), any()))
					.thenReturn(Page.empty());

			mockMvc.perform(get("/api/back-office/transactions/rtgs")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("status", "PENDING_REVIEW"))
					.andExpect(status().isOk());

			verify(backOfficeRtgsService).getRtgsTransactions(
					org.mockito.ArgumentMatchers.eq(List.of(NotificationStatus.PENDING_REVIEW)),
					any(), any(), any(), any());
		}

		@Test
		void lengthIsClampedTo100() throws Exception {
			when(backOfficeRtgsService.getRtgsTransactions(any(), any(), any(), any(), any()))
					.thenReturn(Page.empty());

			mockMvc.perform(get("/api/back-office/transactions/rtgs")
							.param("draw", "1").param("start", "0").param("length", "500"))
					.andExpect(status().isOk());

			verify(backOfficeRtgsService).getRtgsTransactions(
					any(), any(), any(), any(),
					org.mockito.ArgumentMatchers.argThat(p -> p.getPageSize() == 100));
		}
	}

	@Nested
	@DisplayName("POST /{id}/approve")
	class Approve {

		@Test
		void forwardsReviewerName() throws Exception {
			when(backOfficeRtgsService.approveForTrustlink(eq("tx-1"), anyString()))
					.thenReturn(ActionResponseDto.builder().responseCode("00").build());

			mockMvc.perform(post("/api/back-office/transactions/rtgs/tx-1/approve"))
					.andExpect(status().isOk());

			verify(backOfficeRtgsService).approveForTrustlink("tx-1", "John Smith");
		}
	}

	@Nested
	@DisplayName("POST /{id}/reject")
	class Reject {

		@Test
		void forwardsReasonFromBody() throws Exception {
			when(backOfficeRtgsService.rejectTrustlinkNotification(eq("tx-2"), anyString(), eq("Suspicious")))
					.thenReturn(ActionResponseDto.builder().responseCode("02").build());

			String body = "{\"reason\":\"Suspicious\"}";

			mockMvc.perform(post("/api/back-office/transactions/rtgs/tx-2/reject")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value("02"));
		}
	}

	@Nested
	@DisplayName("GET /download — date range validation")
	class Download {

		@Test
		void fromAfterToIsRejected() {
			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/transactions/rtgs/download")
							.param("fromDate", "2026-04-10").param("toDate", "2026-04-01")))
					.hasRootCauseInstanceOf(ValidationException.class);
		}

		@Test
		void aRangeWiderThanTheConfiguredCeilingIsRejected() {
			// The ceiling comes from the live system setting (stubbed to 31 in setUp) — the refusal
			// message must quote the configured value, not a hardcoded one.
			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/transactions/rtgs/download")
							.param("fromDate", "2026-01-01").param("toDate", "2026-03-15")))
					.hasRootCauseInstanceOf(ValidationException.class)
					.hasRootCauseMessage("Date range cannot exceed 31 days");
		}
	}
}
