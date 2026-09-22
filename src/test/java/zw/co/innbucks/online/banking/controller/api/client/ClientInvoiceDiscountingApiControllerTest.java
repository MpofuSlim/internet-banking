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
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientInvoiceDiscountingApiControllerTest {

	@Mock private InvoiceMapper invoiceMapper;
	@Mock private InvoiceDiscountingService service;
	@Mock private AuthorizationService authorizationService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	private static final String BASE = "/api/client/invoice-discounting";

	@BeforeEach
	void setUp() {
		ClientInvoiceDiscountingApiController controller = new ClientInvoiceDiscountingApiController(
				invoiceMapper, service, authorizationService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET all")
	class ListInvoices {

		@Test
		void delegatesToClientScopedQuery() throws Exception {
			when(service.getClientInvoices(anyString(), isNull(), any()))
					.thenReturn(new PageImpl<>(List.of()));
			when(invoiceMapper.mapForSupplierList(List.of())).thenReturn(List.of());

			mockMvc.perform(get(BASE + "/all")
							.param("draw", "1").param("start", "0").param("length", "10"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1));

			verify(service).getClientInvoices(anyString(), isNull(), any());
		}
	}

	@Nested
	@DisplayName("GET debtors")
	class Debtors {

		@Test
		void returnsSlimDebtorOptionsFromTheGatedServiceMethod() throws Exception {
			// the endpoint must return the id+name projection from the gated service method — the
			// full ParticipantDto leaks bank limits, contact details and BR identifiers
			when(service.getDebtorOptions()).thenReturn(List.of(
					new zw.co.innbucks.online.banking.domain.dto.DebtorOptionDto("debtor-1", "Debtor Ltd")));

			mockMvc.perform(get(BASE + "/debtors"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$[0].id").value("debtor-1"))
					.andExpect(jsonPath("$[0].name").value("Debtor Ltd"))
					.andExpect(jsonPath("$[0].discountingDebtorLimit").doesNotExist())
					.andExpect(jsonPath("$[0].bankClientId").doesNotExist())
					.andExpect(jsonPath("$[0].email").doesNotExist());

			verify(service).getDebtorOptions();
		}
	}

	@Nested
	@DisplayName("approval lifecycle")
	class Lifecycle {

		@Test
		void initiateApprovalDelegatesByRequestId() throws Exception {
			when(service.initiateApproval("inv-1")).thenReturn(new ActionResponseDto());

			mockMvc.perform(post(BASE + "/initiate/approval")
							.contentType(MediaType.APPLICATION_JSON)
							.content(requestBody("inv-1")))
					.andExpect(status().isOk());

			verify(service).initiateApproval("inv-1");
		}

		@Test
		void cancelDelegatesByRequestId() throws Exception {
			Invoice invoice = new Invoice();
			when(service.cancel("inv-1")).thenReturn(invoice);
			// the supplier's copy of the invoice — the debtor company, never the debtor's staff
			when(invoiceMapper.mapForSupplier(invoice)).thenReturn(new InvoiceDto());

			mockMvc.perform(post(BASE + "/cancel")
							.contentType(MediaType.APPLICATION_JSON)
							.content(requestBody("inv-1")))
					.andExpect(status().isOk());

			verify(service).cancel("inv-1");
		}

		private String requestBody(String requestId) throws Exception {
			ActionRequestDto dto = new ActionRequestDto();
			dto.setRequestId(requestId);
			return objectMapper.writeValueAsString(dto);
		}
	}
}
