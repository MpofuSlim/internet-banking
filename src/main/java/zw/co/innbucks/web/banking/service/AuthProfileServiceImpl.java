package zw.co.innbucks.web.banking.service;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.dto.profile.ExchangeRateDto;
import zw.co.innbucks.core.rest.client.AuthProfileInterfaceClient;

import java.util.List;

@Slf4j
@Service
@AllArgsConstructor
public class AuthProfileServiceImpl implements AuthProfileService{

	final AuthProfileInterfaceClient authProfileClient;

	@Override
	public List<ExchangeRateDto> getExchangeRates() {

		return authProfileClient.getExchangeRates();
	}
}
