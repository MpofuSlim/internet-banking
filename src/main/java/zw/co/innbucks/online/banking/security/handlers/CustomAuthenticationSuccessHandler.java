package zw.co.innbucks.online.banking.security.handlers;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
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

	public CustomAuthenticationSuccessHandler(@Lazy SecurityService securityService,
	                                          @Lazy AuthorizationService authorizationService) {

		this.securityService = securityService;
		this.authorizationService = authorizationService;
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
	                                    Authentication authentication) throws IOException {

		var userDetails = (AuthenticatedUser) authentication.getPrincipal();
		//this clear any login attempts still in process and makes this the only one active
		authorizationService.clearPendingAuthActions(userDetails.getId());

		if (userDetails.isTwoFactorAuthEnabled()) {
			var authToken = securityService.initiateMultiFactorAuth(userDetails);
			request.getSession().setAttribute("multiFactorActionId", authToken.getActionId());
			request.getSession().setAttribute("multiFactorTokenReference", authToken.getReference());
			request.getSession().setAttribute("tokenDeliveryChannel",
					String.valueOf(authToken.getDeliveryChannel()).toLowerCase());
			new DefaultRedirectStrategy().sendRedirect(request, response, "/auth/multi-factor-auth");
		} else {
			log.warn("MFA is disabled for user {} ({}), skipping process for login from {} with IP: {}",
					userDetails.getFullName(), userDetails.getParticipantName(),
					WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

			request.getSession().setAttribute("multiFactorAuthenticated", "true");
			new DefaultRedirectStrategy().sendRedirect(request, response, "/");
		}
	}
}
