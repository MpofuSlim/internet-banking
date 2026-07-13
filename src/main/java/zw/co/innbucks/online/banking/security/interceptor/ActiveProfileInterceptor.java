package zw.co.innbucks.online.banking.security.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.servlet.HandlerInterceptor;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Objects;

/**
 * Keeps a switched-in session honest: the access that let a user become another profile must still exist,
 * on EVERY request, not merely at the moment they switched.
 *
 * Without this, revoking access does nothing to a live session. Back office suspends someone's access to a
 * subsidiary because of a fraud report; their principal still carries that subsidiary's participantId and its
 * INITIATE/APPROVE authorities, so they keep moving that subsidiary's money until they happen to log out —
 * while the back office screen says "suspended". That is not a stale-cache annoyance, it is the difference
 * between an access revocation that works and one that only appears to.
 *
 * The remedy is deliberately gentle rather than a logout: the user is put back on their OWN profile, which is
 * somewhere they are always entitled to be. Nothing they were doing at the revoked profile is lost silently —
 * the next page simply belongs to them again.
 *
 * Cost: one indexed lookup, and ONLY for a session that is currently acting as a profile other than its own.
 * A single-profile user (the overwhelming majority) short-circuits on a reference comparison and touches no
 * database at all.
 */
@Slf4j
@RequiredArgsConstructor
public class ActiveProfileInterceptor implements HandlerInterceptor {

	private final ProfileSwitchService profileSwitchService;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {

		var authentication = SecurityContextHolder.getContext().getAuthentication();

		if (Objects.isNull(authentication) || !authentication.isAuthenticated()
				|| "anonymousUser".equals(authentication.getPrincipal())) {
			return true;
		}

		var currentUser = WebUtil.getCurrentUser();

		if (Objects.isNull(currentUser)) {
			return true;
		}

		// Not switched: their active profile IS their own. The common case, and it costs nothing.
		if (Objects.equals(currentUser.getParticipantId(), currentUser.getHomeParticipantId())) {
			return true;
		}

		if (profileSwitchService.isActiveProfileStillPermitted()) {
			return true;
		}

		// The access is gone (revoked, suspended, the user deactivated, or the feature switched off). Put
		// them back on their own profile rather than stranding them: with the feature off there is no
		// switcher left to get home with, so leaving them here would trap them acting as a profile they are
		// no longer allowed to act as — the exact state this interceptor exists to prevent.
		try {
			profileSwitchService.returnToHomeProfile();
			log.warn("Returned user {} to their own profile: access to {} is no longer permitted",
					currentUser.getId(), currentUser.getParticipantId());
			return true;
		} catch (Exception e) {
			// Cannot even rebuild their own principal (deactivated user, missing participant). Nothing here
			// is safe to keep serving — end the session.
			log.warn("Could not return user {} to their own profile ({}); ending the session",
					currentUser.getId(), e.getMessage());
			new SecurityContextLogoutHandler().logout(request, response, authentication);
			response.sendRedirect("/auth/login");
			return false;
		}
	}
}
