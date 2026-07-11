package zw.co.innbucks.online.banking.security.handlers;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.SecurityService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.IOException;

@Slf4j
@Component
public class CustomAuthenticationSuccessHandler implements AuthenticationSuccessHandler {

	private final SecurityService      securityService;
	private final AuthorizationService authorizationService;
	private final RequestCache         requestCache;
	private final AuditEventPublisher  auditEventPublisher;

	public CustomAuthenticationSuccessHandler(@Lazy SecurityService securityService,
	                                          @Lazy AuthorizationService authorizationService,
	                                          RequestCache requestCache,
	                                          AuditEventPublisher auditEventPublisher) {

		this.securityService = securityService;
		this.authorizationService = authorizationService;
		this.requestCache = requestCache;
		this.auditEventPublisher = auditEventPublisher;
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
	                                    Authentication authentication) throws IOException {

		var userDetails = (AuthenticatedUser) authentication.getPrincipal();

		recordLoginSuccess(userDetails);

		//this clear any login attempts still in process and makes this the only one active
		authorizationService.clearPendingAuthActions(userDetails.getId());

		if (userDetails.isTwoFactorAuthEnabled()) {
			var authToken = securityService.initiateMultiFactorAuth(userDetails);
			request.getSession().setAttribute("multiFactorActionId", authToken.getActionId());
			request.getSession().setAttribute("multiFactorTokenReference", authToken.getReference());
			request.getSession().setAttribute("tokenDeliveryChannel",
					String.valueOf(authToken.getDeliveryChannel()).toLowerCase());

			// The password is only half the login. Leave any saved request in the session UNTOUCHED —
			// consuming it here would lose the target before MFA completes, and a half-authenticated user
			// must never be resumed to a protected page. /auth/resume picks it up once MFA passes.
			new DefaultRedirectStrategy().sendRedirect(request, response, "/auth/multi-factor-auth");
		} else {
			log.warn("MFA is disabled for user {} ({}), skipping process for login from {} with IP: {}",
					userDetails.getFullName(), userDetails.getParticipantName(),
					WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

			request.getSession().setAttribute("multiFactorAuthenticated", "true");
			new DefaultRedirectStrategy().sendRedirect(request, response, resumeTarget(request, response));
		}
	}

	/**
	 * Records the password step passing. Published from HERE, not from the AuthenticationSuccessEvent
	 * listener, for one reason: by this point session-fixation protection has already swapped in the
	 * new session, so the record carries the session the user will actually browse with. Published
	 * from the event it would carry the doomed pre-login session id and join to nothing.
	 *
	 * With 2FA on this is only half the login — the MFA_VALIDATED that follows completes the story.
	 */
	private void recordLoginSuccess(AuthenticatedUser user) {

		var event = AuditEvent.builder()
				.action(AuditAction.LOGIN_SUCCESS)
				.result(AuditResult.SUCCESS)
				.userId(user.getId())
				.username(user.getUsername())
				.userFullName(user.getFullName())
				.participantId(user.getParticipantId())
				.participantName(user.getParticipantName())
				.build();
		event.with("device", WebUtil.getDeviceDetails());
		event.with("twoFactorAuthRequired", user.isTwoFactorAuthEnabled());
		auditEventPublisher.publish(event);
	}

	/**
	 * The page the user was bounced from, if one was saved; the dashboard otherwise.
	 * Consumes the saved request — the caller is fully authenticated by this point.
	 */
	private String resumeTarget(HttpServletRequest request, HttpServletResponse response) {

		var savedRequest = requestCache.getRequest(request, response);

		if (savedRequest == null) {
			return "/";
		}

		requestCache.removeRequest(request, response);
		return savedRequest.getRedirectUrl();
	}
}
