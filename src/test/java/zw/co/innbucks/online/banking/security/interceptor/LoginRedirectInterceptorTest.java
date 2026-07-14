package zw.co.innbucks.online.banking.security.interceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("LoginRedirectInterceptor")
class LoginRedirectInterceptorTest {

	private final LoginRedirectInterceptor interceptor = new LoginRedirectInterceptor();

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
	void signedOutVisitorReachesTheLoginPage() throws Exception {
		SecurityContextHolder.clearContext();

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		assertThat(response.getRedirectedUrl()).isNull();
	}

	@Test
	void anonymousVisitorReachesTheLoginPage() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		assertThat(response.getRedirectedUrl()).isNull();
	}

	@Test
	void alreadySignedInUserIsSentHomeAndKeepsTheirSession() throws Exception {
		MockSecurityContext.setDefaultUser();

		boolean proceed = interceptor.preHandle(request, response, new Object());

		assertThat(proceed).isFalse();
		assertThat(response.getRedirectedUrl()).isEqualTo("/");

		// Deliberately NO logout here: JSESSIONID is shared across tabs, so logging out a stale login tab
		// that someone refreshed would kick every other live tab off with it.
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
	}
}
