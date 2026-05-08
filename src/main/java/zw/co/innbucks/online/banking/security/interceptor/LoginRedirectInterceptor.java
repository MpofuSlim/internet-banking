package zw.co.innbucks.online.banking.security.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

public class LoginRedirectInterceptor implements HandlerInterceptor {

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {

		var authentication = SecurityContextHolder.getContext().getAuthentication();

		// Don't logout here — JSESSIONID is shared across tabs, so a stale login tab refreshing would kick every live tab off.
		if (authentication != null && authentication.isAuthenticated() && !"anonymousUser".equals(authentication.getPrincipal())) {
			response.sendRedirect("/");
			return false;
		}

		return true;
	}
}
