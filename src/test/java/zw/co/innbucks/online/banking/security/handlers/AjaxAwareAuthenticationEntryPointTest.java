package zw.co.innbucks.online.banking.security.handlers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The split that lets an AJAX caller learn WHY its session ended. A browser navigation can simply be
 * redirected to the login page; an XHR follows that 302 silently and hands its success callback the
 * login page's HTML, so it gets 401 JSON naming the login URL for the frontend to navigate to instead.
 * The reason (timeout / concurrent eviction / sign-out) is asserted server-side ONLY — the frontend
 * must never guess it.
 */
@DisplayName("AjaxAwareAuthenticationEntryPoint")
class AjaxAwareAuthenticationEntryPointTest {

	private static final String LOGIN_URL = "/auth/login?error=unauth";

	private AjaxAwareAuthenticationEntryPoint entryPoint;
	private MockHttpServletRequest            request;
	private MockHttpServletResponse           response;

	@BeforeEach
	void setUp() {
		entryPoint = new AjaxAwareAuthenticationEntryPoint(LOGIN_URL);
		request = new MockHttpServletRequest();
		response = new MockHttpServletResponse();
	}

	@Test
	void browserNavigationIsRedirectedToTheLoginPage() throws Exception {
		entryPoint.commence(request, response, new InsufficientAuthenticationException("not signed in"));

		assertThat(response.getRedirectedUrl()).isEqualTo(LOGIN_URL);
	}

	@Test
	void ajaxCallGets401JsonCarryingTheLoginUrlInsteadOfA302() throws Exception {
		request.addHeader("X-Requested-With", "XMLHttpRequest");

		entryPoint.commence(request, response, new InsufficientAuthenticationException("not signed in"));

		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(response.getRedirectedUrl()).isNull();
		assertThat(response.getContentType()).isEqualTo("application/json");
		assertThat(response.getContentAsString()).contains("\"redirect\":\"" + LOGIN_URL + "\"");
	}

	@Test
	void ajaxDetectionKeysOnTheXRequestedWithHeaderAlone() {
		assertThat(AjaxAwareAuthenticationEntryPoint.isAjaxRequest(request)).isFalse();

		request.addHeader("X-Requested-With", "XMLHttpRequest");
		assertThat(AjaxAwareAuthenticationEntryPoint.isAjaxRequest(request)).isTrue();
	}
}
