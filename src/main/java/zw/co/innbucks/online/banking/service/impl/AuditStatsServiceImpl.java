package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.online.banking.audit.AuditPartitionCatalog;
import zw.co.innbucks.online.banking.domain.dto.AuditDashboardStats;
import zw.co.innbucks.online.banking.domain.dto.AuditLogDto;
import zw.co.innbucks.online.banking.domain.dto.AuditTrailHealth;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;
import zw.co.innbucks.online.banking.service.AuditStatsService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditStatsServiceImpl implements AuditStatsService {

	private final AuditLogRepository     auditLogRepository;
	private final AuditPartitionCatalog  auditPartitionCatalog;
	private final AuditFallbackService   auditFallbackService;
	private final SystemSettingService   systemSettingService;

	/** How many entries the "busiest" lists show before they stop being a summary. */
	private static final int TOP_N = 5;

	/** How many records the activity feed carries — a glance at what just happened, not a search. */
	private static final int RECENT_EVENTS = 8;

	/** Approvals across every resource — the dashboard counts the ACT, not the resource type. */
	private static final List<AuditAction> APPROVAL_ACTIONS = List.of(
			AuditAction.TRANSACTION_APPROVED, AuditAction.BATCH_APPROVED, AuditAction.BENEFICIARY_APPROVED,
			AuditAction.STANDING_ORDER_APPROVED, AuditAction.SERVICE_REQUEST_APPROVED,
			AuditAction.ACCOUNT_LINK_APPROVED, AuditAction.ACCOUNT_UNLINK_APPROVED);

	private static final List<AuditAction> TRANSACTION_ACTIONS = List.of(AuditAction.TRANSACTION_INITIATED);

	@Override
	@Cacheable(value = "audit-stats")
	public AuditDashboardStats getDashboardStats() {

		// TODAY, not "everything" — the window is what lets PostgreSQL read one partition instead of
		// every partition ever written. It is also the only window the numbers would mean anything in.
		LocalDateTime from = LocalDate.now().atStartOfDay();
		LocalDateTime to = LocalDate.now().atTime(LocalTime.MAX);

		return AuditDashboardStats.builder()
				.from(from)
				.to(to)
				.generatedAt(LocalDateTime.now())
				.loginCount(count(List.of(AuditAction.LOGIN_SUCCESS), from, to))
				.failedLoginCount(count(List.of(AuditAction.LOGIN_FAILED), from, to))
				.transactionCount(count(TRANSACTION_ACTIONS, from, to))
				.approvalCount(count(APPROVAL_ACTIONS, from, to))
				.deniedCount(auditLogRepository.countByResultAndCreatedBetween(AuditResult.DENIED, from, to))
				.totalEvents(auditLogRepository.countByCreatedBetween(from, to))
				.topActions(topActions(from, to))
				.failedLoginsByUser(failedLoginsByUser(from, to))
				.hourlyActivity(hourlyActivity(from, to))
				.recentEvents(recentEvents(from, to))
				.build();
	}

	/**
	 * NOT cached, on purpose — see {@link AuditTrailHealth}. The counts above may be two minutes old
	 * without harm; "is the trail recording?" may not be. Whoever switches the trail off and opens this
	 * screen to check must be told the truth on the first read, not after the cache ages out.
	 */
	@Override
	public AuditTrailHealth getTrailHealth() {

		LocalDateTime from = LocalDate.now().atStartOfDay();
		LocalDateTime to = LocalDate.now().atTime(LocalTime.MAX);

		return AuditTrailHealth.builder()
				.recording(systemSettingService.isFeatureEnabled(SystemSettingService.AUDIT_ENABLED_KEY))
				.lastEventAt(auditLogRepository.latestEventBetween(from, to))
				.fallbackBacklogBytes(auditFallbackService.fallbackFileSize())
				.partitionRunwayMonths(auditPartitionCatalog.runwayMonths())
				.checkedAt(LocalDateTime.now())
				.build();
	}

	/**
	 * The newest handful of records. Bounded by the same window as everything else AND capped by the
	 * pageable — the feed is a glance at what just happened, and must never turn into a table scan.
	 */
	private List<AuditLogDto> recentEvents(LocalDateTime from, LocalDateTime to) {

		return auditLogRepository
				.findByCreatedBetweenOrderByCreatedDesc(from, to, PageRequest.of(0, RECENT_EVENTS)).stream()
				.map(AuditLogDto::from)
				.toList();
	}

	private long count(List<AuditAction> actions, LocalDateTime from, LocalDateTime to) {

		return auditLogRepository.countByActionInAndCreatedBetween(actions, from, to);
	}

	private List<AuditDashboardStats.LabelCount> topActions(LocalDateTime from, LocalDateTime to) {

		return auditLogRepository.countByAction(from, to).stream()
				.limit(TOP_N)
				.map(row -> label(String.valueOf(row[0]), (Long) row[1]))
				.toList();
	}

	private List<AuditDashboardStats.LabelCount> failedLoginsByUser(LocalDateTime from, LocalDateTime to) {

		return auditLogRepository.countByUsernameForAction(AuditAction.LOGIN_FAILED, from, to).stream()
				.limit(TOP_N)
				.map(row -> label(String.valueOf(row[0]), (Long) row[1]))
				.toList();
	}

	/**
	 * All 24 hours, always — including the empty ones. A chart drawn from only the hours that had
	 * activity silently compresses the quiet ones out of existence and misrepresents the shape of the
	 * day.
	 */
	private List<AuditDashboardStats.LabelCount> hourlyActivity(LocalDateTime from, LocalDateTime to) {

		Map<Integer, Long> counts = new HashMap<>();
		for (Object[] row : auditLogRepository.countByHour(from, to)) {
			counts.put(((Number) row[0]).intValue(), (Long) row[1]);
		}

		List<AuditDashboardStats.LabelCount> hours = new ArrayList<>();
		for (int hour = 0; hour < 24; hour++) {
			hours.add(label(String.format("%02d:00", hour), counts.getOrDefault(hour, 0L)));
		}
		return hours;
	}

	private AuditDashboardStats.LabelCount label(String label, Long count) {

		return AuditDashboardStats.LabelCount.builder()
				.label(label)
				.count(count == null ? 0L : count)
				.build();
	}
}
