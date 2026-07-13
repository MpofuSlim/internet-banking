package zw.co.innbucks.online.banking.domain.enums;

/**
 * What kind of resource a BackOfficeReview is reviewing. One value per consuming feature;
 * per-endpoint processor/approver gating for each lives in SecurityConfig.
 */
public enum ReviewResourceType {
	TELEGRAPHIC_TRANSFER,
	INVOICE_DISCOUNTING
}
