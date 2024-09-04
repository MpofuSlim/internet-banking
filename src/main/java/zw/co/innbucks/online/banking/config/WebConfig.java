package zw.co.innbucks.online.banking.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import zw.co.innbucks.online.banking.security.interceptor.LoginRedirectInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.MultiFactorAuthInterceptor;
import zw.co.innbucks.online.banking.security.interceptor.TermsAcceptanceInterceptor;

@Configuration
public class WebConfig implements WebMvcConfigurer {

	@Override
	public void addInterceptors(InterceptorRegistry registry) {

		registry.addInterceptor(new LoginRedirectInterceptor())
				.addPathPatterns("/auth/login")
				.order(1);

		registry.addInterceptor(new MultiFactorAuthInterceptor())
				.order(2)
				.excludePathPatterns("/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		registry.addInterceptor(new TermsAcceptanceInterceptor())
				.order(3)
				.excludePathPatterns("/", "/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/api/client/user/acceptTerms", "/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");
	}
}
