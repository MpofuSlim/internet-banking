package zw.co.innbucks.online.banking.domain.enums;

/**
 * Coarse grouping for an {@link AuditAction} — what the search UI filters on before
 * drilling into a specific action. Every action declares its category, so the two can
 * never disagree.
 */
public enum AuditCategory {

	AUTHENTICATION,
	AUTHORIZATION,
	TRANSACTION,
	USER_MANAGEMENT,
	BENEFICIARY,
	ACCOUNT,
	SERVICE_REQUEST,
	SYSTEM,
	SESSION
}
