package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.BeneficiaryDto;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.service.BeneficiaryService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/beneficiary")
public class BackOfficeBeneficiaryApiController {

	protected final BeneficiaryService service;
	protected final BeneficiaryMapper  mapper;

	@GetMapping(value = "/all")
	ResponseEntity<List<BeneficiaryDto>> getClientBeneficiaries(@PathVariable String clientId) {

		var beneficiaries = service.getClientBeneficiaries(clientId);
		return ResponseEntity.ok(mapper.mapFromDomainList(beneficiaries));
	}
}
