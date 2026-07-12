package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.audit.AuditPartitionCatalog;
import zw.co.innbucks.online.banking.config.ServiceConfig;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Keeps the audit trail's monthly partitions ahead of the calendar.
 *
 * WHY THIS MATTERS: audit_logs is partitioned by RANGE on created. A row whose timestamp falls
 * outside every partition is REJECTED — so the day the partitions run out, the audit trail silently
 * stops recording. This job keeps a runway of two months ahead, and shouts if it cannot.
 *
 * IT DELETES NOTHING, and that is deliberate even now that retention is set (6 months). Dropping a
 * partition destroys a month of audit history irreversibly and unrecoverably; a scheduled job must
 * not do that on its own authority, in a bank, unattended, at 1am. The job NAMES the partitions that
 * have aged out and a human drops them — see the retention step in docs/deploy/audit-trail-runbook.md.
 * "Reported but never dropped" fails safe; "dropped but shouldn't have been" does not.
 *
 * Needs DDL rights on audit_logs. If ops policy denies that, the CREATE statements can ship as
 * scheduled deploy SQL instead — see docs/deploy/audit-trail-runbook.md.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditPartitionManagementJob {

	private final JdbcTemplate           jdbcTemplate;
	private final AuditPartitionCatalog  partitionCatalog;
	private final ServiceConfig          serviceConfig;

	private static final DateTimeFormatter BOUNDARY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

	/**
	 * Also on startup, not only on the 1st of the month.
	 *
	 * The deploy SQL seeds a fixed window of partitions (see docs/db/audit-trail.sql), which makes that
	 * hand-written list load-bearing forever: stand an environment up after the window has passed — a
	 * new region, a restored backup, a DR node, a demo box — and PostgreSQL rejects EVERY audit insert
	 * until the monthly cron happens to fire. The trail would be dead on arrival and look like a quiet
	 * day. Checking the runway when we boot costs one idempotent CREATE ... IF NOT EXISTS per month and
	 * removes the dependency on anyone having run the right SQL at the right time.
	 */
	@EventListener(ApplicationReadyEvent.class)
	@Scheduled(cron = "${app.job.schedule.audit-partition-management:0 0 1 1 * *}")
	public void ensurePartitions() {

		LocalDate month = LocalDate.now().withDayOfMonth(1);

		for (int ahead = 0; ahead <= AuditPartitionCatalog.RUNWAY_MONTHS; ahead++) {
			createPartition(month.plusMonths(ahead));
		}

		reportPartitionsPastRetention();
	}

	private void createPartition(LocalDate month) {

		String table = partitionCatalog.partitionName(month);
		String from = month.format(BOUNDARY);
		String to = month.plusMonths(1).format(BOUNDARY);

		try {
			// IF NOT EXISTS makes this idempotent — the job runs monthly but the runway overlaps, so
			// most of what it asks for is already there.
			jdbcTemplate.execute(String.format(
					"CREATE TABLE IF NOT EXISTS %s PARTITION OF audit_logs FOR VALUES FROM ('%s') TO ('%s')",
					table, from, to));

			log.info("Audit partition {} is in place ({} to {})", table, from, to);

		} catch (Exception e) {
			// Loud, because the consequence is silent: once the calendar passes the last partition,
			// every audit insert fails and the trail stops without anybody noticing.
			log.error("COULD NOT CREATE AUDIT PARTITION {} — once the partitions run out, audit records "
					+ "will be REJECTED and the audit trail stops recording. Create it by hand: "
					+ "CREATE TABLE {} PARTITION OF audit_logs FOR VALUES FROM ('{}') TO ('{}');",
					table, table, from, to, e);
		}
	}

	/**
	 * Names the partitions past the retention window and stops. Deleting them is a human's call —
	 * there may be an archival obligation, and a DROP here would be irreversible and unaudited.
	 */
	private void reportPartitionsPastRetention() {

		String cutoff = partitionCatalog.partitionName(LocalDate.now().minusMonths(serviceConfig.getAuditRetentionMonths()));

		try {
			List<String> old = jdbcTemplate.queryForList(
					"SELECT inhrelid::regclass::text FROM pg_inherits "
							+ "WHERE inhparent = 'audit_logs'::regclass AND inhrelid::regclass::text < ? "
							+ "ORDER BY 1", String.class, cutoff);

			if (!old.isEmpty()) {
				log.warn("{} audit partition(s) are older than the {}-month retention window and can be "
								+ "archived and dropped BY HAND once the business confirms: {}",
						old.size(), serviceConfig.getAuditRetentionMonths(), String.join(", ", old));
			}

		} catch (Exception e) {
			// Reporting is a nicety; never let it fail the run that keeps the runway open.
			log.warn("Could not check audit partitions against the retention window", e);
		}
	}
}
