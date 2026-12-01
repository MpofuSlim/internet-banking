package zw.co.innbucks.online.banking.security.listener;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.session.SessionDestroyedEvent;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.CredentialService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AuthenticationEventListenerTest {

	@Mock
	private CredentialService credentialService;

	@Mock
	private AuditEventPublisher auditEventPublisher;

	@InjectMocks
	private AuthenticationEventListener listener;

	private AuditEvent published() {

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("a failed login records the username that was ATTEMPTED — there is no principal to read")
	void recordsAttemptedUsernameOnFailure() {

		var attempt = new UsernamePasswordAuthenticationToken("john.doe", "wrong-password");
		listener.authenticationFailed(
				new AuthenticationFailureBadCredentialsEvent(attempt, new BadCredentialsException("Bad credentials")));

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.LOGIN_FAILED);
		assertThat(event.getResult()).isEqualTo(AuditResult.FAILURE);
		assertThat(event.getUsername()).isEqualTo("john.doe");
		assertThat(event.getFailureReason()).isEqualTo("Bad credentials");
	}

	@Test
	@DisplayName("a customer refused by the staff-only portal is recorded, and NOT counted towards a lockout")
	void aStaffOnlyRefusalIsRecordedButNotCounted() {

		var attempt = new UsernamePasswordAuthenticationToken("customer", "right-password");
		listener.authenticationFailed(new AuthenticationFailureBadCredentialsEvent(attempt,
				new zw.co.innbucks.online.banking.security.StaffOnlyRefusal()));

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.LOGIN_FAILED);
		assertThat(event.getFailureReason()).contains("staff-only portal");
		org.mockito.Mockito.verifyNoInteractions(credentialService);
	}

	@Test
	@DisplayName("a failed login still increments the lockout counter")
	void stillIncrementsLoginAttemptsOnFailure() {

		var attempt = new UsernamePasswordAuthenticationToken("john.doe", "wrong-password");
		listener.authenticationFailed(
				new AuthenticationFailureBadCredentialsEvent(attempt, new BadCredentialsException("Bad credentials")));

		verify(credentialService).incrementLoginAttempts("john.doe");
	}

	@Test
	@DisplayName("the success event resets the lockout counter but records NOTHING — the session id here is "
			+ "the pre-fixation one, so LOGIN_SUCCESS belongs in CustomAuthenticationSuccessHandler")
	void successEventDoesNotRecordTheLogin() {

		AuthenticatedUser user = TestFixtures.authenticatedUser();
		var auth = new UsernamePasswordAuthenticationToken(user, "n/a", user.getAuthorities());

		listener.authenticationSuccess(new AuthenticationSuccessEvent(auth));

		verify(credentialService).resetLoginAttempts(user.getUsername());
		verifyNoInteractions(auditEventPublisher);
	}

	@Test
	@DisplayName("a destroyed session names its OWN user and session id, not the current thread's")
	void recordsTheSessionsOwnUser() {

		AuthenticatedUser user = TestFixtures.authenticatedUser();
		Authentication auth = new UsernamePasswordAuthenticationToken(user, "n/a", user.getAuthorities());
		SecurityContext context = new SecurityContextImpl(auth);

		listener.onSessionDestroyed(new SessionDestroyedEvent("source") {
			@Override
			public String getId() {
				return "session-42";
			}

			@Override
			public List<SecurityContext> getSecurityContexts() {
				return List.of(context);
			}
		});

		var event = published();
		assertThat(event.getAction()).isEqualTo(AuditAction.SESSION_DESTROYED);
		assertThat(event.getUserId()).isEqualTo(user.getId());

		// The listener names the session because the current thread cannot. The publisher then
		// FINGERPRINTS it — a raw JSESSIONID in a record an auditor can read is a session-takeover
		// primitive. The publisher owns that; here we only prove the id reaches it. (Publisher mocked,
		// so what is asserted is what the listener set.)
		assertThat(event.getSessionId()).isEqualTo("session-42");
	}
}
