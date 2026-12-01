package zw.co.innbucks.online.banking.controller.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where a sign-in stands, for a frontend that is not this application's own pages: the admin portal's server,
 * which holds this application's session on the staff member's behalf.
 *
 * <p>It adds no way in. Signing in is still the form post to {@code /auth/login} (the redirect says how it went),
 * the code is still {@code POST /api/multi-factor-auth}, the terms are still {@code POST /api/user/acceptTerms}.
 * What a separate frontend could not get without reading this application's HTML is here:
 * <ul>
 *   <li>the CSRF token every state-changing call needs. It changes at sign-in (a new session is issued then),
 *       so it is read again afterwards;</li>
 *   <li>the code step's action id, reference and channel, which the code page carries in hidden fields;</li>
 *   <li>once signed in, who the person is and what they may do, which the menu is built from.</li>
 * </ul>
 * Nothing about the person is said before the code step is passed: a password alone shows only that a code is due.
 */
@RestController
@RequestMapping("/api/auth/session")
public class AuthSessionApiController {

	static final String CODE_PASSED       = "multiFactorAuthenticated";
	static final String CODE_ACTION_ID    = "multiFactorActionId";
	static final String CODE_REFERENCE    = "multiFactorTokenReference";
	static final String CODE_CHANNEL      = "tokenDeliveryChannel";

	@GetMapping
	public Map<String, Object> session(HttpServletRequest request) {

		var state = new LinkedHashMap<String, Object>();
		var csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
		if (csrf != null) {
			state.put("csrf", Map.of("headerName", csrf.getHeaderName(), "parameterName", csrf.getParameterName(),
					"token", csrf.getToken()));
		}

		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()
				|| authentication instanceof AnonymousAuthenticationToken
				|| !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
			state.put("signedIn", false);
			return state;
		}

		var session = request.getSession(false);
		var codePassed = !user.isTwoFactorAuthEnabled()
				|| (session != null && "true".equalsIgnoreCase(String.valueOf(session.getAttribute(CODE_PASSED))));
		if (!codePassed) {
			state.put("signedIn", false);
			state.put("codeRequired", true);
			var code = new LinkedHashMap<String, Object>();
			code.put("actionId", session == null ? null : session.getAttribute(CODE_ACTION_ID));
			code.put("reference", session == null ? null : session.getAttribute(CODE_REFERENCE));
			code.put("channel", session == null ? null : session.getAttribute(CODE_CHANNEL));
			state.put("code", code);
			return state;
		}

		state.put("signedIn", true);
		state.put("codeRequired", false);
		state.put("termsAccepted", user.isTermsAccepted());
		var me = new LinkedHashMap<String, Object>();
		me.put("id", user.getId());
		me.put("username", user.getUsername());
		me.put("fullName", user.getFullName());
		me.put("email", user.getEmail());
		me.put("participantId", user.getParticipantId());
		me.put("participantName", user.getParticipantName());
		me.put("departmentId", user.getGroupId());
		me.put("departmentName", user.getGroupName());
		me.put("permissions", user.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList());
		state.put("user", me);
		return state;
	}
}
