package zw.co.innbucks.online.banking.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import zw.co.innbucks.online.banking.security.interceptor.SessionValidityInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.LoginRedirectInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.MultiFactorAuthInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.TermsAcceptanceInterceptor;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;
import zw.co.innbucks.online.banking.web.PageDataInterceptor;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

	private final ProfileSwitchService profileSwitchService;
	private final ObjectMapper         objectMapper;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {

		registry.addInterceptor(new LoginRedirectInterceptor())
				.addPathPatterns("/auth/login")
				.order(1);

		registry.addInterceptor(new MultiFactorAuthInterceptor())
				.order(2)
				.excludePathPatterns("/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		// Runs AFTER 2FA and terms: those decide whether the session may proceed at all; this re-checks,
		// on every request, that the account still exists, still holds the mandate the session is using, and
		// may still act as the profile it is acting as. Without it, revoking anything only takes effect at
		// the user's next sign-in — which could be tomorrow.
		registry.addInterceptor(new SessionValidityInterceptor(profileSwitchService))
				.order(4)
				.excludePathPatterns("/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		// "/error" is load-bearing, not tidiness: the error dispatch is a fresh request that runs the
		// interceptors again. Intercept it and a user who has not accepted the terms is redirected to "/"
		// — which, if "/" is what failed, fails again, forwards to "/error" again, and the browser dies in
		// an infinite redirect loop instead of showing the error page. Every newly onboarded client starts
		// with the terms unaccepted, so this is exactly who it strands.
		registry.addInterceptor(new TermsAcceptanceInterceptor())
				.order(3)
				.excludePathPatterns("/", "/error", "/error/**", "/auth/**", "/api/auth/**",
						"/api/multi-factor-auth/**", "/actuator/**",
						"/api/user/acceptTerms", "/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		// A page asked for as JSON answers with its data instead of the page (the separate frontends read them this
		// way). Last, so every gate above has already let the request through.
		registry.addInterceptor(new PageDataInterceptor(objectMapper))
				.order(5)
				.addPathPatterns(PAGE_DATA_PATHS);
	}

	/**
	 * The pages whose data can be read as JSON: every staff page and every customer page, so a separate frontend
	 * shows exactly what these pages show. Each still answers only to whoever may open it as HTML — the security
	 * rules are not touched. WebConfigTest fails if a page controller's address is not covered here.
	 */
	static final String[] PAGE_DATA_PATHS = {
			// staff
			"/", "/back-office/**", "/admin/**", "/user/profile", "/exchange-rates", "/support",
			// customers
			"/accounts/**", "/batch-payments/**", "/batches/**", "/beneficiaries/**", "/invoice-confirmations/**",
			"/invoice-discounting/**", "/payment/**", "/profiles/**", "/service-request-batches/**",
			"/service-requests/**", "/standing-orders/**", "/transactions/**", "/transfer/**"};
}
