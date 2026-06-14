package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks in the ActionStatus partition that AuthorizationServiceImpl's
 * {@code isApprovableStatus} guard depends on, and that
 * docs/db/tiered-approval-constraints.sql enumerates in the queued_actions CHECK constraint.
 *
 * A new ActionStatus value fails this test ON PURPOSE: the author must decide whether the
 * state is approvable or terminal, update the engine guard, and extend the deploy SQL —
 * a value missed there is rejected by PostgreSQL at runtime.
 */
class ActionStatusTest {

	/** Closed states — an action here must never accept another approval or rejection. */
	private static final Set<ActionStatus> TERMINAL = EnumSet.of(
			ActionStatus.APPROVED,
			ActionStatus.REJECTED,
			ActionStatus.CANCELLED,
			ActionStatus.EXPIRED
	);

	/** States still open to approval — mirrors AuthorizationServiceImpl.isApprovableStatus. */
	private static final Set<ActionStatus> APPROVABLE = EnumSet.of(
			ActionStatus.PENDING,
			ActionStatus.PARTIALLY_APPROVED
	);

	@Nested
	@DisplayName("enum contract")
	class Contract {

		@Test
		void coreStatusesExist() {
			// Sanity check — a rename must break compile on this list.
			assertThat(ActionStatus.values()).contains(
					ActionStatus.PENDING,
					ActionStatus.PARTIALLY_APPROVED,
					ActionStatus.APPROVED,
					ActionStatus.REJECTED,
					ActionStatus.CANCELLED,
					ActionStatus.EXPIRED
			);
		}

		@Test
		void terminalAndApprovableAreDisjointAndCoverAllValues() {
			assertThat(EnumSet.copyOf(TERMINAL)).doesNotContainAnyElementsOf(APPROVABLE);

			EnumSet<ActionStatus> union = EnumSet.copyOf(TERMINAL);
			union.addAll(APPROVABLE);
			assertThat(union)
					.as("add new ActionStatus values to either TERMINAL or APPROVABLE in this test, "
							+ "update isApprovableStatus, and extend docs/db/tiered-approval-constraints.sql")
					.containsExactlyInAnyOrder(ActionStatus.values());
		}

		@Test
		void perTierStatusesStayDeleted() {
			// The authority-threshold model uses ONE quorum and plain PARTIALLY_APPROVED.
			// The abandoned per-tier states (TIER_1_PARTIAL .. TIER_5_PARTIAL) must not come
			// back — the deploy SQL normalised QA rows away from them and the CHECK constraint
			// rejects them.
			assertThat(ActionStatus.values())
					.extracting(Enum::name)
					.noneMatch(n -> n.startsWith("TIER_"));
		}

		@ParameterizedTest
		@EnumSource(ActionStatus.class)
		void valueOfRoundTripsAllStates(ActionStatus status) {
			assertThat(ActionStatus.valueOf(status.name())).isSameAs(status);
		}
	}
}
