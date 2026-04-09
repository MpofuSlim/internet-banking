package zw.co.innbucks.online.banking.controller.api.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;
import zw.co.innbucks.online.banking.service.UtilityService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/utility")
public class ClientUtilityApiController {

	private final UtilityService utilityService;

	@PostMapping("inquiry")
	public ResponseEntity<TransactionDto> inquiry(@RequestBody UtilityInquiryRequest request) {

		var response = utilityService.clientInquiry(request);
		return ResponseEntity.ok(response);
	}
}
