package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.TokenService;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TokenProcessorTest {

	@Mock private ServiceConfig serviceConfig;
	@Mock private TokenService tokenService;

	@InjectMocks private TokenProcessor processor;

	@Test
	void deletesTokensOlderThanConfiguredExpiry() {
		when(serviceConfig.getDefaultTokenExpiry()).thenReturn(10L);
		LocalDateTime before = LocalDateTime.now();

		processor.deleteDeviceTokens();

		ArgumentCaptor<LocalDateTime> captor = ArgumentCaptor.forClass(LocalDateTime.class);
		verify(tokenService).deleteExpiredToken(captor.capture());

		LocalDateTime cutoff = captor.getValue();
		long minutesFromNow = ChronoUnit.MINUTES.between(cutoff, before);
		assertThat(minutesFromNow).isBetween(9L, 11L); // ~10 min earlier than "now"
	}
}
