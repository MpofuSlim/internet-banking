package zw.co.innbucks.online.banking.controller.view.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ExtendWith(MockitoExtension.class)
class ClientAccountControllerTest {

	@Mock private ClientAccountService service;
	@Mock private ClientAccountMapper mapper;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientAccountController(service, mapper)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET /accounts/{id}/statement and /details")
	class AccountLookup {

		@Test
		void rendersStatementWithMappedAccount() throws Exception {
			ClientAccount account = TestFixtures.clientAccount("1000000001", Currency.USD);
			ClientAccountDto dto = new ClientAccountDto();
			dto.setMask("100****001");

			// Lookup is scoped to the signed-in client's participant id (see MockSecurityContext).
			when(service.getClientAccount(TestFixtures.PARTICIPANT_ID, account.getId()))
					.thenReturn(Optional.of(account));
			when(mapper.mapFromDomain(account)).thenReturn(dto);

			mockMvc.perform(get("/accounts/" + account.getId() + "/statement"))
					.andExpect(status().isOk())
					.andExpect(view().name("client/account-statement"))
					.andExpect(model().attribute("account", dto));
		}

		@Test
		void rendersDetailsWithMappedAccount() throws Exception {
			ClientAccount account = TestFixtures.clientAccount("1000000001", Currency.USD);
			ClientAccountDto dto = new ClientAccountDto();

			when(service.getClientAccount(TestFixtures.PARTICIPANT_ID, account.getId()))
					.thenReturn(Optional.of(account));
			when(mapper.mapFromDomain(account)).thenReturn(dto);

			mockMvc.perform(get("/accounts/" + account.getId() + "/details"))
					.andExpect(status().isOk())
					.andExpect(view().name("client/account-details"))
					.andExpect(model().attribute("account", dto));
		}

		@Test
		void unlinkedAccountStatementRedirectsToAccountsWithFlashAndNeverRenders() throws Exception {
			// The old guard reassigned the ModelAndView PARAMETER on the empty branch — dead code — so
			// the statement template rendered with no "account" and 500'd on account.mask. The fixed
			// controller must return the redirect with a flash toast instead. "Not found" also avoids
			// revealing that the id belongs to another client.
			when(service.getClientAccount(TestFixtures.PARTICIPANT_ID, "foreign-account-id"))
					.thenReturn(Optional.empty());

			mockMvc.perform(get("/accounts/foreign-account-id/statement"))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/accounts"))
					.andExpect(flash().attribute("flashError", "Account not found"));

			verify(mapper, never()).mapFromDomain(any(ClientAccount.class));
		}

		@Test
		void unlinkedAccountDetailsRedirectsToAccountsWithFlash() throws Exception {
			when(service.getClientAccount(TestFixtures.PARTICIPANT_ID, "foreign-account-id"))
					.thenReturn(Optional.empty());

			mockMvc.perform(get("/accounts/foreign-account-id/details"))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/accounts"))
					.andExpect(flash().attribute("flashError", "Account not found"));
		}
	}
}
