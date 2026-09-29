package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationCaptureDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraRegistrationRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ZimraTaxpayerDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.mapper.ZimraRegistrationRequestMapper;
import zw.co.innbucks.online.banking.service.ZimraRegistrationService;

import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * The corporate's own ZIMRA registration. Initiators only — an API answers a non-initiator with 403, where
 * the page sends them home; the service re-checks the feature, the client type and the permission itself.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/zimra")
@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")
public class ClientZimraApiController {

	private final ZimraRegistrationService       service;
	private final ZimraRegistrationRequestMapper mapper;

	@PostMapping("verify-tin")
	ResponseEntity<ZimraTaxpayerDto> verifyTin(@RequestBody Map<String, String> body) {
		return ResponseEntity.ok(service.verifyTin(body == null ? null : body.get("tin")));
	}

	@PostMapping("registration")
	ResponseEntity<ActionResponseDto> initiate(@Valid @RequestBody ZimraRegistrationCaptureDto capture) {
		return ResponseEntity.ok(service.initiate(capture));
	}

	/** Completes the capture: with the OTP when the participant runs 2FA, with a null token otherwise. */
	@PostMapping("registration/approve")
	ResponseEntity<ZimraRegistrationRequestDto> approve(@Valid @RequestBody ActionApprovalRequest request) {
		request.setStatus(ApprovalStatus.APPROVED);
		return ResponseEntity.ok(mapper.mapFromDomain(service.processApproval(request)));
	}

	@PostMapping("registration/{id}/cancel")
	ResponseEntity<ZimraRegistrationRequestDto> cancel(@PathVariable String id) {
		return ResponseEntity.ok(mapper.mapFromDomain(service.cancel(id)));
	}

	@PostMapping("registration/resendToken")
	ResponseEntity<ActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {
		return ResponseEntity.ok(service.resendToken(request, false));
	}

	@PostMapping("registration/resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendTokenToAlternateChannel(@RequestBody @Valid ActionTokenRequestDto request) {
		return ResponseEntity.ok(service.resendToken(request, true));
	}
}
