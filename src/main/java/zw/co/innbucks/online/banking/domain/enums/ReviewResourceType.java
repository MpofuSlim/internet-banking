package zw.co.innbucks.online.banking.domain.enums;

/**
 * What kind of resource a BackOfficeReview is reviewing. One value per consuming feature;
 * the ReviewPolicies registry maps each value to its processor/approver roles.
 */
public enum ReviewResourceType {
	TELEGRAPHIC_TRANSFER,
	INVOICE_DISCOUNTING
}
