package zw.co.innbucks.online.banking.domain.enums;

/**
 * The maker-checker verbs on an STP message. One {@link zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest}
 * entity serves them all — each verb is its own {@link Action} value with its own permission pair.
 */
public enum StpMessageActionType {
	RESUBMIT,
	REPAIR,
	REPROCESS,
}
