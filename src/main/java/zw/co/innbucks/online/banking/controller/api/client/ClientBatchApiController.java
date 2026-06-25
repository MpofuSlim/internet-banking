package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.util.PageUtil;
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
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BatchDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.mapper.BatchMapper;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/batch/")
public class ClientBatchApiController {

	protected final BatchService         service;
	protected final BatchMapper          batchMapper;
	protected final TransactionMapper    transactionMapper;
	protected final FileExportService    fileExportService;
	protected final AuthorizationService authorizationService;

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

	@PostMapping(value = "cancel")
	ResponseEntity<BatchDto> cancelBatch(@RequestBody @Valid ActionRequestDto request) {

		var response = service.cancelBatch(request.getRequestId());
		return ResponseEntity.ok(batchMapper.mapFromDomain(response));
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

	@GetMapping("all")
	ResponseEntity<List<BatchDto>> getBatches() {

		var clientBatches = service.getClientBatches(WebUtil.getParticipantId());
		return ResponseEntity.ok(batchMapper.mapFromDomainList(clientBatches));
	}

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<BatchDto>> getBatchesPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		Page<Batch> batchesPage;
		if (StringUtils.hasText(search)) {
			batchesPage = service.searchClientBatchesByReference(WebUtil.getParticipantId(), search, pageable);
		} else {
			batchesPage = service.getClientBatches(WebUtil.getParticipantId(), pageable);
		}

		DataTableDto<BatchDto> dataTable = DataTableDto.<BatchDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(batchesPage.getTotalElements())
				.recordsFiltered(batchesPage.getTotalElements())
				.data(batchMapper.mapFromDomainList(batchesPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping("{batchId}/transactions")
	ResponseEntity<List<TransactionDto>> getBatchTransactions(@PathVariable String batchId) {

		var clientBatchTransactions = service.getClientBatchTransactions(WebUtil.getParticipantId(), batchId);
		return ResponseEntity.ok(transactionMapper.mapFromDomainList(clientBatchTransactions));
	}

	@PostMapping()
	ResponseEntity<ActionResponseDto> uploadBatch(@RequestParam("batchFile") MultipartFile batchFile,
	                                              @RequestParam("batchReference") String batchReference,
	                                              @RequestParam(value = "batchType") BatchType batchType,
	                                              @RequestParam("batchImttWaiverReason") String batchImttWaiverReason,
	                                              @RequestParam(value = "debitMode") DebitMode debitMode,
	                                              @RequestParam(value = "batchSourceAccountId") String batchSourceAccountId,
	                                              @RequestParam(value = "addBeneficiaryDetailsOnStatement") String addBeneficiaryDetailsOnStatement,
	                                              @RequestParam(value = "batchEntryValidationMode") BatchEntryValidationMode batchEntryValidationMode) {

		var response = service.processBatchUpload(batchFile, batchReference, batchSourceAccountId, null,
				null, batchType, batchImttWaiverReason, debitMode, batchEntryValidationMode,
				addBeneficiaryDetailsOnStatement, Optional.empty(), false);
		return ResponseEntity.ok(response);
	}

	@GetMapping(value = "{batchId}/report/summary")
	public ResponseEntity<Resource> downloadSummaryReport(@PathVariable String batchId) {

		var stream = fileExportService.generateBatchReport(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Summary-Report-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/pdf"))
				.body(file);
	}

	@GetMapping(value = "{batchId}/report/detailed")
	public ResponseEntity<Resource> downloadDetailedReport(@PathVariable String batchId) {

		var stream = fileExportService.generateDetailedBatchReport(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Detailed-Report-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}

	@GetMapping(value = "{batchId}/report/entries")
	public ResponseEntity<Resource> downloadBatchEntries(@PathVariable String batchId) {

		var stream = fileExportService.generateBatchEntriesReport(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Entries-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}

	@GetMapping(value = "{batchId}/report/failed")
	public ResponseEntity<Resource> downloadFailedPaymentsReport(@PathVariable String batchId) {

		var stream = fileExportService.generateFailedPaymentsExtract(WebUtil.getParticipantId(),batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Failed-Report-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}

}
