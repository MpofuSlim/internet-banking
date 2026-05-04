package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.BeneficiaryDto;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.service.BeneficiaryService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/beneficiary")
public class BackOfficeBeneficiaryApiController {

	protected final BeneficiaryService service;
	protected final BeneficiaryMapper  mapper;

	@GetMapping("/paginated")
	ResponseEntity<DataTableDto<BeneficiaryDto>> getPaginated(
			@PathVariable String clientId,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		var beneficiariesPage = StringUtils.hasText(search)
				? service.searchClientBeneficiaries(clientId, search, pageable)
				: service.getClientBeneficiariesPaged(clientId, pageable);

		return ResponseEntity.ok(DataTableDto.<BeneficiaryDto>builder()
				.draw(draw).start(start)
				.recordsTotal(beneficiariesPage.getTotalElements())
				.recordsFiltered(beneficiariesPage.getTotalElements())
				.data(mapper.mapFromDomainList(beneficiariesPage.getContent()))
				.build());
	}
}
