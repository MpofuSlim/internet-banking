package zw.co.innbucks.online.banking.util;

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
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.profile.FullStatementDatumDto;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.ServiceRequest;
import zw.co.innbucks.online.banking.domain.model.ServiceRequestBatch;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.io.IOException;
import java.math.BigDecimal;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static zw.co.innbucks.core.util.Util.isMsisdn;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT;
import static zw.co.innbucks.online.banking.util.ServiceUtils.calculatePercentage;
import static zw.co.innbucks.online.banking.util.WebUtil.getDisplayText;

@Slf4j
public class FileUtils {

	private static final Font TABLE_HEADER           = new Font(Font.FontFamily.TIMES_ROMAN, 10.5f, Font.BOLD,
			BaseColor.WHITE);
	private static final Font TABLE_DATA             = new Font(Font.FontFamily.TIMES_ROMAN, 9, Font.NORMAL,
			new BaseColor(19, 41, 75));
	private static final Font SMALL_BOLD_TEXT        = new Font(Font.FontFamily.TIMES_ROMAN, 9, Font.BOLD,
			new BaseColor(19, 41, 75));
	private static final Font NORMAL_BOLD_TEXT       = new Font(Font.FontFamily.TIMES_ROMAN, 10.5f, Font.BOLD,
			new BaseColor(19, 41, 75));
	private static final Font NORMAL_TEXT            = new Font(Font.FontFamily.TIMES_ROMAN, 10, Font.NORMAL,
			new BaseColor(19, 41, 75));
	private static final Font HEADER_BOLD_TEXT       = new Font(Font.FontFamily.TIMES_ROMAN, 15, Font.BOLD,
			new BaseColor(19, 41, 75));
	private static final Font SMALL_HEADER_BOLD_TEXT = new Font(Font.FontFamily.TIMES_ROMAN, 12, Font.BOLD,
			new BaseColor(19, 41, 75));

	/**
	 * Neutralises CSV/spreadsheet formula injection (OWASP) for a single cell value. A text cell whose
	 * first character is {@code =}, {@code +}, {@code -}, {@code @}, TAB or CR is interpreted as a
	 * formula by Excel / Google Sheets / LibreOffice when the file is opened — so a client could smuggle
	 * {@code =HYPERLINK(...)} or {@code =cmd|...} through a free-text narration, beneficiary name or
	 * account reference and have it execute on whoever opens the export (e.g. the Cash Management team).
	 * Prefixing a single quote forces the cell to plain text; the reader still sees the original
	 * characters.
	 * <p>
	 * Only {@code String} cells are guarded, and only when they are NOT a plain numeric literal — a
	 * genuinely numeric value (a negative amount {@code -100.00} or a formatted {@code -1,234.56}) starts
	 * with {@code -} but is data, not a formula, and must render unchanged. Numbers passed as
	 * {@link BigDecimal}/{@link Number} are never strings here, so they pass through untouched too.
	 */
	public static Object sanitizeCsvValue(Object value) {
		if (!(value instanceof String text) || text.isEmpty()) {
			return value;
		}
		char first = text.charAt(0);
		boolean formulaTrigger = first == '=' || first == '+' || first == '-'
				|| first == '@' || first == '\t' || first == '\r';
		if (formulaTrigger && !isNumericLiteral(text)) {
			return "'" + text;
		}
		return value;
	}

