package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.data.domain.Pageable;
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
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * The DEBTOR's (anchor's) side of invoice discounting: the invoices suppliers have raised against the
 * signed-in company, and the confirm/decline decision on each — the leg between the supplier's own
 * approvers and the bank's review.
 *
 * Every read is scoped to the signed-in participant AS DEBTOR by the service; the supplier's own
 * endpoints ({@code /api/client/invoice-discounting/**}) never serve a debtor and vice versa. Gated
 * under the client tree in SecurityConfig; the decision itself needs ROLE_CLIENT_CONFIRM_INVOICE,
 * which the approval engine enforces.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/invoice-discounting/confirmations")
public class ClientInvoiceConfirmationApiController {

	protected final InvoiceMapper             invoiceMapper;
	protected final InvoiceDiscountingService service;
	protected final AuthorizationService      authorizationService;
	protected final AttachmentService         attachmentService;
	protected final AttachmentAccessLogger    accessLogger;

	@GetMapping("all")
	ResponseEntity<DataTableDto<InvoiceDto>> getInvoices(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		requireConfirmer();
		Pageable pageable = PageUtil.toPageable(start, length, "created");
		var page = service.getDebtorInvoices(WebUtil.getParticipantId(), search, pageable);

		return ResponseEntity.ok(DataTableDto.<InvoiceDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(invoiceMapper.mapForDebtorList(page.getContent()))
				.build());
	}

	@PostMapping("initiate/approval")
	ResponseEntity<ActionResponseDto> initiateConfirmation(@RequestBody @Valid ActionRequestDto request) {
		return ResponseEntity.ok(service.initiateDebtorConfirmation(request.getRequestId()));
	}

	@PostMapping("approve")
	ResponseEntity<InvoiceDto> confirm(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		var invoice = service.processDebtorConfirmation(request);
		return ResponseEntity.ok(invoiceMapper.mapForDebtor(invoice));
	}

	@PostMapping("reject")
	ResponseEntity<InvoiceDto> decline(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();
		var invoice = service.processDebtorConfirmation(approvalRequest);
		return ResponseEntity.ok(invoiceMapper.mapForDebtor(invoice));
	}

	@PostMapping("resendToken")
	ResponseEntity<ActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {
		return ResponseEntity.ok(authorizationService.resendActionToken(request, false));
	}

	@PostMapping("resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendTokenToAlternateChannel(
			@RequestBody @Valid ActionTokenRequestDto request) {
		return ResponseEntity.ok(authorizationService.resendActionToken(request, true));
	}

	/** The supplier's supporting documents, which the debtor must be able to read before confirming. */
	@GetMapping("{invoiceId}/documents")
	ResponseEntity<List<AttachmentDto>> documents(@PathVariable String invoiceId) {
		requireConfirmer();
		return ResponseEntity.ok(service.getDebtorInvoiceDocuments(invoiceId));
	}

	/**
	 * The reads are for the people who confirm (the decision itself is gated again by the approval
	 * engine). A client user with neither permission has no business reading the anchor's queue.
	 */
	private static void requireConfirmer() {
		if (!zw.co.innbucks.online.banking.controller.ClientControllerAdvice.canConfirmInvoices()) {
			throw new org.springframework.security.access.AccessDeniedException(
					"Confirming invoices needs the Approve Transaction or Confirm Invoice permission");
		}
	}

	@SneakyThrows
	@GetMapping("{invoiceId}/documents/{attachmentId}/download")
	ResponseEntity<InputStreamResource> download(@PathVariable String invoiceId,
	                                             @PathVariable String attachmentId,
	                                             @RequestParam(required = false, defaultValue = "false")
	                                             boolean preview) {

		requireConfirmer();
		var attachment = service.getDebtorInvoiceDocument(invoiceId, attachmentId);
		accessLogger.log(attachment, preview ? AttachmentAccessLogger.Kind.PREVIEW
				: AttachmentAccessLogger.Kind.DOWNLOAD);

		String disposition = preview ? "inline" : "attachment";
		String safeName    = URLEncoder.encode(attachment.getOriginalFileName(), StandardCharsets.UTF_8)
				.replace("+", "%20");

		HttpHeaders headers = new HttpHeaders();
		headers.add(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename*=UTF-8''" + safeName);
		headers.setContentType(MediaType.parseMediaType(attachment.getContentType()));
		headers.setContentLength(attachment.getSizeBytes());

		return ResponseEntity.ok()
				.headers(headers)
				.body(new InputStreamResource(attachmentService.openStream(attachment)));
	}
}
