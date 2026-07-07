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
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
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
class ClientTransactionControllerTest {

	@Mock private TransactionService service;
	@Mock private TransactionMapper mapper;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientTransactionController(service, mapper)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET /transactions")
	class Index {

		@Test
		void rendersClientTransactionsList() throws Exception {
			mockMvc.perform(get("/transactions"))
					.andExpect(status().isOk())
					.andExpect(view().name("client/transactions"));
		}
	}

	@Nested
	@DisplayName("GET /transactions/{id}")
	class Details {

		@Test
		void rendersDetailsWithMappedTransaction() throws Exception {
			Transaction tx = TestFixtures.transferTransaction();
			TransactionDto dto = new TransactionDto();
			dto.setReference("REF-1");

			// Lookup is scoped to the signed-in client's participant id (see MockSecurityContext).
			when(service.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId())).thenReturn(Optional.of(tx));
			// pass-through: the on-demand TT details attach is a no-op for non-TT transactions
			when(service.withTelegraphicTransferDetails(tx)).thenReturn(tx);
			when(mapper.mapFromDomain(tx)).thenReturn(dto);

			mockMvc.perform(get("/transactions/" + tx.getId()))
					.andExpect(status().isOk())
					.andExpect(view().name("client/transaction-details"))
					.andExpect(model().attribute("transaction", dto));
		}

		@Test
		void anotherClientsTransactionRedirectsToListWithFlashAndNeverRenders() throws Exception {
			// IDOR guard: a transaction that doesn't belong to the signed-in client resolves to empty
			// under the scoped lookup, so the controller redirects back to the list with a "not found"
			// flash toast (no bare error page, no leak that the id exists) and never maps the foreign row.
			Transaction tx = TestFixtures.transferTransaction();

			// The old unscoped get() WOULD have resolved (and leaked) this foreign row; the scoped
			// lookup must not. Stubbing both proves the controller now takes the scoped path —
			// lenient because the fixed code never calls get().
			lenient().when(service.get(tx.getId())).thenReturn(Optional.of(tx));
			when(service.getClientTransaction(TestFixtures.PARTICIPANT_ID, tx.getId())).thenReturn(Optional.empty());

			mockMvc.perform(get("/transactions/" + tx.getId()))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/transactions"))
					.andExpect(flash().attribute("flashError", "Transaction not found"));

			verify(mapper, never()).mapFromDomain(any(Transaction.class));
		}
	}
}
