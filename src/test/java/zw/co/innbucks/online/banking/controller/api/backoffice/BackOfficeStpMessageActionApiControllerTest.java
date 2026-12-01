package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.SecurityConfig;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessageActionDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessagesSummaryDto;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;
import zw.co.innbucks.online.banking.security.handlers.AuditLogoutHandler;
import zw.co.innbucks.online.banking.security.handlers.CustomAuthenticationSuccessHandler;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeStpMessageActionService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The authorization matrix for STP message maker-checker.
 * <p>
 * {@link BackOfficeStpMessageActionApiController} carries NO {@code @PreAuthorize} — the URL
 * matchers in {@link SecurityConfig} are the ENTIRE gate on a money path (an approved resubmit
 * re-sends an RTGS payment to the central bank). Delete or reorder one of those matchers and
 * nothing else in the suite notices, so this test drives the REAL filter chain: the whole
 * {@code springSecurityFilterChain} built from the production {@code SecurityConfig} runs in
 * front of the real controller, with only the services mocked.
 * <p>
 * The 200s are load-bearing, not decoration: they are what proves the 403s below come from the
 * authorization rules and not from an unrelated chain refusal (a missing CSRF token denies with
 * the same 403). If the happy paths pass with the same request-building helper, the refusals are
 * genuine.
 */
class BackOfficeStpMessageActionApiControllerTest {

	private static AnnotationConfigWebApplicationContext context;
	private static MockMvc                               mockMvc;
	private static BackOfficeStpMessageActionService     service;
	private static AuthorizationService                  authorizationService;

	private static final String REQUEST_ID  = "request-1";
	private static final String MESSAGE_ID  = "message-1";
	private static final String ACTION_ID   = "11111111-1111-1111-1111-111111111111";
	private static final String MAKER_ID    = TestFixtures.USER_ID;

	// A signed-in back office user with no STP permission at all — the teller who should never
	// reach the resubmit queue. Deliberately NOT permission-less: an empty authority set would be
	// refused by the back office backstop, which would prove nothing about the STP rules.
	private static final SystemPermission[] NO_STP_PERMISSIONS = {SystemPermission.TRANSFER_VIEW};
	private static final SystemPermission[] VIEW_ONLY          = {SystemPermission.STP_MESSAGES_VIEW};
	private static final SystemPermission[] MAKER              = {SystemPermission.STP_MESSAGES_VIEW,
			SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE};
	private static final SystemPermission[] CHECKER            = {SystemPermission.STP_MESSAGES_VIEW,
			SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE};
	private static final SystemPermission[] REPAIR_MAKER       = {SystemPermission.STP_MESSAGES_VIEW,
			SystemPermission.STP_MESSAGE_REPAIR_INITIATE};
	private static final SystemPermission[] REPAIR_CHECKER     = {SystemPermission.STP_MESSAGES_VIEW,
			SystemPermission.STP_MESSAGE_REPAIR_APPROVE};
	private static final SystemPermission[] REPROCESS_MAKER    = {SystemPermission.STP_MESSAGES_VIEW,
			SystemPermission.STP_MESSAGE_REPROCESS_INITIATE};
	private static final SystemPermission[] REPROCESS_CHECKER  = {SystemPermission.STP_MESSAGES_VIEW,
			SystemPermission.STP_MESSAGE_REPROCESS_APPROVE};
	private static final SystemPermission[] ADMIN              = {SystemPermission.ROLE_ADMIN};

	@BeforeAll
	static void bootTheRealFilterChain() {

		context = new AnnotationConfigWebApplicationContext();
		context.setServletContext(new MockServletContext());
		context.register(FilterChainTestConfig.class);
		context.refresh();

		service = context.getBean(BackOfficeStpMessageActionService.class);
		authorizationService = context.getBean(AuthorizationService.class);

		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.addFilters(context.getBean("springSecurityFilterChain", Filter.class))
				.build();
	}

