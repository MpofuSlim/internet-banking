package zw.co.innbucks.online.banking.service.impl;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.lang.WordUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.ReportType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.CacheService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static zw.co.innbucks.core.util.Util.isMsisdn;
import static zw.co.innbucks.online.banking.util.FileUtils.addBatchDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addBatchReportFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addDocTitle;
import static zw.co.innbucks.online.banking.util.FileUtils.addLogo;
import static zw.co.innbucks.online.banking.util.FileUtils.addServiceRequestBatchDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addServiceRequestDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addServiceRequestFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addStatementFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addTransactionDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addTelegraphicTransferAdviceDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addTelegraphicTransferApplicationDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addTelegraphicTransferFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addTransactionFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.createTable;
import static zw.co.innbucks.online.banking.util.FileUtils.getFile;
import static zw.co.innbucks.online.banking.util.FileUtils.sanitizeCsvValue;
import static zw.co.innbucks.online.banking.util.WebUtil.formatStatementAmount;
import static zw.co.innbucks.online.banking.util.WebUtil.getDisplayText;

@Slf4j
@Service
public class FileExportServiceImpl implements FileExportService {

	final CacheService               cacheService;
	final BatchService               batchService;
	final TransactionService         transactionService;
	final ParticipantService         participantService;
	final ServiceRequestService      serviceRequestService;
	final ServiceRequestBatchService serviceRequestBatchService;
	final zw.co.innbucks.online.banking.service.ApprovalTierService approvalTierService;

	public FileExportServiceImpl(CacheService cacheService, @Lazy BatchService batchService,
	                             @Lazy TransactionService transactionService,
	                             ParticipantService participantService,
	                             @Lazy ServiceRequestService serviceRequestService,
	                             @Lazy ServiceRequestBatchService serviceRequestBatchService,
	                             zw.co.innbucks.online.banking.service.ApprovalTierService approvalTierService) {

		this.cacheService = cacheService;
		this.batchService = batchService;
		this.transactionService = transactionService;
		this.participantService = participantService;
		this.serviceRequestService = serviceRequestService;
		this.serviceRequestBatchService = serviceRequestBatchService;
		this.approvalTierService = approvalTierService;
	}

	@Override
	public ByteArrayInputStream generateAccountStatement(String accountId, String reference, ReportType reportType) {

		Optional<StatementDto> optionalStatementDto = cacheService.getFullStatement(reference);

		if (optionalStatementDto.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					String.format("Failed to locate requested statement: %s for accountId: %s", reference, accountId));
		}

