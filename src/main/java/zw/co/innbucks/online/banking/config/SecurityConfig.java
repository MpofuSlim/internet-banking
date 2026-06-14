package zw.co.innbucks.online.banking.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import zw.co.innbucks.online.banking.security.handlers.AccessDeniedHandlerImpl;
import zw.co.innbucks.online.banking.security.handlers.AjaxAwareAuthenticationEntryPoint;
import zw.co.innbucks.online.banking.security.handlers.CustomAuthenticationSuccessHandler;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {

	private final ServiceConfig                      serviceConfig;
	private final UserDetailsService                 userDetailsService;
	private final CustomAuthenticationSuccessHandler authenticationSuccessHandler;

	@Bean
	public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {

		// @formatter:off
			http.authorizeHttpRequests(authorizeRequests -> authorizeRequests
						.requestMatchers("/auth/**",  "/api/auth/**", "/actuator/**","/css/**", "/js/**",
								"/img/**","/svg/**", "/vendor/**")
							.permitAll()
						// Per-corporate IDC tab - credit + admin only (must come before sibling tab rule)
						.requestMatchers(
								"/back-office/clients/corporates/*/invoice-discounting",
								"/api/back-office/client/*/invoice-discounting")
							.hasAnyRole("ADMIN", "BACK_OFFICE_CREDIT_OFFICER", "BACK_OFFICE_CREDIT_SUPERVISOR")
						// Other per-corporate tabs - admin + system support only
						.requestMatchers(
								"/back-office/clients/corporates/*/accounts/**",
								"/back-office/clients/corporates/*/users/**",
								"/back-office/clients/corporates/*/beneficiaries/**",
								"/back-office/clients/corporates/*/standing-orders/**",
								"/back-office/clients/corporates/*/zimra/**",
								"/back-office/clients/corporates/*/details/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR")
						// Corporates list + bare corporate landing - admin + system support + credit
						.requestMatchers(
								"/back-office/clients/corporates",
								"/back-office/clients/corporates/*")
							.hasAnyRole("ADMIN", "BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR",
									"BACK_OFFICE_CREDIT_OFFICER", "BACK_OFFICE_CREDIT_SUPERVISOR")
						// RTGS Review - tellers + operations + system support (must come before /transactions)
						.requestMatchers("/back-office/transactions/rtgs/**", "/api/back-office/transactions/rtgs/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_TELLER", "BACK_OFFICE_TELLER_SUPERVISOR",
									"BACK_OFFICE_OPERATIONS_OFFICER", "BACK_OFFICE_OPERATIONS_SUPERVISOR",
									"BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR")
						// Telegraphic transfers - STRICTLY the International Banking roles; must come
						// before the /transactions catch-all below or tellers would match it first
						.requestMatchers("/back-office/transactions/tt/**", "/api/back-office/transactions/tt/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_TT_OFFICER", "BACK_OFFICE_TT_SUPERVISOR")
						// Transactions (non-RTGS) - tellers + operations
						.requestMatchers("/back-office/transactions/**", "/api/back-office/transactions/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_TELLER", "BACK_OFFICE_TELLER_SUPERVISOR",
									"BACK_OFFICE_OPERATIONS_OFFICER", "BACK_OFFICE_OPERATIONS_SUPERVISOR")
						// Batch payments - tellers + operations
						.requestMatchers("/back-office/batch-payments/**", "/api/back-office/batch-payments/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_TELLER", "BACK_OFFICE_TELLER_SUPERVISOR",
									"BACK_OFFICE_OPERATIONS_OFFICER", "BACK_OFFICE_OPERATIONS_SUPERVISOR")
						// ZIMRA - tellers + system support
						.requestMatchers("/back-office/zimra/**", "/api/back-office/zimra/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_TELLER", "BACK_OFFICE_TELLER_SUPERVISOR",
									"BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR")
						// Invoice discounting list pages - credit + system support
						.requestMatchers(
								"/back-office/suppliers/**", "/api/back-office/suppliers/**",
								"/back-office/debtors/**", "/api/back-office/debtors/**",
								"/back-office/invoice-discounting/**", "/api/back-office/invoice-discounting/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR",
									"BACK_OFFICE_CREDIT_OFFICER", "BACK_OFFICE_CREDIT_SUPERVISOR")
						// RTGS Transfer initiation - tellers + operations officers
						.requestMatchers("/back-office/transfer/**", "/api/back-office/transfer/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_TELLER", "BACK_OFFICE_OPERATIONS_OFFICER")
						// Back office fallback - any BO user (kept loose for unenumerated paths)
						.requestMatchers("/back-office/**","/api/back-office/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE", "BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR")
						.requestMatchers("/admin/**","/api/admin/**")
							.hasAnyRole("ADMIN", "BACK_OFFICE_SYSTEM_SUPPORT", "BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR")
						.requestMatchers("/accounts/**","/batch-payments/**", "/transactions/**","/transfer/**","/beneficiaries/**","/payment/**","/invoice-discounting/**","/api/client/**")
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
				.sessionManagement( config -> config
						.invalidSessionUrl("/auth/login")
						.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
						.sessionFixation().newSession() // SECURITY: Use newSession() to prevent session attribute poisoning
						.maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
						.sessionRegistry(sessionRegistry())
						.expiredUrl("/auth/login?expired=session"))
					.exceptionHandling(config -> config
						.accessDeniedHandler(accessDeniedHandler())
						.authenticationEntryPoint(new AjaxAwareAuthenticationEntryPoint("/auth/login?error=unauth"))
					)
				.headers(headers -> headers
						.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
				);
		return http.build();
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