	@AfterAll
	static void closeContext() {
		context.close();
	}

	@BeforeEach
	void stubEveryServiceCall() throws Exception {

		reset(service, authorizationService);

		when(service.requestResubmit(anyString(), anyString()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		when(service.requestRepair(anyString(), anyString(), any()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		when(service.requestReprocess(anyString(), anyString()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		when(service.initiateApproval(anyString()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
		when(service.processApproval(any())).thenReturn(new StpMessageActionRequest());
		when(service.cancel(anyString())).thenReturn(new StpMessageActionRequest());
		when(service.toDto(any())).thenReturn(StpMessageActionDto.builder().id(REQUEST_ID).build());
		when(service.getPendingForMessage(anyString())).thenReturn(Optional.empty());
		when(service.getPendingForMessages(any())).thenReturn(List.of());
		when(service.getSummary()).thenReturn(StpMessagesSummaryDto.builder().build());
		when(authorizationService.resendActionToken(any(), anyBoolean()))
				.thenReturn(ActionResponseDto.builder().responseCode("00").build());
	}

	@AfterEach
	void clearMocks() {
		reset(service, authorizationService);
	}

	// ---------------------------------------------------------------- endpoints

	/** One mutating endpoint of the maker-checker surface, plus the authority its rule demands. */
	private record MutatingEndpoint(String name, SystemPermission required,
	                                Supplier<MockHttpServletRequestBuilder> request) {

		@Override
		public String toString() {
			return name;
		}
	}

	private static MutatingEndpoint resubmit() {
		return new MutatingEndpoint("POST messages/{id}/resubmit",
				SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE,
				() -> post("/api/back-office/stp/messages/" + MESSAGE_ID + "/resubmit")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"The bank rejected the original send\"}"));
	}

	private static MutatingEndpoint repair() {
		return new MutatingEndpoint("POST messages/{id}/repair",
				SystemPermission.STP_MESSAGE_REPAIR_INITIATE,
				() -> post("/api/back-office/stp/messages/" + MESSAGE_ID + "/repair")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"The sending bank typo'd the account\","
								+ "\"changes\":{\"beneficiaryAccount\":\"0000999888\"}}"));
	}

	private static MutatingEndpoint reprocess() {
		return new MutatingEndpoint("POST messages/{id}/reprocess",
				SystemPermission.STP_MESSAGE_REPROCESS_INITIATE,
				() -> post("/api/back-office/stp/messages/" + MESSAGE_ID + "/reprocess")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"Core banking blip confirmed\"}"));
	}

	private static MutatingEndpoint cancel() {
		return new MutatingEndpoint("POST message-actions/{id}/cancel",
				SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE,
				() -> post("/api/back-office/stp/message-actions/" + REQUEST_ID + "/cancel"));
	}

	private static MutatingEndpoint initiateApproval() {
		return new MutatingEndpoint("POST message-actions/initiate/approval",
				SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
				() -> post("/api/back-office/stp/message-actions/initiate/approval")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"requestId\":\"" + REQUEST_ID + "\"}"));
	}

	private static MutatingEndpoint approve() {
		return new MutatingEndpoint("POST message-actions/approve",
				SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
				() -> post("/api/back-office/stp/message-actions/approve")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF1234\","
								+ "\"resourceId\":\"" + REQUEST_ID + "\"}"));
	}

	private static MutatingEndpoint reject() {
		return new MutatingEndpoint("POST message-actions/reject",
				SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
				() -> post("/api/back-office/stp/message-actions/reject")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"requestId\":\"" + REQUEST_ID + "\",\"message\":\"Not needed\"}"));
	}

	private static MutatingEndpoint resendToken() {
		return new MutatingEndpoint("POST message-actions/resend-token",
				SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
				() -> post("/api/back-office/stp/message-actions/resend-token")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF1234\"}"));
	}

	private static MutatingEndpoint resendTokenAlternateChannel() {
		return new MutatingEndpoint("POST message-actions/resendToken/alternateChannel",
				SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE,
				() -> post("/api/back-office/stp/message-actions/resendToken/alternateChannel")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"actionId\":\"" + ACTION_ID + "\",\"reference\":\"REF1234\"}"));
	}

