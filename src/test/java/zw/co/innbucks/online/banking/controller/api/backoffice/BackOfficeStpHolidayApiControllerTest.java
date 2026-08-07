package zw.co.innbucks.online.banking.controller.api.backoffice;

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
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.HolidayDto;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeStpHolidayApiControllerTest {

	@Mock private BackOfficeStpHolidayService service;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new BackOfficeStpHolidayApiController(service)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private static List<HolidayDto> holidays(int count) {
		return IntStream.range(0, count)
				.<HolidayDto>mapToObj(index -> HolidayDto.builder()
						.id("holiday-" + index)
						.date(LocalDate.of(2026, 1, 1).plusDays(index))
						.name("Holiday " + index)
						.build())
				.toList();
	}

	@Nested
	@DisplayName("GET /paginated — DataTables contract")
	class Paginated {

		@Test
		void slicesTheUpstreamListToThePageWindow() throws Exception {
			when(service.getManagedHolidays()).thenReturn(holidays(12));

			mockMvc.perform(get("/api/back-office/stp/holidays/paginated")
							.param("draw", "3").param("start", "10").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(3))
					.andExpect(jsonPath("$.recordsTotal").value(12))
					.andExpect(jsonPath("$.data.length()").value(2))
					.andExpect(jsonPath("$.data[0].name").value("Holiday 10"));
		}

		@Test
		void aStartPastTheEndYieldsAnEmptyPageRatherThanAnError() throws Exception {
			when(service.getManagedHolidays()).thenReturn(holidays(3));

			mockMvc.perform(get("/api/back-office/stp/holidays/paginated")
							.param("draw", "1").param("start", "50").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.length()").value(0));
		}

		@Test
		void negativeLengthIsTheAllEntryAndReturnsEverything() throws Exception {
			when(service.getManagedHolidays()).thenReturn(holidays(12));

			mockMvc.perform(get("/api/back-office/stp/holidays/paginated")
							.param("draw", "1").param("start", "0").param("length", "-1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.length()").value(12));
		}

		@Test
		void searchFiltersOnNameAndNarrowsTheCounts() throws Exception {
			when(service.getManagedHolidays()).thenReturn(holidays(12));

			mockMvc.perform(get("/api/back-office/stp/holidays/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("search", "holiday 7"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.recordsTotal").value(1))
					.andExpect(jsonPath("$.recordsFiltered").value(1))
					.andExpect(jsonPath("$.data[0].name").value("Holiday 7"));
		}

		@Test
		void searchAlsoMatchesTheHolidayDate() throws Exception {
			when(service.getManagedHolidays()).thenReturn(holidays(12));

			mockMvc.perform(get("/api/back-office/stp/holidays/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("search", "2026-01-05"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.recordsTotal").value(1));
		}
	}

	@Nested
	@DisplayName("mutations + status")
	class Mutations {

		@Test
		void createDelegatesToTheService() throws Exception {
			when(service.createHoliday(org.mockito.ArgumentMatchers.any()))
					.thenReturn(holidays(1).get(0));

			mockMvc.perform(post("/api/back-office/stp/holidays")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"date\":\"2026-08-10\",\"name\":\"Heroes' Day\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value("holiday-0"));
		}

		@Test
		void deleteDelegatesToTheService() throws Exception {
			mockMvc.perform(delete("/api/back-office/stp/holidays/holiday-1"))
					.andExpect(status().isOk());

			verify(service).deleteHoliday("holiday-1");
		}

		@Test
		void businessDayStatusIsServedFromTheService() throws Exception {
			when(service.getBusinessDayStatus()).thenReturn(BusinessDayStatusDto.builder()
					.date(LocalDate.of(2026, 8, 10))
					.businessDay(false)
					.holidayName("Heroes' Day")
					.nextBusinessDay(LocalDate.of(2026, 8, 12))
					.build());

			mockMvc.perform(get("/api/back-office/stp/holidays/business-day-status"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.businessDay").value(false))
					.andExpect(jsonPath("$.holidayName").value("Heroes' Day"));
		}
	}
}
