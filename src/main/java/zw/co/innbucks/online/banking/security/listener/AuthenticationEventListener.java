package zw.co.innbucks.online.banking.security.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import zw.co.innbucks.online.banking.security.StaffOnlyRefusal;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.session.SessionDestroyedEvent;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.CredentialService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;
import java.util.Objects;

@Slf4j
@Component
@RequiredArgsConstructor
public class AuthenticationEventListener {

	final CredentialService   credentialService;
	final AuditEventPublisher auditEventPublisher;

	@EventListener
	public void authenticationFailed(AbstractAuthenticationFailureEvent event) {

		String username = (String) event.getAuthentication().getPrincipal();
		String failureReason = event.getException().getMessage();
		log.info("Failed login attempt for user {} from {} with IP: {} - Reason: {}", username,
				WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress(), failureReason);

		// There is no principal to read the username from — only the one that was attempted, which is
		// the whole value of this record. Set it explicitly; the publisher will not overwrite it.
		auditEventPublisher.publish(AuditEvent.builder()
				.action(AuditAction.LOGIN_FAILED)
				.result(AuditResult.FAILURE)
				.username(username)
				.failureReason(failureReason)
				.build());

		// A customer refused by a staff-only deployment gave the RIGHT password. Counted, it would let anyone on
		// the bank's network lock a customer out of every deployment that shares this database. A wrong
		// password is still counted, here as anywhere, so this opens no way to guess one.
		if (event.getException() instanceof StaffOnlyRefusal) {
			return;
		}
		credentialService.incrementLoginAttempts(username);
	}

	/**
	 * LOGIN_SUCCESS is deliberately NOT published here. This event fires mid-authentication, BEFORE
	 * session-fixation protection mints the new session, so the record would carry the pre-login
	 * session id — the one the user is about to lose — and could never be joined to anything they
	 * subsequently did. CustomAuthenticationSuccessHandler runs after the swap and publishes it there.
	 */
	@EventListener
	public void authenticationSuccess(AuthenticationSuccessEvent event) {

		var authenticatedUser = (AuthenticatedUser) event.getAuthentication().getPrincipal();
		log.info("{} ({}) successfully logged in from {} with IP: {}", authenticatedUser.getFullName(),
				authenticatedUser.getParticipantName(), WebUtil.getDeviceDetails(), WebUtil.getClientIpAddress());

		credentialService.resetLoginAttempts(authenticatedUser.getUsername());
	}

	@EventListener
	public void onSessionDestroyed(SessionDestroyedEvent event) {

		List<Authentication> auths = event.getSecurityContexts()
				.stream()
				.map(SecurityContext::getAuthentication)
				.toList();

		for (Authentication auth : auths) {
			if (Objects.nonNull(auth) && Objects.nonNull(auth.getPrincipal()) &&
					auth.getPrincipal() instanceof AuthenticatedUser userDetails) {

				log.info("Session expired for user {} ({}) with session ID {}",
						userDetails.getFullName(),
						userDetails.getParticipantName(),
						event.getId());

				// Names the session's OWN user and session id, not whoever happens to be on this thread —
				// a concurrent login destroys someone else's session from inside their session.
				var auditEvent = userEvent(AuditAction.SESSION_DESTROYED, userDetails);
				auditEvent.setSessionId(event.getId());
				auditEventPublisher.publish(auditEvent);

			} else {
				log.info("Session ID {} expired", event.getId());
			}
		}
	}

	private AuditEvent userEvent(AuditAction action, AuthenticatedUser user) {

		return AuditEvent.builder()
				.action(action)
				.result(AuditResult.SUCCESS)
				.username(user.getUsername())
				.userId(user.getId())
				.userFullName(user.getFullName())
				.participantId(user.getParticipantId())
				.participantName(user.getParticipantName())
				.build();
	}
}
