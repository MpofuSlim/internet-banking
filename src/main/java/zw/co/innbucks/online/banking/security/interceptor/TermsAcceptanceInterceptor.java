package zw.co.innbucks.online.banking.security.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.servlet.HandlerInterceptor;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Objects;

public class TermsAcceptanceInterceptor implements HandlerInterceptor {

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {

		var authentication = SecurityContextHolder.getContext().getAuthentication();

		if (Objects.isNull(authentication) || !authentication.isAuthenticated()
				|| "anonymousUser".equals(authentication.getPrincipal())) {
			return true;
		}

		var currentUser = WebUtil.getCurrentUser();

		if (Objects.isNull(currentUser)) {
			new SecurityContextLogoutHandler().logout(request, null, null);
			response.sendRedirect("/auth/login");
			return false;
		}

		if (!currentUser.isTermsAccepted()) {
			response.sendRedirect("/");
			return false;
		}

		return true;
	}
}
