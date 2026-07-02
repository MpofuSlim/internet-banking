package zw.co.innbucks.online.banking.controller.view.client;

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
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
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

			when(service.get(tx.getId())).thenReturn(Optional.of(tx));
			// pass-through: the on-demand TT details attach is a no-op for non-TT transactions
			when(service.withTelegraphicTransferDetails(tx)).thenReturn(tx);
			when(mapper.mapFromDomain(tx)).thenReturn(dto);

			mockMvc.perform(get("/transactions/" + tx.getId()))
					.andExpect(status().isOk())
					.andExpect(view().name("client/transaction-details"))
					.andExpect(model().attribute("transaction", dto));
		}
	}
}