	static Stream<MutatingEndpoint> mutatingEndpoints() {
		return Stream.of(resubmit(), repair(), reprocess(), cancel(), initiateApproval(), approve(),
				reject(), resendToken(), resendTokenAlternateChannel());
	}

	static Stream<MutatingEndpoint> makerEndpoints() {
		return Stream.of(resubmit(), repair(), reprocess(), cancel());
	}

	static Stream<MutatingEndpoint> checkerEndpoints() {
		return Stream.of(initiateApproval(), approve(), reject(), resendToken(),
				resendTokenAlternateChannel());
	}

	// ---------------------------------------------------------------- the matrix

	@Nested
	@DisplayName("no STP permission — every mutation refused")
	class NoStpPermission {

		@ParameterizedTest(name = "{0}")
		@MethodSource("zw.co.innbucks.online.banking.controller.api.backoffice."
				+ "BackOfficeStpMessageActionApiControllerTest#mutatingEndpoints")
		void aBackOfficeUserWithoutAnyStpPermissionIsRefused(MutatingEndpoint endpoint) throws Exception {

			mockMvc.perform(authenticated(endpoint.request().get(), MAKER_ID, NO_STP_PERMISSIONS))
					.andExpect(status().isForbidden());

			verifyNoInteractions(service, authorizationService);
		}

		@Test
		void theReadsAreRefusedTooWithoutTheViewPermission() throws Exception {

			mockMvc.perform(authenticated(get("/api/back-office/stp/message-actions/pending")
							.param("swiftMessageId", MESSAGE_ID), MAKER_ID, NO_STP_PERMISSIONS))
					.andExpect(status().isForbidden());
			mockMvc.perform(authenticated(get("/api/back-office/stp/message-actions/summary"),
							MAKER_ID, NO_STP_PERMISSIONS))
					.andExpect(status().isForbidden());

			verifyNoInteractions(service);
		}
	}

	@Nested
	@DisplayName("STP view only — reading never grants a mutation")
	class ViewOnly {

		@ParameterizedTest(name = "{0}")
		@MethodSource("zw.co.innbucks.online.banking.controller.api.backoffice."
				+ "BackOfficeStpMessageActionApiControllerTest#mutatingEndpoints")
		void theViewPermissionAloneCannotMutate(MutatingEndpoint endpoint) throws Exception {

			mockMvc.perform(authenticated(endpoint.request().get(), MAKER_ID, VIEW_ONLY))
					.andExpect(status().isForbidden());

			verifyNoInteractions(service, authorizationService);
		}

		@Test
		void butItStillReads() throws Exception {

			mockMvc.perform(authenticated(get("/api/back-office/stp/message-actions/pending")
							.param("swiftMessageId", MESSAGE_ID), MAKER_ID, VIEW_ONLY))
					.andExpect(status().isOk());
			mockMvc.perform(authenticated(get("/api/back-office/stp/message-actions/pending/ids")
							.param("swiftMessageIds", MESSAGE_ID), MAKER_ID, VIEW_ONLY))
					.andExpect(status().isOk());
			mockMvc.perform(authenticated(get("/api/back-office/stp/message-actions/summary"),
							MAKER_ID, VIEW_ONLY))
					.andExpect(status().isOk());
			// The approval queue is a READ: a view-only officer may see what is outstanding even
			// though they cannot decide it. It rides the same GET matcher as the rest.
			mockMvc.perform(authenticated(get("/api/back-office/stp/message-actions/pending/list"),
							MAKER_ID, VIEW_ONLY))
					.andExpect(status().isOk());

			verify(service).getPendingForMessage(MESSAGE_ID);
			verify(service).getSummary();
			verify(service).getPendingRequests();
		}
	}

