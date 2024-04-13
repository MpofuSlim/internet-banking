package zw.co.innbucks.web.banking.controller.api.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.web.banking.service.ClientAccountService;

import java.time.LocalDate;
import java.util.Optional;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/{clientId}/account/")
public class ClientAccountApiController {

	final ClientAccountService clientAccountService;

	@GetMapping(value = "{accountId}/balance")
	ResponseEntity<BalanceInquiryResponse> getAccountBalance(@PathVariable String clientId,
	                                                         @PathVariable String accountId) {

		//todo validate clientId if user is client and return error if client does not match
		return ResponseEntity.ok(clientAccountService.getAccountBalance(clientId, accountId));
	}

	@GetMapping(value = {"{accountId}/statement", "{accountId}/statement/{startDate}/{endDate}"})
	ResponseEntity<StatementDto> getAccountStatement(@PathVariable String clientId,
	                                                 @PathVariable String accountId,
	                                                 @DateTimeFormat(pattern = "yyyy-MM-dd")
	                                                 @PathVariable Optional<LocalDate> startDate,
	                                                 @DateTimeFormat(pattern = "yyyy-MM-dd")
	                                                 @PathVariable Optional<LocalDate> endDate) {

		//todo validate clientId if user is client and return error if client does not match
		var accountStatement = clientAccountService.getAccountStatement(clientId, accountId, startDate, endDate);
		return ResponseEntity.ok(accountStatement);
	}

}
