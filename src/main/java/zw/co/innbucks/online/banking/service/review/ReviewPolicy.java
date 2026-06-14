package zw.co.innbucks.online.banking.service.review;

import lombok.Builder;
import lombok.Value;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;

/**
 * Per-resource-type role configuration: which role processes (maker) and which approves
 * (checker). Declared statically in ReviewPolicies, enforced by BackOfficeReviewService.
 */
@Value
@Builder
public class ReviewPolicy {

	ReviewResourceType resourceType;
	String             processorRole;
	String             approverRole;
}
