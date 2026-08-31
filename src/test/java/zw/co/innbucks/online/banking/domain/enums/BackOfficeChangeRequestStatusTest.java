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
 * Partitions the back office change request lifecycle, the way {@code TranStatusTest} partitions a
 * transaction's.
 *
 * <p>The partition is the point: a new status added without a decision about which side it belongs
 * on fails this test, which forces somebody to answer the question BEFORE the queue, the pending
 * badge and the one-in-flight guard start disagreeing about whether a captured change is still
 * live. Get that wrong on a dual-control gate and a change either sits invisible in a queue nobody
 * counts, or is decided twice.
 */
class BackOfficeChangeRequestStatusTest {

	/**
	 * Nothing further happens to a request in one of these. COMPLETED and FAILED describe the
	 * EXECUTION that followed approval — a FAILED request is finished either way, because its
	 * approval was already consumed and the maker must capture a fresh one.
	 */
	private static final Set<BackOfficeChangeRequestStatus> TERMINAL = EnumSet.of(
			BackOfficeChangeRequestStatus.COMPLETED,
			BackOfficeChangeRequestStatus.FAILED,
			BackOfficeChangeRequestStatus.REJECTED,
			BackOfficeChangeRequestStatus.CANCELLED
	);

	/** A request still moving: waiting for a checker, or approved and on its way to a handler. */
	private static final Set<BackOfficeChangeRequestStatus> NON_TERMINAL = EnumSet.of(
			BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
			BackOfficeChangeRequestStatus.APPROVED
	);

	/**
	 * The statuses in which a decision (approve / reject) or a withdrawal is still accepted. APPROVED
	 * is deliberately NOT one of them — by then the decision has been made and only the handler's
	 * execution is outstanding, so treating it as open would let a second officer decide a change
	 * that is already being applied.
	 */
	private static final Set<BackOfficeChangeRequestStatus> OPEN_FOR_A_DECISION = EnumSet.of(
			BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION
	);

	@Nested
	@DisplayName("enum contract")
	class Contract {

		@Test
		void theSixLifecycleStatusesExist() {
			// Sanity check — a rename must break compile on this list rather than quietly change a
			// stored value that historical rows are still written with.
			assertThat(BackOfficeChangeRequestStatus.values()).containsExactlyInAnyOrder(
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					BackOfficeChangeRequestStatus.APPROVED,
					BackOfficeChangeRequestStatus.REJECTED,
					BackOfficeChangeRequestStatus.CANCELLED,
					BackOfficeChangeRequestStatus.COMPLETED,
					BackOfficeChangeRequestStatus.FAILED
			);
		}

		@Test
		void terminalAndNonTerminalAreDisjointAndCoverEveryValue() {
			assertThat(EnumSet.copyOf(TERMINAL)).doesNotContainAnyElementsOf(NON_TERMINAL);

			EnumSet<BackOfficeChangeRequestStatus> union = EnumSet.copyOf(TERMINAL);
			union.addAll(NON_TERMINAL);
			assertThat(union)
					.as("add new BackOfficeChangeRequestStatus values to either TERMINAL or "
							+ "NON_TERMINAL in this test")
					.containsExactlyInAnyOrder(BackOfficeChangeRequestStatus.values());
		}

		@Test
		void onlyPendingAuthorizationIsStillOpenForADecision() {
			// The approve, reject and cancel paths all refuse anything that is not
			// PENDING_AUTHORIZATION. Widening that set is how the same captured change gets applied
			// twice, so it is pinned here rather than left to whoever edits the guard next.
			assertThat(OPEN_FOR_A_DECISION)
					.containsExactly(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);
			assertThat(NON_TERMINAL).containsAll(OPEN_FOR_A_DECISION);
			assertThat(TERMINAL).doesNotContainAnyElementsOf(OPEN_FOR_A_DECISION);
		}

		@ParameterizedTest
		@EnumSource(BackOfficeChangeRequestStatus.class)
		void valueOfRoundTripsEveryStatus(BackOfficeChangeRequestStatus status) {
			// The column is @Enumerated(STRING), so the constant name IS the stored value.
			assertThat(BackOfficeChangeRequestStatus.valueOf(status.name())).isSameAs(status);
		}
	}
}
