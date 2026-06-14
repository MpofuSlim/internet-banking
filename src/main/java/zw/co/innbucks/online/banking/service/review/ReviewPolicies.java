package zw.co.innbucks.online.banking.service.review;

import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;

import java.util.List;

/**
 * Static registry of review policies, mirroring AttachmentPolicies. Roles are declared as
 * authority strings (not SystemPermission refs) so a policy can be registered before its
 * consumer feature lands — the gate simply never passes until the role exists on a user.
 */
public final class ReviewPolicies {

	public static final ReviewPolicy TELEGRAPHIC_TRANSFER = ReviewPolicy.builder()
			.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
			.processorRole("ROLE_BACK_OFFICE_TT_OFFICER")
			.approverRole("ROLE_BACK_OFFICE_TT_SUPERVISOR")
			.build();

	// Deferred retrofit — Invoice Discounting keeps its own workflow until it migrates here.
	public static final ReviewPolicy INVOICE_DISCOUNTING = ReviewPolicy.builder()
			.resourceType(ReviewResourceType.INVOICE_DISCOUNTING)
			.processorRole("ROLE_BACK_OFFICE_CREDIT_OFFICER")
			.approverRole("ROLE_BACK_OFFICE_CREDIT_SUPERVISOR")
			.build();

	private static final List<ReviewPolicy> ALL = List.of(TELEGRAPHIC_TRANSFER, INVOICE_DISCOUNTING);

	private ReviewPolicies() {
	}

	public static ReviewPolicy find(ReviewResourceType resourceType) {
		return ALL.stream()
				.filter(p -> p.getResourceType() == resourceType)
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException(
						"No review policy registered for resource type " + resourceType));
	}

	public static List<ReviewPolicy> all() {
		return ALL;
	}
}
