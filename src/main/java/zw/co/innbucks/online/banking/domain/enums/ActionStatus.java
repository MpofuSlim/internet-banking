package zw.co.innbucks.online.banking.domain.enums;

public enum ActionStatus {

	PENDING,
	EXPIRED,
	REJECTED,
	APPROVED,
	PARTIALLY_APPROVED,
	CANCELLED,

	// TIERED auth-type intermediate states. *_PARTIAL = within-tier progress (N of M approvals);
	// *_APPROVED = tier complete, next tier begins. Top-tier completion sets ActionStatus.APPROVED.
	TIER_1_PARTIAL,
	TIER_1_APPROVED,
	TIER_2_PARTIAL,
	TIER_2_APPROVED,
	TIER_3_PARTIAL,
	TIER_3_APPROVED,
	TIER_4_PARTIAL,
	TIER_4_APPROVED,
	TIER_5_PARTIAL
}
