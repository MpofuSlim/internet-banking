package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderDto;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderExecutionSummary;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.StandingOrderMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/standing-order/")
public class ClientStandingOrderApiController {

	private final StandingOrderService service;
	private final StandingOrderMapper  mapper;
	private final TransactionMapper    transactionMapper;
	private final AuthorizationService authorizationService;
	private final ActionService        actionService;

	@PostMapping("initiate")
	ResponseEntity<ActionResponseDto> initiate(@Valid @RequestBody StandingOrderDto dto) {
		return ResponseEntity.ok(service.initiate(mapper.mapToDomain(dto)));
	}

	@SneakyThrows
	@PostMapping("initiate/approval")
	ResponseEntity<ActionResponseDto> initiateApproval(@RequestBody ActionRequestDto request) {
		var queuedAction = actionService.getActionByResource(request.getRequestId(), WebUtil.getParticipantId())
				.orElseThrow(() -> new ResourceNotFoundException("Approval action not found"));

		return ResponseEntity.ok(authorizationService.initiateActionApproval(queuedAction));
	}

	@PostMapping("approve")
	ResponseEntity<StandingOrderDto> approve(@Valid @RequestBody ActionApprovalRequest request) {
		request.setStatus(ApprovalStatus.APPROVED);
		return ResponseEntity.ok(mapper.mapFromDomain(service.processApproval(request)));
	}

	@PostMapping("reject")
	ResponseEntity<StandingOrderDto> reject(@Valid @RequestBody ActionRejectionRequest request) {
		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();
		return ResponseEntity.ok(mapper.mapFromDomain(service.processApproval(approvalRequest)));
	}

	@PostMapping("resendToken")
	ResponseEntity<ActionResponseDto> resendToken(@Valid @RequestBody ActionTokenRequestDto request) {
		return ResponseEntity.ok(authorizationService.resendActionToken(request, false));
	}

	@PostMapping("resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendTokenToAlternateChannel(@Valid @RequestBody ActionTokenRequestDto request) {
		return ResponseEntity.ok(authorizationService.resendActionToken(request, true));
	}

	@PostMapping("{id}/cancel")
	ResponseEntity<Void> cancel(@PathVariable String id) {
		service.cancel(id);
		return ResponseEntity.noContent().build();
	}

	@PostMapping("{id}/pause")
	ResponseEntity<Void> pause(@PathVariable String id) {
		service.pause(id);
		return ResponseEntity.noContent().build();
	}

	@PostMapping("{id}/resume")
	ResponseEntity<Void> resume(@PathVariable String id) {
		service.resume(id);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<StandingOrderDto>> getPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		var ordersPage = StringUtils.hasText(search)
				? service.searchClientStandingOrders(WebUtil.getParticipantId(), search, pageable)
				: service.getClientStandingOrdersPaged(WebUtil.getParticipantId(), pageable);

		return ResponseEntity.ok(DataTableDto.<StandingOrderDto>builder()
				.draw(draw).start(start)
				.recordsTotal(ordersPage.getTotalElements())
				.recordsFiltered(ordersPage.getTotalElements())
				.data(mapper.mapFromDomainList(ordersPage.getContent()))
				.build());
	}

	@SneakyThrows
	@GetMapping("{id}")
	ResponseEntity<StandingOrderDto> getById(@PathVariable String id) {
		var order = service.getClientStandingOrder(WebUtil.getParticipantId(), id)
				.orElseThrow(() -> new ResourceNotFoundException("Standing order not found"));
		var dto = mapper.mapFromDomain(order);
		dto.setExecutionSummary(service.getExecutionSummary(WebUtil.getParticipantId(), id));
		return ResponseEntity.ok(dto);
	}

	@GetMapping("{id}/executions")
	ResponseEntity<DataTableDto<TransactionDto>> getExecutions(
			@PathVariable String id,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length) {

		var transactionsPage = service.getExecutionHistory(
				WebUtil.getParticipantId(), id, PageUtil.toPageable(start, length));

		return ResponseEntity.ok(DataTableDto.<TransactionDto>builder()
				.draw(draw).start(start)
				.recordsTotal(transactionsPage.getTotalElements())
				.recordsFiltered(transactionsPage.getTotalElements())
				.data(transactionMapper.mapFromDomainList(transactionsPage.getContent()))
				.build());
	}

	@GetMapping("{id}/summary")
	ResponseEntity<StandingOrderExecutionSummary> getSummary(@PathVariable String id) {
		return ResponseEntity.ok(service.getExecutionSummary(WebUtil.getParticipantId(), id));
	}
}
