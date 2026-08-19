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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageSummaryDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.service.BackOfficeStpMessageService;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeStpMessageApiControllerTest {

	@Mock private BackOfficeStpMessageService service;
	@Mock private BackOfficeStpHolidayService holidayService;
	@Mock private SystemSettingService systemSettingService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new BackOfficeStpMessageApiController(service, holidayService, systemSettingService)).build();
		MockSecurityContext.setDefaultUser();
		// The range ceiling is read live; lenient — only the ranged search/export tests hit it.
		Mockito.lenient().when(systemSettingService.getStpMessagesMaxRangeDays()).thenReturn(31);
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private static SwiftMessagePageDto page(int rows, long totalElements) {
		return SwiftMessagePageDto.builder()
				.totalElements(totalElements)
				.content(IntStream.range(0, rows)
						.<SwiftMessageSummaryDto>mapToObj(index -> SwiftMessageSummaryDto.builder()
								.id("message-" + index)
								.paymentReference("REF" + index)
								.amount(BigDecimal.TEN)
								.build())
						.toList())
				.build();
	}

	@Nested
	@DisplayName("GET /paginated — DataTables contract")
	class Paginated {

		@Test
		void rowOffsetAndLengthBecomeAPageNumberAndSize() throws Exception {
			when(service.searchMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull())).thenReturn(page(10, 95));

			mockMvc.perform(get("/api/back-office/stp/messages/paginated")
							.param("draw", "4").param("start", "30").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(4))
					.andExpect(jsonPath("$.start").value(30))
					.andExpect(jsonPath("$.recordsTotal").value(95))
					.andExpect(jsonPath("$.recordsFiltered").value(95))
					.andExpect(jsonPath("$.data.length()").value(10))
					.andExpect(jsonPath("$.data[0].paymentReference").value("REF0"));

			// start 30 / length 10 is page 3 — a wrong divisor here silently serves the wrong rows.
			verify(service).searchMessages(3, 10, null, null, null, null, null, null, null, null);
		}

		@Test
		void everyFilterIsPassedThroughToTheService() throws Exception {
			when(service.searchMessages(anyInt(), anyInt(), any(), any(), any(), any(), any(), any(), any(), any()))
					.thenReturn(page(1, 1));

			mockMvc.perform(get("/api/back-office/stp/messages/paginated")
							.param("draw", "1").param("start", "0").param("length", "25")
							.param("from", "2026-08-01").param("to", "2026-08-07")
							.param("direction", "OUTBOUND").param("status", "SETTLED")
							.param("currency", "USD").param("reference", "REF123")
							.param("account", "0011").param("bic", "MBCAZWHX"))
					.andExpect(status().isOk());

			verify(service).searchMessages(0, 25, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 7),
					"OUTBOUND", "SETTLED", "USD", "REF123", "0011", "MBCAZWHX");
		}

		@Test
		void negativeLengthIsTheAllEntryAndAsksForTheLargestAllowedPage() throws Exception {
			when(service.searchMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull())).thenReturn(page(2, 2));

			mockMvc.perform(get("/api/back-office/stp/messages/paginated")
							.param("draw", "1").param("start", "0").param("length", "-1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.length()").value(2));

			verify(service).searchMessages(0, 200, null, null, null, null, null, null, null, null);
		}

		@Test
		void anEmptyUpstreamPageYieldsZeroedCountsRatherThanAnError() throws Exception {
			when(service.searchMessages(anyInt(), anyInt(), isNull(), isNull(), isNull(), isNull(), isNull(),
					isNull(), isNull(), isNull())).thenReturn(null);

			mockMvc.perform(get("/api/back-office/stp/messages/paginated")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.recordsTotal").value(0))
					.andExpect(jsonPath("$.data.length()").value(0));
		}
	}

	@Nested
	@DisplayName("GET /business-day-status — calendar passthrough")
	class BusinessDayStatus {

		@Test
		void servesTheCalendarVerdictAndWinsOverTheMessageIdRoute() throws Exception {
			when(holidayService.getBusinessDayStatus()).thenReturn(BusinessDayStatusDto.builder()
					.date(LocalDate.of(2026, 8, 10))
					.businessDay(false)
					.holidayName("Heroes' Day")
					.nextBusinessDay(LocalDate.of(2026, 8, 12))
					.build());

			// The literal path must resolve here, not to GET /{messageId} with id "business-day-status".
			// Date FORMAT is not asserted: standaloneSetup lacks the app's JavaTime JSON config, so
			// LocalDate serialises differently here than in the running app (ISO strings, verified live).
			mockMvc.perform(get("/api/back-office/stp/messages/business-day-status"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.businessDay").value(false))
					.andExpect(jsonPath("$.holidayName").value("Heroes' Day"))
					.andExpect(jsonPath("$.nextBusinessDay").exists());
		}
	}

	@Nested
	@DisplayName("GET /export — CSV download")
	class Export {

		@Test
		void streamsTheCsvWithEveryFilterPassedThroughAndWinsOverTheMessageIdRoute() throws Exception {
			when(service.exportCsv(any(), any(), any(), any(), any(), any(), any(), any()))
					.thenReturn("date_received,direction\nrow".getBytes(StandardCharsets.UTF_8));

			// The literal path must resolve here, not to GET /{messageId} with id "export".
			mockMvc.perform(get("/api/back-office/stp/messages/export")
							.param("from", "2026-08-01").param("to", "2026-08-07")
							.param("direction", "OUTBOUND").param("status", "SETTLED")
							.param("reference", "REF123").param("account", "0011"))
					.andExpect(status().isOk())
					.andExpect(header().string("Content-Disposition",
							"attachment; filename=stp-messages-2026-08-01-to-2026-08-07.csv"))
					.andExpect(content().contentType("text/csv"))
					.andExpect(content().string("date_received,direction\nrow"));

			verify(service).exportCsv(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 7),
					"OUTBOUND", "SETTLED", null, "REF123", "0011", null);
		}

		@Test
		void anExportWithoutADateRangeIsRefused() throws Exception {
			// The export is a date-windowed extract, never "the whole table" — an unbounded sweep
			// is exactly the upstream query that times out (proven live on dev).
			mockMvc.perform(get("/api/back-office/stp/messages/export"))
					.andExpect(status().isBadRequest());

			verifyNoInteractions(service);
		}

		@Test
		void aReversedDateRangeIsRefusedBeforeAnyUpstreamCall() {
			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/stp/messages/export")
							.param("from", "2026-08-07").param("to", "2026-08-01")))
					.hasRootCauseInstanceOf(ValidationException.class);

			verifyNoInteractions(service);
		}

		@Test
		void anOversizedDateRangeIsRefusedBeforeAnyUpstreamCall() {
			// The ceiling comes from the live system setting (stubbed to 31 here) — the refusal
			// message must quote the configured value, not a hardcoded one.
			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/stp/messages/export")
							.param("from", "2026-01-01").param("to", "2026-08-01")))
					.hasRootCauseInstanceOf(ValidationException.class)
					.hasRootCauseMessage("Date range cannot exceed 31 days");

			verifyNoInteractions(service);
		}

		@Test
		void theSearchSharesTheSameRangeCeilingAsTheExport() {
			// One setting drives both — a search window the export would refuse must be refused
			// on the screen too, or the list promises data the file cannot deliver.
			assertThatThrownBy(() -> mockMvc.perform(get("/api/back-office/stp/messages/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("from", "2026-01-01").param("to", "2026-08-01")))
					.hasRootCauseInstanceOf(ValidationException.class)
					.hasRootCauseMessage("Date range cannot exceed 31 days");

			verifyNoInteractions(service);
		}
	}

	@Nested
	@DisplayName("GET /{id} — detail passthrough")
	class Detail {

		@Test
		void servesTheDetailIncludingTheRawMessage() throws Exception {
			when(service.getMessage("message-1")).thenReturn(SwiftMessageDetailDto.builder()
					.id("message-1")
					.rawMessage(":20:REF123")
					.paymentNarration("Invoice 42")
					.build());

			mockMvc.perform(get("/api/back-office/stp/messages/message-1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value("message-1"))
					.andExpect(jsonPath("$.rawMessage").value(":20:REF123"))
					.andExpect(jsonPath("$.paymentNarration").value("Invoice 42"));
		}
	}
}
