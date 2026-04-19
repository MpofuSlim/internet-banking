package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class BeneficiaryStatusTest {

	private static final Set<BeneficiaryStatus> TERMINAL = EnumSet.of(
			BeneficiaryStatus.REJECTED,
			BeneficiaryStatus.CANCELLED
	);

	private static final Set<BeneficiaryStatus> ACTIVE_INTERMEDIATE = EnumSet.of(
			BeneficiaryStatus.INITIATED,
			BeneficiaryStatus.PARTIALLY_APPROVED,
			BeneficiaryStatus.ACTIVE
	);

	@Nested
	@DisplayName("enum contract")
	class Contract {

		@Test
		void coreStatusesExist() {
			assertThat(BeneficiaryStatus.values()).contains(
					BeneficiaryStatus.INITIATED,
					BeneficiaryStatus.PARTIALLY_APPROVED,
					BeneficiaryStatus.ACTIVE,
					BeneficiaryStatus.REJECTED,
					BeneficiaryStatus.CANCELLED);
		}

		@Test
		void terminalAndIntermediateCoverAllValues() {
			assertThat(TERMINAL).doesNotContainAnyElementsOf(ACTIVE_INTERMEDIATE);
			EnumSet<BeneficiaryStatus> union = EnumSet.copyOf(TERMINAL);
			union.addAll(ACTIVE_INTERMEDIATE);
			assertThat(union)
					.as("add new BeneficiaryStatus to either TERMINAL or ACTIVE_INTERMEDIATE in this test")
					.containsExactlyInAnyOrder(BeneficiaryStatus.values());
		}

		@ParameterizedTest
		@EnumSource(BeneficiaryStatus.class)
		void valueOfRoundTripsAllStates(BeneficiaryStatus status) {
			assertThat(BeneficiaryStatus.valueOf(status.name())).isSameAs(status);
		}
	}
}