	/** True when {@code text} is a plain (optionally signed, comma-grouped, decimal) number — e.g. a
	 *  formatted statement amount — so the formula guard leaves it intact. */
	private static boolean isNumericLiteral(String text) {
		try {
			new BigDecimal(text.replace(",", ""));
			return true;
		} catch (NumberFormatException e) {
			return false;
		}
	}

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
	                               LocalDateTime startDate, LocalDateTime endDate, LocalDateTime generatedDate) throws DocumentException {

		DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd MMMM yyyy HH:mm:ss");
		Paragraph paragraph = new Paragraph();
		paragraph.add(new Phrase(String.format("Customer: %s %s",
				WordUtils.capitalizeFully(accountDetails.getFirstName()),
				WordUtils.capitalizeFully(accountDetails.getLastName())), SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		var accountNumber = accountDetails.getAccountNumber();

		if (isMsisdn(accountDetails.getMobileNumber())
				&& accountDetails.getAccountNumber().startsWith("300")) {
			accountNumber = accountDetails.getMobileNumber();
		}

		paragraph.add(new Phrase(String.format("Account Number: %s", accountNumber),
				SMALL_BOLD_TEXT));

		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Account Currency: %s", accountDetails.getCurrency().toString()),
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
		paragraph.add(new Phrase(String.format("Generated Date: %s", generatedDate.format(formatter)),
				SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("Exported Date: %s", LocalDateTime.now().format(formatter)),
				SMALL_BOLD_TEXT));
		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);

	}

	public static void addTransactionDetails(Document document, Transaction transaction) throws DocumentException {

		var paragraph = new Paragraph();
		paragraph.add(new Phrase("Payment Confirmation", SMALL_HEADER_BOLD_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase("Date", NORMAL_BOLD_TEXT));
		var formatter = DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm:ss");
		paragraph.add(new Phrase(String.format(": %s", LocalDateTime.now().format(formatter)),
				NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("This is a notification from InnBucks MicroBank Limited confirming that the " +
				"following payment has been processed", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payer Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Paid By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);

		if (WebUtil.hasPermission(String.valueOf(ROLE_CLIENT))){
			paragraph.add(new Phrase(String.format(":%s",
					Objects.requireNonNull(WebUtil.getCurrentUser()).getParticipantName()), NORMAL_TEXT));
		} else{
			paragraph.add(new Phrase(String.format(":%s", transaction.getSourceAccountName()), NORMAL_TEXT));
		}

		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Transaction Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payment Date", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		var tranDateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy");
		paragraph.add(new Phrase(String.format(":%s", transaction.getProcessed().format(tranDateFormatter)),
				NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payment Channel", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(":Online Banking", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payment Type", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		String paymentType;
		if (TranType.UTILITY == transaction.getType() && "ZIMRA".equalsIgnoreCase(transaction.getProvider())) {
			paymentType = "DOMESTIC_TAX".equalsIgnoreCase(transaction.getProviderProduct())
					? "ZIMRA Domestic Tax" : "ZIMRA Customs Duty";
		} else if (TranType.UTILITY == transaction.getType() && ("Econet".equalsIgnoreCase(transaction.getProvider()) || "NetOne".equalsIgnoreCase(transaction.getProvider()))) {
			paymentType = "Airtime Purchase";
		} else {
			paymentType = getDisplayText(String.format("%s %s", transaction.getExtendedType(), transaction.getType()));
		}
		paragraph.add(new Phrase(":" + paymentType, NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payment Reference", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", transaction.getReference()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		if (TranType.UTILITY == transaction.getType() && StringUtils.hasText(transaction.getUpstreamReference())) {
			paragraph.add(new Phrase("Provider Reference", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s", transaction.getUpstreamReference()), NORMAL_TEXT));
			paragraph.add(Chunk.NEWLINE);
		}

		paragraph.add(new Phrase("Payment Narration", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", transaction.getNarration()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payment Amount", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", WebUtil.formatAmount(transaction.getAmount(),
				String.valueOf(transaction.getCurrency()))), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		boolean isAirtime = TranType.UTILITY == transaction.getType() && ("Econet".equalsIgnoreCase(transaction.getProvider()) || "NetOne".equalsIgnoreCase(transaction.getProvider()));
		boolean isZimra = TranType.UTILITY == transaction.getType() && "ZIMRA".equalsIgnoreCase(transaction.getProvider());

		paragraph.add(new Phrase("Beneficiary Details", NORMAL_BOLD_TEXT));

		if (StringUtils.hasText(transaction.getBeneficiaryBankName())){
			paragraph.add(Chunk.NEWLINE);
			paragraph.add(new Phrase("Beneficiary Bank", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s", transaction.getBeneficiaryBankName()), NORMAL_TEXT));
		}

		if (isAirtime && StringUtils.hasText(transaction.getProvider())) {
			paragraph.add(Chunk.NEWLINE);
			paragraph.add(new Phrase("Mobile Network", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s", transaction.getProvider()), NORMAL_TEXT));
		}

		if (StringUtils.hasText(transaction.getBeneficiaryName())){
			paragraph.add(Chunk.NEWLINE);
			paragraph.add(new Phrase(isZimra ? "Taxpayer Name" : "Beneficiary Name", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			// "Beneficiary Name" renders wider than "Beneficiary Bank" (m vs n), pushing 2 tabs past the value column;
			// "Taxpayer Name" is shorter and still needs 2 tabs to reach the value column
			if (isZimra) {
				paragraph.add(Chunk.TABBING);
			}
			paragraph.add(new Phrase(String.format(":%s", transaction.getBeneficiaryName()), NORMAL_TEXT));
		}

		paragraph.add(Chunk.NEWLINE);
		String beneficiaryLabel;
		if (isZimra) {
			beneficiaryLabel = "DOMESTIC_TAX".equalsIgnoreCase(transaction.getProviderProduct()) ? "TIN" : "Assessment Number";
		} else if (isAirtime) {
			beneficiaryLabel = "Mobile Number";
		} else {
			beneficiaryLabel = "Beneficiary Account";
		}
		paragraph.add(new Phrase(beneficiaryLabel, NORMAL_TEXT));
		// Short labels (TIN, Mobile Number) need more tabs; long labels (Assessment Number, Beneficiary Account) need fewer
		if (beneficiaryLabel.length() <= 6) {
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
		} else if (beneficiaryLabel.length() <= 14) {
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
		} else {
			paragraph.add(Chunk.TABBING);
		}

		if (StringUtils.hasText(transaction.getBeneficiaryMsisdn())) {
			paragraph.add(new Phrase(String.format(":%s", transaction.getBeneficiaryMsisdn()), NORMAL_TEXT));
		} else {
			paragraph.add(new Phrase(String.format(":%s", transaction.getBeneficiaryAccount()), NORMAL_TEXT));
		}

		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);
	}

	/** Renders the full Telegraphic Transfer application — applicant, beneficiary, beneficiary bank,
	 *  optional intermediary bank, and payment details — for the client's printable PDF copy. */
	public static void addTelegraphicTransferApplicationDetails(Document document, Transaction transaction) throws DocumentException {

		var telegraphicTransfer = transaction.getTelegraphicTransferRequest();
		var paragraph = new Paragraph();
		var dateFmt = DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm");

		paragraph.add(new Phrase("Telegraphic Transfer Application", SMALL_HEADER_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		addLabelledRow(paragraph, "Reference", transaction.getReference());
		var stamp = transaction.getCreated() != null ? transaction.getCreated() : LocalDateTime.now();
		addLabelledRow(paragraph, "Date", stamp.format(dateFmt));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Applicant", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		addLabelledRow(paragraph, "Account Name", transaction.getSourceAccountName());
		addLabelledRow(paragraph, "Source Account", transaction.getSourceAccount());
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Beneficiary", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		addLabelledRow(paragraph, "Name", transaction.getBeneficiaryName());
		addLabelledRow(paragraph, "Account / IBAN", transaction.getBeneficiaryAccount());
		if (telegraphicTransfer != null) {
			// Postal order: street, building name, suburb, city, country. All are mandatory on new
			// requests; the hasText guards keep the document readable for any captured earlier.
			if (StringUtils.hasText(telegraphicTransfer.getBeneficiaryStreet())) {
				addLabelledRow(paragraph, "Street", telegraphicTransfer.getBeneficiaryStreet());
			}
			if (StringUtils.hasText(telegraphicTransfer.getBeneficiaryBuildingName())) {
				addLabelledRow(paragraph, "Building Name", telegraphicTransfer.getBeneficiaryBuildingName());
			}
			if (StringUtils.hasText(telegraphicTransfer.getBeneficiarySuburb())) {
				addLabelledRow(paragraph, "Suburb", telegraphicTransfer.getBeneficiarySuburb());
			}
			addLabelledRow(paragraph, "City", telegraphicTransfer.getBeneficiaryTown());
			addLabelledRow(paragraph, "Country", telegraphicTransfer.getBeneficiaryCountryName());
		}
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Beneficiary Bank", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		addLabelledRow(paragraph, "Bank", transaction.getBeneficiaryBankName());
		addLabelledRow(paragraph, "SWIFT / BIC", transaction.getBeneficiaryBankSwiftCode());
		if (telegraphicTransfer != null) {
			addLabelledRow(paragraph, "Bank Country", telegraphicTransfer.getBeneficiaryBankCountry());
			if (StringUtils.hasText(telegraphicTransfer.getBranchCode())) {
				addLabelledRow(paragraph, "Branch Code", telegraphicTransfer.getBranchCode());
			}
			if (StringUtils.hasText(telegraphicTransfer.getSortCode())) {
				addLabelledRow(paragraph, "Sort Code", telegraphicTransfer.getSortCode());
			}
		}
		paragraph.add(Chunk.NEWLINE);

		if (telegraphicTransfer != null && telegraphicTransfer.isHasIntermediaryBank()) {
			paragraph.add(new Phrase("Intermediary Bank", NORMAL_BOLD_TEXT));
			paragraph.add(Chunk.NEWLINE);
			addLabelledRow(paragraph, "Bank", telegraphicTransfer.getIntermediaryBankName());
			addLabelledRow(paragraph, "SWIFT / BIC", telegraphicTransfer.getIntermediaryBankSwiftCode());
			if (StringUtils.hasText(telegraphicTransfer.getIntermediaryBankIban())) {
				addLabelledRow(paragraph, "Account / IBAN", telegraphicTransfer.getIntermediaryBankIban());
			}
			paragraph.add(Chunk.NEWLINE);
		}

		paragraph.add(new Phrase("Payment Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		if (telegraphicTransfer != null) {
			// Transaction.currency is what the amount is denominated in (debit- or beneficiary-side per
			// the amount basis); the transfer currency row keeps the wire's own currency on the form.
			addLabelledRow(paragraph, "Amount", WebUtil.formatAmount(transaction.getAmount(),
					transaction.getCurrency() != null ? transaction.getCurrency().name() : telegraphicTransfer.getDestinationCurrency()));
			if (telegraphicTransfer.getAmountBasis() != null) {
				addLabelledRow(paragraph, "Amount Basis", telegraphicTransfer.getAmountBasis().getLabel());
			}
			addLabelledRow(paragraph, "Transfer Currency", telegraphicTransfer.getDestinationCurrency());
			if (telegraphicTransfer.getSourceOfFunds() != null) {
				addLabelledRow(paragraph, "Source of Funds", telegraphicTransfer.getSourceOfFunds().getLabel());
			}
			addLabelledRow(paragraph, "Charge Type", telegraphicTransfer.getChargeType() != null ? telegraphicTransfer.getChargeType().name() : "");
			addLabelledRow(paragraph, "Payment Basis", telegraphicTransfer.getPaymentBasis() != null
					? WebUtil.getDisplayText(telegraphicTransfer.getPaymentBasis().name()) : "");
			// Payment type is an advance-payment sub-choice — omit the row entirely on credit terms
			// rather than print a blank one the reviewer has to interpret.
			if (telegraphicTransfer.getPaymentType() != null) {
				addLabelledRow(paragraph, "Payment Type", telegraphicTransfer.getPaymentType().name());
			}
			addLabelledRow(paragraph, "Purpose of Payment", telegraphicTransfer.getPurposeOfPayment() != null
					? telegraphicTransfer.getPurposeOfPayment().getLabel() : "");
			if (StringUtils.hasText(telegraphicTransfer.getPurposeCode())) {
				addLabelledRow(paragraph, "Purpose Code", telegraphicTransfer.getPurposeCode());
			}
			if (StringUtils.hasText(telegraphicTransfer.getInvoiceNo())) {
				addLabelledRow(paragraph, "Invoice No.", telegraphicTransfer.getInvoiceNo());
			}
			if (StringUtils.hasText(telegraphicTransfer.getBillOfEntryNo())) {
				addLabelledRow(paragraph, "Bill of Entry No.", telegraphicTransfer.getBillOfEntryNo());
			}
			if (telegraphicTransfer.getDeliveryPeriodDays() != null) {
				addLabelledRow(paragraph, "Delivery Period (days)", String.valueOf(telegraphicTransfer.getDeliveryPeriodDays()));
			}
		}
		// No narration row: a TT has no narration field — the transaction's narration is always a
		// copy of the Purpose of Payment already printed above.

		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);
	}

	/** One "Label: value" line for the TT application PDF; a blank label continues the previous field. */
	private static void addLabelledRow(Paragraph paragraph, String label, String value) {
		paragraph.add(new Phrase(label.isEmpty() ? "    " : label + ": ", NORMAL_BOLD_TEXT));
		paragraph.add(new Phrase(value == null ? "" : value, NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
	}

	public static void addBatchDetails(Document document, Batch batch, BatchTransactionSummary batchSummary) throws DocumentException {

		var paragraph = new Paragraph();
		paragraph.add(new Phrase("Batch Summary Report", SMALL_HEADER_BOLD_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase("Date", NORMAL_BOLD_TEXT));
		var formatter = DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm:ss");
		paragraph.add(new Phrase(String.format(": %s", LocalDateTime.now().format(formatter)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("This is a notification from InnBucks MicroBank Limited confirming that the " +
				"following batch has been processed", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Batch Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Client", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s",
				Objects.requireNonNull(WebUtil.getCurrentUser()).getParticipantName()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Source Account", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		String sourceAccountDisplay = batch.isMultiSourceAccount()
				? "Multiple Source Accounts"
				: Util.maskAccountNumber(batch.getSourceAccount(), '*');
		paragraph.add(new Phrase(String.format(":%s", sourceAccountDisplay), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Initiated On", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		var tranDateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy");
		paragraph.add(new Phrase(String.format(":%s", batch.getCreated().format(tranDateFormatter)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Processed On", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", batch.getUpdated().format(tranDateFormatter)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Reference", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", batch.getReference()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Authorizations", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Initiated By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", batch.getInitiatorName()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Approved By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		String approvalsDisplayList = batch.getApprovedBy().stream()
				.collect(Collectors.collectingAndThen(
						Collectors.joining(", "),
						s -> s.isEmpty() ? "None" :
								s.replaceFirst(", ([^,]+)$", " and $1")));
		paragraph.add(new Phrase(String.format(":%s", approvalsDisplayList), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Transactions Summary", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Total Transactions", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s%s (%s)", batch.getCurrency(),
				batchSummary.getTotalAmount(), batchSummary.getTotalEntries()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Successful Transactions", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s%s (%s) - %s", batch.getCurrency(),
				batchSummary.getSuccessfulAmount(), batchSummary.getSuccessfulEntries(),
				calculatePercentage(batchSummary.getSuccessfulEntries(), batchSummary.getTotalEntries())),
				NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Failed Transactions", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s%s (%s) - %s", batch.getCurrency(),
				batchSummary.getFailedAmount(), batchSummary.getFailedEntries(),
				calculatePercentage(batchSummary.getFailedEntries(), batchSummary.getTotalEntries())),
				NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);
	}

	private static void addLineBreak(Paragraph paragraph, int number) {

		for (int i = 0; i < number; i++) {
			paragraph.add(new Paragraph(" "));
		}
	}

	public static void createTable(Document document, List<String> columnNames,
	                               List<FullStatementDatumDto> statementData,
	                               Currency currency) throws DocumentException {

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
					? WebUtil.formatAmount(datum.getDebitAmount(), String.valueOf(currency)) : "- - -"));
			table.addCell(getCellData(!Objects.isNull(datum.getCreditAmount())
					? WebUtil.formatAmount(datum.getCreditAmount(), String.valueOf(currency)) : "- - -"));
			table.addCell(getCellData(!Objects.isNull(datum.getBalance())
					? WebUtil.formatAmount(datum.getBalance(), String.valueOf(currency)) : "- - -"));
		});

		document.add(table);
	}

	private static PdfPCell getCellData(String cellText) {

		var pdfCell = new PdfPCell(new Paragraph(cellText, TABLE_DATA));
		pdfCell.setHorizontalAlignment(Element.ALIGN_CENTER);

		return pdfCell;
	}

	public static void addStatementFooter(Document document, String reportFileName) throws DocumentException {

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

	public static void addTransactionFooter(Document document) throws DocumentException {

		Paragraph paragraph = new Paragraph();
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("This payment notification is being sent to you by InnBucks MicroBank at the " +
				"request of our customer (the Payer). Please reach out to the payer directly for any inquiries " +
				"regarding the contents of this notification. For all other inquiries, please contact the InnBucks " +
				"MicroBank team on +263569 or retail@innbucks.co.zw", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payments may take up to three business days to complete. Kindly verify the " +
				"availability of funds by checking your account.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("InnBucks MicroBank will never send you an email asking for your personal " +
				"information or private identification and/or authentication details.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);

		paragraph.add(new Phrase("End of Payment Confirmation", SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.setAlignment(Element.ALIGN_JUSTIFIED);
		document.add(paragraph);
	}

	/** Footer for telegraphic transfer documents — the wire is handled by International Banking offline,
	 *  so the wording differs from the standard payment-confirmation footer. {@code endLabel} closes it
	 *  accurately ("Telegraphic Transfer Application" / "...Advice"). */
	public static void addTelegraphicTransferFooter(Document document, String endLabel) throws DocumentException {

		Paragraph paragraph = new Paragraph();
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("This document is issued by InnBucks MicroBank for your records. Foreign exchange, " +
				"compliance and settlement of telegraphic transfers are handled by the International Banking team. " +
				"For any queries, contact the InnBucks MicroBank team on +263569 or retail@innbucks.co.zw", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("InnBucks MicroBank will never send you an email asking for your personal " +
				"information or private identification and/or authentication details.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase(String.format("End of %s", endLabel), SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.setAlignment(Element.ALIGN_JUSTIFIED);
		document.add(paragraph);
	}

	/** Confirmation-style "advice" for a Bank-Approved telegraphic transfer — the client's equivalent of
	 *  the payment confirmation other transfers produce, worded for the manual SWIFT settlement that follows. */
	public static void addTelegraphicTransferAdviceDetails(Document document, Transaction transaction) throws DocumentException {

		var telegraphicTransfer = transaction.getTelegraphicTransferRequest();
		var paragraph = new Paragraph();
		var dateFmt = DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm");

		paragraph.add(new Phrase("Telegraphic Transfer Advice", SMALL_HEADER_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		addLabelledRow(paragraph, "Reference", transaction.getReference());
		var stamp = transaction.getProcessed() != null ? transaction.getProcessed() : LocalDateTime.now();
		addLabelledRow(paragraph, "Date", stamp.format(dateFmt));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Your telegraphic transfer has been approved by International Banking and is being "
				+ "processed.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Transfer Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);
		addLabelledRow(paragraph, "Source Account", transaction.getSourceAccount());
		addLabelledRow(paragraph, "Beneficiary", transaction.getBeneficiaryName());
		addLabelledRow(paragraph, "Account / IBAN", transaction.getBeneficiaryAccount());
		addLabelledRow(paragraph, "Beneficiary Bank", transaction.getBeneficiaryBankName());
		addLabelledRow(paragraph, "SWIFT / BIC", transaction.getBeneficiaryBankSwiftCode());
		if (telegraphicTransfer != null) {
			addLabelledRow(paragraph, "Amount", WebUtil.formatAmount(transaction.getAmount(), telegraphicTransfer.getDestinationCurrency()));
		}
		addLabelledRow(paragraph, "Narration", transaction.getNarration());
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Please allow 2-5 business days for the transfer to complete.", NORMAL_TEXT));
		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);
	}

	public static void addServiceRequestDetails(Document document, ServiceRequest request,
	                                             String clientName) throws DocumentException {

		var paragraph = new Paragraph();
		paragraph.add(new Phrase("Service Request Confirmation", SMALL_HEADER_BOLD_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase("Date", NORMAL_BOLD_TEXT));
		var formatter = DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm:ss");
		paragraph.add(new Phrase(String.format(": %s", LocalDateTime.now().format(formatter)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("This is a notification from InnBucks MicroBank Limited confirming that the " +
				"following service request has been approved and submitted for processing", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Client Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Client Name", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", clientName), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Request Details", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Request Type", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", getDisplayText(request.getType().name())), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Reference", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", request.getReference()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		if (request.getAmount() != null) {
			paragraph.add(new Phrase("Amount", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s",
					WebUtil.formatAmount(request.getAmount(), String.valueOf(request.getCurrency()))), NORMAL_TEXT));
			paragraph.add(Chunk.NEWLINE);
		}

		if (StringUtils.hasText(request.getNarration())) {
			paragraph.add(new Phrase("Summary", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s", request.getNarration()), NORMAL_TEXT));
			paragraph.add(Chunk.NEWLINE);
		}

		paragraph.add(new Phrase("Source Account", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", request.getSourceAccount()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		if (StringUtils.hasText(request.getFeeAccount())) {
			paragraph.add(new Phrase("Fee Account", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s", request.getFeeAccount()), NORMAL_TEXT));
			paragraph.add(Chunk.NEWLINE);
		}

		var dateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy HH:mm");
		paragraph.add(new Phrase("Processed On", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", request.getUpdated().format(dateFormatter)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		if (StringUtils.hasText(request.getDetails())) {
			paragraph.add(new Phrase("Instructions", NORMAL_BOLD_TEXT));
			paragraph.add(Chunk.NEWLINE);
			paragraph.add(new Phrase(request.getDetails(), NORMAL_TEXT));
			paragraph.add(Chunk.NEWLINE);
			paragraph.add(Chunk.NEWLINE);
		}

		paragraph.add(new Phrase("Authorizations", NORMAL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Initiated By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", request.getInitiatorName()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Approved By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		String approvalsDisplayList = request.getApprovedBy().stream()
				.collect(Collectors.collectingAndThen(
						Collectors.joining(", "),
						s -> s.isEmpty() ? "None" :
								s.replaceFirst(", ([^,]+)$", " and $1")));
		paragraph.add(new Phrase(String.format(":%s", approvalsDisplayList), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);
	}

	public static void addServiceRequestBatchDetails(Document document, ServiceRequestBatch batch, String clientName,
	                                                 List<ServiceRequest> instructions) throws DocumentException {

		var currency = String.valueOf(batch.getCurrency());
		BigDecimal total = BigDecimal.ZERO;
		for (var instruction : instructions) {
			if (instruction.getAmount() != null) total = total.add(instruction.getAmount());
		}

		var paragraph = new Paragraph();
		paragraph.add(new Phrase("Batch Cash Requests Confirmation", SMALL_HEADER_BOLD_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase("Date", NORMAL_BOLD_TEXT));
		var formatter = DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm:ss");
		paragraph.add(new Phrase(String.format(": %s", LocalDateTime.now().format(formatter)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("This is a notification from InnBucks MicroBank Limited confirming that the " +
				"following batch of cash instructions has been approved and submitted for processing", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Client Name", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", clientName), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Batch Reference", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", batch.getReference()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Source Account", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", batch.getSourceAccount()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		if (StringUtils.hasText(batch.getFeeAccount())) {
			paragraph.add(new Phrase("Fee Account", NORMAL_TEXT));
			paragraph.add(Chunk.TABBING);
			paragraph.add(Chunk.TABBING);
			paragraph.add(new Phrase(String.format(":%s", batch.getFeeAccount()), NORMAL_TEXT));
			paragraph.add(Chunk.NEWLINE);
		}

		paragraph.add(new Phrase("Total Amount", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", WebUtil.formatAmount(total, currency)), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Number of Instructions", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", instructions.size()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Initiated By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(new Phrase(String.format(":%s", batch.getInitiatorName()), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Approved By", NORMAL_TEXT));
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		String approvalsDisplayList = batch.getApprovedBy().stream()
				.collect(Collectors.collectingAndThen(
						Collectors.joining(", "),
						s -> s.isEmpty() ? "None" : s.replaceFirst(", ([^,]+)$", " and $1")));
		paragraph.add(new Phrase(String.format(":%s", approvalsDisplayList), NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Instructions", NORMAL_BOLD_TEXT));
		paragraph.setAlignment(Element.ALIGN_LEFT);
		document.add(paragraph);

		PdfPTable table = new PdfPTable(5);
		table.setWidthPercentage(100);
		table.setWidths(new float[]{1f, 3f, 2.2f, 3.2f, 3.2f});

		for (String columnName : List.of("#", "Reference", "Amount", "Narration", "Details")) {
			PdfPCell cell = new PdfPCell(new Phrase(columnName, TABLE_HEADER));
			cell.setHorizontalAlignment(Element.ALIGN_CENTER);
			cell.setBackgroundColor(new BaseColor(19, 41, 75));
			table.addCell(cell);
		}
		table.setHeaderRows(1);

		int index = 1;
		for (var instruction : instructions) {
			table.addCell(getCellData(String.valueOf(index++)));
			table.addCell(getCellData(StringUtils.hasText(instruction.getReference())
					? instruction.getReference() : "- - -"));
			table.addCell(getCellData(instruction.getAmount() != null
					? WebUtil.formatAmount(instruction.getAmount(), currency) : "- - -"));
			table.addCell(getCellData(StringUtils.hasText(instruction.getNarration())
					? instruction.getNarration() : "- - -"));
			table.addCell(getCellData(StringUtils.hasText(instruction.getDetails())
					? instruction.getDetails() : "- - -"));
		}

		document.add(table);
	}

	public static void addServiceRequestFooter(Document document) throws DocumentException {

		Paragraph paragraph = new Paragraph();
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("This service request confirmation is being sent to you by InnBucks MicroBank. " +
				"Please reach out to our team for any inquiries regarding this request. For all other inquiries, " +
				"please contact the InnBucks MicroBank team on +263569 or retail@innbucks.co.zw", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Service requests are processed within standard business hours and may take up to " +
				"three business days to complete.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("InnBucks MicroBank will never send you an email asking for your personal " +
				"information or private identification and/or authentication details.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);

		paragraph.add(new Phrase("End of Service Request Confirmation", SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.setAlignment(Element.ALIGN_JUSTIFIED);
		document.add(paragraph);
	}

	public static void addBatchReportFooter(Document document) throws DocumentException {

		Paragraph paragraph = new Paragraph();
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(new Phrase("This report has been generated by InnBucks MicroBank for our customer (the Client)" +
				" in relation to their payment instructions. Please reach out to the client directly for any " +
				"inquiries regarding the contents of this report. For all other inquiries, please contact the InnBucks " +
				"MicroBank team on +263569 or retail@innbucks.co.zw", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("Payment confirmations for individual successful transactions are available for " +
				"download via the Online Banking platform.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Phrase("InnBucks MicroBank will never send you an email asking for your personal " +
				"information or private identification and/or authentication details.", NORMAL_TEXT));
		paragraph.add(Chunk.NEWLINE);
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);
		paragraph.add(Chunk.TABBING);

		paragraph.add(new Phrase("End of Batch Summary Report", SMALL_BOLD_TEXT));
		paragraph.add(Chunk.NEWLINE);

		paragraph.add(new Chunk(new DottedLineSeparator()));
		paragraph.setAlignment(Element.ALIGN_JUSTIFIED);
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
