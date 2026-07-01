package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link FileUtils#sanitizeCsvValue} is the single guard standing between client free-text and the
 * spreadsheets the back office opens. These pin BOTH halves of its contract: dangerous text cells are
 * neutralised, and legitimate data (numbers, ordinary text) is left byte-for-byte intact.
 */
@DisplayName("FileUtils.sanitizeCsvValue()")
class FileUtilsTest {

	@ParameterizedTest
	@ValueSource(strings = {
			"=cmd|' /C calc'!A0",
			"+1+1",
			"-2+3+cmd",
			"@SUM(A1:A9)",
			"\tleading-tab",
			"\rleading-cr"
	})
	@DisplayName("prefixes a single quote to text cells that would be read as a formula")
	void guardsFormulaTriggers(String payload) {
		assertThat(sanitize(payload)).isEqualTo("'" + payload);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"-100.00",        // a negative amount must stay numeric, not become '-100.00
			"-1,234.56",      // comma-grouped negative amount
			"+263772000000",  // signed numeric (e.g. a normalised msisdn) is data, not a formula
			"1500.00"
	})
	@DisplayName("leaves numeric literals untouched even when they start with a sign")
	void leavesNumbersIntact(String numeric) {
		assertThat(sanitize(numeric)).isEqualTo(numeric);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"Magya withdrawal",
			"Jane Doe",
			"2637000001",
			"ref 0012"
	})
	@DisplayName("leaves ordinary free text untouched")
	void leavesPlainTextIntact(String text) {
		assertThat(sanitize(text)).isEqualTo(text);
	}

	@Test
	@DisplayName("passes non-string and empty values through unchanged")
	void passesNonStringAndEmptyThrough() {
		BigDecimal amount = new BigDecimal("-50.00");
		assertThat(FileUtils.sanitizeCsvValue(amount)).isSameAs(amount);   // never stringified/quoted
		assertThat(FileUtils.sanitizeCsvValue(42)).isEqualTo(42);
		assertThat(FileUtils.sanitizeCsvValue("")).isEqualTo("");
		assertThat(FileUtils.sanitizeCsvValue(null)).isNull();
	}

	private static Object sanitize(String value) {
		return FileUtils.sanitizeCsvValue(value);
	}
}