		// Statements are cached by reference alone — only the participant that generated the
		// statement may download it. Same message as the not-found case so a probing caller
		// cannot distinguish "wrong owner" from "no such statement".
		var owner = optionalStatementDto.get().getAdditionalData() == null ? null
				: optionalStatementDto.get().getAdditionalData().get(CacheService.STATEMENT_OWNER_TAG);
		if (!Objects.equals(WebUtil.getParticipantId(), owner)) {
			log.warn("Participant {} requested statement {} they do not own", WebUtil.getParticipantId(), reference);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					String.format("Failed to locate requested statement: %s for accountId: %s", reference, accountId));
		}

		if (reportType == ReportType.PDF) {
			return generatePdfReport(optionalStatementDto.get());
		}

		if (reportType == ReportType.CSV) {
			return generateCsvReport(optionalStatementDto.get());
		}

		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.format("Requested report type: %s is not " +
				"supported", reportType));
	}

	@SneakyThrows
	@Override
	public ByteArrayInputStream generateTransactionConfirmation(String transactionId) {

		var tranOptional = transactionService.getClientTransaction(WebUtil.getParticipantId(), transactionId);

		if (tranOptional.isEmpty()) {
			log.warn("Failed to locate requested transaction with reference: {}", transactionId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested transaction");
		}

		return generateTransactionConfirmation(tranOptional.get());
	}

	@SneakyThrows
	@Override
	public ByteArrayInputStream generateTransactionConfirmation(Transaction transaction) {

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addTransactionDetails(document, transaction);
			addTransactionFooter(document);
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating pdf report ", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@SneakyThrows
	@Override
	public ByteArrayInputStream generateTelegraphicTransferApplication(Transaction transaction) {

		// The TT form data is loaded on demand, not as a JPA association.
		transactionService.withTelegraphicTransferDetails(transaction);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addTelegraphicTransferApplicationDetails(document, transaction);
			addTelegraphicTransferFooter(document, "Telegraphic Transfer Application");
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating TT application pdf ", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@SneakyThrows
	@Override
	public ByteArrayInputStream generateTelegraphicTransferAdvice(Transaction transaction) {

		// The TT form data is loaded on demand, not as a JPA association.
		transactionService.withTelegraphicTransferDetails(transaction);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addTelegraphicTransferAdviceDetails(document, transaction);
			addTelegraphicTransferFooter(document, "Telegraphic Transfer Advice");
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating TT advice pdf ", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateBatchReport(String clientId, String batchId) {

		var batchOptional = batchService.getClientBatch(clientId, batchId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate requested batch id {} for client with reference: {}", batchId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested batch");
		}

		var batchTranSummary = transactionService.getBatchTransactionSummary(clientId, batchId);

		var outputStream = new ByteArrayOutputStream();
		var document = new Document();
		var logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addBatchDetails(document, batchOptional.get(), batchTranSummary);
			addBatchReportFooter(document);
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating pdf report ", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateDetailedBatchReport(String clientId, String batchId) {

		var batch = getBatchAndValidate(clientId, batchId);
		var transactions = transactionService.getClientBatchTransactions(clientId, batchId);

		boolean isMultiSource = batch.isMultiSourceAccount();
		boolean isRtgs = BatchType.RTGS_TRANSFER == batch.getType();

		var headers = buildBatchCsvHeaders(isMultiSource, isRtgs);
		headers.addAll(List.of("reference", "response_description", "processed_on"));

		var csvFormat = buildCsvFormat(headers);
		var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : transactions) {
				var processedDate = Objects.nonNull(transaction.getProcessed())
						? transaction.getProcessed().format(formatter)
						: Objects.nonNull(transaction.getUpdated())
						? transaction.getUpdated().format(formatter) : "";

				var row = buildBaseRow(transaction, isMultiSource, isRtgs);
				row.addAll(Arrays.asList(StringUtils.defaultString(transaction.getReference()),
						StringUtils.defaultString(transaction.getResponseDescription()), processedDate));
				printSafeRecord(csvPrinter, row);
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
	}

	/**
	 * Reconstructs the validated batch entries so an approver can download and eyeball the resolved
	 * account details BEFORE approving. Internal-transfer only: PRE_APPROVAL is the one mode where
	 * beneficiary accounts are looked up and names resolved before the approval stage (see
	 * TransactionProcessor#isBeneficiaryAccountValid), and only internal accounts can be looked up.
	 * The view gates the download on PRE_APPROVAL + verification-complete.
	 * <p>
	 * Unlike the post-processing detailed report this carries no reference/processed_on (nothing has
	 * processed yet) — but it DOES surface the verification outcome: each row shows the resolved name
	 * and a status that distinguishes verified entries from those whose account lookup failed (those
	 * are stamped with a responseDescription and parked at COMPLETED, never reaching INITIATED).
	 */
	@Override
	@SneakyThrows
	public ByteArrayInputStream generateBatchEntriesReport(String clientId, String batchId) {

		var batch = getBatchAndValidate(clientId, batchId);
		var transactions = transactionService.getClientBatchTransactions(clientId, batchId);

		boolean isMultiSource = batch.isMultiSourceAccount();

		var headers = new ArrayList<String>();
		if (isMultiSource) headers.add("source_account");
		headers.addAll(List.of("beneficiary_account", "beneficiary_name", "narration", "amount",
				"verification_status"));

		var csvFormat = buildCsvFormat(headers);

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : transactions) {
				var row = new ArrayList<>();
				if (isMultiSource) {
					row.add(StringUtils.defaultString(transaction.getSourceAccount()));
				}
				row.add(StringUtils.isNotBlank(transaction.getBeneficiaryMsisdn())
						? transaction.getBeneficiaryMsisdn()
						: StringUtils.defaultString(transaction.getBeneficiaryAccount()));
				row.addAll(Arrays.asList(StringUtils.defaultString(transaction.getBeneficiaryName()),
						StringUtils.defaultString(transaction.getNarration()), transaction.getAmount(),
						verificationStatus(transaction)));
				printSafeRecord(csvPrinter, row);
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
	}

	/**
	 * An entry that passed account verification advances to INITIATED and joins the approval; entries
	 * whose lookup failed are parked (COMPLETED/ERROR) carrying the failure reason. Key off STATUS,
	 * not the presence of a responseDescription: a verified entry can still carry a non-fatal
	 * description (e.g. a transient downstream error during a verification retry) and must not be
	 * mislabelled "Not verified". The redundant "Beneficiary account:" prefix the verifier prepends is
	 * dropped so the reason reads cleanly as "Not verified - account not found".
	 */
	private String verificationStatus(Transaction transaction) {
		if (TranStatus.INITIATED == transaction.getStatus()) {
			return "Verified";
		}
		var description = transaction.getResponseDescription();
		if (StringUtils.isBlank(description)) {
			return "Not verified";
		}
		var reason = description.replaceFirst("(?i)^beneficiary account:\\s*", "").trim();
		if (!reason.isEmpty()) {
			reason = Character.toLowerCase(reason.charAt(0)) + reason.substring(1);
		}
		return "Not verified - " + reason;
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateFailedPaymentsExtract(String clientId, String batchId) {

		var batch = getBatchAndValidate(clientId, batchId);
		var failedTransactions = transactionService.getClientFailedBatchTransactions(clientId, batchId);

		boolean isMultiSource = batch.isMultiSourceAccount();
		boolean isRtgs = BatchType.RTGS_TRANSFER == batch.getType();

		var headers = buildBatchCsvHeaders(isMultiSource, isRtgs);
		var csvFormat = buildCsvFormat(headers);

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : failedTransactions) {
				printSafeRecord(csvPrinter, buildBaseRow(transaction, isMultiSource, isRtgs));
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
	}

	private Batch getBatchAndValidate(String clientId, String batchId) {
		var batchOptional = batchService.getClientBatch(clientId, batchId);
		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate requested batch id {} for client with reference: {}", batchId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested batch");
		}
		return batchOptional.get();
	}

	private ArrayList<String> buildBatchCsvHeaders(boolean isMultiSource, boolean isRtgs) {
		var headers = new ArrayList<String>();
		if (isMultiSource) headers.add("source_account");
		if (isRtgs) {
			headers.addAll(List.of("beneficiary_bank", "beneficiary_account", "beneficiary_name"));
		} else {
			headers.add("beneficiary_account");
		}
		headers.addAll(List.of("narration", "amount"));
		return headers;
	}

	// Every CSV cell is routed through these so no export can forget the formula-injection guard.
	// sanitizeCsvValue only rewrites unsafe free-text strings; numeric/enum/date cells pass through.
	@SneakyThrows
	private static void printSafeRecord(CSVPrinter printer, Object... values) {
		printer.printRecord(Arrays.stream(values).map(v -> sanitizeCsvValue(v)).toArray());
	}

	@SneakyThrows
	private static void printSafeRecord(CSVPrinter printer, List<?> values) {
		printer.printRecord(values.stream().map(v -> sanitizeCsvValue(v)).toList());
	}

	private CSVFormat buildCsvFormat(List<String> headers) {
		return CSVFormat.DEFAULT.builder()
				.setHeader(headers.toArray(String[]::new))
				.setRecordSeparator("\n")
				.setSkipHeaderRecord(false)
				.build();
	}

	private ArrayList<Object> buildBaseRow(Transaction transaction, boolean isMultiSource, boolean isRtgs) {
		var row = new ArrayList<>();

		if (isMultiSource) {
			row.add(StringUtils.defaultString(transaction.getSourceAccount()));
		}

		if (isRtgs) {
			row.addAll(Arrays.asList(StringUtils.defaultString(transaction.getBeneficiaryBankName()),
					StringUtils.defaultString(transaction.getBeneficiaryAccount()),
					StringUtils.defaultString(transaction.getBeneficiaryName())));
		} else {
			row.add(StringUtils.isNotBlank(transaction.getBeneficiaryMsisdn())
					? transaction.getBeneficiaryMsisdn() : StringUtils.defaultString(transaction.getBeneficiaryAccount()));
		}

		row.addAll(Arrays.asList(StringUtils.defaultString(transaction.getNarration()), transaction.getAmount()));
		return row;
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateServiceRequestConfirmation(String clientId, String requestId) {

		var requestOptional = serviceRequestService.get(requestId);

		if (requestOptional.isEmpty()) {
			log.warn("Failed to locate service request with id: {} for client: {}", requestId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested service request");
		}

		var serviceRequest = requestOptional.get();

		//verify client ownership
		if (!serviceRequest.getClientId().equals(clientId)) {
			log.warn("Service request {} does not belong to client {}", requestId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested service request");
		}

		var participantOptional = participantService.get(clientId);
		var clientName = participantOptional.map(p -> p.getName()).orElse("Unknown Client");

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addServiceRequestDetails(document, serviceRequest, clientName);
			addServiceRequestFooter(document);
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating service request confirmation pdf", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateServiceRequestBatchConfirmation(String clientId, String batchId) {

		//getClientBatch enforces ownership via findFirstByIdAndClientId
		var batchOptional = serviceRequestBatchService.getClientBatch(clientId, batchId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate cash requests batch with id: {} for client: {}", batchId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested batch");
		}

		var batch = batchOptional.get();
		// The confirmation lists only the APPROVED instructions — any rejected during review are not being
		// processed, so they don't belong on the proof Cash Management acts from.
		var instructions = serviceRequestBatchService.listBatchInstructions(batchId).stream()
				.filter(instruction -> instruction.getStatus() == TranStatus.COMPLETED)
				.toList();
		var clientName = participantService.get(clientId).map(p -> p.getName()).orElse("Unknown Client");

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addServiceRequestBatchDetails(document, batch, clientName, instructions);
			addServiceRequestFooter(document);
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating cash requests batch confirmation pdf", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateServiceRequestBatchDetailedReport(String clientId, String batchId) {

		//getClientBatch enforces ownership via findFirstByIdAndClientId
		var batchOptional = serviceRequestBatchService.getClientBatch(clientId, batchId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate cash requests batch with id: {} for client: {}", batchId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested batch");
		}

		var batch = batchOptional.get();
		var instructions = serviceRequestBatchService.listBatchInstructions(batchId);
		var currency = String.valueOf(batch.getCurrency());
		var metaDateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy HH:mm:ss");

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), CSVFormat.DEFAULT)) {

			// Metadata header — mirrors generateCsvReport's layout
			printSafeRecord(csvPrinter, "Batch Reference:", batch.getReference());
			printSafeRecord(csvPrinter, "Source Account:", batch.getSourceAccount());
			printSafeRecord(csvPrinter, "Fee Account:", batch.getFeeAccount());
			csvPrinter.printRecord("Number of Instructions:", instructions.size());
			csvPrinter.printRecord("Generated:", LocalDateTime.now().format(metaDateFormatter));
			csvPrinter.println();

			csvPrinter.printRecord("Reference", "Amount", "Currency", "Narration", "Details", "Status");
			for (var instruction : instructions) {
				printSafeRecord(csvPrinter,
						StringUtils.defaultString(instruction.getReference()),
						instruction.getAmount(),
						currency,
						StringUtils.defaultString(instruction.getNarration()),
						StringUtils.defaultString(instruction.getDetails()),
						instruction.getStatus() == null ? "" : instruction.getStatus().name());
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
	}

	@SneakyThrows
	public ByteArrayInputStream generatePdfReport(StatementDto statementDto) {

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		String fileName = "Account Statement";
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};
		List<String> columnNames = Arrays.asList("Date", "Description", "Reference", "Debit", "Credit", "Balance");

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addDocTitle(document, statementDto.getAccountDetails(), statementDto.getStartDate(),
					statementDto.getEndDate(), statementDto.getGeneratedDate());
			createTable(document, columnNames, statementDto.getTransactions(),
					statementDto.getAccountDetails().getCurrency());
			addStatementFooter(document, fileName);
			document.close();

			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating pdf report ", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service currently not available, " +
					"please try again later");
		}
	}

	@SneakyThrows
	public ByteArrayInputStream generateCsvReport(StatementDto statementDto) {

		var accountDetails = statementDto.getAccountDetails();
		var accountNumber = accountDetails.getAccountNumber();

		if (isMsisdn(accountDetails.getMobileNumber())
				&& accountDetails.getAccountNumber().startsWith("300")) {
			accountNumber = accountDetails.getMobileNumber();
		}

		var formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
		var metaDateFormatter = DateTimeFormatter.ofPattern("dd MMMM yyyy HH:mm:ss");
		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), CSVFormat.DEFAULT)) {

			// Metadata Header
			printSafeRecord(csvPrinter, "Customer: ", String.format("%s %s",
					WordUtils.capitalizeFully(accountDetails.getFirstName()),
					WordUtils.capitalizeFully(accountDetails.getLastName())));
			printSafeRecord(csvPrinter, "Account Number: ", accountNumber);
			csvPrinter.printRecord("Account Currency: ", accountDetails.getCurrency());
			csvPrinter.printRecord("Statement Start Date:", statementDto.getStartDate().format(metaDateFormatter));
			csvPrinter.printRecord("Statement End Date:", statementDto.getEndDate().format(metaDateFormatter));
			csvPrinter.printRecord("Generated Date", statementDto.getGeneratedDate().format(metaDateFormatter));
			csvPrinter.println();

			csvPrinter.printRecord("Date", "Description", "Reference", "Debit", "Credit", "Balance");

			for (var tran : statementDto.getTransactions()) {
				printSafeRecord(csvPrinter,
						formatter.format(tran.getTransactionDate()),
						getDisplayText(tran.getNarration()),
						getDisplayText(tran.getReference()),
						formatStatementAmount(tran.getDebitAmount()),
						formatStatementAmount(tran.getCreditAmount()),
						formatStatementAmount(tran.getBalance())
				);
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
	}

	private static final BaseColor BRAND_NAVY = new BaseColor(19, 41, 75);
	private static final Font PDF_TITLE_FONT      = new Font(Font.FontFamily.TIMES_ROMAN, 18, Font.BOLD,   BRAND_NAVY);
	private static final Font PDF_SUBTITLE_FONT   = new Font(Font.FontFamily.TIMES_ROMAN, 12, Font.BOLD,   BRAND_NAVY);
	private static final Font PDF_BODY_FONT       = new Font(Font.FontFamily.TIMES_ROMAN, 10, Font.NORMAL, BRAND_NAVY);
	private static final Font PDF_TABLE_HEADER    = new Font(Font.FontFamily.TIMES_ROMAN, 10, Font.BOLD,   BaseColor.WHITE);
	private static final Font PDF_TABLE_CELL      = new Font(Font.FontFamily.TIMES_ROMAN, 9,  Font.NORMAL, BRAND_NAVY);

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateApprovalTierProfile(String clientId) {

		var participant = participantService.findByIdAndValidate(clientId);
		var tiers = approvalTierService.getTiers(clientId);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);

			Paragraph title = new Paragraph("Approval Levels Profile", PDF_TITLE_FONT);
			title.setAlignment(Element.ALIGN_CENTER);
			title.setSpacingBefore(10);
			title.setSpacingAfter(6);
			document.add(title);

			Paragraph subtitle = new Paragraph(participant.getName(), PDF_SUBTITLE_FONT);
			subtitle.setAlignment(Element.ALIGN_CENTER);
			subtitle.setSpacingAfter(12);
			document.add(subtitle);

			Paragraph summary = new Paragraph(
					"Approval Levels Configured: " + tiers.size() + " of 5"
							+ "    |    Generated: "
							+ java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm")),
					PDF_BODY_FONT);
			summary.setAlignment(Element.ALIGN_CENTER);
			summary.setSpacingAfter(8);
			document.add(summary);

			Paragraph howItWorks = new Paragraph(
					"A payment is routed to the lowest approval level whose limit covers its amount "
							+ "and needs that level's number of approvals. Approvers at a HIGHER level may "
							+ "also approve it — each user holds exactly one approval level.",
					PDF_BODY_FONT);
			howItWorks.setAlignment(Element.ALIGN_CENTER);
			howItWorks.setSpacingAfter(18);
			document.add(howItWorks);

			for (var tier : tiers) {
				Paragraph tierHeader = new Paragraph(
						"Level " + tier.getTierLevel() + " — " + (tier.getName() == null ? "" : tier.getName()),
						PDF_SUBTITLE_FONT);
				tierHeader.setSpacingBefore(8);
				tierHeader.setSpacingAfter(4);
				document.add(tierHeader);

				Paragraph requiredLine = new Paragraph(
						"Approvals required: " + tier.getRequiredApprovals()
								+ " (from this level or higher)", PDF_BODY_FONT);
				requiredLine.setSpacingAfter(4);
				document.add(requiredLine);

				PdfPTable limitsTable = new PdfPTable(2);
				limitsTable.setWidthPercentage(60);
				limitsTable.setHorizontalAlignment(Element.ALIGN_LEFT);
				addTableHeaderCell(limitsTable, "Currency");
				addTableHeaderCell(limitsTable, "Max Amount");
				if (tier.getLimits() != null) {
					// limits is a Set — sort for a stable currency order on the report
					tier.getLimits().stream()
							.sorted(Comparator.comparing(l -> l.getCurrency().toString()))
							.forEach(l -> {
								addTableBodyCell(limitsTable, l.getCurrency().toString());
								addTableBodyCell(limitsTable, l.getMaxAmount().toPlainString());
							});
				}
				document.add(limitsTable);

				Paragraph approversLabel = new Paragraph("Authorised approvers:", PDF_BODY_FONT);
				approversLabel.setSpacingBefore(6);
				approversLabel.setSpacingAfter(4);
				document.add(approversLabel);

				PdfPTable approversTable = new PdfPTable(2);
				approversTable.setWidthPercentage(80);
				approversTable.setHorizontalAlignment(Element.ALIGN_LEFT);
				addTableHeaderCell(approversTable, "Name");
				addTableHeaderCell(approversTable, "Email");
				if (tier.getMembers() != null) {
					tier.getMembers().forEach(u -> {
						addTableBodyCell(approversTable, ServiceUtils.displayName(u));
						addTableBodyCell(approversTable, u.getEmail() == null ? "—" : u.getEmail());
					});
				}
				document.add(approversTable);
			}

			document.close();
			return new ByteArrayInputStream(outputStream.toByteArray());

		} catch (DocumentException e) {
			log.error("Error generating approval tier profile PDF ", e);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
					"Service currently not available, please try again later");
		}
	}

	private void addTableHeaderCell(PdfPTable table, String text) {
		PdfPCell cell = new PdfPCell(new Phrase(text, PDF_TABLE_HEADER));
		cell.setBackgroundColor(BRAND_NAVY);
		cell.setHorizontalAlignment(Element.ALIGN_LEFT);
		cell.setPadding(4);
		table.addCell(cell);
	}

	private void addTableBodyCell(PdfPTable table, String text) {
		PdfPCell cell = new PdfPCell(new Phrase(text, PDF_TABLE_CELL));
		cell.setHorizontalAlignment(Element.ALIGN_LEFT);
		cell.setPadding(4);
		table.addCell(cell);
	}
}
