package zw.co.innbucks.online.banking.controller.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.service.SecurityService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/multi-factor-auth")
public class MultiFactorAuthApiController {

	private final SecurityService securityService;

	@PostMapping()
	ResponseEntity<QueuedActionResponseDto> approveTransaction(@RequestBody @Valid ActionApprovalRequest request,
	                                                           HttpServletRequest servletRequest) {

		request.setStatus(ApprovalStatus.APPROVED);
		var response = securityService.processMultiFactorAuth(request, servletRequest);
		return ResponseEntity.ok(response);
	}

}
