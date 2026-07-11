package zw.co.innbucks.online.banking.controller.view.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.mapper.BatchMapper;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class ClientBatchPaymentControllerTest {

	@Mock private BatchMapper batchMapper;
	@Mock private BatchService batchService;
	@Mock private ClientAccountMapper accountMapper;
	@Mock private ClientAccountService accountService;
	@Mock private TransactionService transactionService;
	@Mock private ClientFeatureService clientFeatureService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientBatchPaymentController(
				batchMapper, batchService, accountMapper, accountService, transactionService, clientFeatureService)).build();
		// The page is feature-gated now; a bare mock returns false and the guard would redirect away,
		// so open the gate and let these tests keep asserting the page itself.
		lenient().when(clientFeatureService.isEnabledForCurrentClient(any(ClientFeature.class)))
				.thenReturn(true);
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Test
	void unknownOrForeignBatchRedirectsToListWithFlash() throws Exception {
		// getClientBatch is client-scoped, so empty covers both "doesn't exist" and "not owned". The flash
		// key is "flashError" (the layout bridge's key) — the old "error" key was never rendered.
		when(batchService.getClientBatch(TestFixtures.PARTICIPANT_ID, "batch-1")).thenReturn(Optional.empty());

		mockMvc.perform(get("/batch-payments/batch-1"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/batch-payments"))
				.andExpect(flash().attribute("flashError", "Batch not found"));
	}
}
