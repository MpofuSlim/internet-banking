package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderDto;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.StandingOrderService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Back Office Standing Order API — read-only, scoped to a single corporate client.
 * Mirrors the per-client URL pattern used by Beneficiaries / Users / Accounts
 * (see {@code BackOfficeBeneficiaryApiController}). No initiate / approve / cancel:
 * a standing order is a customer mandate. Exceptional cancellations (fraud,
 * deceased client, court order) are handled via internal escalation outside this app.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/standing-order")
public class BackOfficeStandingOrderApiController {

	private final StandingOrderService service;
	private final StandingOrderMapper  mapper;
	private final TransactionMapper    transactionMapper;

	@GetMapping("/all")
	ResponseEntity<List<StandingOrderDto>> getAll(@PathVariable String clientId) {
		var orders = service.getClientStandingOrders(clientId);
		return ResponseEntity.ok(mapper.mapFromDomainList(orders));
	}

	@SneakyThrows
	@GetMapping("/{id}")
	ResponseEntity<StandingOrderDto> getById(
			@PathVariable String clientId,
			@PathVariable String id) {

		var order = service.getClientStandingOrder(clientId, id)
				.orElseThrow(() -> new ResourceNotFoundException("Standing order not found"));

		var dto = mapper.mapFromDomain(order);
		dto.setExecutionSummary(service.getExecutionSummary(clientId, id));
		return ResponseEntity.ok(dto);
	}

	@GetMapping("/{id}/executions")
	ResponseEntity<DataTableDto<TransactionDto>> getExecutions(
			@PathVariable String clientId,
			@PathVariable String id,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length) {

		var transactionsPage = service.getExecutionHistory(
				clientId, id, PageUtil.toPageable(start, length));

		return ResponseEntity.ok(DataTableDto.<TransactionDto>builder()
				.draw(draw).start(start)
				.recordsTotal(transactionsPage.getTotalElements())
				.recordsFiltered(transactionsPage.getTotalElements())
				.data(transactionMapper.mapFromDomainList(transactionsPage.getContent()))
				.build());
	}

	@GetMapping("/{id}/summary")
	ResponseEntity<StandingOrderExecutionSummary> getSummary(
			@PathVariable String clientId,
			@PathVariable String id) {
		return ResponseEntity.ok(service.getExecutionSummary(clientId, id));
	}
}
