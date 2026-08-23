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
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientTransferControllerTest {

	@Mock private ClientAccountMapper  accountMapper;
	@Mock private ClientAccountService accountService;
	@Mock private ParticipantService   participantService;
	@Mock private AuthProfileService   authProfileService;
	@Mock private BeneficiaryService   beneficiaryService;
	@Mock private BeneficiaryMapper    beneficiaryMapper;
	@Mock private ServiceConfig        serviceConfig;
	@Mock private ClientFeatureService clientFeatureService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientTransferController(accountMapper, accountService,
				participantService, authProfileService, beneficiaryService, beneficiaryMapper, serviceConfig,
				clientFeatureService)).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("GET /transfer/{type}")
	class TransferPage {

		@Test
		void staleParticipantRedirectsToAccountsInsteadOfThrowing() throws Exception {
			// A session whose participant id no longer resolves (e.g. soft-deleted mid-session) used to
			// fall through to participantOptional.get() and 500. The guard must redirect to /accounts —
			// WITHOUT a trailing slash: PathPatternParser does not match "/accounts/" to the handler.
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INTERNAL_TRANSFER))
					.thenReturn(true);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.empty());

			mockMvc.perform(get("/transfer/internal"))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/accounts"));
		}

		@Test
		void withdrawnFeatureRedirectsHomeWithToast() throws Exception {
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INTERNAL_TRANSFER))
					.thenReturn(false);

			mockMvc.perform(get("/transfer/internal"))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/"))
					.andExpect(flash().attribute("flashError",
							"Internal transfers are not available on your profile."));
		}
	}
}
