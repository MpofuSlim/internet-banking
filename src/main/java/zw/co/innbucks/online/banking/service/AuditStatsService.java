package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.AuditDashboardStats;

/** The numbers behind the audit dashboard. */
public interface AuditStatsService {

	/**
	 * Today's activity — logins, failures, transactions, approvals, refusals, the busiest actions and
	 * users, and an hour-by-hour shape of the day.
	 *
	 * Cached for two minutes: this is a picture, not a live feed, and each refresh is several GROUP BY
	 * passes over the table.
	 */
	AuditDashboardStats getDashboardStats();
}