	@Nested
	@DisplayName("maker/checker split — neither half may do the other's job")
	class MakerCheckerSplit {

		@ParameterizedTest(name = "maker refused on {0}")
		@MethodSource("zw.co.innbucks.online.banking.controller.api.backoffice."
				+ "BackOfficeStpMessageActionApiControllerTest#checkerEndpoints")
		void theMakerCannotDecide(MutatingEndpoint endpoint) throws Exception {

			mockMvc.perform(authenticated(endpoint.request().get(), MAKER_ID, MAKER))
					.andExpect(status().isForbidden());

			verifyNoInteractions(service, authorizationService);
		}

		@ParameterizedTest(name = "checker refused on {0}")
		@MethodSource("zw.co.innbucks.online.banking.controller.api.backoffice."
				+ "BackOfficeStpMessageActionApiControllerTest#makerEndpoints")
		void theCheckerCannotRaiseOrWithdrawARequest(MutatingEndpoint endpoint) throws Exception {

			mockMvc.perform(authenticated(endpoint.request().get(), "another-user", CHECKER))
					.andExpect(status().isForbidden());

			verifyNoInteractions(service, authorizationService);
		}

		/**
		 * Self-approval, at the layer this test can speak for: the maker holds INITIATE, so the URL
		 * rule alone refuses them on their own request — they never reach the service. The other
		 * half of the defence (a user who somehow holds BOTH authorities) is enforced deeper, in
		 * {@code AuthorizationServiceImpl.authorizeAction}, which returns FORBIDDEN when the
		 * initiator is the one acting; that path belongs to the service tests.
		 */
		@Test
		void theMakerCannotApproveTheirOwnRequest() throws Exception {

			mockMvc.perform(authenticated(approve().request().get(), MAKER_ID, MAKER))
					.andExpect(status().isForbidden());
			mockMvc.perform(authenticated(reject().request().get(), MAKER_ID, MAKER))
					.andExpect(status().isForbidden());

			verify(service, never()).processApproval(any());
		}

		/**
		 * Verb isolation: the three initiate authorities are deliberately separate (least
		 * privilege), so holding one verb's INITIATE must not open another verb's request endpoint.
		 */
		@Test
		void oneVerbsInitiateDoesNotOpenAnotherVerbsEndpoint() throws Exception {

			// A resubmit maker cannot raise the inbound verbs...
			mockMvc.perform(authenticated(repair().request().get(), MAKER_ID, MAKER))
					.andExpect(status().isForbidden());
			mockMvc.perform(authenticated(reprocess().request().get(), MAKER_ID, MAKER))
					.andExpect(status().isForbidden());
			// ...a repair maker cannot resubmit or reprocess...
			mockMvc.perform(authenticated(resubmit().request().get(), MAKER_ID, REPAIR_MAKER))
					.andExpect(status().isForbidden());
			mockMvc.perform(authenticated(reprocess().request().get(), MAKER_ID, REPAIR_MAKER))
					.andExpect(status().isForbidden());
			// ...and the safer reprocess authority opens neither of the stronger verbs.
			mockMvc.perform(authenticated(resubmit().request().get(), MAKER_ID, REPROCESS_MAKER))
					.andExpect(status().isForbidden());
			mockMvc.perform(authenticated(repair().request().get(), MAKER_ID, REPROCESS_MAKER))
					.andExpect(status().isForbidden());

			verifyNoInteractions(service, authorizationService);
		}
	}

	@Nested
	@DisplayName("correctly permissioned calls reach the service")
	class HappyPaths {

		@Test
		void theMakerRaisesAResubmit() throws Exception {

			mockMvc.perform(authenticated(resubmit().request().get(), MAKER_ID, MAKER))
					.andExpect(status().isOk());

			verify(service).requestResubmit(MESSAGE_ID, "The bank rejected the original send");
		}

