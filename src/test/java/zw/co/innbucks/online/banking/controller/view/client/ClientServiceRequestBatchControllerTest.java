package zw.co.innbucks.online.banking.controller.view.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestBatchMapper;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientServiceRequestBatchControllerTest {

	@Mock private ClientAccountMapper accountMapper;
	@Mock private ClientAccountService accountService;
	@Mock private ServiceRequestBatchMapper batchMapper;
	@Mock private ServiceRequestBatchService batchService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new ClientServiceRequestBatchController(accountMapper, accountService, batchMapper, batchService)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Test
	void unknownOrForeignBatchRedirectsToListWithFlash() throws Exception {
		// getClientBatch is client-scoped, so empty covers both "doesn't exist" and "not owned" — the
		// controller redirects to the list with a toast (the old error/404 view name had no template).
		when(batchService.getClientBatch(TestFixtures.PARTICIPANT_ID, "batch-1")).thenReturn(Optional.empty());

		mockMvc.perform(get("/service-request-batches/batch-1"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/service-request-batches"))
				.andExpect(flash().attribute("flashError", "Batch not found"));
	}
}
