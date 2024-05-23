package zw.co.innbucks.web.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.web.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.web.banking.domain.dto.CancelRequestDto;
import zw.co.innbucks.web.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.web.banking.domain.dto.TransactionDto;
import zw.co.innbucks.web.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.web.banking.service.TransactionService;
import zw.co.innbucks.web.banking.util.WebUtil;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/transaction/")
public class TransactionApiController {

	final TransactionMapper  mapper;
	final TransactionService service;

	@PostMapping(value = "initiate")
	ResponseEntity<QueuedActionResponseDto> initiateTransaction(@RequestBody @Valid TransactionDto request) {

		var response = service.initiate(mapper.mapToDomain(request));
		return ResponseEntity.ok(response);

	}

	@PostMapping(value = "approve")
	ResponseEntity<TransactionDto> approveTransaction(@RequestBody @Valid ActionApprovalRequest request) {

		var response = service.processApproval(request);
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping(value = "cancel")
	ResponseEntity<TransactionDto> cancelTransaction(@RequestBody @Valid CancelRequestDto request) {

		var response = service.cancelTransaction(request.getRequestId());
		return ResponseEntity.ok(mapper.mapFromDomain(response));
	}

	@PostMapping("resendToken")
	public ResponseEntity<QueuedActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {

		var response = service.resendToken(request);
		return ResponseEntity.ok(response);
	}

	@GetMapping("all")
	ResponseEntity<List<TransactionDto>> getClientTransactions() {

		var transactions = service.getClientTransactions(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomainList(transactions));
	}
}
