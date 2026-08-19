package zw.co.innbucks.online.banking.security.interceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;
import zw.co.innbucks.online.banking.service.SessionStatus;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The gate that makes a revocation mean something before the user next chooses to log out. Session auth
 * builds the principal once at login and never looks again, so everything this interceptor does is the
 * difference between "the back office screen says INACTIVE" and "they actually stopped".
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SessionValidityInterceptor")
class SessionValidityInterceptorTest {

	@Mock private ProfileSwitchService profileSwitchService;

	private SessionValidityInterceptor interceptor;
	private MockHttpServletRequest     request;
	private MockHttpServletResponse    response;

	@BeforeEach
	void setUp() {
		interceptor = new SessionValidityInterceptor(profileSwitchService);
		request = new MockHttpServletRequest();
		response = new MockHttpServletResponse();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("unauthenticated traffic")
	class Unauthenticated {

		@Test
		void noAuthenticationPassesStraightThroughWithoutHittingTheDatabase() throws Exception {
			SecurityContextHolder.clearContext();

			assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

			// The login page and static assets must not pay for a re-validation they cannot use.
			verify(profileSwitchService, never()).revalidateSession();
		}

		@Test
		void anonymousUserPassesStraightThroughWithoutHittingTheDatabase() throws Exception {
			SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
					"key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

			assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

			verify(profileSwitchService, never()).revalidateSession();
		}
	}

	@Nested
	@DisplayName("an authenticated session")
	class Authenticated {

		@BeforeEach
		void signIn() {
			MockSecurityContext.setDefaultUser();
		}

		@Test
		void deactivatedOrDeletedAccountEndsTheSessionImmediately() throws Exception {
			when(profileSwitchService.revalidateSession()).thenReturn(SessionStatus.ACCOUNT_INVALID);

			boolean proceed = interceptor.preHandle(request, response, new Object());

			// The emergency stop has to actually stop things: the request dies here, the context is cleared,
			// and they land on the login page told why. Anything less and a deactivated user keeps moving
			// money until they happen to log out.
			assertThat(proceed).isFalse();
			assertThat(response.getRedirectedUrl()).isEqualTo("/auth/login?expired=account");
			assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
		}

		@Test
		void deactivatedAccountOnAnAjaxCallGets401JsonNamingTheLoginUrlInsteadOfA302() throws Exception {
			when(profileSwitchService.revalidateSession()).thenReturn(SessionStatus.ACCOUNT_INVALID);
			request.addHeader("X-Requested-With", "XMLHttpRequest");

			boolean proceed = interceptor.preHandle(request, response, new Object());

			// An XHR follows a 302 silently and swallows the login page as HTML — the user would never
			// see why their session ended. The 401 body carries the login URL for the frontend to
			// navigate to, so the "account no longer active" banner actually shows.
			assertThat(proceed).isFalse();
			assertThat(response.getStatus()).isEqualTo(401);
			assertThat(response.getRedirectedUrl()).isNull();
			assertThat(response.getContentAsString()).contains("/auth/login?expired=account");
			assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
		}

		@Test
		void changedMandateReissuesThePrincipalAndLetsTheRequestProceed() throws Exception {
			when(profileSwitchService.revalidateSession()).thenReturn(SessionStatus.MANDATE_REFRESHED);

			boolean proceed = interceptor.preHandle(request, response, new Object());

			// A revoked permission bites on THIS request — but the user is not thrown out. They stay signed
			// in holding exactly the authority they are now supposed to hold. Kicking them out for an
			// unrelated permission change would be a revocation that punishes the wrong thing.
			assertThat(proceed).isTrue();
			assertThat(response.getRedirectedUrl()).isNull();
			assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
		}

		@Test
		void withdrawnProfileAccessReturnsThemToTheirOwnProfileWithoutEndingTheSession() throws Exception {
			when(profileSwitchService.revalidateSession()).thenReturn(SessionStatus.RETURNED_TO_OWN_PROFILE);

			boolean proceed = interceptor.preHandle(request, response, new Object());

			// Their own profile is somewhere they are always entitled to be. With the feature off there is
			// no switcher to get home with, so ending the session here would strand them instead.
			assertThat(proceed).isTrue();
			assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
		}

		@Test
		void unchangedSessionProceedsUntouched() throws Exception {
			when(profileSwitchService.revalidateSession()).thenReturn(SessionStatus.VALID);

			assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
			assertThat(response.getRedirectedUrl()).isNull();
			assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
		}

		@Test
		void everyAuthenticatedRequestIsRevalidated() throws Exception {
			when(profileSwitchService.revalidateSession()).thenReturn(SessionStatus.VALID);

			interceptor.preHandle(request, response, new Object());
			interceptor.preHandle(request, response, new Object());
			interceptor.preHandle(request, response, new Object());

			// Not cached, not sampled, not once-per-session. The moment this is "optimised" into a cache,
			// a revocation goes back to being a promise that comes true whenever the cache feels like it.
			verify(profileSwitchService, org.mockito.Mockito.times(3)).revalidateSession();
		}
	}
}
