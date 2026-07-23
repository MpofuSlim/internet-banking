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
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestMapper;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class ClientServiceRequestControllerTest {

	@Mock private ClientAccountMapper accountMapper;
	@Mock private ClientAccountService accountService;
	@Mock private ServiceRequestMapper serviceRequestMapper;
	@Mock private ServiceRequestService serviceRequestService;
	@Mock private ClientFeatureService clientFeatureService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientServiceRequestController(
				accountMapper, accountService, serviceRequestMapper, serviceRequestService, clientFeatureService)).build();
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
	void unknownRequestRedirectsToListWithFlash() throws Exception {
		when(serviceRequestService.get("req-1")).thenReturn(Optional.empty());

		mockMvc.perform(get("/service-requests/req-1"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/service-requests"))
				.andExpect(flash().attribute("flashError", "Service request not found"));
	}

	@Test
	void foreignRequestRedirectsAndIsNeverRendered() throws Exception {
		// Belongs to a different client than the signed-in user (see MockSecurityContext default). Treated
		// as "not found" — redirected, never mapped, and no 403-vs-404 signal that reveals it exists.
		ServiceRequest foreign = ServiceRequest.builder().clientId("some-other-client").build();
		when(serviceRequestService.get("req-1")).thenReturn(Optional.of(foreign));

		mockMvc.perform(get("/service-requests/req-1"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/service-requests"))
				.andExpect(flash().attribute("flashError", "Service request not found"));

		verify(serviceRequestMapper, never()).mapFromDomain(any(ServiceRequest.class));
	}
}
