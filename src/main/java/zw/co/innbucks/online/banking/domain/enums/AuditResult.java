package zw.co.innbucks.online.banking.domain.enums;

/**
 * Outcome of an audited action.
 *
 * SUCCESS — the action completed.
 * FAILURE — the action was attempted and failed (bad password, invalid token, downstream error).
 * DENIED  — the action was refused before it ran (no permission, feature disabled).
 */
public enum AuditResult {

	SUCCESS,
	FAILURE,
	DENIED
}
