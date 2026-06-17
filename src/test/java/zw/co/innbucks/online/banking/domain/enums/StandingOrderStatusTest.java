package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class StandingOrderStatusTest {

	private static final Set<StandingOrderStatus> TERMINAL = EnumSet.of(
			StandingOrderStatus.COMPLETED,
			StandingOrderStatus.CANCELLED,
			StandingOrderStatus.REJECTED,
			StandingOrderStatus.ERROR
	);

	private static final Set<StandingOrderStatus> INTERMEDIATE = EnumSet.of(
			StandingOrderStatus.INITIATED,
			StandingOrderStatus.PARTIALLY_APPROVED,
			StandingOrderStatus.ACTIVE,
			StandingOrderStatus.RETRYING,
			StandingOrderStatus.PAUSED
	);

	@Nested
	@DisplayName("enum contract")
	class Contract {

		@Test
		void coreStatusesExist() {
			assertThat(StandingOrderStatus.values()).contains(
					StandingOrderStatus.INITIATED,
					StandingOrderStatus.PARTIALLY_APPROVED,
					StandingOrderStatus.ACTIVE,
					StandingOrderStatus.RETRYING,
					StandingOrderStatus.PAUSED,
					StandingOrderStatus.COMPLETED,
					StandingOrderStatus.CANCELLED,
					StandingOrderStatus.REJECTED,
					StandingOrderStatus.ERROR);
		}

		@Test
		void terminalAndIntermediateCoverAllValues() {
			assertThat(TERMINAL).doesNotContainAnyElementsOf(INTERMEDIATE);
			EnumSet<StandingOrderStatus> union = EnumSet.copyOf(TERMINAL);
			union.addAll(INTERMEDIATE);
			assertThat(union)
					.as("add new StandingOrderStatus to either TERMINAL or INTERMEDIATE in this test")
					.containsExactlyInAnyOrder(StandingOrderStatus.values());
		}

		@ParameterizedTest
		@EnumSource(StandingOrderStatus.class)
		void valueOfRoundTripsAllStates(StandingOrderStatus status) {
			assertThat(StandingOrderStatus.valueOf(status.name())).isSameAs(status);
		}
	}
}
