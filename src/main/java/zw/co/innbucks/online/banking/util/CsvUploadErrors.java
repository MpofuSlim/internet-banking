package zw.co.innbucks.online.banking.util;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import org.springframework.util.CollectionUtils;

import java.io.IOException;
import java.util.Optional;

/**
 * Turns a Jackson CSV parse failure into a row-identifying message the uploader can act on.
 * A shifted or mistyped column used to surface only the generic "file format not recognized"
 * response, so uploaders retried the same broken file blind. The message is shown via
 * {@code displayToaster}, which renders with {@code textContent} — cell values echoed back
 * cannot inject markup.
 */
public final class CsvUploadErrors {

	private static final int MAX_VALUE_PREVIEW = 40;

	private CsvUploadErrors() {
	}

	/**
	 * A row/column-specific description of the parse failure, or empty when the exception carries
	 * no usable location — the caller then falls back to its generic message.
	 */
	public static Optional<String> describe(IOException e) {

		if (!(e instanceof InvalidFormatException invalidFormat)) {
			return Optional.empty();
		}

		var field = fieldName(invalidFormat);
		var location = invalidFormat.getLocation();

		if (field == null || location == null || location.getLineNr() < 1) {
			return Optional.empty();
		}

		// Jackson counts the header as line 1, so its line number matches the row number the
		// uploader sees in their spreadsheet.
		return Optional.of(String.format(
				"Row %d: '%s' is not a valid %s. Check the column order against the template and try again.",
				location.getLineNr(), preview(invalidFormat.getValue()), humanize(field)));
	}

	private static String fieldName(InvalidFormatException e) {
		if (CollectionUtils.isEmpty(e.getPath())) {
			return null;
		}
		return e.getPath().get(e.getPath().size() - 1).getFieldName();
	}

	private static String preview(Object value) {
		var text = String.valueOf(value);
		return text.length() <= MAX_VALUE_PREVIEW ? text : text.substring(0, MAX_VALUE_PREVIEW) + "...";
	}

	/** camelCase property name to the template's label, e.g. beneficiaryAccount -> "beneficiary account". */
	private static String humanize(String field) {
		return field.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase();
	}
}
