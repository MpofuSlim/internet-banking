package zw.co.innbucks.online.banking.controller.api;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.profile.ExchangeRateDto;
import zw.co.innbucks.online.banking.service.AuthProfileService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@AllArgsConstructor
@RequestMapping(BASE_URI + "/exchange-rates")
public class ExchangeRatesApiController {

	final AuthProfileService authProfileService;

	@GetMapping()
	public ResponseEntity<List<ExchangeRateDto>> getExchangeRates() {

		List<ExchangeRateDto> exchangeRates = authProfileService.getExchangeRates();
		return ResponseEntity.ok(exchangeRates);

	}
}
