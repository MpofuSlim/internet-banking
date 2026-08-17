package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateInvoiceDiscountingDto;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.ParticipantService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeClientInvoiceDiscountingApiControllerTest {

	@Mock private ParticipantService participantService;
	@Mock private ParticipantMapper participantMapper;

	private MockMvc mockMvc;

	private static final String CLIENT_ID = "corporate-1";

	@BeforeEach
	void setUp() {
		BackOfficeClientInvoiceDiscountingApiController controller =
				new BackOfficeClientInvoiceDiscountingApiController(participantService, participantMapper);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Test
	void updateDelegatesToService() throws Exception {
		Participant updated = new Participant();
		when(participantService.updateInvoiceDiscountingConfig(eq(CLIENT_ID), any(UpdateInvoiceDiscountingDto.class)))
				.thenReturn(updated);
		when(participantMapper.mapFromDomain(updated)).thenReturn(new ParticipantDto());

		mockMvc.perform(put("/api/back-office/client/" + CLIENT_ID + "/invoice-discounting")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"invoiceDiscountingSupplierEnabled\":false}"))
				.andExpect(status().isOk());

		verify(participantService).updateInvoiceDiscountingConfig(eq(CLIENT_ID), any(UpdateInvoiceDiscountingDto.class));
	}
}
