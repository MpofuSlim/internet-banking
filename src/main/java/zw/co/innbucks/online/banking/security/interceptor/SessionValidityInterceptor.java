package zw.co.innbucks.online.banking.security.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.servlet.HandlerInterceptor;
import zw.co.innbucks.online.banking.security.handlers.AjaxAwareAuthenticationEntryPoint;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;
import zw.co.innbucks.online.banking.service.SessionStatus;

import java.util.Objects;

/**
 * Keeps a live session honest about the things login could not know, because they change underneath it.
 *
 * Session-based authentication builds the principal ONCE, at login, and never consults the database again.
 * Without this interceptor, every revocation is only a promise:
 *
 *   - Deactivate or delete a user and their session keeps working — they carry on moving money until they
 *     happen to log out, while the back office screen says INACTIVE.
 *   - Strip a user's APPROVE_TRANSACTION and they keep approving all day, because the authorities were baked
 *     into the principal at sign-in.
 *   - Suspend someone's access to another profile while they are switched into it, and their principal keeps
 *     that profile's participantId and its authorities.
 *
 * All three are one defect wearing different clothes: an authority that was withdrawn but still works. A
 * revocation that only takes effect at logout is not a revocation.
 *
 * The response is graduated, because these are not the same event:
 *   - account gone or deactivated  -> END the session. It is the emergency stop, and it must stop things.
 *   - mandate changed              -> quietly RE-ISSUE the principal. The user stays signed in and keeps
 *                                     working; they simply now have exactly the authority they are supposed
 *                                     to have. Nothing is yanked away except what was deliberately taken.
 *   - profile access withdrawn     -> return them to their OWN profile, which is somewhere they are always
 *                                     entitled to be (with the feature off there is no switcher to get home
 *                                     with, so leaving them there would strand them).
 *
 * Cost: ONE indexed primary-key read per authenticated request. The user's permissions and roles are EAGER,
 * so re-deriving the mandate is free — it comes back on that same read. Beside the several queries
 * ClientControllerAdvice already runs on every client page, this is noise.
 */
@Slf4j
@RequiredArgsConstructor
public class SessionValidityInterceptor implements HandlerInterceptor {

	private final ProfileSwitchService profileSwitchService;

	private static final String LOGIN_ACCOUNT_URL = "/auth/login?expired=account";

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {

		var authentication = SecurityContextHolder.getContext().getAuthentication();

		if (Objects.isNull(authentication) || !authentication.isAuthenticated()
				|| "anonymousUser".equals(authentication.getPrincipal())) {
			return true;
		}

		SessionStatus status = profileSwitchService.revalidateSession();

		if (SessionStatus.ACCOUNT_INVALID == status) {
			new SecurityContextLogoutHandler().logout(request, response, authentication);
			// An XHR follows a 302 silently and swallows the login page as HTML — hand it 401 JSON
			// carrying the login URL instead, so the frontend navigates there and the banner shows.
			if (AjaxAwareAuthenticationEntryPoint.isAjaxRequest(request)) {
				AjaxAwareAuthenticationEntryPoint.writeUnauthorizedJson(response, LOGIN_ACCOUNT_URL);
			} else {
				response.sendRedirect(LOGIN_ACCOUNT_URL);
			}
			return false;
		}

		return true;
	}
}
