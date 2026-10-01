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
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The VIEW half of every client feature gate, in one place.
 *
 * <p>The service half (refusing the request) is covered by the service tests and is what actually enforces
 * the matrix — hiding is never security. This pins the other half: reaching a withdrawn feature by direct
 * URL must send the client home with a toast, not render the page. Without the guard a client can fill in a
 * whole transfer and only be refused on submit, and the page's own model-building runs against a feature the
 * client is not entitled to.
 *
 * <p>The flash key is {@code flashError} deliberately — the layout bridges {@code flashError}/{@code
 * flashSuccess} to the toaster, and a bare {@code error} attribute is silently dropped. Asserting the key is
 * the only way that stays true, since a wrong key fails invisibly at runtime.
 */
@ExtendWith(MockitoExtension.class)
class ClientFeatureGuardTest {

	@Mock private ClientAccountMapper     accountMapper;
	@Mock private ClientAccountService    accountService;
	@Mock private ClientAccountRepository accountRepository;
	@Mock private ParticipantService      participantService;
	@Mock private AuthProfileService      authProfileService;
	@Mock private BeneficiaryService      beneficiaryService;
	@Mock private BeneficiaryMapper       beneficiaryMapper;
	@Mock private StandingOrderService    standingOrderService;
	@Mock private StandingOrderMapper     standingOrderMapper;
	@Mock private UserProfileAccessService profileAccessService;
	@Mock private ServiceConfig           serviceConfig;
	@Mock private ClientFeatureService    clientFeatureService;
	@Mock private SystemSettingService    systemSettingService;
	@Mock private InvoiceMapper           invoiceMapper;
	@Mock private InvoiceDiscountingService invoiceService;

	@BeforeEach
	void setUp() {
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	/**
	 * Every guarded page refuses the same way, so the assertion is shared rather than retyped nine times.
	 *
	 * <p>{@code verb} is passed in because the message agrees with its label: the transfer and beneficiary
	 * pages read "Internal transfers ARE not available", the payment pages "Airtime IS not available". That
	 * is deliberate copy, not drift — a single hardcoded verb here would force one of them to read wrong.
	 */
	private void assertRedirectedHomeWithToast(MockMvc mockMvc, String url, String label, String verb)
			throws Exception {

		mockMvc.perform(get(url))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"))
				.andExpect(flash().attribute("flashError",
						label + " " + verb + " not available on your profile."));
	}

	private void assertRedirectedHomeWithToast(MockMvc mockMvc, String url, String label) throws Exception {
		assertRedirectedHomeWithToast(mockMvc, url, label, "are");
	}

	@Nested
	@DisplayName("transfer pages")
	class Transfers {

		private MockMvc mockMvc;

		@BeforeEach
		void setUp() {
			mockMvc = MockMvcBuilders.standaloneSetup(new ClientTransferController(
					accountMapper, accountService, participantService, authProfileService,
					beneficiaryService, beneficiaryMapper, serviceConfig, clientFeatureService)).build();
			// Default everything closed; each test opens nothing, so the guard is what runs. Nothing else is
			// stubbed on purpose — if a guard ever stops short-circuiting, the page build NPEs rather than
			// quietly passing.
			lenient().when(clientFeatureService.isEnabledForCurrentClient(any(ClientFeature.class)))
					.thenReturn(false);
		}

		@Test
		void internalTransfersOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/transfer/internal", "Internal transfers");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.INTERNAL_TRANSFER);
		}

		@Test
		void rtgsOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/transfer/rtgs", "RTGS transfers");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.RTGS);
		}

