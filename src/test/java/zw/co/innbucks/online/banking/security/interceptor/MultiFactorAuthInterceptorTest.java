package zw.co.innbucks.online.banking.security.interceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MultiFactorAuthInterceptor")
class MultiFactorAuthInterceptorTest {

	private final MultiFactorAuthInterceptor interceptor = new MultiFactorAuthInterceptor();

	private MockHttpServletRequest  request;
	private MockHttpServletResponse response;

	@BeforeEach
	void setUp() {
		request = new MockHttpServletRequest();
		response = new MockHttpServletResponse();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Test
	void anonymousTrafficPassesThrough() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
	}

	@Test
	void twoFactorUserWhoHasNotPassedTheChallengeIsSentToIt() throws Exception {
		var user = TestFixtures.authenticatedUser();   // 2FA enabled by default
		user.setTwoFactorAuthEnabled(true);
		MockSecurityContext.setCurrentUser(user);
		// no "multiFactorAuthenticated" attribute on the session — the challenge has not been answered

		boolean proceed = interceptor.preHandle(request, response, new Object());

		assertThat(proceed).isFalse();
		assertThat(response.getRedirectedUrl()).isEqualTo("/auth/multi-factor-auth");
	}

	@Test
	void twoFactorUserWhoHasPassedTheChallengeProceeds() throws Exception {
		var user = TestFixtures.authenticatedUser();
		user.setTwoFactorAuthEnabled(true);
		MockSecurityContext.setCurrentUser(user);
		request.getSession().setAttribute("multiFactorAuthenticated", "true");

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		assertThat(response.getRedirectedUrl()).isNull();
	}

	@Test
	void userWithoutTwoFactorIsNotBouncedToTheChallenge() throws Exception {
		// The guard exists precisely for this: without the isTwoFactorAuthEnabled() check, a user who has
		// no challenge to answer would be redirected to it forever.
		var user = TestFixtures.authenticatedUser();
		user.setTwoFactorAuthEnabled(false);
		MockSecurityContext.setCurrentUser(user);

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		assertThat(response.getRedirectedUrl()).isNull();
	}

	@Test
	void authenticatedButUnrecognisedPrincipalIsLoggedOut() throws Exception {
		// Authenticated, not anonymous, but the principal is not an AuthenticatedUser — a session we cannot
		// reason about. Fail closed rather than wave it through.
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
				"someone", "n/a", List.of(new SimpleGrantedAuthority("ROLE_CLIENT"))));

		boolean proceed = interceptor.preHandle(request, response, new Object());

		assertThat(proceed).isFalse();
		assertThat(response.getRedirectedUrl()).isEqualTo("/auth/login");
	}
}
