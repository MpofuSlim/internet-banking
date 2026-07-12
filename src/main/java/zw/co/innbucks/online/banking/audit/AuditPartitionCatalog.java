package zw.co.innbucks.online.banking.audit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * What the audit trail's monthly partitions are called, and how much runway is left.
 *
 * audit_logs is RANGE-partitioned on created, so a row whose timestamp falls outside every partition
 * is REJECTED by PostgreSQL. The runway — how many months ahead a partition exists for — is therefore
 * the number of months before the audit trail stops recording. AuditPartitionManagementJob extends it;
 * the dashboard shows it, so a shrinking runway is noticed by whoever opens the screen rather than by
 * whoever happens to read a log line at 01:00 on the first of the month.
 *
 * Both of them name partitions the same way because they both name them from here.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditPartitionCatalog {

	private final JdbcTemplate jdbcTemplate;

	/** How far ahead partitions are kept. Two months, so a single failed run is not an outage. */
	public static final int RUNWAY_MONTHS = 2;

	/** How far ahead the runway is worth counting — past this, "plenty" is the only useful answer. */
	private static final int MAX_RUNWAY_LOOKAHEAD = 12;

	private static final DateTimeFormatter PARTITION_SUFFIX = DateTimeFormatter.ofPattern("yyyy_MM");

	public String partitionName(LocalDate month) {

		return "audit_logs_" + month.format(PARTITION_SUFFIX);
	}

	/**
	 * Months of partitions in place counting from this one, stopping at the first gap: a partition for
	 * March is no use in February if February is missing.
	 *
	 * Null means UNKNOWN — the catalog could not be read, or audit_logs is not a partitioned table at
	 * all. The caller must NOT read that as healthy, and must NOT read it as zero either: zero is the
	 * emergency ("this month has no partition, inserts are being REJECTED right now"), and crying that
	 * wolf on every environment whose table happens to be plain is how a health banner gets ignored.
	 *
	 * Runs OUTSIDE any surrounding transaction. It is raw JDBC against pg_catalog, and on PostgreSQL a
	 * failed statement poisons the whole transaction — swallowing the exception here would otherwise
	 * leave the caller's remaining JPA reads to die with "current transaction is aborted".
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Integer runwayMonths() {

		List<String> partitions = existingPartitions();

		// An EMPTY list is not "no runway" — it is "this table has no partitions", i.e. a plain table.
		// Only a table that IS partitioned can meaningfully be out of runway.
		if (partitions == null || partitions.isEmpty()) {
			return null;
		}

		LocalDate month = LocalDate.now().withDayOfMonth(1);

		int runway = 0;
		while (runway < MAX_RUNWAY_LOOKAHEAD && partitions.contains(partitionName(month.plusMonths(runway)))) {
			runway++;
		}
		return runway;
	}

	/** Every partition currently attached to audit_logs, or null when the catalog cannot be read. */
	private List<String> existingPartitions() {

		try {
			return jdbcTemplate.queryForList(
					"SELECT inhrelid::regclass::text FROM pg_inherits WHERE inhparent = 'audit_logs'::regclass",
					String.class);

		} catch (Exception e) {
			// Not necessarily an error — this is PostgreSQL-specific and the table may not exist yet on
			// a first boot. Debug, so it does not cry wolf every time the dashboard is opened; the
			// screen reports the runway as "Unknown", which is the honest answer.
			log.debug("Could not read the audit partition catalog — runway will show as unknown", e);
			return null;
		}
	}
}
