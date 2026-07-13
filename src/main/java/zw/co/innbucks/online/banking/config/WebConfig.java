package zw.co.innbucks.online.banking.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import zw.co.innbucks.online.banking.security.interceptor.ActiveProfileInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.LoginRedirectInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.MultiFactorAuthInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.TermsAcceptanceInterceptor;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

	private final ProfileSwitchService profileSwitchService;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {

		registry.addInterceptor(new LoginRedirectInterceptor())
				.addPathPatterns("/auth/login")
				.order(1);

		registry.addInterceptor(new MultiFactorAuthInterceptor())
				.order(2)
				.excludePathPatterns("/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		// Runs AFTER 2FA and terms: those decide whether the session may proceed at all; this decides
		// which profile it is still allowed to proceed AS.
		registry.addInterceptor(new ActiveProfileInterceptor(profileSwitchService))
				.order(4)
				.excludePathPatterns("/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		registry.addInterceptor(new TermsAcceptanceInterceptor())
				.order(3)
				.excludePathPatterns("/", "/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/api/user/acceptTerms", "/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");
	}
}
