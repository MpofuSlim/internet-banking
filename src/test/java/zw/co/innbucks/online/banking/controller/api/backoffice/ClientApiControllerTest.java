package zw.co.innbucks.online.banking.controller.api.backoffice;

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
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.ClientConversionService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The two generic client mutations that are deliberately closed off.
 *
 * <p>{@code ClientApiController} inherits a create/update/delete trio from the shared base API. Those
 * inherited methods operate on the RAW entity: no scoping to the client being edited, no validation
 * of what is being written, and no change request left behind. A generic PUT could therefore rewrite
 * a company's authorisation type — the setting that decides how many people must sign off before its
 * money moves — and a generic DELETE could soft-delete a whole company, both without passing any of
 * the checks the purpose-built endpoints apply and without a second officer ever seeing it.
 *
 * <p>They are closed with a 405 rather than simply left unmapped, so a caller (or a stale front-end
 * build) gets a clear refusal instead of a 404 that reads like a typo. This test is what stops them
 * quietly reopening: an override deleted during a refactor restores the inherited, unguarded
 * behaviour, and nothing else in the application would notice.
 */
@ExtendWith(MockitoExtension.class)
class ClientApiControllerTest {

	private static final String CLIENT_ID = "client-1";

	@Mock private ParticipantService             service;
	@Mock private ParticipantMapper              mapper;
	@Mock private ClientConversionService        conversionService;
	@Mock private BackOfficeChangeRequestService changeRequestService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new ClientApiController(service, mapper, conversionService, changeRequestService)).build();
	}

	@Nested
	@DisplayName("the inherited generic mutations are closed")
	class GenericMutationsClosed {

		@Test
		void theGenericPutIsRefused() throws Exception {

			mockMvc.perform(put("/api/back-office/client/" + CLIENT_ID)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"name\":\"Acme Corp\",\"authType\":\"SIMPLE\"}"))
					.andExpect(status().isMethodNotAllowed());

			// Nothing reached the persistence layer: the refusal has to happen before the write, not
			// as a message returned after one.
			verifyNoInteractions(service, mapper, changeRequestService);
		}

		@Test
		void theGenericDeleteIsRefused() throws Exception {

			mockMvc.perform(delete("/api/back-office/client/" + CLIENT_ID))
					.andExpect(status().isMethodNotAllowed());

			verifyNoInteractions(service, mapper, changeRequestService);
		}
	}
}
