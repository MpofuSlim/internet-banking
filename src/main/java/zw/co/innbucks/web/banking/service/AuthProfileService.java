package zw.co.innbucks.web.banking.service;

import zw.co.innbucks.core.dto.profile.ExchangeRateDto;

import java.util.List;

public interface AuthProfileService {

	List<ExchangeRateDto> getExchangeRates();

}
