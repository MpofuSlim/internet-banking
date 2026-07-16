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

@DisplayName("TermsAcceptanceInterceptor")
class TermsAcceptanceInterceptorTest {

	private final TermsAcceptanceInterceptor interceptor = new TermsAcceptanceInterceptor();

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
	void userWhoHasNotAcceptedTermsIsSentHomeToAcceptThem() throws Exception {
		var user = TestFixtures.authenticatedUser();
		user.setTermsAccepted(false);
		MockSecurityContext.setCurrentUser(user);

		boolean proceed = interceptor.preHandle(request, response, new Object());

		assertThat(proceed).isFalse();
		assertThat(response.getRedirectedUrl()).isEqualTo("/");
	}

	@Test
	void userWhoHasAcceptedTermsProceeds() throws Exception {
		var user = TestFixtures.authenticatedUser();
		user.setTermsAccepted(true);
		MockSecurityContext.setCurrentUser(user);

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		assertThat(response.getRedirectedUrl()).isNull();
	}

	@Test
	void authenticatedButUnrecognisedPrincipalIsLoggedOut() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
				"someone", "n/a", List.of(new SimpleGrantedAuthority("ROLE_CLIENT"))));

		boolean proceed = interceptor.preHandle(request, response, new Object());

		assertThat(proceed).isFalse();
		assertThat(response.getRedirectedUrl()).isEqualTo("/auth/login");
	}
}
