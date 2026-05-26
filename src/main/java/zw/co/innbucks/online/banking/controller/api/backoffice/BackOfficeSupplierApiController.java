package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/suppliers")
public class BackOfficeSupplierApiController {

	private final ParticipantService          participantService;
	private final ParticipantMapper           participantMapper;
	private final InvoiceDiscountingService   invoiceDiscountingService;

	@GetMapping
	ResponseEntity<DataTableDto<ParticipantDto>> getSuppliers(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		var pageable = PageUtil.toPageable(start, length, "name");
		var page = participantService.getEnabledSuppliers(search, pageable);

		var dtos = participantMapper.mapFromDomainList(page.getContent());
		// populate per-supplier outstanding for the utilisation column
		dtos.forEach(dto -> dto.setOutstandingAmount(invoiceDiscountingService.getSupplierOutstanding(dto.getId())));

		var dataTable = DataTableDto.<ParticipantDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(dtos)
				.build();

		return ResponseEntity.ok(dataTable);
	}
}
