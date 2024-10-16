package zw.co.innbucks.online.banking.security.handlers;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.IOException;

@Slf4j
public class AccessDeniedHandlerImpl implements AccessDeniedHandler {

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response,
	                   AccessDeniedException accessDeniedException) throws IOException, ServletException {

		var auth = (AuthenticatedUser) SecurityContextHolder.getContext().getAuthentication();

		if (auth != null) {

			log.warn("Access denied for {} ({}) attempting to access '{}' from IP: {}",
					auth.getFullName(),
					auth.getParticipantName(),
					request.getRequestURI(),
					WebUtil.getClientIpAddress());
		} else {
			log.error("AccessDeniedException processing request: {}", accessDeniedException.getMessage());

		}

		new SecurityContextLogoutHandler().logout(request, null, null);
		response.sendRedirect("/auth/login");

	}
}
