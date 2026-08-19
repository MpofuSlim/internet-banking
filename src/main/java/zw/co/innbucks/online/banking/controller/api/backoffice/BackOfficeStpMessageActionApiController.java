package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessageActionDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessageActionInitiationDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.service.BackOfficeStpMessageActionService;

import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessagesSummaryDto;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import java.util.List;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Maker-checker actions on STP messages. Endpoint shapes mirror
 * {@link BackOfficeTransactionApiController} (initiate / initiate/approval / approve / reject /
 * cancel) so the front-end 2FA flow ports one-to-one. Authorities are enforced in SecurityConfig:
 * each verb's request endpoint behind its own {@code STP_MESSAGE_*_INITIATE}, the shared
 * approve/reject endpoints behind any {@code STP_MESSAGE_*_APPROVE}, cancel behind any INITIATE,
 * reads behind STP_MESSAGES_VIEW.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/stp")
public class BackOfficeStpMessageActionApiController {

	private final BackOfficeStpMessageActionService service;
	private final AuthorizationService authorizationService;

	@PostMapping("messages/{swiftMessageId}/resubmit")
	ResponseEntity<ActionResponseDto> requestResubmit(@PathVariable String swiftMessageId,
	                                                @RequestBody @Valid StpMessageActionInitiationDto request)
			throws ValidationException {

		return ResponseEntity.ok(service.requestResubmit(swiftMessageId, request.getReason()));
	}

	@PostMapping("messages/{swiftMessageId}/repair")
	ResponseEntity<ActionResponseDto> requestRepair(@PathVariable String swiftMessageId,
	                                                @RequestBody @Valid StpMessageActionInitiationDto request)
			throws ValidationException {

		return ResponseEntity.ok(service.requestRepair(swiftMessageId, request.getReason(),
				request.getChanges()));
	}

	@PostMapping("messages/{swiftMessageId}/reprocess")
	ResponseEntity<ActionResponseDto> requestReprocess(@PathVariable String swiftMessageId,
	                                                   @RequestBody @Valid StpMessageActionInitiationDto request)
			throws ValidationException {

		return ResponseEntity.ok(service.requestReprocess(swiftMessageId, request.getReason()));
	}

	@PostMapping("message-actions/initiate/approval")
	ResponseEntity<ActionResponseDto> initiateApproval(@RequestBody @Valid ActionRequestDto request)
			throws ValidationException {

		return ResponseEntity.ok(service.initiateApproval(request.getRequestId()));
	}

	@PostMapping("message-actions/approve")
	ResponseEntity<StpMessageActionDto> approve(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		return ResponseEntity.ok(service.toDto(service.processApproval(request)));
	}

	@PostMapping("message-actions/reject")
	ResponseEntity<StpMessageActionDto> reject(@RequestBody @Valid ActionRejectionRequest request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		return ResponseEntity.ok(service.toDto(service.processApproval(approvalRequest)));
	}

	@PostMapping("message-actions/{requestId}/cancel")
	ResponseEntity<StpMessageActionDto> cancel(@PathVariable String requestId) throws ValidationException {

		return ResponseEntity.ok(service.toDto(service.cancel(requestId)));
	}

	/** A fresh 2FA code for the approval, same channel — mirrors the transaction resend-token shape. */
	@PostMapping("message-actions/resend-token")
	ResponseEntity<ActionResponseDto> resendToken(
			@RequestBody @Valid ActionTokenRequestDto request) {

		return ResponseEntity.ok(authorizationService.resendActionToken(request, false));
	}

	@PostMapping("message-actions/resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendTokenAlternateChannel(
			@RequestBody @Valid ActionTokenRequestDto request) {

		return ResponseEntity.ok(authorizationService.resendActionToken(request, true));
	}

	/** The message page's action-panel state: the one pending request on the message, if any. */
	@GetMapping("message-actions/pending")
	ResponseEntity<StpMessageActionDto> pending(@RequestParam("swiftMessageId") String swiftMessageId) {

		return service.getPendingForMessage(swiftMessageId)
				.map(request -> ResponseEntity.ok(service.toDto(request)))
				.orElseGet(() -> ResponseEntity.ok().build());
	}

	/**
	 * Every request ever raised on one message, oldest first — decided ones included. The message
	 * page merges these into its journey so a rejected, cancelled or upstream-failed request stays
	 * visible after the deciding reload (the upstream timeline records only approved-and-succeeded
	 * actions).
	 */
	@GetMapping("message-actions/history")
	ResponseEntity<List<StpMessageActionDto>> history(@RequestParam("swiftMessageId") String swiftMessageId) {

		return ResponseEntity.ok(service.getHistoryForMessage(swiftMessageId).stream()
				.map(service::toDto).toList());
	}

	/**
	 * The whole approval queue. The messages table is paged by trustlink and cannot be narrowed to
	 * "has a local pending action", so the Awaiting-approval tile opens THIS list instead — without
	 * it a checker who misses the notification email has no route to their own work.
	 */
	@GetMapping("message-actions/pending/list")
	ResponseEntity<List<StpMessageActionDto>> pendingList() {

		return ResponseEntity.ok(service.getPendingRequests().stream().map(service::toDto).toList());
	}

	/** Which of one page of messages carry a pending action — the list's row badges, one batched call. */
	@GetMapping("message-actions/pending/ids")
	ResponseEntity<List<String>> pendingIds(
			@RequestParam("swiftMessageIds") List<String> swiftMessageIds) {

		return ResponseEntity.ok(service.getPendingForMessages(swiftMessageIds).stream()
				.map(StpMessageActionRequest::getSwiftMessageId)
				.toList());
	}

	/** The messages page's work-queue tiles. */
	@GetMapping("message-actions/summary")
	ResponseEntity<StpMessagesSummaryDto> summary()
			throws ValidationException {

		return ResponseEntity.ok(service.getSummary());
	}
}
