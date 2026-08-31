package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.SaveApprovalTiersRequest;
import zw.co.innbucks.online.banking.domain.mapper.ApprovalTierMapper;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.BackOfficeChangeRequestService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import java.time.LocalDate;
import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

// Access: the standard back-office role set (SecurityConfig /api/back-office/** matcher) —
// deliberately NOT narrowed to a dedicated supervisor permission. Tier configuration is part
// of the normal BO client-onboarding workload, and every mutation here is captured in the
// approval-tier audit log (actor, IP, user agent, full config diff).
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/approval-tiers")
public class BackOfficeApprovalTierApiController {

	private final ApprovalTierService service;
	private final ApprovalTierMapper  mapper;
	private final ParticipantService  participantService;
	private final FileExportService   fileExportService;
	private final BackOfficeChangeRequestService changeRequestService;

	@GetMapping
	ResponseEntity<List<ApprovalTierDto>> getTiers(@PathVariable String clientId) {
		return ResponseEntity.ok(mapper.mapFromDomainList(service.getTiers(clientId)));
	}

	// Replace-all save, captured for approval. Tiers omitted from the request are soft-deleted; tiers
	// with an id are updated; tiers without an id are created — which means one save rewrites the whole
	// mandate deciding who may authorise this client's payments and up to what amount, so it waits for
	// a second officer. The change request service applies it immediately if dual control is off.
	@PutMapping
	ResponseEntity<ActionResponseDto> saveTiers(@PathVariable String clientId,
	                                            @Valid @RequestBody SaveApprovalTiersRequest request)
			throws ValidationException {

		return ResponseEntity.ok(changeRequestService.submit(BackOfficeOperation.CONFIGURE_APPROVAL_TIERS,
				clientId, clientId,
				String.format("%d approval tiers", request.getTiers() == null ? 0 : request.getTiers().size()),
				request));
	}

	@SneakyThrows
	@GetMapping("/report")
	ResponseEntity<InputStreamResource> downloadProfile(@PathVariable String clientId) {
		var stream = fileExportService.generateApprovalTierProfile(clientId);
		var participant = participantService.findByIdAndValidate(clientId);
		String filename = "ApprovalTiers-" + safeFilenameSegment(participant.getName())
				+ "-" + LocalDate.now() + ".pdf";
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
				.contentType(MediaType.APPLICATION_PDF)
				.body(new InputStreamResource(stream));
	}

	// Strip characters that conflict with HTTP header quoting or common filesystems so the
	// downloaded filename remains usable across browsers / OSs.
	private static String safeFilenameSegment(String raw) {
		if (raw == null || raw.isBlank()) return "client";
		return raw.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "").replaceAll("\\s+", "_");
	}
}
