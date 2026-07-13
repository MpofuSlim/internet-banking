package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.util.PageUtil;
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
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.TelegraphicTransferRespondRequest;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.service.BackOfficeTelegraphicTransferService;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeReviewMapper;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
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

	protected final TransactionMapper       mapper;
	protected final FileExportService       fileExportService;
	protected final TransactionService      transactionService;
	protected final AuthorizationService    authorizationService;
	protected final BackOfficeReviewService reviewService;
	protected final BackOfficeReviewMapper  reviewMapper;
	protected final BackOfficeTelegraphicTransferService      telegraphicTransferService;

	/**
	 * Back-office processing state for the client's TT details page — the simplified
	 * status plus the CLIENT_VISIBLE slice of the review timeline. Ownership is enforced
	 * by resolving the transaction through the caller's participant first.
	 */
	@SneakyThrows
	@GetMapping("{transactionId}/review")
	ResponseEntity<BackOfficeReviewDto> getBackOfficeReview(@PathVariable String transactionId) {

		var transaction = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked transaction"));
		var reviewOptional = reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, transaction.getId());
		if (reviewOptional.isEmpty()) {
			// No back-office review yet (e.g. the transfer is still awaiting client approval). This is a
			// normal state, not an error — return 204 so the Processing Status panel just stays hidden
			// (a 4xx here logs a misleading console error on the details page).
			return ResponseEntity.noContent().build();
		}

		var review = reviewOptional.get();
		var dto = reviewMapper.mapFromDomain(review);
		dto.setReviewEvents(reviewMapper.mapEvents(reviewService.timeline(review.getId(), false)));
		return ok(dto);
	}

	/** Printable copy of the client's telegraphic transfer application (PDF). Ownership-checked. */
	@SneakyThrows
	@GetMapping("{transactionId}/telegraphic-transfer-application")
	ResponseEntity<Resource> downloadTelegraphicTransferApplication(@PathVariable String transactionId) {

		var transaction = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked transaction"));
		// Type guard — without it any owned transaction could mint a bank-branded TT document.
		if (ExtendedType.TELEGRAPHIC != transaction.getExtendedType()) {
			throw new ValidationException("This document is only available for telegraphic transfers");
		}

		var file = new InputStreamResource(fileExportService.generateTelegraphicTransferApplication(transaction));
		var filename = String.format("Telegraphic-Transfer-Application-%s.pdf",
				transaction.getReference() != null ? transaction.getReference() : transaction.getId());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.APPLICATION_PDF)
				.body(file);
	}

	/** Confirmation-style advice for a Bank-Approved telegraphic transfer — the client's equivalent of the
	 *  payment confirmation other transfers produce. Available once the transfer is approved (COMPLETED). */
	@SneakyThrows
	@GetMapping("{transactionId}/telegraphic-transfer-advice")
	ResponseEntity<Resource> downloadTelegraphicTransferAdvice(@PathVariable String transactionId) {

		var transaction = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked transaction"));
		// Type guard — without it any owned COMPLETED transaction could mint a bank-branded
		// "approved by International Banking" advice.
		if (ExtendedType.TELEGRAPHIC != transaction.getExtendedType()) {
			throw new ValidationException("This document is only available for telegraphic transfers");
		}
		if (transaction.getStatus() != TranStatus.COMPLETED) {
			throw new ValidationException("The transfer advice is available once the transfer is approved");
		}

		var file = new InputStreamResource(fileExportService.generateTelegraphicTransferAdvice(transaction));
		var filename = String.format("Telegraphic-Transfer-Advice-%s.pdf",
				transaction.getReference() != null ? transaction.getReference() : transaction.getId());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.APPLICATION_PDF)
				.body(file);
	}

	/**
	 * Client replies in-app to a telegraphic-transfer information request — a message plus optional
	 * response documents (uploaded first as TELEGRAPHIC_TRANSFER_RESPONSE sessions). Ownership-checked, and only valid
	 * while the review is awaiting the client; the request then returns to the officer.
	 */
	@SneakyThrows
	@PostMapping("{transactionId}/respond")
	ResponseEntity<Void> respondToInfoRequest(@PathVariable String transactionId,
			@Valid @RequestBody TelegraphicTransferRespondRequest request) {

		var transaction = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked transaction"));
		var review = reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, transaction.getId())
				.orElseThrow(() -> new ResourceNotFoundException("No processing record for this transaction yet"));

		if (review.getStatus() != BackOfficeReviewStatus.PENDING_CLIENT_ACTION) {
			throw new ValidationException("This request is not awaiting your response");
		}

		telegraphicTransferService.respondToInfo(transaction.getId(), request.getMessage(), request.getAttachmentSessionIds());
		return ok().build();
	}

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

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<TransactionDto>> getClientTransactionsPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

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
