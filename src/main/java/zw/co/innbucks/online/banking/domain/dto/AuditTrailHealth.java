package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Is the audit trail actually recording, right now?
 *
 * DELIBERATELY NOT CACHED, and deliberately separate from {@link AuditDashboardStats}, which is. The
 * counts on the dashboard can be two minutes old without harm; this cannot. An operator who switches
 * AUDIT_ENABLED off and opens this screen to confirm must not be shown a green "Recording" banner
 * from a cache — and pressing Refresh must actually re-read it, not replay the same snapshot.
 *
 * Every failure mode of an audit trail is silent: the kill switch is off, the monthly partitions ran
 * out and PostgreSQL is rejecting every insert, the database is refusing writes and records are
 * queuing on disk. In all three the counters read zero, exactly like a quiet day. These fields are
 * what tell the two apart.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditTrailHealth {

	/** The AUDIT_ENABLED kill switch. Off = nothing is being recorded, whatever the counts say. */
	private boolean recording;

	/** The newest record written today, or null when nothing has been recorded yet today. */
	private LocalDateTime lastEventAt;

	/** Bytes queued in the fallback file — anything above zero means DB writes are failing right now. */
	private long fallbackBacklogBytes;

	/**
	 * Months of partitions in place from this month on. At zero, PostgreSQL REJECTS every audit insert.
	 * Null means UNKNOWN — the table is not partitioned, or the catalog could not be read. Unknown is
	 * NOT the same as healthy, and the screen must not render it as such.
	 */
	private Integer partitionRunwayMonths;

	/** When this was read. The screen says so, because a stale health check is worse than none. */
	private LocalDateTime checkedAt;
}
