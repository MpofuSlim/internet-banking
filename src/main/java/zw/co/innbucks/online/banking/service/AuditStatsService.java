package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.AuditDashboardStats;
import zw.co.innbucks.online.banking.domain.dto.AuditTrailHealth;

/** The numbers behind the audit dashboard, and the state of the trail that produces them. */
public interface AuditStatsService {

	/**
	 * Today's activity — logins, failures, transactions, approvals, refusals, the busiest actions and
	 * users, and an hour-by-hour shape of the day.
	 *
	 * Cached for two minutes: this is a picture, not a live feed, and each refresh is several GROUP BY
	 * passes over the table.
	 */
	AuditDashboardStats getDashboardStats();

	/**
	 * Whether the trail is recording, right now. NOT cached — the counts above can be stale without
	 * harm, this cannot. See {@link AuditTrailHealth}.
	 */
	AuditTrailHealth getTrailHealth();
}
