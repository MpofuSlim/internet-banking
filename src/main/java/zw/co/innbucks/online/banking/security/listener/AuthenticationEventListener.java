package zw.co.innbucks.online.banking.security.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.CredentialService;
import zw.co.innbucks.online.banking.util.WebUtil;

@Slf4j
@Component
@RequiredArgsConstructor
public class AuthenticationEventListener {

	final CredentialService credentialService;

	@EventListener
	public void authenticationFailed(AuthenticationFailureBadCredentialsEvent event) {

		String username = (String) event.getAuthentication().getPrincipal();
		String failureReason = event.getException().getMessage();
		log.info("Failed login attempt for user {} from {} with IP: {} - Reason: {}", username,
				WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress(), failureReason);

		credentialService.incrementLoginAttempts(username);
	}

	@EventListener
	public void authenticationSuccess(AuthenticationSuccessEvent event) {

		var authenticatedUser = (AuthenticatedUser) event.getAuthentication().getPrincipal();
		log.info("User {} ({}) successfully logged in from {} with IP: {}", authenticatedUser.getFullName(),
				authenticatedUser.getParticipantName(), WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

		credentialService.resetLoginAttempts(authenticatedUser.getUsername());

	}
}
