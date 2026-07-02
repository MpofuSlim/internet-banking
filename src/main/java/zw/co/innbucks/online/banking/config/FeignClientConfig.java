package zw.co.innbucks.online.banking.config;

import feign.Logger;
import org.springframework.context.annotation.Bean;
import zw.co.innbucks.core.util.FeignClientLogger;

public class FeignClientConfig {

	@Bean
	public FeignClientLogger feignClientLogger() {

		return new FeignClientLogger();
	}

	@Bean
	Logger.Level feignLoggerLevel() {

		// BASIC (method, status, timing) not FULL — FULL logs request/response BODIES, i.e. banking PII,
		// whenever the Feign logger is at DEBUG. BASIC is the safe default for a financial service.
		return Logger.Level.BASIC;
	}

}
