package zw.co.innbucks.online.banking.security.listener;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.CredentialService;

@Component
@RequiredArgsConstructor
public class AuthenticationEventListener {

	final CredentialService credentialService;

	@EventListener
	public void authenticationFailed(AuthenticationFailureBadCredentialsEvent event) {

		String username = (String) event.getAuthentication().getPrincipal();
		credentialService.incrementLoginAttempts(username);
	}

	@EventListener
	public void authenticationSuccess(AuthenticationSuccessEvent event) {

		AuthenticatedUser authenticatedUser = (AuthenticatedUser) event.getAuthentication().getPrincipal();
		credentialService.resetLoginAttempts(authenticatedUser.getUsername());

	}
}
