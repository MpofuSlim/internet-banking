package zw.co.innbucks.online.banking.service;

import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.pdf.PdfWriter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.ReportType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static zw.co.innbucks.online.banking.util.FileUtils.addBatchDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addBatchReportFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addDocTitle;
import static zw.co.innbucks.online.banking.util.FileUtils.addLogo;
import static zw.co.innbucks.online.banking.util.FileUtils.addStatementFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.addTransactionDetails;
import static zw.co.innbucks.online.banking.util.FileUtils.addTransactionFooter;
import static zw.co.innbucks.online.banking.util.FileUtils.createTable;
import static zw.co.innbucks.online.banking.util.FileUtils.getFile;

@Slf4j
@Service
public class FileExportServiceImpl implements FileExportService {

	final CacheService       cacheService;
	final BatchService       batchService;
	final TransactionService transactionService;

	public FileExportServiceImpl(CacheService cacheService, @Lazy BatchService batchService,
	                             @Lazy TransactionService transactionService) {

		this.cacheService = cacheService;
		this.batchService = batchService;
		this.transactionService = transactionService;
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

		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.format("Requested report type: %s is not " +
				"supported", reportType));
	}

	@SneakyThrows
	@Override
	public ByteArrayInputStream generateTransactionConfirmation(String transactionId) {

		Optional<Transaction> transactionOptional = transactionService.get(transactionId);

		if (transactionOptional.isEmpty()) {
			log.warn("Failed to locate requested transaction with reference: {}", transactionId);
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to locate requested transaction");
		}

		//todo validate if tran is completed and successfully

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		Document document = new Document();
		Float[] logoImageScale = new Float[]{22.5F, 22.5F};

		try {
			PdfWriter.getInstance(document, outputStream);
			document.open();
			addLogo(document, getFile("static/img/bank-logo.jpeg"), logoImageScale);
			addTransactionDetails(document, transactionOptional.get());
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

		CSVFormat csvFormat;
		if (BatchType.RTGS_TRANSFER == batch.getType()) {
			csvFormat = CSVFormat.DEFAULT.builder()
					.setHeader("beneficiary_bank", "beneficiary_account", "beneficiary_name", "narration", "amount",
							"reference", "response_description", "processed_on")
					.setRecordSeparator("\n")
					.setSkipHeaderRecord(false)
					.build();
		} else {
			csvFormat = CSVFormat.DEFAULT.builder()
					.setHeader("beneficiary_account", "narration", "amount", "reference", "response_description",
							"processed_on")
					.setRecordSeparator("\n")
					.setSkipHeaderRecord(false)
					.build();
		}

		var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : failedTransactions) {
				if (BatchType.RTGS_TRANSFER == batch.getType()) {
					csvPrinter.printRecord(transaction.getBeneficiaryBankName(), transaction.getBeneficiaryAccount(),
							transaction.getBeneficiaryName(), transaction.getNarration(), transaction.getAmount(),
							transaction.getReference(), transaction.getResponseDescription(),
							transaction.getProcessed().format(formatter));
				} else {
					csvPrinter.printRecord(StringUtils.isNotBlank(transaction.getBeneficiaryMsisdn()) ?
									transaction.getBeneficiaryMsisdn() : transaction.getBeneficiaryAccount(),
							transaction.getNarration(), transaction.getAmount(),
							transaction.getReference(), transaction.getResponseDescription(),
							transaction.getProcessed().format(formatter));
				}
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

		CSVFormat csvFormat;
		if (BatchType.RTGS_TRANSFER == batch.getType()) {
			csvFormat = CSVFormat.DEFAULT.builder()
					.setHeader("beneficiary_bank", "beneficiary_account", "beneficiary_name", "narration", "amount")
					.setRecordSeparator("\n")
					.setSkipHeaderRecord(false)
					.build();
		} else {
			csvFormat = CSVFormat.DEFAULT.builder()
					.setHeader("beneficiary_account", "narration", "amount")
					.setRecordSeparator("\n")
					.setSkipHeaderRecord(false)
					.build();
		}

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out), csvFormat)) {

			for (var transaction : failedTransactions) {
				if (BatchType.RTGS_TRANSFER == batch.getType()) {
					csvPrinter.printRecord(transaction.getBeneficiaryBankName(), transaction.getBeneficiaryAccount(),
							transaction.getBeneficiaryName(), transaction.getNarration(), transaction.getAmount());
				} else {
					csvPrinter.printRecord(StringUtils.isNotBlank(transaction.getBeneficiaryMsisdn()) ?
									transaction.getBeneficiaryMsisdn() : transaction.getBeneficiaryAccount(),
							transaction.getNarration(), transaction.getAmount());
				}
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

}
