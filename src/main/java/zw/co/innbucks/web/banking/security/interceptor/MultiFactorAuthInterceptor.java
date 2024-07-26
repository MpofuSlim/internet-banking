package zw.co.innbucks.web.banking.security.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import zw.co.innbucks.web.banking.util.WebUtil;

import java.util.Objects;

public class MultiFactorAuthInterceptor implements HandlerInterceptor {

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {

		var authentication = SecurityContextHolder.getContext().getAuthentication();

		if (Objects.isNull(authentication) || !authentication.isAuthenticated()
				|| "anonymousUser".equals(authentication.getPrincipal())) {
			return true;
		}

		var currentUser = WebUtil.getCurrentUser();

		if (Objects.isNull(currentUser)) {
			response.sendRedirect("/auth/logout");
			return false;
		}

		if (currentUser.isTwoFactorAuthEnabled()) {
			Boolean multiFactorAuthenticated = (Boolean) request.getSession().getAttribute("multiFactorAuthenticated");
			if (multiFactorAuthenticated == null || !multiFactorAuthenticated) {
				response.sendRedirect("/auth/multi-factor-auth");
				return false;
			}
		}

		return true;
	}
}
