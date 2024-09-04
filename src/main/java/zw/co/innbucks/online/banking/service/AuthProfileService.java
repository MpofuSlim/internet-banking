package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.dto.profile.ExchangeRateDto;
import zw.co.innbucks.core.model.BankTranType;

import java.util.List;
import java.util.Optional;

public interface AuthProfileService {

	List<ExchangeRateDto> getExchangeRates();

	List<BankDto> getBanksByTranType(Optional<BankTranType> optionalTranType);

}
