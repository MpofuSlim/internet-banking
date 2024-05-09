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
	int    userMaxConcurrentSessions    = 2;
	int    maxUserPendingActions        = 5;
	int    maxTokenVerificationAttempts = 5;
	private long    tokenExpiry             = 15;
	private boolean logClearToken           = true;
	private String  notificationSourceEmail = "help@ndorobank.com";

}