		@Test
		void theMakerWithdrawsTheirRequest() throws Exception {

			mockMvc.perform(authenticated(cancel().request().get(), MAKER_ID, MAKER))
					.andExpect(status().isOk());

			verify(service).cancel(REQUEST_ID);
		}

		@Test
		void theRepairMakerRaisesARepairWithItsProposedChanges() throws Exception {

			mockMvc.perform(authenticated(repair().request().get(), MAKER_ID, REPAIR_MAKER))
					.andExpect(status().isOk());

			verify(service).requestRepair(eq(MESSAGE_ID), eq("The sending bank typo'd the account"),
					eq(java.util.Map.of("beneficiaryAccount", "0000999888")));
		}

		@Test
		void theReprocessMakerRaisesAReprocess() throws Exception {

			mockMvc.perform(authenticated(reprocess().request().get(), MAKER_ID, REPROCESS_MAKER))
					.andExpect(status().isOk());

			verify(service).requestReprocess(MESSAGE_ID, "Core banking blip confirmed");
		}

		/** The decision endpoints are shared — any verb's APPROVE authority reaches them. */
		@Test
		void repairAndReprocessCheckersReachTheSharedDecisionEndpoints() throws Exception {

			mockMvc.perform(authenticated(approve().request().get(), "checker-1", REPAIR_CHECKER))
					.andExpect(status().isOk());
			mockMvc.perform(authenticated(initiateApproval().request().get(), "checker-2", REPROCESS_CHECKER))
					.andExpect(status().isOk());
			mockMvc.perform(authenticated(reject().request().get(), "checker-1", REPAIR_CHECKER))
					.andExpect(status().isOk());
		}

		@Test
		void theCheckerStartsTheApproval() throws Exception {

			mockMvc.perform(authenticated(initiateApproval().request().get(), "checker-1", CHECKER))
					.andExpect(status().isOk());

			verify(service).initiateApproval(REQUEST_ID);
		}

		@Test
		void theCheckerApproves() throws Exception {

			mockMvc.perform(authenticated(approve().request().get(), "checker-1", CHECKER))
					.andExpect(status().isOk());

			verify(service).processApproval(any());
		}

		@Test
		void theCheckerRejects() throws Exception {

			mockMvc.perform(authenticated(reject().request().get(), "checker-1", CHECKER))
					.andExpect(status().isOk());

			verify(service).processApproval(any());
		}

		@Test
		void theCheckerAsksForAFreshCode() throws Exception {

			mockMvc.perform(authenticated(resendToken().request().get(), "checker-1", CHECKER))
					.andExpect(status().isOk());
			mockMvc.perform(authenticated(resendTokenAlternateChannel().request().get(), "checker-1", CHECKER))
					.andExpect(status().isOk());

			verify(authorizationService).resendActionToken(any(), eq(false));
			verify(authorizationService).resendActionToken(any(), eq(true));
		}

		@ParameterizedTest(name = "admin reaches {0}")
		@MethodSource("zw.co.innbucks.online.banking.controller.api.backoffice."
				+ "BackOfficeStpMessageActionApiControllerTest#mutatingEndpoints")
		void theAdminBreakGlassReachesEveryEndpoint(MutatingEndpoint endpoint) throws Exception {

			// Every rule carries the ROLE_ADMIN bypass on purpose; losing it locks the bank out of
			// its own emergency path.
			mockMvc.perform(authenticated(endpoint.request().get(), "admin-1", ADMIN))
					.andExpect(status().isOk());
		}
	}

	// ---------------------------------------------------------------- request plumbing

