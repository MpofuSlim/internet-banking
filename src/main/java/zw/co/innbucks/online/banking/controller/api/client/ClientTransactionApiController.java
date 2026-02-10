package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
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
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/transaction/")
public class ClientTransactionApiController {

	protected final TransactionMapper    mapper;
	protected final FileExportService    fileExportService;
	protected final TransactionService   transactionService;
	protected final AuthorizationService authorizationService;

	@PostMapping(value = "initiate")
	ResponseEntity<ActionResponseDto> initiateTransaction(@RequestBody @Valid TransactionDto request) {

		var response = transactionService.initiate(mapper.mapToDomain(request));
		return ResponseEntity.ok(response);

	}

	@PostMapping(value = "initiate/approval")
	ResponseEntity<ActionResponseDto> initiateTransactionApproval(@RequestBody @Valid ActionRequestDto request) {

		var response = transactionService.initiateApproval(request.getRequestId());
		return ResponseEntity.ok(response);

	}

	@PostMapping(value = "approve")
	ResponseEntity<TransactionDto> approveTransaction(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		var response = transactionService.processApproval(request);
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping(value = "cancel")
	ResponseEntity<TransactionDto> cancelTransaction(@RequestBody @Valid ActionRequestDto request) {

		var response = transactionService.cancelTransaction(request.getRequestId());
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping(value = "reject")
	ResponseEntity<TransactionDto> rejectTransaction(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.resourceEntryId(request.getRequestEntryId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		var response = transactionService.processApproval(approvalRequest);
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

	@GetMapping("all")
	ResponseEntity<List<TransactionDto>> getClientTransactions() {

		var transactions = transactionService.getClientTransactions(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomainList(transactions));
	}

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<TransactionDto>> getClientTransactionsPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		length = Math.min(Math.max(length, 1), 100);
		int page = start / length;
		Pageable pageable = PageRequest.of(page, length, Sort.Direction.DESC, "updated");

		Page<Transaction> transactionsPage;
		if (StringUtils.hasText(search)) {
			transactionsPage = transactionService.searchClientTransactions(WebUtil.getParticipantId(), search, pageable);
		} else {
			transactionsPage = transactionService.getClientTransactions(WebUtil.getParticipantId(), pageable);
		}

		DataTableDto<TransactionDto> dataTable = DataTableDto.<TransactionDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(transactionsPage.getTotalElements())
				.recordsFiltered(transactionsPage.getTotalElements())
				.data(mapper.mapFromDomainList(transactionsPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping(value = "{transactionId}/report")
	public ResponseEntity<Resource> downloadConfirmation(@PathVariable String transactionId) {

		ByteArrayInputStream stream = fileExportService.generateTransactionConfirmation(transactionId);
		InputStreamResource file = new InputStreamResource(stream);
		String filename = String.format("Payment-Confirmation-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType(String.format("application/%s", "pdf")))
				.body(file);
	}
}
