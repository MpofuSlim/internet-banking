package zw.co.innbucks.online.banking.controller.api.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.InternationalBankDto;
import zw.co.innbucks.online.banking.domain.mapper.InternationalBankMapper;
import zw.co.innbucks.online.banking.domain.model.InternationalBank;
import zw.co.innbucks.online.banking.service.InternationalBankService;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientInternationalBankApiControllerTest {

	@Mock
	private InternationalBankService service;
	@Mock
	private InternationalBankMapper mapper;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new ClientInternationalBankApiController(service, mapper)).build();
	}

	@Test
	void searchPassesQueryAndLimitThrough() throws Exception {
		var bank = InternationalBank.builder()
				.swiftCode("BARCGB22").bankName("Barclays Bank").country("United Kingdom").build();
		when(service.search("barc", 5)).thenReturn(List.of(bank));
		when(mapper.mapFromDomainList(anyList())).thenReturn(List.of(InternationalBankDto.builder()
				.swiftCode("BARCGB22").bankName("Barclays Bank").country("United Kingdom").build()));

		mockMvc.perform(get("/api/client/international-banks")
						.param("q", "barc").param("limit", "5"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].swiftCode").value("BARCGB22"))
				.andExpect(jsonPath("$[0].bankName").value("Barclays Bank"));

		verify(service).search("barc", 5);
	}

	@Test
	void limitDefaultsToTenAndQueryIsOptional() throws Exception {
		when(service.search(null, 10)).thenReturn(List.of());
		when(mapper.mapFromDomainList(anyList())).thenReturn(List.of());

		mockMvc.perform(get("/api/client/international-banks"))
				.andExpect(status().isOk());

		verify(service).search(null, 10);
	}
}