	/**
	 * A request as the portal's jQuery sends it: an authenticated session, a valid CSRF token, and
	 * the {@code X-Requested-With} header that makes {@code AccessDeniedHandlerImpl} answer 403
	 * rather than redirect to the access-denied page.
	 */
	private static MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder builder,
	                                                           String userId,
	                                                           SystemPermission... permissions) {

		AuthenticatedUser user = TestFixtures.authenticatedUser();
		user.setId(userId);
		user.setAuthorities(Arrays.stream(permissions)
				.map(permission -> new SimpleGrantedAuthority(permission.name()))
				.toList());

		SecurityContext securityContext = new SecurityContextImpl(
				new UsernamePasswordAuthenticationToken(user, "n/a", user.getAuthorities()));

		return builder
				.sessionAttr(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext)
				.sessionAttr(CSRF_SESSION_ATTRIBUTE, CSRF_TOKEN)
				.header(CSRF_TOKEN.getHeaderName(), maskedCsrfToken())
				.header("X-Requested-With", "XMLHttpRequest");
	}

	private static final String CSRF_SESSION_ATTRIBUTE =
			HttpSessionCsrfTokenRepository.class.getName().concat(".CSRF_TOKEN");

	private static final CsrfToken CSRF_TOKEN =
			new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "stp-action-test-csrf-token");

	/**
	 * Mirrors {@code XorCsrfTokenRequestAttributeHandler}'s BREACH masking — Spring Security's
	 * default since 6.0 — so the sent token resolves back to the one in the session. Without a
	 * valid token CSRF denies with the same 403 as an authority failure, and the whole matrix
	 * below would pass while proving nothing.
	 */
	private static String maskedCsrfToken() {

		byte[] token = CSRF_TOKEN.getToken().getBytes(StandardCharsets.UTF_8);
		byte[] random = new byte[token.length];
		new SecureRandom().nextBytes(random);

		byte[] combined = new byte[token.length * 2];
		System.arraycopy(random, 0, combined, 0, random.length);
		for (int index = 0; index < token.length; index++) {
			combined[random.length + index] = (byte) (token[index] ^ random[index]);
		}
		return Base64.getUrlEncoder().encodeToString(combined);
	}

	/**
	 * The production {@link SecurityConfig} on top of a bare MVC context: real filter chain, real
	 * controller, mocked collaborators. Nothing here may weaken the chain — the point is that the
	 * rules under test are the ones that ship.
	 */
	@Configuration
	@EnableWebMvc
	@Import(SecurityConfig.class)
	static class FilterChainTestConfig {

		@Bean
		ServiceConfig serviceConfig() {
			return new ServiceConfig();
		}

		@Bean
		UserDetailsService userDetailsService() {
			return mock(UserDetailsService.class);
		}

		@Bean
		CustomAuthenticationSuccessHandler authenticationSuccessHandler() {
			return mock(CustomAuthenticationSuccessHandler.class);
		}

		@Bean
		RequestCache requestCache() {
			return new HttpSessionRequestCache();
		}

		@Bean
		AuditEventPublisher auditEventPublisher() {
			return mock(AuditEventPublisher.class);
		}

		// The real one: with staff-only off (a fresh ServiceConfig) it lets every sign-in through untouched.
		@Bean
		zw.co.innbucks.online.banking.security.StaffOnlyGate staffOnlyGate(ServiceConfig serviceConfig) {
			return new zw.co.innbucks.online.banking.security.StaffOnlyGate(serviceConfig,
					mock(zw.co.innbucks.online.banking.service.ParticipantService.class));
		}

		@Bean
		AuditLogoutHandler auditLogoutHandler() {
			return mock(AuditLogoutHandler.class);
		}

		@Bean
		BackOfficeStpMessageActionService backOfficeStpMessageActionService() {
			return mock(BackOfficeStpMessageActionService.class);
		}

		@Bean
		AuthorizationService authorizationService() {
			return mock(AuthorizationService.class);
		}

		@Bean
		BackOfficeStpMessageActionApiController backOfficeStpMessageActionApiController(
				BackOfficeStpMessageActionService service, AuthorizationService authorizationService) {
			return new BackOfficeStpMessageActionApiController(service, authorizationService);
		}
	}
}
