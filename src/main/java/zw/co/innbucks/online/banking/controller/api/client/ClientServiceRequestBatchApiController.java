package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ServiceRequestBatchDto;
import zw.co.innbucks.online.banking.domain.dto.ServiceRequestDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestBatchMapper;
import zw.co.innbucks.online.banking.domain.mapper.ServiceRequestMapper;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/service-request-batch/")
public class ClientServiceRequestBatchApiController {

	protected final ServiceRequestBatchService service;
	protected final ServiceRequestBatchMapper  mapper;
	protected final ServiceRequestMapper       instructionMapper;
	protected final AuthorizationService       authorizationService;
	protected final FileExportService          fileExportService;

	@PostMapping()
	ResponseEntity<ActionResponseDto> uploadBatch(@RequestParam("batchFile") MultipartFile batchFile,
	                                              @RequestParam("batchReference") String batchReference,
	                                              @RequestParam("sourceAccountId") String sourceAccountId,
	                                              @RequestParam("feeAccountId") String feeAccountId,
	                                              @RequestParam(value = "notificationEmails", required = false)
	                                              String notificationEmails) {

		var emails = parseEmails(notificationEmails);
		var response = service.processBatchUpload(batchFile, batchReference, sourceAccountId, feeAccountId, emails);
		return ResponseEntity.ok(response);
	}

	@PostMapping(value = "initiate/approval")
	ResponseEntity<ActionResponseDto> initiateBatchApproval(@RequestBody @Valid ActionRequestDto request) {

		var response = service.initiateApproval(request.getRequestId());
		return ResponseEntity.ok(response);
	}

	@PostMapping(value = "approve")
	ResponseEntity<ActionResponseDto> approveBatch(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		var response = service.processApproval(request);
		return ResponseEntity.ok(response);
	}

	@PostMapping(value = "reject")
	ResponseEntity<ActionResponseDto> rejectBatch(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		var response = service.processApproval(approvalRequest);
		return ResponseEntity.ok(response);
	}

	@PostMapping(value = "cancel")
	ResponseEntity<ServiceRequestBatchDto> cancelBatch(@RequestBody @Valid ActionRequestDto request) {

		var response = service.cancelRequest(request.getRequestId());
		return ResponseEntity.ok(mapper.mapFromDomain(response));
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

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<ServiceRequestBatchDto>> getBatchesPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		Page<ServiceRequestBatch> batchesPage;
		if (StringUtils.hasText(search)) {
			batchesPage = service.searchClientBatches(WebUtil.getParticipantId(), search, pageable);
		} else {
			batchesPage = service.getClientBatches(WebUtil.getParticipantId(), pageable);
		}

		var dataTable = DataTableDto.<ServiceRequestBatchDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(batchesPage.getTotalElements())
				.recordsFiltered(batchesPage.getTotalElements())
				.data(mapper.mapFromDomainList(batchesPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping("{batchId}/instructions")
	ResponseEntity<DataTableDto<ServiceRequestDto>> getBatchInstructions(
			@PathVariable String batchId,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length) {

		Pageable pageable = PageUtil.toPageable(start, length);
		Page<ServiceRequest> instructionsPage = service.getBatchInstructions(WebUtil.getParticipantId(), batchId,
				pageable);

		var dataTable = DataTableDto.<ServiceRequestDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(instructionsPage.getTotalElements())
				.recordsFiltered(instructionsPage.getTotalElements())
				.data(instructionMapper.mapFromDomainList(instructionsPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping(value = "{batchId}/report/summary")
	public ResponseEntity<Resource> downloadSummaryReport(@PathVariable String batchId) {

		ByteArrayInputStream stream = fileExportService.generateServiceRequestBatchConfirmation(
				WebUtil.getParticipantId(), batchId);
		InputStreamResource file = new InputStreamResource(stream);
		String filename = String.format("Batch-Cash-Requests-Confirmation-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/pdf"))
				.body(file);
	}

	@GetMapping(value = "{batchId}/report/detailed")
	public ResponseEntity<Resource> downloadDetailedReport(@PathVariable String batchId) {

		ByteArrayInputStream stream = fileExportService.generateServiceRequestBatchDetailedReport(
				WebUtil.getParticipantId(), batchId);
		InputStreamResource file = new InputStreamResource(stream);
		String filename = String.format("Batch-Cash-Requests-Detailed-Report-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}

	// Optional comma-separated recipients from the upload modal → trimmed, blank-free list.
	private static List<String> parseEmails(String csv) {
		if (!StringUtils.hasText(csv)) {
			return List.of();
		}
		return Arrays.stream(csv.split(","))
				.map(String::trim)
				.filter(StringUtils::hasText)
				.toList();
	}
}
