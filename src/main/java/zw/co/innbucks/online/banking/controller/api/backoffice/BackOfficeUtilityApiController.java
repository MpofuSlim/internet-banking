package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;
import zw.co.innbucks.online.banking.domain.dto.UtilityRegistrationRequest;
import zw.co.innbucks.online.banking.service.UtilityService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/utility")
public class BackOfficeUtilityApiController {

	private final UtilityService utilityService;

	@PostMapping("inquiry")
	public ResponseEntity<TransactionDto> inquiry(@RequestBody UtilityInquiryRequest request) {

		var response = utilityService.backOfficeInquiry(request);
		return ResponseEntity.ok(response);
	}

	@PostMapping("register")
	public ResponseEntity<TransactionDto> registerAccounts(@RequestBody UtilityRegistrationRequest request) {

		var response = utilityService.registerAccounts(request);
		return ResponseEntity.ok(response);
	}
}
