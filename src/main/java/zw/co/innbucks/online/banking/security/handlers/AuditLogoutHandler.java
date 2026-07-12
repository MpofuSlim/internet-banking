package zw.co.innbucks.online.banking.security.handlers;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;

import java.util.Objects;

/**
 * Records a deliberate sign-out, which the session-destroyed listener alone cannot distinguish from
 * a timeout or a concurrent-login eviction — both destroy a session too.
 *
 * Runs as a logout handler so the {@link Authentication} is still in hand: Spring clears the
 * security context in its own handler at the end of the chain, and by the time the session-destroyed
 * event fires there is no principal on the thread.
 */
@Component
@RequiredArgsConstructor
public class AuditLogoutHandler implements LogoutHandler {

	private final AuditEventPublisher auditEventPublisher;

	@Override
	public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {

		if (Objects.isNull(authentication) || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
			return;
		}

		auditEventPublisher.publish(AuditEvent.builder()
				.action(AuditAction.LOGOUT)
				.result(AuditResult.SUCCESS)
				.userId(user.getId())
				.username(user.getUsername())
				.userFullName(user.getFullName())
				.participantId(user.getParticipantId())
				.participantName(user.getParticipantName())
				.build());
	}
}
