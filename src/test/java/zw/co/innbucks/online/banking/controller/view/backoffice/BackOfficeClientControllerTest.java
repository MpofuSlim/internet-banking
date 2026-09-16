package zw.co.innbucks.online.banking.controller.view.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.DebtorSupplierService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.PermissionService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ExtendWith(MockitoExtension.class)
class BackOfficeClientControllerTest {

	private static final String CORPORATE_ID = "860251a7-7d1b-4c5d-89b5-715921357c32";

	@Mock private ParticipantService      participantService;
	@Mock private PermissionService       permissionService;
	@Mock private UserService             userService;
	@Mock private BeneficiaryService      beneficiaryService;
	@Mock private StandingOrderService    standingOrderService;
	@Mock private ParticipantMapper       participantMapper;
	@Mock private UserMapper              userMapper;
	@Mock private BeneficiaryMapper       beneficiaryMapper;
	@Mock private StandingOrderMapper     standingOrderMapper;
	@Mock private ClientAccountService    clientAccountService;
	@Mock private ClientFeatureService    clientFeatureService;
	@Mock private ClientAccountMapper     clientAccountMapper;
	@Mock private ClientAccountRepository clientAccountRepository;
	@Mock private DebtorSupplierService   debtorSupplierService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new BackOfficeClientController(participantService, permissionService, userService,
						beneficiaryService, standingOrderService, participantMapper, userMapper,
						beneficiaryMapper, standingOrderMapper, clientAccountService,
						clientFeatureService, clientAccountMapper, clientAccountRepository,
						debtorSupplierService)).build();
	}

	@Nested
	@DisplayName("GET /back-office/clients/corporates/{id}/invoice-discounting")
	class CorporateInvoiceDiscountingTab {

		/**
		 * Regression guard. This mapping was added with the feature, then silently dropped in a
		 * develop merge: the tab in fragments/corporate-client kept linking to the URL and
		 * SecurityConfig kept guarding it, but no handler served it, so the credit team's only
		 * route to supplier and debtor limits answered 404. Nothing failed the build, because
		 * nothing asserted the route existed. This does.
		 */
		@Test
		void servesTheInvoiceDiscountingTabForACorporate() throws Exception {
			when(participantService.get(CORPORATE_ID))
					.thenReturn(Optional.of(TestFixtures.participant(AuthType.BASIC)));
			when(participantMapper.mapFromDomain(any())).thenReturn(new ParticipantDto());

			mockMvc.perform(get("/back-office/clients/corporates/{id}/invoice-discounting", CORPORATE_ID))
					.andExpect(status().isOk())
					.andExpect(view().name("backoffice/client/corporate-invoice-discounting"))
					// the template reads limits, bank client id and the debtor toggle off "client";
					// without it the page renders blank controls and a save wipes the facility ids
					.andExpect(model().attributeExists("client"))
					// the rate fields pre-fill from the anchors' suggestions; the template indexes
					// the list, so it must be present (empty is fine) or the page 500s
					.andExpect(model().attributeExists("supplierRateSuggestions"));
		}
	}
}
