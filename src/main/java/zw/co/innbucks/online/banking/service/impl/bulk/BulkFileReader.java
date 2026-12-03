package zw.co.innbucks.online.banking.service.impl.bulk;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.core.exception.ValidationException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads an uploaded onboarding file — CSV or .xlsx — into rows keyed by column, or refuses it with a
 * sentence an officer can act on. Everything about the FILE is decided here (type, size, header,
 * row count); everything about a ROW is the onboarding service's business.
 *
 * <p>Fails closed on the header: a column the file does not know is refused rather than ignored,
 * because a shifted or misspelt header is how a mobile number ends up in the email column.
 */
@Slf4j
@Component
public class BulkFileReader {

	/** Rows under the header, per file. Each row may mean several bank look-ups when it is checked. */
	public static final int  MAX_ROWS  = 200;
	public static final long MAX_BYTES = 1024 * 1024;

	/**
	 * One column the file may carry. {@code header} is what the template prints; any of the
	 * {@code aliases} is accepted too. Both are compared with case, spaces and punctuation ignored, so
	 * "First name", "first_name" and "FirstName" are one column.
	 */
	public record Column(String key, String header, boolean required, Set<String> aliases) {

		boolean matches(String rawHeader) {
			var wanted = normalise(rawHeader);
			return normalise(header).equals(wanted) || normalise(key).equals(wanted)
					|| aliases.stream().anyMatch(alias -> normalise(alias).equals(wanted));
		}
	}

	/** A data row: its number as a spreadsheet shows it (the header is row 1), and its values by column key. */
	public record Row(int number, Map<String, String> values) {

		public String get(String key) {
			return values.getOrDefault(key, "");
		}
	}

	public record Sheet(String fileName, List<Row> rows) {
	}

	@SneakyThrows
	public Sheet read(MultipartFile file, List<Column> columns) {
		if (file == null || file.isEmpty()) {
			throw new ValidationException("The file is empty");
		}
		if (file.getSize() > MAX_BYTES) {
			throw new ValidationException("The file is larger than 1 MB. Split it into smaller files");
		}
		var fileName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
		var lower = fileName.toLowerCase(Locale.ROOT);
		List<RawRow> table;
		if (lower.endsWith(".csv")) {
			table = readCsv(file.getBytes());
		} else if (lower.endsWith(".xlsx")) {
			table = readXlsx(file.getBytes());
		} else if (lower.endsWith(".xls")) {
			throw new ValidationException("Old Excel files (.xls) are not accepted. Save it as .xlsx or CSV");
		} else {
			throw new ValidationException("Upload a .csv or .xlsx file");
		}
		return new Sheet(fileName, toRows(table, columns));
	}

	private record RawRow(int number, List<String> cells) {

		boolean blank() {
			return cells.stream().allMatch(String::isBlank);
		}
	}

	@SneakyThrows
	private List<RawRow> readCsv(byte[] bytes) {
		var text = new String(bytes, StandardCharsets.UTF_8);
		if (text.startsWith("﻿")) {
			// Excel's "CSV UTF-8" starts with a byte-order mark; left in, it becomes part of the first header.
			text = text.substring(1);
		}
		var firstLine = text.lines().findFirst().orElse("");
		// Excel writes ';' instead of ',' where the decimal separator is a comma. Whichever the header
		// uses more of is the delimiter, so either kind of CSV reads the same.
		char delimiter = count(firstLine, ';') > count(firstLine, ',') ? ';' : ',';
		// Empty lines are kept (and skipped below as blank rows) so a row's number is its line, as Excel
		// numbers it when the CSV is opened — the number an officer looks for when told what to fix.
		var format = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setIgnoreSurroundingSpaces(true)
				.setIgnoreEmptyLines(false).build();
		var rows = new ArrayList<RawRow>();
		try (CSVParser parser = CSVParser.parse(text, format)) {
			int number = 0;
			for (CSVRecord record : parser) {
				number++;
				var cells = new ArrayList<String>();
				record.forEach(value -> cells.add(clean(value)));
				rows.add(new RawRow(number, cells));
			}
		} catch (IOException | IllegalStateException | java.io.UncheckedIOException e) {
			log.info("Unreadable CSV upload: {}", e.getMessage());
			throw new ValidationException("The CSV file could not be read. Check that it is a plain comma-separated file");
		}
		return rows;
	}

