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
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.SaveApprovalTiersRequest;
import zw.co.innbucks.online.banking.domain.mapper.ApprovalTierMapper;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ParticipantService;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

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

	@GetMapping
	ResponseEntity<List<ApprovalTierDto>> getTiers(@PathVariable String clientId) {
		return ResponseEntity.ok(mapper.mapFromDomainList(service.getTiers(clientId)));
	}

	// Replace-all save. Tiers omitted from the request are soft-deleted; tiers with an id
	// are updated; tiers without an id are created. Returns the new full state.
	@PutMapping
	ResponseEntity<List<ApprovalTierDto>> saveTiers(@PathVariable String clientId,
	                                                @Valid @RequestBody SaveApprovalTiersRequest request) {
		return ResponseEntity.ok(mapper.mapFromDomainList(service.saveTiers(clientId, request.getTiers())));
	}

	// Tier-mode settings. Exposes the participant's authType (for the warning banner) and
	// parallelApproval flag. Kept on the tier API rather than ParticipantApi because the
	// fields only have meaning in the tiered-approval context.
	@SneakyThrows
	@GetMapping("/settings")
	ResponseEntity<Map<String, Object>> getSettings(@PathVariable String clientId) {
		var participant = participantService.findByIdAndValidate(clientId);
		return ResponseEntity.ok(Map.of(
				"authType", participant.getAuthType() == null ? "" : participant.getAuthType().name(),
				"parallelApproval", participant.isParallelApproval()));
	}

	@PutMapping("/settings")
	ResponseEntity<Map<String, Object>> updateSettings(@PathVariable String clientId,
	                                                   @RequestBody Map<String, Object> body) {
		boolean parallel = Boolean.TRUE.equals(body.get("parallelApproval"));
		var participant = participantService.setParallelApproval(clientId, parallel);
		return ResponseEntity.ok(Map.of("parallelApproval", participant.isParallelApproval()));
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
