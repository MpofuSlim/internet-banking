package zw.co.innbucks.online.banking.controller.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Where a sign-in stands, for the admin portal's server: it signs in with the same form and code as the back
// office, and reads here what the back office's pages carried in hidden fields.
class AuthSessionApiControllerTest {

	private final AuthSessionApiController controller = new AuthSessionApiController();

	@AfterEach
	void signOut() {
		SecurityContextHolder.clearContext();
	}

	private static MockHttpServletRequest request() {
		var request = new MockHttpServletRequest("GET", "/api/auth/session");
		request.setAttribute(CsrfToken.class.getName(), new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "tok-1"));
		return request;
	}

	private static AuthenticatedUser signedInAs(AuthenticatedUser user) {
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
		return user;
	}

	@Test
	void nobodySignedInGetsOnlyTheTokenTheSignInFormNeeds() {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
				AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

		var state = controller.session(request());

		assertThat(state).containsEntry("signedIn", false).doesNotContainKeys("user", "code");
		assertThat(state.get("csrf")).isEqualTo(Map.of("headerName", "X-CSRF-TOKEN", "parameterName", "_csrf",
				"token", "tok-1"));
	}

	// A right password alone says only that a code is due, and how to answer it. Nothing about the person.
	@Test
	void afterThePasswordOnlyTheCodeStepIsDescribed() {
		signedInAs(TestFixtures.authenticatedUser());           // two-step verification on
		var request = request();
		request.getSession().setAttribute("multiFactorActionId", "act-1");
		request.getSession().setAttribute("multiFactorTokenReference", "K7Q2");
		request.getSession().setAttribute("tokenDeliveryChannel", "email");

		var state = controller.session(request);

		assertThat(state).containsEntry("signedIn", false).containsEntry("codeRequired", true)
				.doesNotContainKeys("user", "termsAccepted");
		assertThat(state.get("code")).isEqualTo(Map.of("actionId", "act-1", "reference", "K7Q2", "channel", "email"));
	}

	@Test
	void onceTheCodeIsPassedThePersonAndTheirPermissionsAreDescribed() {
		var user = signedInAs(TestFixtures.authenticatedUser());
		var request = request();
		request.getSession().setAttribute("multiFactorAuthenticated", "true");

		var state = controller.session(request);

		assertThat(state).containsEntry("signedIn", true).containsEntry("codeRequired", false)
				.containsEntry("termsAccepted", true).doesNotContainKey("code");
		@SuppressWarnings("unchecked")
		var me = (Map<String, Object>) state.get("user");
		assertThat(me).containsEntry("username", user.getUsername()).containsEntry("participantId", user.getParticipantId())
				.doesNotContainKey("password");
		assertThat(String.valueOf(me.get("permissions"))).contains("ROLE_CLIENT");
	}

	@Test
	void someoneWithoutTwoStepVerificationIsSignedInAfterThePassword() {
		var user = TestFixtures.authenticatedUser();
		user.setTwoFactorAuthEnabled(false);
		signedInAs(user);

		assertThat(controller.session(request())).containsEntry("signedIn", true);
	}

	@Test
	void theTermsStillToAcceptAreSaid() {
		var user = TestFixtures.authenticatedUser();
		user.setTwoFactorAuthEnabled(false);
		user.setTermsAccepted(false);
		signedInAs(user);

		assertThat(controller.session(request())).containsEntry("termsAccepted", false);
	}
}
