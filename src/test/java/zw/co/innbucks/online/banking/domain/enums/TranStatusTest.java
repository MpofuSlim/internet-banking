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
 * Locks in the TranStatus contract documented in docs/flows/transaction-flow.md
 * and the CLAUDE.md "Query Safety Principles" section, which prefers
 * {@code NOT IN (terminal states)} over including intermediate states.
 *
 * Any rename or removal should force a deliberate update of this test
 * plus the repositories that depend on the terminal-state list.
 */
class TranStatusTest {

	/** Terminal states as referenced by CLAUDE.md's "resilient" query guidance. */
	private static final Set<TranStatus> TERMINAL = EnumSet.of(
			TranStatus.COMPLETED,
			TranStatus.REJECTED,
			TranStatus.CANCELLED,
			TranStatus.ERROR,
			TranStatus.ABORTED,
			TranStatus.EXPIRED
	);

	private static final Set<TranStatus> ACTIVE_INTERMEDIATE = EnumSet.of(
			TranStatus.INITIATED,
			TranStatus.PENDING,
			TranStatus.PENDING_VERIFICATION,
			TranStatus.PENDING_BULK_DEBIT,
			TranStatus.PROCESSING_BULK_DEBIT,
			TranStatus.AUTH_APPROVED,
			TranStatus.BULK_DEBIT_APPROVED,
			TranStatus.BULK_DEBIT_FAILED,
			TranStatus.APPROVED,
			TranStatus.PARTIALLY_APPROVED,
			TranStatus.SUBMITTED,
			TranStatus.PROCESSING,
			TranStatus.SCHEDULED
	);

	@Nested
	@DisplayName("enum contract")
	class Contract {

		@Test
		void coreStatusesExist() {
			// Sanity check — a rename must break compile on this list.
			assertThat(TranStatus.values()).contains(
					TranStatus.INITIATED,
					TranStatus.PENDING,
					TranStatus.PENDING_VERIFICATION,
					TranStatus.PENDING_BULK_DEBIT,
					TranStatus.AUTH_APPROVED,
					TranStatus.BULK_DEBIT_APPROVED,
					TranStatus.COMPLETED,
					TranStatus.REJECTED,
					TranStatus.CANCELLED,
					TranStatus.ERROR,
					TranStatus.PARTIALLY_APPROVED
			);
		}

		@Test
		void terminalAndIntermediateAreDisjointAndCoverAllValues() {
			assertThat(EnumSet.copyOf(TERMINAL)).doesNotContainAnyElementsOf(ACTIVE_INTERMEDIATE);

			EnumSet<TranStatus> union = EnumSet.copyOf(TERMINAL);
			union.addAll(ACTIVE_INTERMEDIATE);
			assertThat(union)
					.as("add new TranStatus values to either TERMINAL or ACTIVE_INTERMEDIATE in this test")
					.containsExactlyInAnyOrder(TranStatus.values());
		}

		@ParameterizedTest
		@EnumSource(TranStatus.class)
		void valueOfRoundTripsAllStates(TranStatus status) {
			assertThat(TranStatus.valueOf(status.name())).isSameAs(status);
		}
	}
}
