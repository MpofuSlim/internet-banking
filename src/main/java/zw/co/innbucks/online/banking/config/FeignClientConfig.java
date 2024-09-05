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

		return Logger.Level.FULL;
	}

}