	@SneakyThrows
	private List<RawRow> readXlsx(byte[] bytes) {
		var rows = new ArrayList<RawRow>();
		try (var workbook = new ReadableWorkbook(new ByteArrayInputStream(bytes));
		     var stream = workbook.getFirstSheet().openStream()) {
			stream.forEach(row -> {
				var cells = new ArrayList<String>();
				for (int i = 0; i < row.getCellCount(); i++) {
					cells.add(text(row.getCell(i)));
				}
				rows.add(new RawRow(row.getRowNum(), cells));
			});
		} catch (Exception e) {
			log.info("Unreadable .xlsx upload: {}", e.getMessage());
			throw new ValidationException("The Excel file could not be read. Check that it is a .xlsx workbook");
		}
		return rows;
	}

	/**
	 * A cell as the officer sees it. A number is written out in full, without an exponent or a
	 * trailing ".0" — account and mobile numbers typed as numbers come out the way they were typed.
	 */
	private static String text(Cell cell) {
		if (cell == null || cell.getType() == null || cell.getType() == CellType.EMPTY) {
			return "";
		}
		if (cell.getType() == CellType.NUMBER) {
			try {
				return new BigDecimal(cell.getRawValue().trim()).stripTrailingZeros().toPlainString();
			} catch (Exception e) {
				return clean(cell.getRawValue());
			}
		}
		return clean(cell.getText());
	}

	@SneakyThrows
	private static List<Row> toRows(List<RawRow> table, List<Column> columns) {
		var headerIndex = 0;
		while (headerIndex < table.size() && table.get(headerIndex).blank()) {
			headerIndex++;
		}
		if (headerIndex == table.size()) {
			throw new ValidationException("The file is empty");
		}
		var header = table.get(headerIndex);
		var keyAt = mapHeader(header, columns);

		var rows = new ArrayList<Row>();
		for (var raw : table.subList(headerIndex + 1, table.size())) {
			if (raw.blank()) {
				continue;
			}
			var values = new LinkedHashMap<String, String>();
			keyAt.forEach((index, key) -> values.put(key, index < raw.cells().size() ? raw.cells().get(index) : ""));
			if (values.values().stream().allMatch(String::isBlank)) {
				continue;
			}
			rows.add(new Row(raw.number(), values));
		}
		if (rows.isEmpty()) {
			throw new ValidationException("The file has no rows under the header");
		}
		if (rows.size() > MAX_ROWS) {
			throw new ValidationException(String.format(
					"The file has %d rows. One file may hold at most %d: split it", rows.size(), MAX_ROWS));
		}
		return rows;
	}

	/** Header position → column key. Refuses unknown, repeated and missing columns, all at once. */
	@SneakyThrows
	private static Map<Integer, String> mapHeader(RawRow header, List<Column> columns) {
		var keyAt = new LinkedHashMap<Integer, String>();
		var seen = new HashMap<String, Integer>();
		var problems = new ArrayList<String>();
		for (int i = 0; i < header.cells().size(); i++) {
			var name = header.cells().get(i);
			if (name.isBlank()) {
				continue;
			}
			var column = columns.stream().filter(candidate -> candidate.matches(name)).findFirst();
			if (column.isEmpty()) {
				problems.add(String.format("Unknown column \"%s\"", name));
				continue;
			}
			if (seen.containsKey(column.get().key())) {
				problems.add(String.format("The column \"%s\" appears twice", column.get().header()));
				continue;
			}
			seen.put(column.get().key(), i);
			keyAt.put(i, column.get().key());
		}
		var missing = columns.stream()
				.filter(column -> column.required() && !seen.containsKey(column.key()))
				.map(column -> String.format("\"%s\"", column.header()))
				.collect(Collectors.joining(", "));
		if (!missing.isEmpty()) {
			problems.add("Missing column" + (missing.contains(",") ? "s " : " ") + missing);
		}
		if (!problems.isEmpty()) {
			throw new ValidationException(String.join(". ", problems)
					+ ". Use the template's header row as it is");
		}
		return keyAt;
	}

	static String normalise(String value) {
		return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
	}

	private static String clean(String value) {
		return value == null ? "" : value.replace(' ', ' ').strip();
	}

	private static long count(String text, char wanted) {
		return text.chars().filter(c -> c == wanted).count();
	}
}
