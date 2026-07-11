package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import zw.co.innbucks.online.banking.domain.enums.Action;

import static org.assertj.core.api.Assertions.assertThat;

class ApprovalAuditActionsTest {

	/**
	 * The guard that matters. A new approvable Action with no mapping here means its approvals are
	 * NEVER recorded — a silent hole in the audit trail, invisible until an auditor asks why an
	 * approval has no record. This test fails the moment someone adds one, forcing the decision.
	 */
	@ParameterizedTest
	@EnumSource(value = Action.class, mode = EnumSource.Mode.EXCLUDE, names = {"AUTH"})
	@DisplayName("every approvable action knows what to call its approve / verify / reject records")
	void everyApprovableActionIsMapped(Action action) {

		var outcomes = ApprovalAuditActions.forAction(action);

		assertThat(outcomes)
				.as("Action.%s has no audit mapping — its approvals would go unrecorded", action)
				.isNotNull();
		assertThat(outcomes.approved()).isNotNull();
		assertThat(outcomes.verified()).isNotNull();
		assertThat(outcomes.rejected()).isNotNull();
	}

	@Test
	@DisplayName("AUTH is deliberately unmapped — the login step-up is recorded as MFA, not as an approval")
	void authIsDeliberatelyUnmapped() {

		assertThat(ApprovalAuditActions.forAction(Action.AUTH)).isNull();
	}

	@Test
	@DisplayName("a null action never blows up the approval flow")
	void nullActionIsTolerated() {

		assertThat(ApprovalAuditActions.forAction(null)).isNull();
	}
}
