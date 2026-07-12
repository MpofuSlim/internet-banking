package zw.co.innbucks.online.banking.controller.api.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.AuditDashboardStats;
import zw.co.innbucks.online.banking.domain.dto.AuditLogDto;
import zw.co.innbucks.online.banking.domain.dto.AuditSearchCriteria;
import zw.co.innbucks.online.banking.domain.dto.AuditTrailHealth;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.service.AuditService;
import zw.co.innbucks.online.banking.service.AuditStatsService;

import java.time.LocalDate;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * The audit trail's own read API — and, deliberately, an audited one. Whoever searches, opens or
 * exports audit records leaves records of their own: the people watching everyone else are the last
 * ones who should be unwatched.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/audit")
public class AuditLogApiController {

	private final AuditService        auditService;
	private final AuditStatsService   auditStatsService;
	private final AuditEventPublisher auditEventPublisher;

	private static final String RESOURCE_TYPE = "AuditLog";

	@GetMapping("/paginated")
	ResponseEntity<DataTableDto<AuditLogDto>> search(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "fromDate", required = false) String fromDate,
			@RequestParam(value = "toDate", required = false) String toDate,
			@RequestParam(value = "action", required = false) AuditAction action,
			@RequestParam(value = "category", required = false) AuditCategory category,
			@RequestParam(value = "result", required = false) AuditResult result,
			@RequestParam(value = "participantId", required = false) String participantId,
			@RequestParam(value = "userId", required = false) String userId,
			@RequestParam(value = "resourceId", required = false) String resourceId) {

		var criteria = criteria(search, fromDate, toDate, action, category, result,
				participantId, userId, resourceId);
		var page = auditService.search(criteria, PageUtil.toPageable(start, length));

		// Only the first page of a search is recorded — paging through results is one search, not
		// twenty, and a record per page would bury the real activity in noise.
		if (start == 0) {
			recordAuditAccess(AuditAction.AUDIT_LOG_SEARCHED, null, criteria, page.getTotalElements());
		}

		return ResponseEntity.ok(DataTableDto.<AuditLogDto>builder()
				.draw(draw).start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(page.getContent().stream().map(AuditLogDto::from).toList())
				.build());
	}

	/**
	 * Dashboard numbers. Deliberately NOT audited: the dashboard polls, and a record per poll would
	 * bury the searches that actually matter. Reading an aggregate count is not reading anybody's
	 * record — opening one IS, and that is audited.
	 */
	@GetMapping("/stats")
	ResponseEntity<AuditDashboardStats> stats() {

		return ResponseEntity.ok(auditStatsService.getDashboardStats());
	}

	/**
	 * Is the trail recording? Separate from /stats because it must NOT come from the two-minute cache:
	 * the whole point of it is to tell an operator that recording has stopped, and a cached answer would
	 * keep saying "yes" for two minutes after it did. Not audited, for the same reason /stats is not —
	 * the dashboard polls it.
	 */
	@GetMapping("/health")
	ResponseEntity<AuditTrailHealth> health() {

		return ResponseEntity.ok(auditStatsService.getTrailHealth());
	}

	@GetMapping("/{id}")
	ResponseEntity<AuditLogDto> get(@PathVariable("id") String id) {

		var auditLog = auditService.get(id)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Audit record not found"));

		recordAuditAccess(AuditAction.AUDIT_LOG_VIEWED, id, null, null);

		return ResponseEntity.ok(AuditLogDto.from(auditLog));
	}

	@GetMapping("/export")
	ResponseEntity<byte[]> export(
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "fromDate", required = false) String fromDate,
			@RequestParam(value = "toDate", required = false) String toDate,
			@RequestParam(value = "action", required = false) AuditAction action,
			@RequestParam(value = "category", required = false) AuditCategory category,
			@RequestParam(value = "result", required = false) AuditResult result,
			@RequestParam(value = "participantId", required = false) String participantId,
			@RequestParam(value = "userId", required = false) String userId,
			@RequestParam(value = "resourceId", required = false) String resourceId) {

		// The export must take the SAME filters as the screen. An export that quietly ignores the client
		// scope would hand an investigator every client's records under a filename that claims otherwise.
		var criteria = criteria(search, fromDate, toDate, action, category, result,
				participantId, userId, resourceId);
		byte[] csv = auditService.exportCsv(criteria);

		// An export leaves the building — a copy of who did what now exists outside the system. Record
		// it before handing the file over.
		recordAuditAccess(AuditAction.AUDIT_LOG_EXPORTED, null, criteria, null);

		String filename = String.format("audit-trail-%s-to-%s.csv",
				criteria.from().toLocalDate(), criteria.to().toLocalDate());

		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
				.contentType(MediaType.parseMediaType("text/csv"))
				.body(csv);
	}

	private AuditSearchCriteria criteria(String search, String fromDate, String toDate, AuditAction action,
	                                     AuditCategory category, AuditResult result, String participantId,
	                                     String userId, String resourceId) {

		return AuditSearchCriteria.builder()
				.search(search)
				.fromDate(parseDate(fromDate))
				.toDate(parseDate(toDate))
				.action(action)
				.category(category)
				.result(result)
				// Exact-match scopes, as opposed to the free-text box: they are how an investigator opens
				// the trail on ONE client, ONE user or ONE resource without fishing for a matching string.
				.participantId(participantId)
				.userId(userId)
				.resourceId(resourceId)
				.build();
	}

	private LocalDate parseDate(String value) {

		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(value);
		} catch (Exception e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dates must be in YYYY-MM-DD format");
		}
	}

	private void recordAuditAccess(AuditAction action, String resourceId, AuditSearchCriteria criteria,
	                               Long matches) {

		var event = AuditEvent.builder()
				.action(action)
				.result(AuditResult.SUCCESS)
				.resourceType(RESOURCE_TYPE)
				.resourceId(resourceId)
				.build();

		if (criteria != null) {
			event.with("fromDate", criteria.from().toLocalDate());
			event.with("toDate", criteria.to().toLocalDate());
			event.with("searchTerm", criteria.getSearch());
			event.with("action", criteria.getAction());
			event.with("category", criteria.getCategory());
			event.with("result", criteria.getResult());
			// WHO was investigated is the most sensitive part of an audit search — a record of the search
			// that omits its subject does not say what was actually looked at.
			event.with("participantId", criteria.getParticipantId());
			event.with("userId", criteria.getUserId());
			event.with("resourceId", criteria.getResourceId());
			event.with("matches", matches);
		}

		auditEventPublisher.publish(event);
	}
}
