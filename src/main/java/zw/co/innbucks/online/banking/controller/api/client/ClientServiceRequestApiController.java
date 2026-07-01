package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ServiceRequestDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestMapper;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.util.WebUtil;

import org.springframework.data.domain.Page;
import zw.co.innbucks.core.util.PageUtil;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.DataTableDto;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;

import static org.springframework.http.ResponseEntity.ok;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/service-request/")
public class ClientServiceRequestApiController {

	protected final ServiceRequestMapper  mapper;
	protected final ServiceRequestService service;
	protected final AuthorizationService  authorizationService;
	protected final FileExportService     fileExportService;

	@PostMapping(value = "initiate")
	ResponseEntity<ActionResponseDto> initiateRequest(@RequestBody @Valid ServiceRequestDto request) {

		var response = service.initiate(mapper.mapToDomain(request));
		return ResponseEntity.ok(response);

	}

	@PostMapping(value = "initiate/approval")
	ResponseEntity<ActionResponseDto> initiateRequestApproval(@RequestBody @Valid ActionRequestDto request) {

		var response = service.initiateApproval(request.getRequestId());
		return ResponseEntity.ok(response);

	}

	@PostMapping(value = "approve")
	ResponseEntity<ServiceRequestDto> approveRequest(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		var response = service.processApproval(request);
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping(value = "cancel")
	ResponseEntity<ServiceRequestDto> cancelRequest(@RequestBody @Valid ActionRequestDto request) {

		var response = service.cancelRequest(request.getRequestId());
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping(value = "reject")
	ResponseEntity<ServiceRequestDto> rejectRequest(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				// non-null only when rejecting a single instruction inside a Batch Cash Requests upload —
				// then requestId is the parent batch and this is the child instruction (resource entry)
				.resourceEntryId(request.getRequestEntryId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		var response = service.processApproval(approvalRequest);
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping("resendToken")
	public ResponseEntity<ActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {

		var response = authorizationService.resendActionToken(request, false);
		return ResponseEntity.ok(response);
	}

	@PostMapping("resendToken/alternateChannel")
	public ResponseEntity<ActionResponseDto> resendTokenToAlternateChannel(@RequestBody @Valid ActionTokenRequestDto request) {

		var response = authorizationService.resendActionToken(request, true);
		return ResponseEntity.ok(response);
	}

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<ServiceRequestDto>> getServiceRequestsPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		var pageable = PageUtil.toPageable(start, length);

		Page<ServiceRequest> requestsPage;
		if (StringUtils.hasText(search)) {
			requestsPage = service.searchClientServiceRequests(WebUtil.getParticipantId(), search, pageable);
		} else {
			requestsPage = service.getClientServiceRequests(WebUtil.getParticipantId(), pageable);
		}

		var dataTable = DataTableDto.<ServiceRequestDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(requestsPage.getTotalElements())
				.recordsFiltered(requestsPage.getTotalElements())
				.data(mapper.mapFromDomainList(requestsPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping(value = "{requestId}/report")
	public ResponseEntity<Resource> downloadConfirmation(@PathVariable String requestId) {

		ByteArrayInputStream stream = fileExportService.generateServiceRequestConfirmation(
				WebUtil.getParticipantId(), requestId);
		InputStreamResource file = new InputStreamResource(stream);
		String filename = String.format("Service-Request-Confirmation-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/pdf"))
				.body(file);
	}

}
