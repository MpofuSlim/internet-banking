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

	/** A label and how many times it occurred — top actions, busiest users, an hour of the day. */
	@Getter
	@Setter
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class LabelCount implements Serializable {

		private String label;
		private long   count;
	}

	private LocalDateTime from;
	private LocalDateTime to;

	private long loginCount;
	private long failedLoginCount;
	private long transactionCount;
	private long approvalCount;
	/** Refusals — a failed 2FA, an access denial, an approval that came too late. */
	private long deniedCount;

	private List<LabelCount> topActions;
	/** Who is failing to get in. The first place you look when something is wrong. */
	private List<LabelCount> failedLoginsByUser;
	/** 24 entries, hour 0 through 23 — hours with nothing in them are present as zero. */
	private List<LabelCount> hourlyActivity;
}
