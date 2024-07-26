package zw.co.innbucks.web.banking.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import zw.co.innbucks.web.banking.security.interceptor.MultiFactorAuthInterceptor;
import zw.co.innbucks.web.banking.security.interceptor.TermsAcceptanceInterceptor;

@Configuration
public class WebConfig implements WebMvcConfigurer {

	@Override
	public void addInterceptors(InterceptorRegistry registry) {

		registry.addInterceptor(new MultiFactorAuthInterceptor())
				.order(1)
				.excludePathPatterns("/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");

		registry.addInterceptor(new TermsAcceptanceInterceptor())
				.order(2)
				.excludePathPatterns("/", "/auth/**", "/api/auth/**", "/api/multi-factor-auth/**", "/actuator/**",
						"/css/**", "/js/**", "/img/**", "/svg/**", "/vendor/**");
	}
}
