package zw.co.innbucks.online.banking.security.handlers;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.IOException;
import java.util.HashMap;
import java.util.Objects;

@Slf4j
@RequiredArgsConstructor
public class AccessDeniedHandlerImpl implements AccessDeniedHandler {

	private final AuditEventPublisher auditEventPublisher;

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response,
	                   AccessDeniedException accessDeniedException) throws IOException, ServletException {

		var currentUser = WebUtil.getCurrentUser();

		if (Objects.nonNull(currentUser)) {
			log.warn("Access denied for {} ({}) attempting to access '{}' from IP: {}",
					currentUser.getFullName(),
					currentUser.getParticipantName(),
					request.getRequestURI(),
					WebUtil.getClientIpAddress());
		} else {
			log.error("Access denied for request from {} with IP: {} - Reason: {}",
					WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress(), accessDeniedException.getMessage());

		}

		// Who reached for what they may not have — the record is worth keeping whether or not anyone
		// was signed in (an unauthenticated hit here names the URI someone was probing).
		var details = new HashMap<String, Object>();
		details.put("requestedUri", request.getRequestURI());
		details.put("method", request.getMethod());
		auditEventPublisher.publishDenied(AuditAction.ACCESS_DENIED, accessDeniedException.getMessage(), details);

		if (isAjaxRequest(request)) {
			response.setStatus(HttpServletResponse.SC_FORBIDDEN);
			response.setContentType("application/json");
			response.getWriter().write("{\"error\":\"Access denied\",\"redirect\":\"/auth/login\"}");
			return;
		}

		response.sendRedirect("/error/access-denied");
	}

	private boolean isAjaxRequest(HttpServletRequest request) {
		return "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
	}
}
