package zw.co.innbucks.online.banking.controller.api.backoffice;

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
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.mapper.BatchMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.util.WebUtil;

import zw.co.innbucks.core.dto.enums.Currency;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Back Office Batch Payment API Controller.
 * Handles batch payment operations for walk-in customers processed by back office staff.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/batch")
public class BackOfficeBatchApiController {

	protected final BatchService         batchService;
	protected final BatchMapper          batchMapper;
	protected final TransactionMapper    transactionMapper;
	protected final FileExportService    fileExportService;
	protected final AuthorizationService authorizationService;

	/**
	 * Upload a new batch payment.
	 * Account validation must be done via /api/back-office/accounts/{accountNumber}/details
	 * BEFORE calling this endpoint. Currency comes from account inquiry response.
	 */
	@PostMapping
	ResponseEntity<ActionResponseDto> uploadBatch(
			@RequestParam("batchFile") MultipartFile batchFile,
			@RequestParam("batchReference") String batchReference,
			@RequestParam("batchType") BatchType batchType,
			@RequestParam("batchImttWaiverReason") String batchImttWaiverReason,
			@RequestParam("debitMode") DebitMode debitMode,
			@RequestParam(value = "batchSourceAccount", defaultValue = "") String batchSourceAccount,
			@RequestParam(value = "sourceAccountName", defaultValue = "") String sourceAccountName,
			@RequestParam(value = "sourceAccountBranch", required = false) String sourceAccountBranch,
			@RequestParam("currency") Currency currency,
			@RequestParam("addBeneficiaryDetailsOnStatement") String addBeneficiaryDetailsOnStatement,
			@RequestParam("batchEntryValidationMode") BatchEntryValidationMode batchEntryValidationMode,
			@RequestParam(value = "multiSourceAccount", defaultValue = "false") boolean multiSourceAccount) {

		var response = batchService.processBatchUpload(batchFile, batchReference, batchSourceAccount,
				sourceAccountName, sourceAccountBranch, batchType, batchImttWaiverReason, debitMode,
				batchEntryValidationMode, addBeneficiaryDetailsOnStatement, Optional.of(currency), multiSourceAccount);
		return ResponseEntity.ok(response);
	}

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<BatchDto>> getBatchesPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		// Scope to the viewer's department when they have one; admin/support see all batches.
		String groupId = WebUtil.isGroupFilterRequired() ? WebUtil.getGroupId() : null;

		Page<Batch> batchesPage;
		if (StringUtils.hasText(search)) {
			batchesPage = batchService.searchClientBatchesByReference(WebUtil.getParticipantId(), groupId, search, pageable);
		} else {
			batchesPage = batchService.getClientBatches(WebUtil.getParticipantId(), groupId, pageable);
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

		assertDepartmentAccess(batchId);
		var batchTransactions = batchService.getClientBatchTransactions(WebUtil.getParticipantId(), batchId);
		return ResponseEntity.ok(transactionMapper.mapFromDomainList(batchTransactions));
	}

	/** A user may only reach a batch from their own department (no-op for admin/support). */
	private void assertDepartmentAccess(String batchId) {

		batchService.getClientBatch(WebUtil.getParticipantId(), batchId)
				.ifPresent(b -> WebUtil.validateGroupAccess(b.getGroupId()));
	}

	@PostMapping("initiate/approval")
	ResponseEntity<ActionResponseDto> initiateBatchApproval(@RequestBody @Valid ActionRequestDto request) {

		var response = batchService.initiateApproval(request.getRequestId());
		return ResponseEntity.ok(response);
	}

	@PostMapping("approve")
	ResponseEntity<ActionResponseDto> approveBatch(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		var response = batchService.processApproval(request);
		return ResponseEntity.ok(response);
	}

	@PostMapping("reject")
	ResponseEntity<ActionResponseDto> rejectBatch(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		var response = batchService.processApproval(approvalRequest);
		return ResponseEntity.ok(response);
	}

	@PostMapping("cancel")
	ResponseEntity<BatchDto> cancelBatch(@RequestBody @Valid ActionRequestDto request) {

		assertDepartmentAccess(request.getRequestId());
		var response = batchService.cancelBatch(request.getRequestId());
		return ResponseEntity.ok(batchMapper.mapFromDomain(response));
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

	@GetMapping("{batchId}/report/summary")
	public ResponseEntity<Resource> downloadSummaryReport(@PathVariable String batchId) {

		assertDepartmentAccess(batchId);
		var stream = fileExportService.generateBatchReport(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Summary-Report-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/pdf"))
				.body(file);
	}

	@GetMapping("{batchId}/report/detailed")
	public ResponseEntity<Resource> downloadDetailedReport(@PathVariable String batchId) {

		assertDepartmentAccess(batchId);
		var stream = fileExportService.generateDetailedBatchReport(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Detailed-Report-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}

	@GetMapping("{batchId}/report/entries")
	public ResponseEntity<Resource> downloadBatchEntries(@PathVariable String batchId) {

		assertDepartmentAccess(batchId);
		var stream = fileExportService.generateBatchEntriesReport(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Entries-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}

	@GetMapping("{batchId}/report/failed")
	public ResponseEntity<Resource> downloadFailedPaymentsReport(@PathVariable String batchId) {

		assertDepartmentAccess(batchId);
		var stream = fileExportService.generateFailedPaymentsExtract(WebUtil.getParticipantId(), batchId);
		var file = new InputStreamResource(stream);
		var filename = String.format("Batch-Payment-Failed-Report-%s.csv", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/csv"))
				.body(file);
	}
}
