package zw.co.innbucks.online.banking.security.handlers;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.savedrequest.RequestCache;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.SecurityService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuditSecurityHandlersTest {

	@Mock
	private AuditEventPublisher auditEventPublisher;

	@Mock
	private SecurityService securityService;

	@Mock
	private AuthorizationService authorizationService;

	@Mock
	private RequestCache requestCache;

	@Test
	@DisplayName("a 403 records the URI that was reached for")
	void accessDeniedRecordsTheRequestedUri() throws Exception {

		var request = new MockHttpServletRequest("POST", "/admin/audit");
		var response = new MockHttpServletResponse();

		new AccessDeniedHandlerImpl(auditEventPublisher)
				.handle(request, response, new AccessDeniedException("Access is denied"));

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Map<String, Object>> details = ArgumentCaptor.forClass(Map.class);
		verify(auditEventPublisher).publishDenied(eq(AuditAction.ACCESS_DENIED), eq("Access is denied"),
				details.capture());

		assertThat(details.getValue()).containsEntry("requestedUri", "/admin/audit");
		assertThat(details.getValue()).containsEntry("method", "POST");
		assertThat(response.getRedirectedUrl()).isEqualTo("/error/access-denied");
	}

	@Test
	@DisplayName("signing out records LOGOUT while the principal is still in hand")
	void logoutRecordsTheUser() {

		var user = TestFixtures.authenticatedUser();
		var auth = new UsernamePasswordAuthenticationToken(user, "n/a", user.getAuthorities());

		new AuditLogoutHandler(auditEventPublisher)
				.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), auth);

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());

		var event = captor.getValue();
		assertThat(event.getAction()).isEqualTo(AuditAction.LOGOUT);
		assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
		assertThat(event.getUserId()).isEqualTo(user.getId());
		assertThat(event.getUsername()).isEqualTo(user.getUsername());
	}

	@Test
	@DisplayName("a logout with no principal records nothing — there is nobody to name")
	void logoutWithoutAPrincipalRecordsNothing() {

		new AuditLogoutHandler(auditEventPublisher)
				.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), null);

		verify(auditEventPublisher, never()).publish(any(AuditEvent.class));
	}

	@Test
	@DisplayName("LOGIN_SUCCESS is recorded by the success handler — it runs after session fixation, so the "
			+ "record carries the session the user actually browses with")
	void successHandlerRecordsTheLogin() throws Exception {

		var user = TestFixtures.authenticatedUser();
		user.setTwoFactorAuthEnabled(false);
		var auth = new UsernamePasswordAuthenticationToken(user, "n/a", user.getAuthorities());

		var handler = new CustomAuthenticationSuccessHandler(securityService, authorizationService,
				requestCache, auditEventPublisher);

		handler.onAuthenticationSuccess(new MockHttpServletRequest(), new MockHttpServletResponse(), auth);

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventPublisher).publish(captor.capture());

		var event = captor.getValue();
		assertThat(event.getAction()).isEqualTo(AuditAction.LOGIN_SUCCESS);
		assertThat(event.getUserId()).isEqualTo(user.getId());
		assertThat(event.getDetails()).containsEntry("twoFactorAuthRequired", false);
	}
}
