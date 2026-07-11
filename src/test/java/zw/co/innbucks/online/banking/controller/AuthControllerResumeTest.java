package zw.co.innbucks.online.banking.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.service.SecurityService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * Guards the session-resume contract of {@code GET /auth/resume}.
 * <p>
 * The half-authenticated case is the one that matters: /auth/** is permitAll and is excluded from
 * MultiFactorAuthInterceptor, so a user parked at the MFA challenge can reach this endpoint. If it
 * consumed their saved request they would be sent to the dashboard after finishing MFA — silently
 * reintroducing the bug this endpoint exists to fix.
 */
@ExtendWith(MockitoExtension.class)
class AuthControllerResumeTest {

	private static final String DEEP_PAGE = "http://localhost:7095/transactions/abc-123";

	@Mock private SecurityService securityService;
	@Mock private RequestCache    requestCache;
	@Mock private SavedRequest    savedRequest;

	private MockMvc         mockMvc;
	private MockHttpSession session;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(securityService, requestCache)).build();
		session = new MockHttpSession();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private void multiFactorPassed() {
		session.setAttribute("multiFactorAuthenticated", "true");
	}

	@Nested
	@DisplayName("fully authenticated")
	class FullyAuthenticated {

		@Test
		@DisplayName("returns the user to the page they were bounced from")
		void resumesSavedPage() throws Exception {

			multiFactorPassed();
			when(savedRequest.getRedirectUrl()).thenReturn(DEEP_PAGE);
			when(requestCache.getRequest(any(HttpServletRequest.class), any(HttpServletResponse.class)))
					.thenReturn(savedRequest);

			mockMvc.perform(get("/auth/resume").session(session))
					.andExpect(redirectedUrl(DEEP_PAGE));

			verify(requestCache).removeRequest(any(HttpServletRequest.class), any(HttpServletResponse.class));
		}

		@Test
		@DisplayName("falls back to the dashboard when there is nothing to resume")
		void fallsBackToDashboard() throws Exception {

			multiFactorPassed();
			when(requestCache.getRequest(any(HttpServletRequest.class), any(HttpServletResponse.class)))
					.thenReturn(null);

			mockMvc.perform(get("/auth/resume").session(session))
					.andExpect(redirectedUrl("/"));
		}
	}

	@Nested
	@DisplayName("multi-factor auth still pending")
	class MultiFactorPending {

		@Test
		@DisplayName("is sent back to the challenge, NOT to the protected page")
		void doesNotResume() throws Exception {

			mockMvc.perform(get("/auth/resume").session(session))
					.andExpect(redirectedUrl("/auth/multi-factor-auth"));
		}

		@Test
		@DisplayName("leaves the saved request intact so it survives until MFA completes")
		void doesNotConsumeSavedRequest() throws Exception {

			mockMvc.perform(get("/auth/resume").session(session));

			verify(requestCache, never())
					.removeRequest(any(HttpServletRequest.class), any(HttpServletResponse.class));
		}
	}

	@Nested
	@DisplayName("not authenticated")
	class NotAuthenticated {

		@Test
		@DisplayName("is sent to login and resumes nothing")
		void redirectsToLogin() throws Exception {

			MockSecurityContext.clear();

			mockMvc.perform(get("/auth/resume").session(session))
					.andExpect(redirectedUrl("/auth/login"));

			verify(requestCache, never())
					.removeRequest(any(HttpServletRequest.class), any(HttpServletResponse.class));
		}
	}
}
