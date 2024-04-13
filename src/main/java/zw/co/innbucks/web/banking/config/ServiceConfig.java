package zw.co.innbucks.web.banking.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties("service-config")
public class ServiceConfig {

	String rememberMeToken;
	int    rememberMeTokenValidity;
	int    userMaxConcurrentSessions;

}
