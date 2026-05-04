package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class MsisdnUtilTest {

	@Nested
	@DisplayName("normalize()")
	class Normalize {

		@Test
		void localFormatConvertsToInternational() {
			assertThat(MsisdnUtil.normalize("0771234567")).isEqualTo("263771234567");
			assertThat(MsisdnUtil.normalize("0781234567")).isEqualTo("263781234567");
			assertThat(MsisdnUtil.normalize("0711234567")).isEqualTo("263711234567");
		}

		@Test
		void alreadyInternationalIsReturnedUnchanged() {
			assertThat(MsisdnUtil.normalize("263771234567")).isEqualTo("263771234567");
		}

		@Test
		void trimsWhitespace() {
			assertThat(MsisdnUtil.normalize("  0771234567  ")).isEqualTo("263771234567");
		}

		@Test
		void nullReturnsNull() {
			assertThat(MsisdnUtil.normalize(null)).isNull();
		}
	}

	@Nested
	@DisplayName("resolveProvider()")
	class ResolveProvider {

		@ParameterizedTest
		@ValueSource(strings = {"263771234567", "263781234567"})
		void econetPrefixesResolveToEconet(String msisdn) {
			assertThat(MsisdnUtil.resolveProvider(msisdn)).isEqualTo("Econet");
		}

		@Test
		void netonePrefixResolvesToNetOne() {
			assertThat(MsisdnUtil.resolveProvider("263711234567")).isEqualTo("NetOne");
		}

		@ParameterizedTest
		@ValueSource(strings = {"263731234567", "1234567890", "2637"})
		void unrecognizedPrefixReturnsNull(String msisdn) {
			assertThat(MsisdnUtil.resolveProvider(msisdn)).isNull();
		}

		@Test
		void nullReturnsNull() {
			assertThat(MsisdnUtil.resolveProvider(null)).isNull();
		}
	}

	@Nested
	@DisplayName("isValid()")
	class IsValid {

		@ParameterizedTest
		@ValueSource(strings = {"263771234567", "263781234567", "263711234567"})
		void twelveDigitRecognizedProviderIsValid(String msisdn) {
			assertThat(MsisdnUtil.isValid(msisdn)).isTrue();
		}

		@ParameterizedTest
		@CsvSource({
				"26377,too short",
				"2637712345678,too long",
				"26377abc4567,non-numeric",
				"263731234567,unrecognized provider"
		})
		void rejectsInvalidNumbers(String msisdn, String reason) {
			assertThat(MsisdnUtil.isValid(msisdn))
					.as("should reject %s (%s)", msisdn, reason)
					.isFalse();
		}

		@Test
		void nullIsInvalid() {
			assertThat(MsisdnUtil.isValid(null)).isFalse();
		}
	}
}
