package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.AddDebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.DebtorSupplierDto;
import zw.co.innbucks.online.banking.domain.dto.SupplierCandidateDto;
import zw.co.innbucks.online.banking.service.DebtorSupplierService;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeDebtorSupplierApiControllerTest {

	private static final String CLIENT_ID = "debtor-1";
	private static final String BASE      = "/api/back-office/client/" + CLIENT_ID + "/invoice-discounting/suppliers";

	@Mock private DebtorSupplierService debtorSupplierService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new BackOfficeDebtorSupplierApiController(debtorSupplierService))
				.build();
	}

	@Test
	void listReturnsTheDebtorsApprovedSuppliers() throws Exception {
		when(debtorSupplierService.getApprovedSuppliers(CLIENT_ID)).thenReturn(List.of(
				DebtorSupplierDto.builder().id("entry-1").supplierName("Supplier Ltd").supplierEnabled(true).build()));

		mockMvc.perform(get(BASE))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value("entry-1"))
				.andExpect(jsonPath("$[0].supplierName").value("Supplier Ltd"))
				.andExpect(jsonPath("$[0].supplierEnabled").value(true));
	}

	@Test
	void candidatesReturnsTheCorporatesStillAddable() throws Exception {
		when(debtorSupplierService.getCandidates(CLIENT_ID)).thenReturn(List.of(
				SupplierCandidateDto.builder().id("c-1").name("Candidate Ltd").build()));

		mockMvc.perform(get(BASE + "/candidates"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value("c-1"))
				.andExpect(jsonPath("$[0].name").value("Candidate Ltd"));
	}

	@Test
	void addPassesTheSupplierAndSuggestedRatesToTheService() throws Exception {
		when(debtorSupplierService.add(eq(CLIENT_ID), any(AddDebtorSupplierDto.class)))
				.thenReturn(DebtorSupplierDto.builder().id("entry-1").build());

		mockMvc.perform(post(BASE)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"supplierParticipantId\":\"supplier-1\",\"suggestedDiscountRate\":12.5,\"suggestedFeeRate\":2}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value("entry-1"));

		var request = ArgumentCaptor.forClass(AddDebtorSupplierDto.class);
		verify(debtorSupplierService).add(eq(CLIENT_ID), request.capture());
		assertThat(request.getValue().getSupplierParticipantId()).isEqualTo("supplier-1");
		assertThat(request.getValue().getSuggestedDiscountRate()).isEqualByComparingTo(new BigDecimal("12.5"));
		assertThat(request.getValue().getSuggestedFeeRate()).isEqualByComparingTo(new BigDecimal("2"));
	}

	@Test
	void addWithoutASupplierIsRejectedBeforeTheService() throws Exception {
		mockMvc.perform(post(BASE)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"suggestedDiscountRate\":12.5}"))
				.andExpect(status().isBadRequest());

		verify(debtorSupplierService, never()).add(any(), any());
	}

	@Test
	void addWithANegativeRateIsRejectedBeforeTheService() throws Exception {
		mockMvc.perform(post(BASE)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"supplierParticipantId\":\"supplier-1\",\"suggestedDiscountRate\":-1}"))
				.andExpect(status().isBadRequest());

		verify(debtorSupplierService, never()).add(any(), any());
	}

	@Test
	void removeScopesTheEntryToTheDebtorInThePath() throws Exception {
		mockMvc.perform(delete(BASE + "/entry-1"))
				.andExpect(status().isOk());

		verify(debtorSupplierService).remove(CLIENT_ID, "entry-1");
	}
}
