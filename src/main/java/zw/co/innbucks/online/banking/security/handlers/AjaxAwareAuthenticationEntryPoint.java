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
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			response.setContentType("application/json");
			response.getWriter().write("{\"error\":\"Unauthorized\",\"redirect\":\"" + loginUrl + "\"}");
		} else {
			response.sendRedirect(loginUrl);
		}
	}

	private boolean isAjaxRequest(HttpServletRequest request) {
		return "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
	}
}
