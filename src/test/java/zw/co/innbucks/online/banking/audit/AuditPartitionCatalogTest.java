package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditPartitionCatalogTest {

	@Mock
	private JdbcTemplate jdbcTemplate;

	private AuditPartitionCatalog catalog;

	private static final DateTimeFormatter SUFFIX = DateTimeFormatter.ofPattern("yyyy_MM");

	@BeforeEach
	void setUp() {

		catalog = new AuditPartitionCatalog(jdbcTemplate);
	}

	private String partition(int monthsFromNow) {

		return "audit_logs_" + LocalDate.now().plusMonths(monthsFromNow).format(SUFFIX);
	}

	private void catalogHolds(String... partitions) {

		when(jdbcTemplate.queryForList(anyString(), eq(String.class))).thenReturn(List.of(partitions));
	}

	@Test
	@DisplayName("the runway counts this month and every month after it that has a partition")
	void countsTheRunwayFromThisMonth() {

		catalogHolds(partition(0), partition(1), partition(2));

		assertThat(catalog.runwayMonths()).isEqualTo(3);
	}

	@Test
	@DisplayName("the runway STOPS at the first gap — a partition for March is no use in February")
	void stopsAtTheFirstGap() {

		// This month and the month after next exist; next month does not. The trail still dies next month.
		catalogHolds(partition(0), partition(2));

		assertThat(catalog.runwayMonths()).isEqualTo(1);
	}

	@Test
	@DisplayName("no partition for this month is a runway of zero — records are being rejected right now")
	void reportsZeroWhenThisMonthIsMissing() {

		catalogHolds(partition(1), partition(2));

		assertThat(catalog.runwayMonths()).isZero();
	}

	@Test
	@DisplayName("an unreadable catalog is UNKNOWN, not healthy — a plain table must not report a runway")
	void reportsUnknownWhenTheCatalogCannotBeRead() {

		when(jdbcTemplate.queryForList(anyString(), eq(String.class)))
				.thenThrow(new RuntimeException("relation \"audit_logs\" is not partitioned"));

		assertThat(catalog.runwayMonths()).isNull();
	}

	@Test
	@DisplayName("a NON-PARTITIONED table is UNKNOWN, not a runway of zero — no false 'records are being rejected'")
	void reportsUnknownWhenTheTableIsNotPartitioned() {

		// The query SUCCEEDS against a plain audit_logs and simply returns nothing. Reading that as a
		// runway of zero would raise the dashboard's loudest alarm — "new records are being rejected" —
		// on an environment where every insert is in fact succeeding, and an alarm that cries wolf is an
		// alarm that gets ignored on the day it matters.
		catalogHolds();

		assertThat(catalog.runwayMonths()).isNull();
	}

	@Test
	@DisplayName("partitions are named the one way — the job creates what the dashboard counts")
	void namesPartitionsConsistently() {

		assertThat(catalog.partitionName(LocalDate.of(2026, 3, 1))).isEqualTo("audit_logs_2026_03");
	}
}
