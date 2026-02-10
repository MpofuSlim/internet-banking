package zw.co.innbucks.online.banking.service.impl;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.dto.profile.ExchangeRateDto;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.core.rest.client.AuthProfileInterfaceClient;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.CacheService;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@AllArgsConstructor
public class AuthProfileServiceImpl implements AuthProfileService {

	final AuthProfileInterfaceClient authProfileClient;
	final CacheService               cacheService;

	@Override
	public List<BankDto> getBanksByTranType(Optional<BankTranType> optionalTranType) {

		List<BankDto> banks = cacheService.getBanks().orElseGet(() -> {
			List<BankDto> fetched = authProfileClient.getBanks();
			cacheService.cacheBanks(fetched);
			return fetched;
		});

		return banks.stream()
				.filter(bank -> optionalTranType.map(tt -> bank.getTranTypes().contains(tt)).orElse(true))
				.sorted(Comparator.comparing(BankDto::getName))
				.collect(Collectors.toList());

	}

	@Override
	@Cacheable(value = "exchange-rates")
	public List<ExchangeRateDto> getExchangeRates() {

		return authProfileClient.getExchangeRates();
	}
}
