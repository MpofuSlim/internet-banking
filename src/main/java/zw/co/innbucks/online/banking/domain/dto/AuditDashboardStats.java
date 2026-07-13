package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * What the audit dashboard shows: today's activity at a glance.
 *
 * Serializable because it is cached in Hazelcast (see the {@code audit-stats} map).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditDashboardStats implements Serializable {

	// PINNED. This is cached in a Hazelcast map shared by every node in the cluster, so during a rolling
	// restart an old node and a new one read each other's entries. Without a fixed id the JVM derives
	// one from the class shape, and the first field added here would make the two builds refuse to
	// deserialize each other's snapshots (InvalidClassException) until the entries aged out.
	private static final long serialVersionUID = 1L;

	/** A label and how many times it occurred — top actions, busiest users, an hour of the day. */
	@Getter
	@Setter
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class LabelCount implements Serializable {

		private static final long serialVersionUID = 1L;

		private String label;
		private long   count;
	}

	private LocalDateTime from;
	private LocalDateTime to;

	/** When these numbers were computed. They are cached, so the screen must say how fresh they are. */
	private LocalDateTime generatedAt;

	private long loginCount;
	private long failedLoginCount;
	private long transactionCount;
	private long approvalCount;
	/** Refusals — a failed 2FA, an access denial, an approval that came too late. */
	private long deniedCount;
	/** Every record written today, of any kind. The denominator the other numbers are read against. */
	private long totalEvents;

	// Whether the trail is actually RECORDING is deliberately NOT here — it lives in AuditTrailHealth,
	// which is not cached. Health inside this cached snapshot would keep saying "Recording" for two
	// minutes after it stopped, on the one screen whose job is to notice that it stopped.

	private List<LabelCount> topActions;
	/** Who is failing to get in. The first place you look when something is wrong. */
	private List<LabelCount> failedLoginsByUser;
	/** 24 entries, hour 0 through 23 — hours with nothing in them are present as zero. */
	private List<LabelCount> hourlyActivity;
	/** The newest records, newest first — the dashboard's way into an individual record. */
	private List<AuditLogDto> recentEvents;
}
