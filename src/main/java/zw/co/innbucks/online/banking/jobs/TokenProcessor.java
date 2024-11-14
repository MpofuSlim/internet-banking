package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.TokenService;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class TokenProcessor {

	protected final ServiceConfig serviceConfig;
	protected final TokenService  tokenService;

	@Scheduled(cron = "${app.job.token-cleaner.cron:0 0/25 * * * ?}")
	public void deleteDeviceTokens() {

		log.info("Token cleaner has started");

		tokenService.deleteExpiredToken(LocalDateTime.now().minusMinutes(serviceConfig.getDefaultTokenExpiry()));

		log.info("Token cleaner has finished");

	}

}
