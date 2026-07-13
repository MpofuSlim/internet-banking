package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.audit.AuditPartitionCatalog;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuditStatsServiceImplTest {

	@Mock
	private AuditLogRepository auditLogRepository;

	@Mock
	private AuditPartitionCatalog auditPartitionCatalog;

	@Mock
	private AuditFallbackService auditFallbackService;

	@Mock
	private SystemSettingService systemSettingService;

	private AuditStatsServiceImpl service;

	@BeforeEach
	void setUp() {

		service = new AuditStatsServiceImpl(auditLogRepository, auditPartitionCatalog, auditFallbackService,
				systemSettingService);

		when(auditLogRepository.countByActionInAndCreatedBetween(anyList(), any(), any())).thenReturn(0L);
		when(auditLogRepository.countByResultAndCreatedBetween(any(), any(), any())).thenReturn(0L);
		when(auditLogRepository.countByCreatedBetween(any(), any())).thenReturn(0L);
		when(auditLogRepository.countByAction(any(), any())).thenReturn(List.of());
		when(auditLogRepository.countByUsernameForAction(any(), any(), any())).thenReturn(List.of());
		when(auditLogRepository.countByHour(any(), any())).thenReturn(List.of());
		when(auditLogRepository.findByCreatedBetweenOrderByCreatedDesc(any(), any(), any()))
				.thenReturn(List.of());

		// A healthy trail by default; the tests that care about a sick one say so.
		when(systemSettingService.isFeatureEnabled(SystemSettingService.AUDIT_ENABLED_KEY)).thenReturn(true);
		when(auditFallbackService.fallbackFileSize()).thenReturn(0L);
		when(auditPartitionCatalog.runwayMonths()).thenReturn(3);
	}

	@Test
	@DisplayName("every hour of the day is present, including the quiet ones")
	void reportsAllTwentyFourHours() {

		when(auditLogRepository.countByHour(any(), any()))
				.thenReturn(List.of(new Object[]{9, 12L}, new Object[]{14, 3L}));

		var stats = service.getDashboardStats();

		assertThat(stats.getHourlyActivity()).hasSize(24);
		assertThat(stats.getHourlyActivity().get(0).getLabel()).isEqualTo("00:00");
		assertThat(stats.getHourlyActivity().get(0).getCount()).isZero();
		assertThat(stats.getHourlyActivity().get(9).getCount()).isEqualTo(12L);
		assertThat(stats.getHourlyActivity().get(14).getCount()).isEqualTo(3L);
		assertThat(stats.getHourlyActivity().get(23).getCount()).isZero();
	}

	@Test
	@DisplayName("the busiest lists are capped at five — a summary that lists everything is not a summary")
	void capsTheBusiestLists() {

		when(auditLogRepository.countByAction(any(), any())).thenReturn(List.of(
				new Object[]{AuditAction.LOGIN_SUCCESS, 9L},
				new Object[]{AuditAction.LOGIN_FAILED, 8L},
				new Object[]{AuditAction.TRANSACTION_INITIATED, 7L},
				new Object[]{AuditAction.TRANSACTION_APPROVED, 6L},
				new Object[]{AuditAction.LOGOUT, 5L},
				new Object[]{AuditAction.MFA_VALIDATED, 4L}));

		var stats = service.getDashboardStats();

		assertThat(stats.getTopActions()).hasSize(5);
		assertThat(stats.getTopActions().get(0).getLabel()).isEqualTo("LOGIN_SUCCESS");
		assertThat(stats.getTopActions().get(0).getCount()).isEqualTo(9L);
	}

	@Test
	@DisplayName("failed sign-ins are counted per user — the first thing you look at when something is wrong")
	void reportsFailedLoginsByUser() {

		when(auditLogRepository.countByUsernameForAction(eq(AuditAction.LOGIN_FAILED), any(), any()))
				.thenReturn(List.of(new Object[]{"john.doe", 4L}, new Object[]{"jane.roe", 1L}));

		var stats = service.getDashboardStats();

		assertThat(stats.getFailedLoginsByUser()).hasSize(2);
		assertThat(stats.getFailedLoginsByUser().get(0).getLabel()).isEqualTo("john.doe");
		assertThat(stats.getFailedLoginsByUser().get(0).getCount()).isEqualTo(4L);
	}

	@Test
	@DisplayName("refusals are counted — a denied action is neither a success nor a failure")
	void countsRefusals() {

		when(auditLogRepository.countByResultAndCreatedBetween(eq(AuditResult.DENIED), any(), any()))
				.thenReturn(7L);

		assertThat(service.getDashboardStats().getDeniedCount()).isEqualTo(7L);
	}

	@Test
	@DisplayName("the window is TODAY — an unbounded aggregate would scan every partition ever written")
	void scopesEveryQueryToToday() {

		var stats = service.getDashboardStats();

		assertThat(stats.getFrom()).isEqualTo(LocalDateTime.now().toLocalDate().atStartOfDay());
		assertThat(stats.getTo().toLocalDate()).isEqualTo(LocalDateTime.now().toLocalDate());
	}

	@Test
	@DisplayName("a quiet day reports zeros, not nulls — the dashboard must still render")
	void aQuietDayReportsZeros() {

		var stats = service.getDashboardStats();

		assertThat(stats.getLoginCount()).isZero();
		assertThat(stats.getTopActions()).isEmpty();
		assertThat(stats.getFailedLoginsByUser()).isEmpty();
		assertThat(stats.getHourlyActivity()).hasSize(24);
	}

	// ----- is the trail recording? -----
	// The reason these exist: a trail that has STOPPED reports exactly the same zeros as a quiet day.
	// These are the only fields that tell the two apart, so each one is pinned. They live on the
	// UNCACHED health read — a cached "yes, recording" two minutes after it stopped is worse than none.

	@Test
	@DisplayName("the kill switch is reported — a switched-off trail records nothing, whatever the counts say")
	void reportsTheKillSwitch() {

		when(systemSettingService.isFeatureEnabled(SystemSettingService.AUDIT_ENABLED_KEY)).thenReturn(false);

		assertThat(service.getTrailHealth().isRecording()).isFalse();
	}

	@Test
	@DisplayName("a fallback backlog is reported — records queuing on disk means the database is refusing writes")
	void reportsTheFallbackBacklog() {

		when(auditFallbackService.fallbackFileSize()).thenReturn(4096L);

		assertThat(service.getTrailHealth().getFallbackBacklogBytes()).isEqualTo(4096L);
	}

	@Test
	@DisplayName("the partition runway is reported — at zero months PostgreSQL rejects every audit record")
	void reportsThePartitionRunway() {

		when(auditPartitionCatalog.runwayMonths()).thenReturn(0);

		assertThat(service.getTrailHealth().getPartitionRunwayMonths()).isZero();
	}

	@Test
	@DisplayName("an unreadable partition catalog reports null, NOT a reassuring number")
	void reportsAnUnknownRunwayAsNull() {

		when(auditPartitionCatalog.runwayMonths()).thenReturn(null);

		assertThat(service.getTrailHealth().getPartitionRunwayMonths()).isNull();
	}

	@Test
	@DisplayName("nothing recorded today leaves the last-event time null — the screen says 'none yet', not '00:00'")
	void reportsNoLastEventOnAQuietDay() {

		when(auditLogRepository.latestEventBetween(any(), any())).thenReturn(null);

		assertThat(service.getTrailHealth().getLastEventAt()).isNull();
	}

	@Test
	@DisplayName("health does NOT ride in the cached stats — it must be read fresh, or a dead trail reads as alive")
	void healthIsNotPartOfTheCachedSnapshot() {

		// The stats snapshot is @Cacheable for two minutes. If the health fields were computed inside it,
		// switching the trail off would keep showing "Recording" until the cache aged out. This pins the
		// separation: the cached call must not even ask.
		service.getDashboardStats();

		verifyNoInteractions(auditPartitionCatalog, auditFallbackService, systemSettingService);
	}

	@Test
	@DisplayName("the activity feed is capped — a glance at what just happened, never a table scan")
	void capsTheActivityFeed() {

		var pageable = ArgumentCaptor.forClass(Pageable.class);

		service.getDashboardStats();

		verify(auditLogRepository).findByCreatedBetweenOrderByCreatedDesc(any(), any(), pageable.capture());
		assertThat(pageable.getValue().getPageSize()).isEqualTo(8);
	}
}
