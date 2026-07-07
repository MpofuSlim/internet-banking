package zw.co.innbucks.online.banking.controller.api.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.InternationalBankDto;
import zw.co.innbucks.online.banking.domain.mapper.InternationalBankMapper;
import zw.co.innbucks.online.banking.service.InternationalBankService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Type-ahead source for the TT beneficiary/intermediary bank pickers (TomSelect with
 * server-side search). The 100k+-row directory is never sent whole to the browser.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/international-banks")
public class ClientInternationalBankApiController {

	private final InternationalBankService service;
	private final InternationalBankMapper  mapper;

	@GetMapping
	ResponseEntity<List<InternationalBankDto>> search(
			@RequestParam(value = "q", required = false) String query,
			@RequestParam(value = "limit", required = false, defaultValue = "10") int limit) {
		return ResponseEntity.ok(mapper.mapFromDomainList(service.search(query, limit)));
	}
}
