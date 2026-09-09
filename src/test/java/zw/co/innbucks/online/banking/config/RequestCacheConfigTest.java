package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.savedrequest.RequestCache;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the two safety properties of the session-resume cache. Both are invisible at runtime until they
 * break, and each one failing silently reintroduces a bug we have already shipped once.
 */
class RequestCacheConfigTest {

	private RequestCache         requestCache;
	private MockHttpServletResponse response;

	@BeforeEach
	void setUp() {
		requestCache = new RequestCacheConfig().requestCache();
		response = new MockHttpServletResponse();
	}

	private MockHttpServletRequest request(String method, String uri) {
		var request = new MockHttpServletRequest(method, uri);
		request.setServerName("localhost");
		request.setServerPort(7095);
		return request;
	}

	private void save(String method, String uri) {
		requestCache.saveRequest(request(method, uri), response);
	}

	@Test
	@DisplayName("caches a GET page navigation — the whole point")
	void cachesGetPage() {

		var request = request("GET", "/standing-orders");
		requestCache.saveRequest(request, response);

		assertThat(requestCache.getRequest(request, response)).isNotNull();
	}

	@Test
	@DisplayName("NEVER caches a POST — resuming must not replay a half-finished transfer")
	void neverCachesPost() {

		save("POST", "/transfer");

		assertThat(requestCache.getRequest(request("GET", "/transfer"), response)).isNull();
	}

	@Test
	@DisplayName("never caches XHR, asset, auth or error paths — nothing worth returning to")
	void neverCachesNonPages() {

		save("GET", "/api/client/transactions");
		save("GET", "/css/custom.css");
		save("GET", "/js/helper.js");
		save("GET", "/auth/login");
		save("GET", "/error/404");
		save("GET", "/actuator/health");

		assertThat(requestCache.getRequest(request("GET", "/standing-orders"), response)).isNull();
	}

	@Test
	@DisplayName("Spring's RequestCacheAwareFilter can never consume the saved request")
	void filterCannotConsumeSavedRequest() {

		// The filter consumes whatever getMatchingRequest returns. During the MFA challenge the user is
		// password-authenticated, so a request to the target page (back button, retyped URL, a second tab
		// refreshing it) would reach that filter and eat the saved request — dumping them on the dashboard
		// after MFA. The resume is issued explicitly by our own code instead; this must stay null.
		var request = request("GET", "/standing-orders");
		requestCache.saveRequest(request, response);

		assertThat(requestCache.getMatchingRequest(request, response)).isNull();
		assertThat(requestCache.getRequest(request, response))
				.as("saved request must survive an unmatched filter pass")
				.isNotNull();
	}

	@Test
	@DisplayName("the resumed URL carries no ?continue plumbing into the address bar")
	void redirectUrlIsClean() {

		var request = request("GET", "/standing-orders");
		requestCache.saveRequest(request, response);

		assertThat(requestCache.getRequest(request, response).getRedirectUrl()).doesNotContain("continue");
	}
}
