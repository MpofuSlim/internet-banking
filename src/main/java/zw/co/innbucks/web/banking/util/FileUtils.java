package zw.co.innbucks.web.banking.util;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Chunk;
import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Image;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.draw.DottedLineSeparator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.WordUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.profile.FullStatementDatumDto;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

@Slf4j
public class FileUtils {

	private static final Font TABLE_HEADER     = new Font(Font.FontFamily.TIMES_ROMAN, 10.5f, Font.BOLD,
			BaseColor.WHITE);
	private static final Font TABLE_DATA       = new Font(Font.FontFamily.TIMES_ROMAN, 9, Font.NORMAL,
			new BaseColor(19, 41, 75));
	private static final Font SMALL_BOLD_TEXT  = new Font(Font.FontFamily.TIMES_ROMAN, 9, Font.BOLD,
			new BaseColor(19, 41, 75));
	private static final Font HEADER_BOLD_TEXT = new Font(Font.FontFamily.TIMES_ROMAN, 15, Font.BOLD, new BaseColor(19
			, 41, 75));

	public static void addLogo(Document document, byte[] imageBytes, Float[] logoImageScale) {

		try {
			Image img = Image.getInstance(imageBytes, true);
			img.scalePercent(logoImageScale[0], logoImageScale[1]);
			img.setAlignment(Element.ALIGN_RIGHT);
			document.add(img);
		} catch (DocumentException | IOException e) {
			log.error("Error adding logo to pdf report", e);
		}
	}

	public static void addDocTitle(Document document, AccountDetailsDto accountDetails,
	                               LocalDateTime startDate, LocalDateTime endDate) throws DocumentException {

		DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd MMMM yyyy HH:mm:ss");
		Paragraph paragraph = new Paragraph();
		paragraph.add(new Phrase(String.format("Customer: %s %s",
				WordUtils.capitalizeFully(accountDetails.getFirstName()),
				WordUtils.capitalizeFully(accountDetails.getLastName())), SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Mobile Number: %s", accountDetails.getMobileNumber()),
				SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Account Number: %s", accountDetails.getAccountNumber()),
				SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Statement Start Date: %s", startDate.format(formatter)),
				SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Statement End Date: %s", endDate.format(formatter)),
				SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("Full Statement", HEADER_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Export Date: %s", LocalDateTime.now().format(formatter)),
				SMALL_BOLD_TEXT));
		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);

	}

	private static void addLineBreak(Paragraph paragraph, int number) {

		for (int i = 0; i < number; i++) {
			paragraph.add(new Paragraph(" "));
		}
	}

	public static void createTable(Document document, List<String> columnNames,
	                               List<FullStatementDatumDto> statementData) throws DocumentException {

		Paragraph paragraph = new Paragraph();
		addLineBreak(paragraph, 1);
		document.add(paragraph);
		PdfPTable table = new PdfPTable(columnNames.size());

		for (String columnName : columnNames) {
			PdfPCell cell = new PdfPCell(new Phrase(columnName, TABLE_HEADER));
			cell.setHorizontalAlignment(Element.ALIGN_CENTER);
			cell.setBackgroundColor(new BaseColor(19, 41, 75));
			table.addCell(cell);
		}

		table.setHeaderRows(1);
		statementData.forEach(datum -> {
			table.setWidthPercentage(100);
			table.getDefaultCell().setHorizontalAlignment(Element.ALIGN_CENTER);
			table.getDefaultCell().setVerticalAlignment(Element.ALIGN_MIDDLE);
			DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
			table.addCell(getCellData(formatter.format(datum.getTransactionDate())));
			table.addCell(getCellData(StringUtils.hasText(datum.getNarration()) ?
					datum.getNarration() : "- - -"));
			table.addCell(getCellData(StringUtils.hasText(datum.getReference()) ? datum.getReference() : "- - -"));
			table.addCell(getCellData(!Objects.isNull(datum.getDebitAmount())
					? "$" + datum.getDebitAmount() : "- - -"));
			table.addCell(getCellData(!Objects.isNull(datum.getCreditAmount())
					? "$" + datum.getCreditAmount() : "- - -"));
			table.addCell(getCellData(!Objects.isNull(datum.getBalance()) ? "$" + datum.getBalance() : "- - -"));
		});

		document.add(table);
	}

	private static PdfPCell getCellData(String cellText) {

		var pdfCell = new PdfPCell(new Paragraph(cellText, TABLE_DATA));
		pdfCell.setHorizontalAlignment(Element.ALIGN_CENTER);

		return pdfCell;
	}

	public static void addFooter(Document document, String reportFileName) throws DocumentException {

		Paragraph paragraph = new Paragraph();
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("Please review this statement promptly. If no errors are reported within 30 days of " +
				"receipt, it will be deemed correct.", SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("End of %s", reportFileName), SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.add(Chunk.NEWLINE);
		paragraph.setAlignment(Element.ALIGN_CENTER);
		document.add(paragraph);
	}

	public static byte[] getFile(String path) throws IOException {

		var resource = new ClassPathResource(path);
		byte[] imageBytes = new byte[0];

		if (resource.exists()) {
			try (InputStream inputStream = resource.getInputStream()) {
				imageBytes = StreamUtils.copyToByteArray(inputStream);
			}
		}

		return imageBytes;
	}
}
