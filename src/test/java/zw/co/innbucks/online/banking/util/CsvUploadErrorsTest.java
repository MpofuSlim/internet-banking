package zw.co.innbucks.online.banking.util;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLive;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class CsvUploadErrorsTest {

	@Test
	void describesBadCellWithRowValueAndColumn() {
		var parseError = parseFailure(TransferCsvLive.class,
				"beneficiaryAccount,narration,amount\n9140001,payment,NOKUTHULA NSIMBI\n");

		assertThat(CsvUploadErrors.describe(parseError)).hasValue(
				"Row 2: 'NOKUTHULA NSIMBI' is not a valid amount. " +
						"Check the column order against the template and try again.");
	}

	@Test
	void rowNumberMatchesTheSpreadsheetRow() {
		// header + one good row + the bad one — Jackson counts the header as line 1, so the
		// reported row is exactly the row the uploader sees in Excel
		var parseError = parseFailure(TransferCsvLive.class,
				"beneficiaryAccount,narration,amount\n9140001,payment,100.00\n9140002,payment,oops\n");

		assertThat(CsvUploadErrors.describe(parseError)).hasValueSatisfying(
				message -> assertThat(message).startsWith("Row 3:"));
	}

	@Test
	void humanizesCamelCasePropertyNames() {
		var parseError = parseFailure(CamelCaseRow.class, "unitPrice\nnot-a-number\n");

		assertThat(CsvUploadErrors.describe(parseError)).hasValueSatisfying(
				message -> assertThat(message).contains("is not a valid unit price"));
	}

	@Test
	void truncatesLongValues() {
		var longValue = "X".repeat(60);
		var parseError = parseFailure(TransferCsvLive.class,
				"beneficiaryAccount,narration,amount\n9140001,payment," + longValue + "\n");

		assertThat(CsvUploadErrors.describe(parseError)).hasValueSatisfying(message -> {
			assertThat(message).contains("X".repeat(40) + "...");
			assertThat(message).doesNotContain(longValue);
		});
	}

	@Test
	void nonJacksonIoExceptionYieldsEmpty() {
		assertThat(CsvUploadErrors.describe(new IOException("stream closed"))).isEmpty();
	}

	private IOException parseFailure(Class<?> rowType, String csv) {
		try {
			Util.readCsv(rowType, new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), true);
			throw new AssertionError("expected the CSV to fail parsing");
		} catch (IOException e) {
			return e;
		}
	}

	@Getter
	@Setter
	@JsonPropertyOrder({"unitPrice"})
	public static class CamelCaseRow {
		private BigDecimal unitPrice;
	}
}
