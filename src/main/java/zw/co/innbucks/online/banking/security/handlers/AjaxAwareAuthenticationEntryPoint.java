package zw.co.innbucks.online.banking.security.handlers;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;

public class AjaxAwareAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final String loginUrl;

	public AjaxAwareAuthenticationEntryPoint(String loginUrl) {
		this.loginUrl = loginUrl;
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response,
	                     AuthenticationException authException) throws IOException {
		if (isAjaxRequest(request)) {
			writeUnauthorizedJson(response, loginUrl);
		} else {
			response.sendRedirect(loginUrl);
		}
	}

	public static boolean isAjaxRequest(HttpServletRequest request) {
		return "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
	}

	/**
	 * 401 plus the login URL the browser should land on. An XHR silently follows a 302, so redirecting
	 * an AJAX caller hands its success callback the login page's HTML and the user never learns why the
	 * session ended. The {@code redirect} field carries the reason-specific login URL — the frontend
	 * ({@code loginRedirectUrl} in helper.js) navigates to it, and the reason must ONLY ever be asserted
	 * server-side: the client cannot tell a timeout from a concurrent-login eviction.
	 */
	public static void writeUnauthorizedJson(HttpServletResponse response, String loginUrl) throws IOException {
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setContentType("application/json");
		response.getWriter().write("{\"error\":\"Unauthorized\",\"redirect\":\"" + loginUrl + "\"}");
	}
}
