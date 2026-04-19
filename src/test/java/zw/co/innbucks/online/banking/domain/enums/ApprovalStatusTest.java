package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApprovalStatusTest {

	@Test
	void hasOnlyApprovedAndRejected() {
		assertThat(ApprovalStatus.values())
				.containsExactlyInAnyOrder(ApprovalStatus.APPROVED, ApprovalStatus.REJECTED);
	}

	@Test
	void valueOfRoundTripsBothStates() {
		assertThat(ApprovalStatus.valueOf("APPROVED")).isSameAs(ApprovalStatus.APPROVED);
		assertThat(ApprovalStatus.valueOf("REJECTED")).isSameAs(ApprovalStatus.REJECTED);
	}
}
