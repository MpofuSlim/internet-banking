package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeSupplierApiControllerTest {

	@Mock private ParticipantService participantService;
	@Mock private ParticipantMapper participantMapper;
	@Mock private InvoiceDiscountingService invoiceDiscountingService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		BackOfficeSupplierApiController controller = new BackOfficeSupplierApiController(
				participantService, participantMapper, invoiceDiscountingService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Test
	void listPopulatesOutstandingPerSupplier() throws Exception {
		Participant supplier = new Participant();
		when(participantService.getEnabledSuppliers(eq("acme"), any()))
				.thenReturn(new PageImpl<>(List.of(supplier)));
		when(participantMapper.mapFromDomainList(List.of(supplier)))
				.thenReturn(List.of(new ParticipantDto()));
		when(invoiceDiscountingService.getSupplierOutstanding(any())).thenReturn(new BigDecimal("1200.00"));

		mockMvc.perform(get("/api/back-office/suppliers")
						.param("draw", "1").param("start", "0").param("length", "10").param("search", "acme"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.draw").value(1))
				.andExpect(jsonPath("$.recordsTotal").value(1));

		verify(invoiceDiscountingService).getSupplierOutstanding(any());
	}
}
