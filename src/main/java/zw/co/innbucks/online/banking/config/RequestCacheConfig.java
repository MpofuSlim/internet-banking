package zw.co.innbucks.online.banking.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

/**
 * Caches the page a user was trying to reach so they can be returned to it after re-authenticating,
 * instead of being dumped on the dashboard.
 * <p>
 * Only GET page navigations are worth resuming:
 * <ul>
 *   <li>A POST is NEVER cached — "resume" must not mean silently replaying a half-finished write
 *       (a transfer, a payment). Safety requirement, not a nicety.</li>
 *   <li>{@code /api/**} is never cached — resuming an XHR would land the user on raw JSON.</li>
 *   <li>Assets, /auth/** and /error/** are never cached — nothing to return to.</li>
 * </ul>
 * The saved request lives under the session key {@code SPRING_SECURITY_SAVED_REQUEST}, which is why it
 * survives {@code sessionFixation().newSession()} at login: that strategy migrates only SPRING_SECURITY_*
 * attributes. Keep the default key — a custom one would silently break the resume.
 */
@Configuration
public class RequestCacheConfig {

	@Bean
	public RequestCache requestCache() {

		var cache = new HttpSessionRequestCache() {

			/**
			 * Never let Spring's RequestCacheAwareFilter claim the saved request.
			 * <p>
			 * The filter consumes the saved request as soon as an incoming request matches its URL. During
			 * the MFA challenge the user IS password-authenticated, so a request to the target page reaches
			 * that filter, which eats the saved request — then MultiFactorAuthInterceptor bounces them to
			 * the challenge and the target is gone, landing them on the dashboard after MFA. Anything that
			 * re-touches the URL mid-MFA triggers it: the back button, a retyped address, a second tab
			 * refreshing that page.
			 * <p>
			 * We never want the filter's implicit replay — the resume is issued explicitly by
			 * CustomAuthenticationSuccessHandler and /auth/resume, and only once the user is FULLY
			 * authenticated. Returning null keeps the saved request ours alone to consume.
			 */
			@Override
			public HttpServletRequest getMatchingRequest(HttpServletRequest request, HttpServletResponse response) {
				return null;
			}
		};

		cache.setRequestMatcher(new AndRequestMatcher(
				new AntPathRequestMatcher("/**", "GET"),
				new NegatedRequestMatcher(new OrRequestMatcher(
						new AntPathRequestMatcher("/api/**"),
						new AntPathRequestMatcher("/auth/**"),
						new AntPathRequestMatcher("/error/**"),
						new AntPathRequestMatcher("/actuator/**"),  // health probes, not navigation
						new AntPathRequestMatcher("/css/**"),
						new AntPathRequestMatcher("/js/**"),
						new AntPathRequestMatcher("/img/**"),
						new AntPathRequestMatcher("/svg/**"),
						new AntPathRequestMatcher("/vendor/**"),
						new AntPathRequestMatcher("/favicon.ico")))));

		// Spring Security 6 appends `?continue` to the resumed URL so RequestCacheAwareFilter can spot it.
		// That is plumbing and has no business in a customer's address bar — clearing it makes the filter
		// match on the URL itself (pre-6.0 behaviour) and leaves a clean, bookmarkable link.
		cache.setMatchingRequestParameterName(null);

		return cache;
	}
}
