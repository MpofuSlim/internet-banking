package zw.co.innbucks.online.banking.service.impl;

import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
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
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.CacheService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static zw.co.innbucks.core.util.Util.isMsisdn;
import static zw.co.innbucks.online.banking.util.FileUtils.addBatchDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addBatchReportFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addDocTitle;
import static zw.co.innbucks.online.banking.util.FileUtils.addLogo;
import static zw.co.innbucks.online.banking.util.FileUtils.addServiceRequestDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addServiceRequestFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addStatementFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addTransactionDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addTransactionFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.createTable;
import static zw.co.innbucks.online.banking.util.FileUtils.getFile;
import static zw.co.innbucks.online.banking.util.WebUtil.formatStatementAmount;
import static zw.co.innbucks.online.banking.util.WebUtil.getDisplayText;

@Slf4j
@Service
public class FileExportServiceImpl implements FileExportService {

	final CacheService          cacheService;
	final BatchService          batchService;
	final TransactionService    transactionService;
	final ParticipantService    participantService;
	final ServiceRequestService serviceRequestService;

	public FileExportServiceImpl(CacheService cacheService, @Lazy BatchService batchService,
	                             @Lazy TransactionService transactionService,
	                             ParticipantService participantService,
	                             @Lazy ServiceRequestService serviceRequestService) {

		this.cacheService = cacheService;
		this.batchService = batchService;
		this.transactionService = transactionService;
		this.participantService = participantService;
		this.serviceRequestService = serviceRequestService;
	}

	@Override
	public ByteArrayInputStream generateAccountStatement(String accountId, String reference, ReportType reportType) {

		Optional<StatementDto> optionalStatementDto = cacheService.getFullStatement(reference);

		if (optionalStatementDto.isEmpty()) {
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

		var batchOptional = batchService.getClientBatch(clientId, batchId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate requested batch id {} for client with reference: {}", batchId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested batch");
		}

		var batch = batchOptional.get();
		var failedTransactions = transactionService.getClientBatchTransactions(clientId, batchId);

		boolean isMultiSource = batch.isMultiSourceAccount();
		boolean isRtgs = BatchType.RTGS_TRANSFER == batch.getType();

		var headers = new ArrayList<String>();
		if (isMultiSource) headers.add("source_account");
		if (isRtgs) {
			headers.addAll(List.of("beneficiary_bank", "beneficiary_account", "beneficiary_name"));
		} else {
			headers.add("beneficiary_account");
		}
		headers.addAll(List.of("narration", "amount", "reference", "response_description", "processed_on"));

		var csvFormat = CSVFormat.DEFAULT.builder()
				.setHeader(headers.toArray(String[]::new))
				.setRecordSeparator("\n")
				.setSkipHeaderRecord(false)
				.build();

		var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : failedTransactions) {
				var processedDate = Objects.nonNull(transaction.getProcessed())
						? transaction.getProcessed().format(formatter)
						: transaction.getUpdated().format(formatter);

				var row = new ArrayList<>();
				if (isMultiSource) row.add(transaction.getSourceAccount());
				if (isRtgs) {
					row.addAll(List.of(transaction.getBeneficiaryBankName(), transaction.getBeneficiaryAccount(),
							transaction.getBeneficiaryName()));
				} else {
					row.add(StringUtils.isNotBlank(transaction.getBeneficiaryMsisdn())
							? transaction.getBeneficiaryMsisdn() : transaction.getBeneficiaryAccount());
				}
				row.addAll(List.of(transaction.getNarration(), transaction.getAmount(),
						transaction.getReference(), transaction.getResponseDescription(), processedDate));
				csvPrinter.printRecord(row);
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
	}

	@Override
	@SneakyThrows
	public ByteArrayInputStream generateFailedPaymentsExtract(String clientId, String batchId) {

		var batchOptional = batchService.getClientBatch(clientId, batchId);

		if (batchOptional.isEmpty()) {
			log.warn("Failed to locate requested batch id {} for client with reference: {}", batchId, clientId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested batch");
		}

		var batch = batchOptional.get();
		var failedTransactions = transactionService.getClientFailedBatchTransactions(clientId, batchId);
		boolean isMultiSource = batch.isMultiSourceAccount();
		boolean isRtgs = BatchType.RTGS_TRANSFER == batch.getType();

		var headers = new ArrayList<String>();
		if (isMultiSource) headers.add("source_account");
		if (isRtgs) {
			headers.addAll(List.of("beneficiary_bank", "beneficiary_account", "beneficiary_name"));
		} else {
			headers.add("beneficiary_account");
		}
		headers.addAll(List.of("narration", "amount"));

		var csvFormat = CSVFormat.DEFAULT.builder()
				.setHeader(headers.toArray(String[]::new))
				.setRecordSeparator("\n")
				.setSkipHeaderRecord(false)
				.build();

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : failedTransactions) {
				var row = new ArrayList<>();
				if (isMultiSource) row.add(transaction.getSourceAccount());
				if (isRtgs) {
					row.addAll(List.of(transaction.getBeneficiaryBankName(), transaction.getBeneficiaryAccount(),
							transaction.getBeneficiaryName()));
				} else {
					row.add(StringUtils.isNotBlank(transaction.getBeneficiaryMsisdn())
							? transaction.getBeneficiaryMsisdn() : transaction.getBeneficiaryAccount());
				}
				row.addAll(List.of(transaction.getNarration(), transaction.getAmount()));
				csvPrinter.printRecord(row);
			}

			csvPrinter.flush();
			return new ByteArrayInputStream(out.toByteArray());
		}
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
			csvPrinter.printRecord("Customer: ", String.format("%s %s",
					WordUtils.capitalizeFully(accountDetails.getFirstName()),
					WordUtils.capitalizeFully(accountDetails.getLastName())));
			csvPrinter.printRecord("Account Number: ", accountNumber);
			csvPrinter.printRecord("Account Currency: ", accountDetails.getCurrency());
			csvPrinter.printRecord("Statement Start Date:", statementDto.getStartDate().format(metaDateFormatter));
			csvPrinter.printRecord("Statement End Date:", statementDto.getEndDate().format(metaDateFormatter));
			csvPrinter.printRecord("Generated Date", statementDto.getGeneratedDate().format(metaDateFormatter));
			csvPrinter.println();

			csvPrinter.printRecord("Date", "Description", "Reference", "Debit", "Credit", "Balance");

			for (var tran : statementDto.getTransactions()) {
				csvPrinter.printRecord(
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
}
