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
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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
	@Mock private BackOfficeChangeRequestService changeRequestService;

	private MockMvc mockMvc;

	private static final String CLIENT_ID = "client-1";
	private static final String ACCOUNT_ID = "account-1";
	private static final String UNLINK_URI =
			"/api/back-office/accounts/client/" + CLIENT_ID + "/account/" + ACCOUNT_ID;

	@BeforeEach
	void setUp() {
		BackOfficeAccountApiController controller = new BackOfficeAccountApiController(
				transactionService, clientAccountService, mapper, changeRequestService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Nested
	@DisplayName("DELETE /client/{clientId}/account/{accountId}")
	class UnlinkAccount {

		// The account must still be linked when the call returns: nothing may be taken away from a
		// client until a second officer has decided it.
		@Test
		void capturesTheUnlinkWithoutRemovingTheAccount() throws Exception {
			when(clientAccountService.getClientAccount(CLIENT_ID, ACCOUNT_ID))
					.thenReturn(Optional.of(TestFixtures.clientAccount("1000000001", Currency.USD)));
			when(changeRequestService.submit(any(), any(), any(), any(), any()))
					.thenReturn(ActionResponseDto.builder().actionId("action-1").build());

			mockMvc.perform(delete(UNLINK_URI))
					.andExpect(status().isOk());

			verify(changeRequestService).submit(eq(BackOfficeOperation.UNLINK_CLIENT_ACCOUNT),
					eq(CLIENT_ID), eq(ACCOUNT_ID), eq("1000000001"), isNull());
			verify(clientAccountService, never()).unlinkAccount(any(), any());
		}

		/**
		 * An account that is not this client's must be refused at capture, not accepted and discovered
		 * later. Letting it through would put a request in the checker's queue that can never apply,
		 * naming an account nobody can identify — and the path id is the only thing scoping the call
		 * to this client at all.
		 */
		@Test
		void refusesAnAccountThatIsNotLinkedToThisClient() throws Exception {
			when(clientAccountService.getClientAccount(CLIENT_ID, ACCOUNT_ID)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> mockMvc.perform(delete(UNLINK_URI)))
					.hasRootCauseInstanceOf(ValidationException.class)
					.hasRootCauseMessage("That account is not linked to this client");

			verifyNoInteractions(changeRequestService);
		}
	}

	@Nested
	@DisplayName("inherited AbstractApi raw-id CRUD is disabled")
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

		// post() linked an account straight away. Linking is now captured on the onboarding endpoint,
		// so this route must stay shut rather than remain a way around the approval.
		@Test
		void genericPostReturns405() throws Exception {
			mockMvc.perform(post("/api/back-office/accounts")
							.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isMethodNotAllowed());

			verify(clientAccountService, never()).post(any());
			verifyNoInteractions(changeRequestService);
		}
	}
}
