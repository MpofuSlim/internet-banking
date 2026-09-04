package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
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
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ChangeRequestRejectionDto;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.AuthorizationService;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Capturing onboarding, and deciding every captured client change.
 *
 * <p>Endpoint shapes mirror the other maker-checker controllers (capture / initiate approval /
 * approve / reject / cancel / resend token) so the front-end two-factor flow ports one to one.
 *
 * <p>There are deliberately NO method-level authority annotations: the URL rules in SecurityConfig
 * ARE the gate here, as they are for the STP message actions — captures behind the capture
 * authority, the decision endpoints behind the approve authorities, and the reads behind either.
 * Delete or reorder one of those rules and nothing else in the application complains.
 *
 * <p>Every capture endpoint works whether or not dual control is switched on: with it off the
 * service applies the change immediately, so the browser never has to know which mode the bank is
 * running in, and a switch flipped mid-session cannot leave a screen posting to a dead path.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/onboarding")
public class BackOfficeOnboardingApiController {

	private final BackOfficeChangeRequestService service;
	private final AuthorizationService           authorizationService;

	@PostMapping("client/{clientId}/user")
	ResponseEntity<ActionResponseDto> captureUser(@PathVariable String clientId,
	                                              @Valid @RequestBody UserDto request) throws ValidationException {

		var username = request.getCredential() == null ? null : request.getCredential().getUsername();
		return ResponseEntity.ok(service.submit(BackOfficeOperation.CREATE_CORPORATE_USER, clientId, null,
				username, request));
	}

	@PostMapping("client/{clientId}/account")
	ResponseEntity<ActionResponseDto> captureAccount(@PathVariable String clientId,
	                                                 @Valid @RequestBody ClientAccountDto request)
			throws ValidationException {

		return ResponseEntity.ok(service.submit(BackOfficeOperation.LINK_CLIENT_ACCOUNT, clientId, null,
				request.getAccountNumber(), request));
	}

	// Approval tiers and individual onboarding are captured on their OWN screens' existing endpoints
	// (the tier PUT and the individual POST), which reroute through the same service — so there is
	// deliberately no capture endpoint for either here. A second, unused route to the same operation
	// is a second thing to secure and a second thing to keep in step.
	@PostMapping("requests/initiate/approval")
	ResponseEntity<ActionResponseDto> initiateApproval(@RequestBody @Valid ActionRequestDto request)
			throws ValidationException {

		return ResponseEntity.ok(service.initiateApproval(request.getRequestId()));
	}

	@PostMapping("requests/approve")
	ResponseEntity<BackOfficeChangeRequestDto> approve(@RequestBody @Valid ActionApprovalRequest request) {

		request.setStatus(ApprovalStatus.APPROVED);
		return ResponseEntity.ok(service.toDto(service.processApproval(request)));
	}

	/**
	 * Refusing a captured change. The reason is required — {@link ChangeRequestRejectionDto} enforces
	 * it here rather than only in the browser, because a maker who is told "rejected" and nothing else
	 * simply captures the same request again.
	 */
	@PostMapping("requests/reject")
	ResponseEntity<BackOfficeChangeRequestDto> reject(@RequestBody @Valid ChangeRequestRejectionDto request) {

		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();

		return ResponseEntity.ok(service.toDto(service.processApproval(approvalRequest)));
	}

	@PostMapping("requests/{requestId}/cancel")
	ResponseEntity<BackOfficeChangeRequestDto> cancel(@PathVariable String requestId) throws ValidationException {

		return ResponseEntity.ok(service.toDto(service.cancel(requestId)));
	}

	/** A fresh verification code for the approval, same channel. */
	@PostMapping("requests/resend-token")
	ResponseEntity<ActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {

		return ResponseEntity.ok(authorizationService.resendActionToken(request, false));
	}

	@PostMapping("requests/resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendTokenAlternateChannel(@RequestBody @Valid ActionTokenRequestDto request) {

		return ResponseEntity.ok(authorizationService.resendActionToken(request, true));
	}

	@GetMapping("requests/paginated")
	ResponseEntity<DataTableDto<BackOfficeChangeRequestDto>> paginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "status", required = false) BackOfficeChangeRequestStatus status,
			@RequestParam(value = "clientId", required = false) String clientId,
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "from", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(value = "to", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

		// No range ceiling here, unlike the invoice EXPORT: this is a screen read, not a file leaving
		// the bank, and an officer hunting a change from three months ago should not be told to guess
		// the month first.
		Pageable pageable = PageUtil.toPageable(start, length);
		var page = service.getQueue(status, clientId, search, from, to, pageable);

		return ResponseEntity.ok(DataTableDto.<BackOfficeChangeRequestDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(service.toDtos(page.getContent()))
				.build());
	}

	@GetMapping("requests/{requestId}")
	ResponseEntity<BackOfficeChangeRequestDto> request(@PathVariable String requestId) throws ValidationException {

		return ResponseEntity.ok(service.toDto(service.getRequest(requestId)));
	}

	/**
	 * The queue's two header numbers, in one call.
	 *
	 * <p>{@code pending} counts exactly what the queue lists, so the badge and the list can never
	 * disagree. {@code failed} counts the changes a checker approved that were then not applied —
	 * unscoped, because that is nobody's queue (see the service). They ride one response because they
	 * decorate one page header; two endpoints would be two round trips for two numbers.
	 */
	@GetMapping("requests/pending/count")
	ResponseEntity<Map<String, Long>> pendingCount() {

		return ResponseEntity.ok(Map.of("pending", service.countPending(), "failed", service.countFailed()));
	}

	/**
	 * What is outstanding against ONE client, for the banner on that client's own page. An officer
	 * editing a client whose change is still waiting — or was approved and never applied — is working
	 * from a record that does not say so anywhere else on the screen.
	 */
	@GetMapping("requests/for-client/{clientId}")
	ResponseEntity<List<BackOfficeChangeRequestDto>> forClient(@PathVariable String clientId) {

		return ResponseEntity.ok(service.getOpenAndFailedForClient(clientId));
	}
}
