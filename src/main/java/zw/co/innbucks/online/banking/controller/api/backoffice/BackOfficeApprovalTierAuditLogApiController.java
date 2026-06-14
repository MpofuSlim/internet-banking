package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierAuditLogDto;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierAuditLog;
import zw.co.innbucks.online.banking.repository.ApprovalTierAuditLogRepository;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.ServiceUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/approval-tiers/history")
public class BackOfficeApprovalTierAuditLogApiController {

	private final ApprovalTierAuditLogRepository repository;
	private final UserService                    userService;

	@GetMapping("/paginated")
	ResponseEntity<DataTableDto<ApprovalTierAuditLogDto>> getPaginated(
			@PathVariable String clientId,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length) {

		Pageable pageable = PageUtil.toPageable(start, length, "created");
		var page = repository.findAllByParticipantIdOrderByCreatedDesc(clientId, pageable);

		Map<String, String> actorNameCache = new HashMap<>();
		List<ApprovalTierAuditLogDto> rows = page.getContent().stream()
				.map(log -> toDto(log, actorNameCache))
				.toList();

		return ResponseEntity.ok(DataTableDto.<ApprovalTierAuditLogDto>builder()
				.draw(draw).start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(rows)
				.build());
	}

	private ApprovalTierAuditLogDto toDto(ApprovalTierAuditLog log, Map<String, String> nameCache) {
		String actorName = nameCache.computeIfAbsent(log.getActorUserId(), this::resolveActorName);
		return ApprovalTierAuditLogDto.builder()
				.id(log.getId())
				.created(log.getCreated())
				.actorUserId(log.getActorUserId())
				.actorName(actorName)
				.diffSummary(log.getDiffSummary())
				.ipAddress(log.getIpAddress())
				.build();
	}

	private String resolveActorName(String userId) {
		if (userId == null) return "System";
		return userService.get(userId).map(ServiceUtils::displayName).orElse(userId);
	}
}
