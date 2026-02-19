package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.AnchorDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.AnchorMapper;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.service.AnchorService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/invoice-discounting")
public class ClientInvoiceDiscountingApiController {

	protected final InvoiceMapper              invoiceMapper;
	protected final AnchorMapper               anchorMapper;
	protected final InvoiceDiscountingService   service;
	protected final AnchorService              anchorService;
	protected final AuthorizationService       authorizationService;

	@PostMapping(value = "initiate")
	ResponseEntity<ActionResponseDto> initiate(@RequestBody @Valid InvoiceDto request) {

		var response = service.initiate(invoiceMapper.mapToDomain(request));
		return ResponseEntity.ok(response);
	}

	@PostMapping(value = "initiate/approval")
	ResponseEntity<ActionResponseDto> initiateApproval(@RequestBody @Valid ActionRequestDto request) {

		var response = service.initiateApproval(request.getRequestId());
		return ResponseEntity.ok(response);
	}

	@PostMapping(value = "approve")
	ResponseEntity<InvoiceDto> approve(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		var response = service.processClientApproval(request);
		return ResponseEntity.ok(invoiceMapper.mapFromDomain(response));
	}

	@PostMapping(value = "reject")
	ResponseEntity<InvoiceDto> reject(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		var response = service.processClientApproval(approvalRequest);
		return ResponseEntity.ok(invoiceMapper.mapFromDomain(response));
	}

	@PostMapping(value = "cancel")
	ResponseEntity<InvoiceDto> cancel(@RequestBody @Valid ActionRequestDto request) {

		var response = service.cancel(request.getRequestId());
		return ResponseEntity.ok(invoiceMapper.mapFromDomain(response));
	}

	@PostMapping("resendToken")
	public ResponseEntity<ActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {

		var response = authorizationService.resendActionToken(request, false);
		return ResponseEntity.ok(response);
	}

	@PostMapping("resendToken/alternateChannel")
	public ResponseEntity<ActionResponseDto> resendTokenToAlternateChannel(
			@RequestBody @Valid ActionTokenRequestDto request) {

		var response = authorizationService.resendActionToken(request, true);
		return ResponseEntity.ok(response);
	}

	@GetMapping("all")
	ResponseEntity<DataTableDto<InvoiceDto>> getInvoices(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		length = Math.min(Math.max(length, 1), 100);
		int page = start / length;
		Pageable pageable = PageRequest.of(page, length, Sort.Direction.DESC, "created");

		var clientId = WebUtil.getParticipantId();
		var invoicesPage = service.getClientInvoices(clientId, search, pageable);

		var dataTable = DataTableDto.<InvoiceDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(invoicesPage.getTotalElements())
				.recordsFiltered(invoicesPage.getTotalElements())
				.data(invoiceMapper.mapFromDomainList(invoicesPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping("anchors")
	ResponseEntity<List<AnchorDto>> getActiveAnchors() {

		var anchors = anchorService.getActiveAnchors();
		return ResponseEntity.ok(anchorMapper.mapFromDomainList(anchors));
	}
}
