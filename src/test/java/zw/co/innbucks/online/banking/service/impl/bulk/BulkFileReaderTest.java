package zw.co.innbucks.online.banking.service.impl.bulk;

import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.service.impl.bulk.BulkFileReader.Column;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The file half of bulk onboarding: what is read, and what is refused before any row is looked at.
 * A header the reader quietly misread is how a mobile number lands in the email column, so every
 * header problem must refuse the file, not be guessed around.
 */
class BulkFileReaderTest {

	private static final List<Column> COLUMNS = List.of(
			new Column("firstName", "First name", true, Set.of()),
			new Column("lastName", "Surname", true, Set.of("lastname")),
			new Column("note", "Note", false, Set.of()),
			new Column("accountNumbers", "Account numbers", true, Set.of("accounts")));

	private final BulkFileReader reader = new BulkFileReader();

	private static MockMultipartFile csv(String name, String content) {
		return new MockMultipartFile("file", name, "text/csv", content.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	@DisplayName("a CSV with the template's header reads into rows numbered as a spreadsheet shows them")
	void readsCsv() {
		var sheet = reader.read(csv("clients.csv",
				"First name,Surname,Account numbers\nJane,Moyo,1000000001;1000000002\nTom,Ncube,1000000003\n"), COLUMNS);

		assertThat(sheet.fileName()).isEqualTo("clients.csv");
		assertThat(sheet.rows()).hasSize(2);
		assertThat(sheet.rows().get(0).number()).isEqualTo(2);
		assertThat(sheet.rows().get(0).get("firstName")).isEqualTo("Jane");
		assertThat(sheet.rows().get(0).get("accountNumbers")).isEqualTo("1000000001;1000000002");
		assertThat(sheet.rows().get(1).number()).isEqualTo(3);
		assertThat(sheet.rows().get(1).get("note")).isEmpty();
	}

	@Test
	@DisplayName("Excel's byte-order mark, any case or punctuation, and an alias all name the same column")
	void toleratesHowExcelAndPeopleWriteHeaders() {
		var sheet = reader.read(csv("clients.csv",
				"﻿FIRST_NAME, last name ,Accounts\n Jane , Moyo ,1000000001\n"), COLUMNS);

		assertThat(sheet.rows().get(0).get("firstName")).isEqualTo("Jane");
		assertThat(sheet.rows().get(0).get("lastName")).isEqualTo("Moyo");
		assertThat(sheet.rows().get(0).get("accountNumbers")).isEqualTo("1000000001");
	}

	@Test
	@DisplayName("a semicolon CSV (Excel with a comma decimal separator) reads the same")
	void readsSemicolonCsv() {
		var sheet = reader.read(csv("clients.csv", "First name;Surname;Account numbers\nJane;Moyo;1000000001\n"), COLUMNS);

		assertThat(sheet.rows()).singleElement().satisfies(row -> assertThat(row.get("lastName")).isEqualTo("Moyo"));
	}

	@Test
	@DisplayName("blank rows are skipped, and the rows after them keep their own numbers")
	void skipsBlankRows() {
		var sheet = reader.read(csv("clients.csv",
				"\nFirst name,Surname,Account numbers\n,,\nJane,Moyo,1\n\nTom,Ncube,2\n"), COLUMNS);

		assertThat(sheet.rows()).extracting(BulkFileReader.Row::number).containsExactly(4, 6);
	}

	@Test
	@DisplayName("an unknown, repeated or missing column refuses the whole file, naming every problem")
	void refusesABadHeader() {
		assertThatThrownBy(() -> reader.read(csv("c.csv", "First name,Surname,Branch,Surname\nA,B,C,D\n"), COLUMNS))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("Unknown column \"Branch\"")
				.hasMessageContaining("\"Surname\" appears twice")
				.hasMessageContaining("Missing column \"Account numbers\"");
	}

	@Test
	@DisplayName("old .xls, other file types, empty and oversized files are refused with what to do instead")
	void refusesWrongFiles() {
		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.xls", null, new byte[]{1}), COLUMNS))
				.hasMessageContaining("Save it as .xlsx or CSV");
		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.pdf", null, new byte[]{1}), COLUMNS))
				.hasMessageContaining("Upload a .csv or .xlsx file");
		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.csv", null, new byte[0]), COLUMNS))
				.hasMessageContaining("empty");
		assertThatThrownBy(() -> reader.read(null, COLUMNS)).hasMessageContaining("empty");
		var big = new byte[(int) BulkFileReader.MAX_BYTES + 1];
		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.csv", null, big), COLUMNS))
				.hasMessageContaining("larger than 1 MB");
	}

	@Test
	@DisplayName("a header with no rows under it, or more rows than the limit, is refused")
	void refusesNoRowsAndTooManyRows() {
		assertThatThrownBy(() -> reader.read(csv("c.csv", "First name,Surname,Account numbers\n"), COLUMNS))
				.hasMessageContaining("no rows under the header");
		var many = new StringBuilder("First name,Surname,Account numbers\n");
		for (int i = 0; i <= BulkFileReader.MAX_ROWS; i++) {
			many.append("A,B,").append(i).append('\n');
		}
		assertThatThrownBy(() -> reader.read(csv("c.csv", many.toString()), COLUMNS))
				.hasMessageContaining("201 rows")
				.hasMessageContaining("at most 200");
	}

	@Test
	@DisplayName(".xlsx: the first sheet is read, and numbers come out as typed — no exponent, no '.0'")
	void readsXlsx() throws Exception {
		var out = new ByteArrayOutputStream();
		var workbook = new Workbook(out, "test", "1.0");
		var sheet = workbook.newWorksheet("Clients");
		sheet.value(0, 0, "First name");
		sheet.value(0, 1, "Surname");
		sheet.value(0, 2, "Account numbers");
		sheet.value(1, 0, "Jane");
		sheet.value(1, 1, "Moyo");
		sheet.value(1, 2, 263771234567L);
		sheet.value(3, 0, "Tom");
		sheet.value(3, 1, "Ncube");
		sheet.value(3, 2, "0123456");
		workbook.newWorksheet("Notes").value(0, 0, "ignored");
		workbook.finish();

		var read = reader.read(new MockMultipartFile("file", "Clients.XLSX", null, out.toByteArray()), COLUMNS);

		assertThat(read.rows()).hasSize(2);
		assertThat(read.rows().get(0).number()).isEqualTo(2);
		assertThat(read.rows().get(0).get("accountNumbers")).isEqualTo("263771234567");
		assertThat(read.rows().get(1).number()).isEqualTo(4);
		assertThat(read.rows().get(1).get("accountNumbers")).isEqualTo("0123456");
	}

	@Test
	@DisplayName("a file named .xlsx that is not a workbook is refused, not crashed on")
	void refusesCorruptXlsx() {
		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.xlsx", null,
				"not a workbook".getBytes(StandardCharsets.UTF_8)), COLUMNS))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("could not be read");
	}

	@Test
	@DisplayName("an .xlsx that inflates far beyond a client list (a zip bomb) is refused before it is parsed")
	void refusesAZipBomb() throws Exception {
		var out = new ByteArrayOutputStream();
		try (var zip = new java.util.zip.ZipOutputStream(out)) {
			zip.putNextEntry(new java.util.zip.ZipEntry("xl/sharedStrings.xml"));
			var zeros = new byte[1024 * 1024];
			for (int i = 0; i < 21; i++) {
				zip.write(zeros);
			}
			zip.closeEntry();
		}
		assertThat(out.size()).isLessThan((int) BulkFileReader.MAX_BYTES);

		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.xlsx", null, out.toByteArray()), COLUMNS))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("far larger inside than a client list");
	}

	@Test
	@DisplayName("an .xlsx with a cell far to the right (which would make the reader allocate wildly) is refused")
	void refusesFarOffColumns() throws Exception {
		var out = new ByteArrayOutputStream();
		var workbook = new Workbook(out, "test", "1.0");
		var sheet = workbook.newWorksheet("Clients");
		sheet.value(0, 0, "First name");
		sheet.value(1, 0, "Jane");
		sheet.value(1, 60, "x");
		workbook.finish();

		assertThatThrownBy(() -> reader.read(new MockMultipartFile("file", "c.xlsx", null, out.toByteArray()), COLUMNS))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("data in column BI");
	}

	@Test
	@DisplayName("the delimiter comes from the first line with something on it")
	void delimiterFromTheFirstNonBlankLine() {
		var sheet = reader.read(csv("c.csv", "\n\nFirst name;Surname;Account numbers\nJane;Moyo;1\n"), COLUMNS);

		assertThat(sheet.rows()).singleElement().satisfies(row -> assertThat(row.number()).isEqualTo(4));
	}
}
