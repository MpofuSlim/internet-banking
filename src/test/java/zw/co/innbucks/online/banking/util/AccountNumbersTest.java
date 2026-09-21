package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AccountNumbersTest {

	@Nested
	@DisplayName("normalize()")
	class Normalize {

		@Test
		void removesVisibleAndInvisibleSpacingEverywhere() {
			// Leading/trailing space, interior space, tab, NBSP and a zero-width space.
			assertThat(AccountNumbers.normalize(" 4827 5238​0076\t2 ")).isEqualTo("4827523800762");
		}

		// The repairs that are unambiguous: the digits are all there, only a spreadsheet's decoration
		// is wrong. These are the shapes that reached the rails from client files in Aug–Sep 2026.
		@ParameterizedTest
		@CsvSource(quoteCharacter = '"', value = {  // the default quote is ' — which is a value here
				"11992257670.00, 11992257670",
				"9140008952328.0, 9140008952328",
				"'8740103636800, 8740103636800",
				"`0785057597, 0785057597",
				"' 11992257670.00 , 11992257670",
		})
		void repairsTrailingZeroDecimalsAndTextMarkers(String raw, String expected) {
			assertThat(AccountNumbers.normalize(raw)).isEqualTo(expected);
		}

		@Test
		void doesNotInventDigitsForRealDecimalsOrScientificNotation() {
			// "287.5" and "9.14E+12" are left for defect() to refuse — there is nothing to repair them to.
			assertThat(AccountNumbers.normalize("287.5")).isEqualTo("287.5");
			assertThat(AccountNumbers.normalize("9.14E+12")).isEqualTo("9.14E+12");
			assertThat(AccountNumbers.normalize("3.00E+12")).isEqualTo("3.00E+12");
		}

		@Test
		void leavesNullAndBlankAlone() {
			assertThat(AccountNumbers.normalize(null)).isNull();
			assertThat(AccountNumbers.normalize("")).isEmpty();
		}
	}

	@Nested
	@DisplayName("defect()")
	class Defect {

		// Digits already lost (scientific notation) or a value that is plainly not an account (an
		// amount) — refused, naming the cause.
		@ParameterizedTest
		@ValueSource(strings = {"287.5", "9.14E+12", "3.E+12", "4.118E+14", "2.63773E+11", "3.0053e+12"})
		void spreadsheetNumbersAreNamedAsSuch(String account) {
			assertThat(AccountNumbers.defect(account))
					.hasValueSatisfying(reason -> assertThat(reason)
							.startsWith("'" + account + "' is a spreadsheet number, not an account number")
							.contains("Format the account column as Text"));
		}

		@ParameterizedTest
		@ValueSource(strings = {":9140008003814", "?786170748", "ACCOUNT_REQUIRED", "1,234", "12/34", "Rollett Bradley"})
		void otherStrayCharactersAreRefused(String account) {
			assertThat(AccountNumbers.defect(account))
					.hasValueSatisfying(reason -> assertThat(reason)
							.contains("characters that cannot be part of an account number"));
		}

		@ParameterizedTest
		@ValueSource(strings = {"11992257670", "0432617931220", "+263771234567", "263771234567", "0771234567",
				"4302-01189390-400", "GB29NWBK60161331926819", "2000000002"})
		void everyLiveAccountShapePasses(String account) {
			assertThat(AccountNumbers.defect(account)).isEmpty();
		}

		@Test
		void blankIsNotJudgedHere() {
			// Whether the field is required belongs to the caller.
			assertThat(AccountNumbers.defect(null)).isEmpty();
			assertThat(AccountNumbers.defect("  ")).isEmpty();
		}

		@Test
		void longValuesArePreviewedNotEchoed() {
			var reason = AccountNumbers.defect("x".repeat(60) + ".").orElseThrow();
			assertThat(reason).contains("x".repeat(40) + "...'").doesNotContain("x".repeat(41));
		}
	}
}
