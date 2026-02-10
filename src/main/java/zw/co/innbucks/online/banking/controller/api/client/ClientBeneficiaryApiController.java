package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionRejectionRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BeneficiaryDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/beneficiary/")
public class ClientBeneficiaryApiController {

	private final BeneficiaryService    service;
	private final BeneficiaryMapper     mapper;
	private final AuthorizationService  authorizationService;
	private final ActionService         actionService;

	@PostMapping
	ResponseEntity<ActionResponseDto> create(@Valid @RequestBody BeneficiaryDto dto) {
		return ResponseEntity.ok(service.create(mapper.mapToDomain(dto)));
	}

	@GetMapping
	ResponseEntity<List<BeneficiaryDto>> getAll() {
		var beneficiaries = service.getClientBeneficiaries(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomainList(beneficiaries));
	}

	@GetMapping("active")
	ResponseEntity<List<BeneficiaryDto>> getActive() {
		var beneficiaries = service.getActiveBeneficiaries(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomainList(beneficiaries));
	}

	@GetMapping("active/{type}")
	ResponseEntity<List<BeneficiaryDto>> getActiveByType(@PathVariable BeneficiaryType type) {
		var beneficiaries = service.getActiveBeneficiariesByType(WebUtil.getParticipantId(), type);
		return ResponseEntity.ok(mapper.mapFromDomainList(beneficiaries));
	}

	@SneakyThrows
	@GetMapping("{id}")
	ResponseEntity<BeneficiaryDto> getById(@PathVariable String id) {
		var beneficiary = service.getClientBeneficiary(WebUtil.getParticipantId(), id)
				.orElseThrow(() -> new ResourceNotFoundException("Beneficiary not found"));
		return ResponseEntity.ok(mapper.mapFromDomain(beneficiary));
	}

	@GetMapping("paginated")
	ResponseEntity<DataTableDto<BeneficiaryDto>> getPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		length = Math.min(Math.max(length, 1), 100);
		int page = start / length;
		Pageable pageable = PageRequest.of(page, length, Sort.Direction.DESC, "created");

		Page<Beneficiary> beneficiariesPage;
		if (StringUtils.hasText(search)) {
			beneficiariesPage = service.searchClientBeneficiaries(
					WebUtil.getParticipantId(), search, pageable);
		} else {
			beneficiariesPage = service.getClientBeneficiariesPaged(
					WebUtil.getParticipantId(), pageable);
		}

		return ResponseEntity.ok(DataTableDto.<BeneficiaryDto>builder()
				.draw(draw).start(start)
				.recordsTotal(beneficiariesPage.getTotalElements())
				.recordsFiltered(beneficiariesPage.getTotalElements())
				.data(mapper.mapFromDomainList(beneficiariesPage.getContent()))
				.build());
	}

	@SneakyThrows
	@PostMapping("{id}/initiate-approval")
	ResponseEntity<ActionResponseDto> initiateApproval(@PathVariable String id) {
		service.getClientBeneficiary(WebUtil.getParticipantId(), id)
				.orElseThrow(() -> new ResourceNotFoundException("Beneficiary not found"));

		var queuedAction = actionService.getActionByResource(id, WebUtil.getParticipantId())
				.orElseThrow(() -> new ResourceNotFoundException("Approval action not found"));

		return ResponseEntity.ok(authorizationService.initiateActionApproval(queuedAction));
	}

	@PostMapping("approve")
	ResponseEntity<BeneficiaryDto> approve(@Valid @RequestBody ActionApprovalRequest request) {
		request.setStatus(ApprovalStatus.APPROVED);
		return ResponseEntity.ok(mapper.mapFromDomain(service.processApproval(request)));
	}

	@PostMapping("reject")
	ResponseEntity<BeneficiaryDto> reject(@RequestBody @Valid ActionRejectionRequest request) {
		var approvalRequest = ActionApprovalRequest.builder()
				.resourceId(request.getRequestId())
				.message(request.getMessage())
				.status(ApprovalStatus.REJECTED)
				.build();
		return ResponseEntity.ok(mapper.mapFromDomain(service.processApproval(approvalRequest)));
	}

	@PostMapping("resendToken")
	ResponseEntity<ActionResponseDto> resendToken(@RequestBody @Valid ActionTokenRequestDto request) {
		return ResponseEntity.ok(authorizationService.resendActionToken(request, false));
	}

	@PostMapping("resendToken/alternateChannel")
	ResponseEntity<ActionResponseDto> resendTokenToAlternateChannel(@RequestBody @Valid ActionTokenRequestDto request) {
		return ResponseEntity.ok(authorizationService.resendActionToken(request, true));
	}

	@DeleteMapping("{id}")
	ResponseEntity<Void> archive(@PathVariable String id) {
		service.archive(id);
		return ResponseEntity.noContent().build();
	}

	@PostMapping("{id}/cancel")
	ResponseEntity<Void> cancel(@PathVariable String id) {
		service.cancel(id);
		return ResponseEntity.noContent().build();
	}
}
