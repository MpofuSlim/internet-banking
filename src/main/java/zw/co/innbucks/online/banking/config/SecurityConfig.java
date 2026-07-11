package zw.co.innbucks.online.banking.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.session.InvalidSessionStrategy;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.security.handlers.AccessDeniedHandlerImpl;
import zw.co.innbucks.online.banking.security.handlers.AjaxAwareAuthenticationEntryPoint;
import zw.co.innbucks.online.banking.security.handlers.CustomAuthenticationSuccessHandler;

import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {

	private final ServiceConfig                      serviceConfig;
	private final UserDetailsService                 userDetailsService;
	private final CustomAuthenticationSuccessHandler authenticationSuccessHandler;
	private final RequestCache                       requestCache;

	private static final RedirectStrategy REDIRECT           = new DefaultRedirectStrategy();
	private static final String           LOGIN_INVALID_URL  = "/auth/login?expired=invalid";
	private static final String           LOGIN_EXPIRED_URL  = "/auth/login?expired=session";

	@Bean
	public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {

		// @formatter:off
		// Back office rules check ONE granular authority each (hasAnyAuthority — no implicit
		// ROLE_ prefix) plus the hardcoded ROLE_ADMIN break-glass bypass. GET maps to the
		// domain's _VIEW permission; mutations map to the matching act permission. Rule order
		// matters: specific paths MUST precede their catch-alls.
			http.authorizeHttpRequests(authorizeRequests -> authorizeRequests
						// NOTE: /actuator/** is deliberately NOT permitAll — if the actuator starter is ever
						// added, env/heapdump/loggers must not be world-readable. Permit only health/info
						// here (and authenticate the rest) if probes are needed later.
						.requestMatchers("/auth/**",  "/api/auth/**", "/css/**", "/js/**",
								"/img/**","/svg/**", "/vendor/**")
							.permitAll()

						// ---- admin: back office users, roles, system settings ----
						.requestMatchers(HttpMethod.GET, "/admin/users/**", "/api/admin/user/paginated")
							.hasAnyAuthority("ROLE_ADMIN", "USERS_VIEW")
						.requestMatchers("/api/admin/user/**")
							.hasAnyAuthority("ROLE_ADMIN", "USERS_MANAGE")
						// the user form assigns roles, so USERS_MANAGE may also list them
						.requestMatchers(HttpMethod.GET, "/admin/roles", "/admin/permissions", "/api/admin/role/paginated", "/api/admin/permission/all")
							.hasAnyAuthority("ROLE_ADMIN", "ROLES_VIEW", "USERS_MANAGE")
						.requestMatchers("/api/admin/role/**")
							.hasAnyAuthority("ROLE_ADMIN", "ROLES_MANAGE")
						.requestMatchers(HttpMethod.GET, "/admin/departments", "/api/admin/department/paginated")
							.hasAnyAuthority("ROLE_ADMIN", "DEPARTMENTS_VIEW")
						.requestMatchers("/api/admin/department/**")
							.hasAnyAuthority("ROLE_ADMIN", "DEPARTMENTS_MANAGE")
						.requestMatchers(HttpMethod.GET, "/admin/system-settings", "/api/admin/system-settings/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_VIEW")
						.requestMatchers("/api/admin/system-settings/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")
						// the client feature matrix (per client type) and its single-client exceptions —
						// feature administration, so it rides the system settings permissions
						.requestMatchers(HttpMethod.GET, "/admin/client-features", "/api/admin/client-features/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_VIEW")
						.requestMatchers("/api/admin/client-features/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")

						// ---- RTGS review queue (client-submitted; must precede /back-office/transactions) ----
						.requestMatchers(HttpMethod.GET, "/back-office/transactions/rtgs/**", "/api/back-office/transactions/rtgs/**")
							.hasAnyAuthority("ROLE_ADMIN", "RTGS_VIEW")
						.requestMatchers("/api/back-office/transactions/rtgs/**")
							.hasAnyAuthority("ROLE_ADMIN", "RTGS_APPROVE")

						// ---- telegraphic transfer review queue (client-submitted, international;
						// must precede /back-office/transactions). Maker (process/request-info/
						// resume/notes) needs PROCESS; the supervisor decision needs APPROVE; reject
						// stays open to either, mirroring the review subsystem's reject gate. ----
						.requestMatchers(HttpMethod.GET, "/back-office/transactions/telegraphic-transfer/**", "/api/back-office/transactions/telegraphic-transfer/**")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/telegraphic-transfer/*/approve")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_APPROVE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/telegraphic-transfer/*/reject")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_PROCESS", "TELEGRAPHIC_TRANSFER_APPROVE")
						.requestMatchers("/api/back-office/transactions/telegraphic-transfer/**")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_PROCESS")

						// ---- back office initiated transfers ----
						.requestMatchers("/back-office/transfer/**")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE")
						.requestMatchers(HttpMethod.GET, "/back-office/transactions/**", "/api/back-office/transactions/**")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/initiate", "/api/back-office/transactions/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/initiate/approval",
								"/api/back-office/transactions/approve", "/api/back-office/transactions/reject")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_APPROVE")
						// token resends serve both the capture and approval 2FA flows
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/resend-token",
								"/api/back-office/transactions/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE", "TRANSFER_APPROVE")

						// ---- batch payments ----
						.requestMatchers(HttpMethod.GET, "/back-office/batch-payments/**", "/api/back-office/batch/**")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/batch", "/api/back-office/batch/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/batch/initiate/approval",
								"/api/back-office/batch/approve", "/api/back-office/batch/reject")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_APPROVE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/batch/resendToken",
								"/api/back-office/batch/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_INITIATE", "BATCH_APPROVE")

						// ---- ZIMRA (utility inquiry/register serve the ZIMRA flows) ----
						.requestMatchers(HttpMethod.GET, "/back-office/zimra/**")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_VIEW")
						.requestMatchers("/api/back-office/utility/standing-orders/run-now")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")
						.requestMatchers("/api/back-office/utility/**")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_PROCESS")

						// ---- corporates: per-tab pages (specific tabs before the bare corporate landing) ----
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/transactions")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_TRANSACTIONS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/authorizations")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_AUTHORIZATIONS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/approval-tiers")
							.hasAnyAuthority("ROLE_ADMIN", "APPROVAL_TIERS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/users/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_USERS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/beneficiaries/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_BENEFICIARIES_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/standing-orders/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_STANDING_ORDERS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/details")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_DETAILS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/zimra")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ZIMRA_VIEW")
						// the bare corporate landing renders the accounts tab
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/accounts",
								"/back-office/clients/corporates/*")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ACCOUNTS_VIEW")
						// ---- individuals (retail): pages. MUST precede the /back-office/clients/** catch-all
						// below, which would otherwise hand the whole individuals area to CORPORATES_VIEW ----
						.requestMatchers(HttpMethod.GET, "/back-office/clients/individuals",
								"/back-office/clients/individuals/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_VIEW")

						.requestMatchers(HttpMethod.GET, "/back-office/clients/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATES_VIEW")

						// ---- corporates: APIs (per-resource before the generic client API catch-alls) ----
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/approval-tiers/**")
							.hasAnyAuthority("ROLE_ADMIN", "APPROVAL_TIERS_VIEW")
						.requestMatchers("/api/back-office/client/*/approval-tiers/**")
							.hasAnyAuthority("ROLE_ADMIN", "APPROVAL_TIERS_MANAGE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/user/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_USERS_VIEW")
						.requestMatchers("/api/back-office/client/*/user/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_USERS_MANAGE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/beneficiary/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_BENEFICIARIES_VIEW")
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/standing-order/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_STANDING_ORDERS_VIEW")
						// ---- individuals (retail): APIs. The list reuses the type-parameterised client API, so
						// its INDIVIDUAL path must precede the CORPORATES_VIEW catch-all below. Onboarding and
						// individual administration live on their own /back-office/individual endpoints — the
						// shared client APIs are gated on the CORPORATE_* permissions, and reusing them would
						// either hand individual staff the corporate permissions or let them edit corporates ----
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/INDIVIDUAL/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_VIEW")
						.requestMatchers(HttpMethod.GET, "/api/back-office/individual/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_VIEW")
						.requestMatchers("/api/back-office/individual/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_MANAGE")

						.requestMatchers(HttpMethod.GET, "/api/back-office/client/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATES_VIEW")
						// remaining client API mutations: corporate details + status updates
						.requestMatchers("/api/back-office/client/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_DETAILS_MANAGE")
						// account inquiry also serves the transfer capture form
						.requestMatchers(HttpMethod.GET, "/api/back-office/accounts/*/details")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE", "CORPORATE_ACCOUNTS_VIEW")
						.requestMatchers(HttpMethod.GET, "/api/back-office/accounts/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ACCOUNTS_VIEW")
						.requestMatchers("/api/back-office/accounts/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ACCOUNTS_MANAGE")

						// ---- backstop: any back office page/API not matched above needs at least one
						// back office view authority (every role grants one); blocks client users ----
						.requestMatchers("/back-office/**", "/api/back-office/**")
							.hasAnyAuthority(backOfficeViewAuthorities())
						// ---- admin backstop: an unmatched /admin path requires an admin-section
						// authority, NOT the whole back office population. Keeps a future unmatched
						// admin endpoint from being reachable by any back office _VIEW holder (e.g. a
						// teller). All current admin paths are matched explicitly above. ----
						.requestMatchers("/admin/**", "/api/admin/**")
							.hasAnyAuthority(adminViewAuthorities())

						.requestMatchers("/accounts/**","/batch-payments/**","/service-request-batches/**", "/transactions/**","/transfer/**","/beneficiaries/**","/payment/**","/api/client/**")
							.hasRole("CLIENT")
						.anyRequest()
							.authenticated())
				.csrf(csrf -> {}) // CSRF protection enabled for all endpoints
				.formLogin( config -> config
								.loginPage("/auth/login")
								.loginProcessingUrl("/auth/login")
								.successHandler(authenticationSuccessHandler)
								.permitAll())
				.logout(config -> config
						.logoutUrl("/auth/logout")
						.clearAuthentication(true)
						.invalidateHttpSession(true)
						.logoutSuccessUrl("/auth/login?logout=success")
						.deleteCookies("JSESSIONID", "remember-me"))
				// Save the page the user was on BEFORE bouncing them to login, so they can be returned to it.
				// Spring's HttpSessionRequestCache keeps the saved request IN the session, so a plain
				// invalidSessionUrl/expiredUrl redirect would destroy it along with the session.
				.requestCache(config -> config.requestCache(requestCache))
				.sessionManagement( config -> config
						.invalidSessionStrategy(saveTargetThenRedirect(LOGIN_INVALID_URL))
						.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
						.sessionFixation().newSession() // SECURITY: Use newSession() to prevent session attribute poisoning
						.maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
						.sessionRegistry(sessionRegistry())
						.expiredSessionStrategy(event -> saveTargetThenRedirect(LOGIN_EXPIRED_URL)
								.onInvalidSessionDetected(event.getRequest(), event.getResponse())))
					.exceptionHandling(config -> config
						.accessDeniedHandler(accessDeniedHandler())
						.authenticationEntryPoint(new AjaxAwareAuthenticationEntryPoint("/auth/login?error=unauth"))
					)
				.headers(headers -> headers
						.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
				);
		return http.build();
	}

	/**
	 * Stashes the requested page in the request cache, then sends the user to login. Used for both a dead
	 * session and one expired by a concurrent login, so that after signing in they resume where they were.
	 * <p>
	 * The {@code getSession(true)} is NOT optional. Spring's default SimpleRedirectInvalidSessionStrategy
	 * mints a fresh session before redirecting; a custom strategy that omits it lets the browser carry the
	 * dead session id into the redirect, so the login page is itself judged to have an invalid session and
	 * redirects again — ERR_TOO_MANY_REDIRECTS. saveRequest cannot create the session for us either: the
	 * cache matcher deliberately excludes /auth/**, so on the login page it saves nothing.
	 */
	private InvalidSessionStrategy saveTargetThenRedirect(String loginUrl) {

		return (request, response) -> {
			requestCache.saveRequest(request, response);
			request.getSession(true);
			REDIRECT.sendRedirect(request, response, loginUrl);
		};
	}

	/**
	 * Backstop authority list: ROLE_ADMIN plus every back office _VIEW permission.
	 * Built from the enum so new domains are covered without touching this class.
	 * Any back office role grants at least one view, so this admits exactly the
	 * back office population while excluding client users.
	 */
	private static String[] backOfficeViewAuthorities() {

		var authorities = SystemPermission.backOfficePermissions().stream()
				.map(Enum::name)
				.filter(name -> name.endsWith("_VIEW"))
				.collect(Collectors.toCollection(ArrayList::new));
		authorities.add("ROLE_ADMIN");
		return authorities.toArray(String[]::new);
	}

	// Administration-section domains (the /admin pages: back office users, roles, departments,
	// system settings). Mirrors the SystemPermission domain labels for that section.
	private static final Set<String> ADMIN_DOMAINS =
			Set.of("Back office users", "Roles", "Departments", "System settings");

	private static String[] adminViewAuthorities() {

		var authorities = SystemPermission.backOfficePermissions().stream()
				.filter(permission -> ADMIN_DOMAINS.contains(permission.getDomain()))
				.map(Enum::name)
				.filter(name -> name.endsWith("_VIEW"))
				.collect(Collectors.toCollection(ArrayList::new));
		authorities.add("ROLE_ADMIN");
		return authorities.toArray(String[]::new);
	}

	@Bean
	public AuthenticationProvider daoAuthenticationProvider() {

		DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
		provider.setPasswordEncoder(bCryptPasswordEncoder());
		provider.setUserDetailsService(userDetailsService);
		return provider;
	}

	@Bean
	public BCryptPasswordEncoder bCryptPasswordEncoder() {
		// SECURITY: Strength 12 provides ~4x more resistance to brute-force than default (10)
		// Backward compatible - existing passwords hashed with lower strength still verify correctly
		return new BCryptPasswordEncoder(12);
	}
	@Bean
	public AccessDeniedHandler accessDeniedHandler(){
		return new AccessDeniedHandlerImpl();
	}

	@Bean
	public SessionRegistry sessionRegistry() {
		return new SessionRegistryImpl();
	}

	@Bean
	public static ServletListenerRegistrationBean httpSessionEventPublisher() {
		return new ServletListenerRegistrationBean(new HttpSessionEventPublisher());
	}
}
