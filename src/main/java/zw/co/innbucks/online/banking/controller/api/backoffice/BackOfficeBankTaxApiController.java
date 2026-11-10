package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraTaxpayerDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.mapper.ZimraRegistrationRequestMapper;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.service.ZimraRegistrationService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * The bank's own ZIMRA tax, from the back office: registering the bank's tax accounts and paying its
 * domestic tax. Thin on purpose. Registration delegates to the same service a corporate's own
 * registration uses, payments to the same transaction service every back-office transfer uses.
 *
 * <p>No {@code @PreAuthorize}: the URL rules in {@code SecurityConfig} gate the tree, the services gate
 * the capture and the cancel themselves, and the approval engine gates every decision. What this class
 * adds is the one thing none of those can: keeping this tree from being pointed at a row that is not a
 * bank tax payment. Every by-id endpoint loads through {@link #bankTaxPayment}, and the capture stamps
 * what it is before the service sees it.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/bank-tax")
public class BackOfficeBankTaxApiController {

	static final String PROVIDER = "ZIMRA";
	static final String PRODUCT  = "DOMESTIC_TAX";

	private final ZimraRegistrationService       registrationService;
	private final ZimraRegistrationRequestMapper registrationMapper;
	private final TransactionService             transactionService;
	private final TransactionMapper              transactionMapper;
	private final AuthorizationService           authorizationService;
	private final ActionService                  actionService;
	private final FileExportService              fileExportService;

	// ----- registration: the same six calls the corporate page makes -----

	@PostMapping("registration/verify-tin")
	ResponseEntity<ZimraTaxpayerDto> verifyTin(@RequestBody Map<String, String> body) {
		return ok(registrationService.verifyTin(body == null ? null : body.get("tin")));
	}

	@PostMapping("registration")
	ResponseEntity<ActionResponseDto> initiateRegistration(@Valid @RequestBody ZimraRegistrationCaptureDto capture) {
		return ok(registrationService.initiate(capture));
	}

	/** Completes the capture: with the OTP when the back office runs 2FA, with a null token otherwise. */
	@PostMapping("registration/approve")
	ResponseEntity<ZimraRegistrationRequestDto> approveRegistration(@Valid @RequestBody ActionApprovalRequest request) {
		request.setStatus(ApprovalStatus.APPROVED);
		return ok(registrationMapper.mapFromDomain(registrationService.processApproval(request)));
	}

	@PostMapping("registration/{id}/cancel")
	ResponseEntity<ZimraRegistrationRequestDto> cancelRegistration(@PathVariable String id) {
		return ok(registrationMapper.mapFromDomain(registrationService.cancel(id)));
	}

	@PostMapping("registration/resendToken")
	ResponseEntity<ActionResponseDto> resendRegistrationToken(@RequestBody @Valid ActionTokenRequestDto request) {
		return ok(registrationService.resendToken(request, false));
	}

	@PostMapping("registration/resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendRegistrationTokenToAlternateChannel(
			@RequestBody @Valid ActionTokenRequestDto request) {
		return ok(registrationService.resendToken(request, true));
	}

	// ----- payments -----

	@GetMapping("payments/paginated")
	ResponseEntity<DataTableDto<TransactionDto>> payments(@RequestParam("draw") int draw,
	                                                      @RequestParam("start") int start,
	                                                      @RequestParam("length") int length,
	                                                      @RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);
		// A department's officers see their own department's payments; admin and support see them all.
		String groupId = WebUtil.isGroupFilterRequired() ? WebUtil.getGroupId() : null;
		var page = transactionService.getBankTaxPayments(WebUtil.getParticipantId(), groupId, search, pageable);

		return ok(DataTableDto.<TransactionDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(transactionMapper.mapFromDomainList(page.getContent()))
				.build());
	}

	/** Payments still waiting on a checker or on ZIMRA: what the capture page shows before a second capture. */
	@GetMapping("payments/open")
	ResponseEntity<List<TransactionDto>> openPayments() {

		return ok(transactionMapper.mapFromDomainList(
				transactionService.getOpenBankTaxPayments(WebUtil.getParticipantId()).stream()
						.filter(payment -> WebUtil.hasGroupAccess(payment.getGroupId()))
						.toList()));
	}

	@PostMapping("payments/initiate")
	ResponseEntity<ActionResponseDto> initiatePayment(@RequestBody @Valid TransactionDto request) {

		// Never a re-initiation of some existing row by id: a capture here is always a new payment.
		request.setId(null);
		var transaction = transactionMapper.mapToDomain(request);
		// Stamped here, whatever the body said. Without it a transfer posted to this endpoint would be
		// saved, refused by the engine (this caller need not hold the transfer permission) and left as an
		// errored row in the tellers' history.
		transaction.setType(TranType.UTILITY);
		transaction.setExtendedType(ExtendedType.PAYMENT);
		transaction.setProvider(PROVIDER);
		transaction.setProviderProduct(PRODUCT);
		return ok(transactionService.initiate(transaction));
	}

	@PostMapping("payments/initiate/approval")
	ResponseEntity<ActionResponseDto> initiatePaymentApproval(@RequestBody @Valid ActionRequestDto request) {

		bankTaxPayment(request.getRequestId());
		return ok(transactionService.initiateApproval(request.getRequestId()));
	}

	// approve / reject: the request names an ACTION, and the engine refuses anything but a bank tax
	// payment for a holder of this tree's approve permission, so the engine is the gate here.
	@PostMapping("payments/approve")
	ResponseEntity<TransactionDto> approvePayment(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		return ok(transactionMapper.mapFromDomain(transactionService.processApproval(request)));
	}

	@PostMapping("payments/reject")
	ResponseEntity<TransactionDto> rejectPayment(@RequestBody @Valid ActionRejectionRequest request) {

		bankTaxPayment(request.getRequestId());
		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();
		return ok(transactionMapper.mapFromDomain(transactionService.processApproval(approvalRequest)));
	}

	@PostMapping("payments/cancel")
	ResponseEntity<TransactionDto> cancelPayment(@RequestBody @Valid ActionRequestDto request) {

		bankTaxPayment(request.getRequestId());
		return ok(transactionMapper.mapFromDomain(transactionService.cancelTransaction(request.getRequestId())));
	}

	@PostMapping("payments/resend-token")
	ResponseEntity<ActionResponseDto> resendPaymentToken(@RequestBody @Valid ActionTokenRequestDto request) {

		bankTaxAction(request.getActionId());
		return ok(authorizationService.resendActionToken(request, false));
	}

	@PostMapping("payments/resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendPaymentTokenToAlternateChannel(
			@RequestBody @Valid ActionTokenRequestDto request) {

		bankTaxAction(request.getActionId());
		return ok(authorizationService.resendActionToken(request, true));
	}

	@GetMapping("payments/{transactionId}/report")
	ResponseEntity<Resource> downloadConfirmation(@PathVariable String transactionId) {

		var payment = bankTaxPayment(transactionId);
		var file = new InputStreamResource(fileExportService.generateTransactionConfirmation(payment));
		String filename = String.format("Payment-Confirmation-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/pdf"))
				.body(file);
	}

	/**
	 * The session participant's bank tax payment in the caller's department, or not-found. An ordinary
	 * back-office transfer and another department's payment answer exactly alike: this tree does not
	 * confirm that either exists.
	 */
	private Transaction bankTaxPayment(String transactionId) {

		return transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId)
				.filter(transactionService::isBankTaxPayment)
				.filter(payment -> WebUtil.hasGroupAccess(payment.getGroupId()))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
	}

	/** The engine's resend has no gate of its own: this participant's action, and of this kind. */
	private void bankTaxAction(String actionId) {

		var action = actionService.getAndValidateAction(actionId, WebUtil.getParticipantId());
		if (action == null || Action.BANK_TAX_PAYMENT != action.getAction()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Approval action not found");
		}
	}
}
