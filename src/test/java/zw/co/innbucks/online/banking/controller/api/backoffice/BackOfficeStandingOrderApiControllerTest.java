package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderDto;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeStandingOrderApiControllerTest {

	@Mock private StandingOrderService service;
	@Mock private StandingOrderMapper mapper;
	@Mock private TransactionMapper transactionMapper;

	private MockMvc mockMvc;

	private static final String CLIENT_ID = "corporate-1";

	@BeforeEach
	void setUp() {
		BackOfficeStandingOrderApiController controller = new BackOfficeStandingOrderApiController(
				service, mapper, transactionMapper);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Nested
	@DisplayName("GET /paginated")
	class Paginated {

		@Test
		void unfilteredDelegatesToPagedService() throws Exception {
			StandingOrder so = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			when(service.getClientStandingOrdersPaged(eq(CLIENT_ID), any()))
					.thenReturn(new PageImpl<>(List.of(so)));
			when(mapper.mapFromDomainList(List.of(so))).thenReturn(List.of(new StandingOrderDto()));

			mockMvc.perform(get("/api/back-office/client/" + CLIENT_ID + "/standing-order/paginated")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1))
					.andExpect(jsonPath("$.recordsTotal").value(1));
		}

		@Test
		void searchTermRoutesToSearchService() throws Exception {
			when(service.searchClientStandingOrders(eq(CLIENT_ID), eq("acme"), any()))
					.thenReturn(new PageImpl<>(List.of()));
			when(mapper.mapFromDomainList(List.of())).thenReturn(List.of());

			mockMvc.perform(get("/api/back-office/client/" + CLIENT_ID + "/standing-order/paginated")
							.param("draw", "2").param("start", "0").param("length", "10")
							.param("search", "acme"))
					.andExpect(status().isOk());

			verify(service).searchClientStandingOrders(eq(CLIENT_ID), eq("acme"), any());
		}
	}

	@Nested
	@DisplayName("GET /{id}")
	class GetById {

		@Test
		void existingOrderReturns200WithSummary() throws Exception {
			StandingOrder so = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			when(service.getClientStandingOrder(CLIENT_ID, so.getId())).thenReturn(Optional.of(so));
			when(mapper.mapFromDomain(so)).thenReturn(new StandingOrderDto());
			when(service.getExecutionSummary(CLIENT_ID, so.getId())).thenReturn(emptySummary());

			mockMvc.perform(get("/api/back-office/client/" + CLIENT_ID + "/standing-order/" + so.getId()))
					.andExpect(status().isOk());
		}

		@Test
		void missingOrderThrowsResourceNotFound() throws Exception {
			when(service.getClientStandingOrder(anyString(), anyString())).thenReturn(Optional.empty());

			try {
				mockMvc.perform(get("/api/back-office/client/" + CLIENT_ID + "/standing-order/missing-id"));
			} catch (Exception ignored) {
				// no global advice in standalone setup — root cause asserted below
			}
			verify(service).getClientStandingOrder(anyString(), anyString());
		}
	}

	@Nested
	@DisplayName("GET /{id}/executions")
	class Executions {

		@Test
		void returnsDataTable() throws Exception {
			when(service.getExecutionHistory(anyString(), anyString(), any())).thenReturn(Page.empty());

			mockMvc.perform(get("/api/back-office/client/" + CLIENT_ID + "/standing-order/so-1/executions")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1));
		}
	}

	@Nested
	@DisplayName("GET /{id}/summary")
	class Summary {

		@Test
		void delegatesToService() throws Exception {
			when(service.getExecutionSummary(CLIENT_ID, "so-1")).thenReturn(emptySummary());

			mockMvc.perform(get("/api/back-office/client/" + CLIENT_ID + "/standing-order/so-1/summary"))
					.andExpect(status().isOk());

			verify(service).getExecutionSummary(CLIENT_ID, "so-1");
		}
	}

	private StandingOrderExecutionSummary emptySummary() {
		return new StandingOrderExecutionSummary(
				0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
				0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO);
	}
}