		@Test
		void ownAccountOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/transfer/own", "Own account transfers");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.OWN_ACCOUNT_TRANSFER);
		}

		@Test
		void zipitOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/transfer/zipit", "ZIPIT transfers");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.ZIPIT);
		}

		@Test
		@DisplayName("telegraphic is the one shipping dark — its guard is what keeps it unreachable")
		void telegraphicOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/transfer/telegraphic", "Telegraphic transfers");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.TELEGRAPHIC_TRANSFER);
		}
	}

	@Nested
	@DisplayName("payment pages")
	class Payments {

		private MockMvc mockMvc;

		@BeforeEach
		void setUp() {
			mockMvc = MockMvcBuilders.standaloneSetup(new ClientPaymentController(
					accountMapper, accountService, participantService,
					serviceConfig, clientFeatureService, systemSettingService)).build();
			lenient().when(clientFeatureService.isEnabledForCurrentClient(any(ClientFeature.class)))
					.thenReturn(false);
		}

		@Test
		void airtimeOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/payment/airtime", "Airtime", "is");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.AIRTIME);
		}

		@Test
		@DisplayName("ZIMRA domestic tax is gated on its OWN feature, not customs duty")
		void zimraDomesticOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/payment/zimra/domestic", "ZIMRA domestic tax", "is");
			// The split exists so the two ZIMRA products toggle independently; reading the wrong constant
			// here would tie them back together without any test noticing.
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX);
			verify(clientFeatureService, never())
					.isEnabledForCurrentClient(ClientFeature.ZIMRA_CUSTOMS_DUTY);
		}

		@Test
		void zimraCustomsOffRedirectsHome() throws Exception {
			assertRedirectedHomeWithToast(mockMvc, "/payment/zimra/customs", "ZIMRA customs duty", "is");
			verify(clientFeatureService).isEnabledForCurrentClient(ClientFeature.ZIMRA_CUSTOMS_DUTY);
			verify(clientFeatureService, never())
					.isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX);
		}
	}

	/**
	 * The ZIMRA tax accounts page has THREE guards that all send the visitor home with the same toast —
	 * feature, client type and permission — because the nav entry is hidden on exactly those three
	 * conditions, and a page that answered a 403 to a non-initiator would be a door onto a wall.
	 */
	@Nested
	@DisplayName("ZIMRA tax accounts (client self-registration)")
	class ZimraRegistration {

		private MockMvc mockMvc;

		@BeforeEach
		void setUp() {
			mockMvc = MockMvcBuilders.standaloneSetup(new ClientZimraController(
					accountMapper, accountService, participantService, clientFeatureService)).build();
		}

		private zw.co.innbucks.online.banking.domain.model.Participant corporate() {
			var participant = TestFixtures.participant(zw.co.innbucks.online.banking.domain.enums.AuthType.BASIC);
			participant.setParticipantType(zw.co.innbucks.online.banking.domain.enums.ParticipantType.CORPORATE);
			return participant;
		}

		@Test
		void featureOffRedirectsHome() throws Exception {
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX)).thenReturn(false);

			assertRedirectedHomeWithToast(mockMvc, "/payment/zimra/registration", "ZIMRA tax registration", "is");
			verify(participantService, never()).get(any());
		}

		@Test
		void individualIsRedirectedHome() throws Exception {
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX)).thenReturn(true);
			var individual = corporate();
			individual.setParticipantType(zw.co.innbucks.online.banking.domain.enums.ParticipantType.INDIVIDUAL);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(java.util.Optional.of(individual));

			assertRedirectedHomeWithToast(mockMvc, "/payment/zimra/registration", "ZIMRA tax registration", "is");
			verify(accountService, never()).getZimraEligibleAccounts(any());
		}

		@Test
		void approveOnlyUserIsRedirectedHome() throws Exception {
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX)).thenReturn(true);
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(java.util.Optional.of(corporate()));
			MockSecurityContext.setUserWithPermissions(
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT,
					zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);

			assertRedirectedHomeWithToast(mockMvc, "/payment/zimra/registration", "ZIMRA tax registration", "is");
			verify(accountService, never()).getZimraEligibleAccounts(any());
		}

		@Test
		void corporateInitiatorSeesThePageWithTheEligibleAccounts() throws Exception {
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.ZIMRA_DOMESTIC_TAX)).thenReturn(true);
			var participant = corporate();
			participant.setTin("1001129313");
			when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(java.util.Optional.of(participant));
			when(accountService.getZimraEligibleAccounts(TestFixtures.PARTICIPANT_ID)).thenReturn(java.util.List.of());

			mockMvc.perform(get("/payment/zimra/registration"))
					.andExpect(status().isOk())
					.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.view()
							.name("client/zimra-registration"))
					.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
							.attribute("tin", "1001129313"));
		}
	}

	@Nested
	@DisplayName("beneficiaries and standing orders")
	class BeneficiariesAndStandingOrders {

		@Test
		void beneficiariesOffRedirectsHome() throws Exception {
			var mockMvc = MockMvcBuilders.standaloneSetup(new ClientBeneficiaryController(
					beneficiaryService, beneficiaryMapper, authProfileService, accountService,
					clientFeatureService)).build();
			when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.BENEFICIARIES))
					.thenReturn(false);

			assertRedirectedHomeWithToast(mockMvc, "/beneficiaries", "Beneficiaries");
			// The standalone page refuses outright. Mid-transfer "save beneficiary" is deliberately the
			// opposite — silently skipped, so a declined save never aborts the payment.
			verify(beneficiaryService, never()).getClientBeneficiaries(any());
		}

		@Test
		@DisplayName("the NEW standing order form is guarded too, not just the list")
		void standingOrderFormOffRedirectsHome() throws Exception {
			var mockMvc = MockMvcBuilders.standaloneSetup(new ClientStandingOrderController(
					standingOrderService, standingOrderMapper, authProfileService, accountService,
					clientFeatureService, systemSettingService)).build();
			lenient().when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.STANDING_ORDERS))
					.thenReturn(false);

			// Guarding only the list let a client fill the whole form and be refused on submit.
			assertRedirectedHomeWithToast(mockMvc, "/standing-orders/new", "Standing orders");
			assertRedirectedHomeWithToast(mockMvc, "/standing-orders", "Standing orders");
		}
	}

	@Nested
	@DisplayName("invoice discounting")
	class InvoiceDiscounting {

		private MockMvc mockMvc;

		@BeforeEach
		void setUp() {
			mockMvc = MockMvcBuilders.standaloneSetup(new ClientInvoiceDiscountingController(
					systemSettingService, serviceConfig, invoiceMapper, accountMapper, accountService,
					invoiceService, participantService, clientFeatureService,
					new zw.co.innbucks.online.banking.support.InMemoryFacilityService())).build();
			lenient().when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING))
					.thenReturn(false);
		}

		@Test
		@DisplayName("the list, the wizard and the detail page are all guarded")
		void invoiceDiscountingOffRedirectsHome() throws Exception {

			assertRedirectedHomeWithToast(mockMvc, "/invoice-discounting", "Invoice discounting", "is");
			assertRedirectedHomeWithToast(mockMvc, "/invoice-discounting/new", "Invoice discounting", "is");
			assertRedirectedHomeWithToast(mockMvc, "/invoice-discounting/invoice-1", "Invoice discounting", "is");

			// The matrix guard sits ABOVE the per-client supplier gate: with the feature off, whether this
			// corporate is supplier-enabled is never even asked.
			verify(participantService, never()).get(any());
		}
	}

	@Nested
	@DisplayName("multi-profile access")
	class MultiProfile {

		private MockMvc mockMvc;

		@BeforeEach
		void setUp() {
			mockMvc = MockMvcBuilders.standaloneSetup(
					new ClientProfileController(profileAccessService, clientFeatureService)).build();
		}

		@Test
		@DisplayName("resolved on the user's HOME company, not the profile they are currently acting as")
		void multiProfileOffRedirectsHome() throws Exception {
			// A corporate who switched into an individual profile must not lose the switcher, so the gate
			// reads the HOME participant. Passing the ACTIVE one would strand them with no way back.
			when(clientFeatureService.isEnabled(ClientFeature.MULTI_PROFILE_ACCESS,
					TestFixtures.PARTICIPANT_ID)).thenReturn(false);

			mockMvc.perform(get("/profiles"))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/"))
					.andExpect(flash().attribute("flashError",
							"Multi-profile access is not available on your profile."));

			verify(clientFeatureService).isEnabled(eq(ClientFeature.MULTI_PROFILE_ACCESS),
					eq(TestFixtures.PARTICIPANT_ID));
			verify(profileAccessService, never()).getProfileOverview(any());
		}
	}
}
