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
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.TransactionService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeAccountApiControllerTest {

	@Mock private TransactionService transactionService;
	@Mock private ClientAccountService clientAccountService;
	@Mock private ClientAccountMapper mapper;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		BackOfficeAccountApiController controller =
				new BackOfficeAccountApiController(transactionService, clientAccountService, mapper);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Nested
	@DisplayName("inherited AbstractApi raw-id CRUD is disabled (but post link stays open)")
	class GenericCrudDisabled {

		// The generic by-id get/put/delete operate on raw ClientAccount ids with no tenant scope.
		@Test
		void genericGetByIdReturns405() throws Exception {
			mockMvc.perform(get("/api/back-office/accounts/raw-id-1"))
					.andExpect(status().isMethodNotAllowed());
		}

		@Test
		void genericPutByIdReturns405() throws Exception {
			mockMvc.perform(put("/api/back-office/accounts/raw-id-1")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isMethodNotAllowed());
		}

		@Test
		void genericDeleteByIdReturns405() throws Exception {
			mockMvc.perform(delete("/api/back-office/accounts/raw-id-1"))
					.andExpect(status().isMethodNotAllowed());
		}

		// post() is the live account-linking path and MUST stay reachable.
		@Test
		void genericPostStillReachesTheService() throws Exception {
			mockMvc.perform(post("/api/back-office/accounts")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isOk());

			verify(clientAccountService).post(any());
		}
	}
}
