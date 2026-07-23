package zw.co.innbucks.online.banking.jobs;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.ActivityReportCsvHeader;
import zw.co.innbucks.online.banking.domain.enums.PayrollReportCsvHeader;
import zw.co.innbucks.online.banking.domain.enums.ReconReportCsvHeader;
import zw.co.innbucks.online.banking.domain.enums.RtgsReportCsvHeader;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.enums.TransactionSummaryReportCsvHeader;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@Profile({"prod"})
@AllArgsConstructor
public class ReportsProcessor {

	private final NotificationService notificationService;
	private final TransactionService  transactionService;
	private final ServiceConfig       serviceConfig;

	// RTGS reports run on weekdays at 08:00, 10:00 and 12:15. Each run is cumulative
	// from the previous weekday's 12:10 PM cut-off up to the run's own snapshot time,
	// so the team sees a growing float position through the morning.

	@Scheduled(cron = "0 0 8 * * MON-FRI")
	public void morningRtgsReport() {

		var endDateTime = LocalDateTime.now().with(LocalTime.of(8, 0));
		processReportExtract(previousWeekdayCutoff(endDateTime), endDateTime);
	}

	@Scheduled(cron = "0 0 10 * * MON-FRI")
	public void midMorningRtgsReport() {

		var endDateTime = LocalDateTime.now().with(LocalTime.of(10, 0));
		processReportExtract(previousWeekdayCutoff(endDateTime), endDateTime);
	}

	@Scheduled(cron = "0 15 12 * * MON-FRI")
	public void endOfDayRtgsReport() {

		var endDateTime = LocalDateTime.now().with(LocalTime.of(12, 10));
		processReportExtract(previousWeekdayCutoff(endDateTime), endDateTime);
	}

	/**
	 * Returns the 12:10 PM cut-off of the previous weekday, used as the anchor for all
	 * intra-day RTGS reports. Monday rolls back to Friday so the weekend gap is covered.
	 */
	private LocalDateTime previousWeekdayCutoff(LocalDateTime reference) {
		var daysBack = reference.getDayOfWeek() == DayOfWeek.MONDAY ? 3 : 1;
		return reference.minus(daysBack, ChronoUnit.DAYS).with(LocalTime.of(12, 10));
	}

	@Scheduled(cron = "0 0 6 * * *")
	public void dailyPayrollReportExtract() {

		var yesterdayDate = LocalDate.now().minusDays(1);
		var startDateTime = yesterdayDate.atStartOfDay();
		var endDateTime = yesterdayDate.atTime(LocalTime.MAX);

		log.info("Daily Payroll report extract generation has started");

		try {
			var transactions = transactionService.getPayrollTransactions(startDateTime, endDateTime);
			try (var out = new ByteArrayOutputStream();
			     var csvPrinter = new CSVPrinter(new PrintWriter(out),
					     CSVFormat.DEFAULT.builder().setHeader(PayrollReportCsvHeader.class).build())) {

				var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");
				transactions.stream()
						.forEach(tran -> {
							var beneficiaryBank = isExternalBankTransfer(tran) ? tran.getBeneficiaryBankName() : "InnBucks";

							try {
								csvPrinter.printRecord(
										tran.getProcessed().format(formatter),
										StringUtils.defaultString(tran.getSourceAccountName(), ""),
										tran.getExtendedType(),
										tran.getCurrency(),
										tran.getAmount(),
										beneficiaryBank,
										tran.getBeneficiaryAccount(),
										tran.getReference()
								);
							} catch (IOException e) {
								log.error("Error generating payroll report ", e);
							}
						});

				csvPrinter.flush();
				var exportData = new ByteArrayInputStream(out.toByteArray());
				var subject = String.format("Online Banking Payroll Transactions - %s", yesterdayDate);
				var attachmentName = String.format("Payroll-%s-Transactions-Extract.csv", yesterdayDate);
				var emailText = "Please find the attached report";
				notificationService.sendEmail(serviceConfig.getPayrollReportRecipients().toArray(new String[0]),
						serviceConfig.getPayrollReportCcRecipients().toArray(new String[0]),
						new String[]{}, subject, emailText, exportData, attachmentName);

			} catch (Exception e) {
				log.error("Error generating report ", e);
			}

		} catch (Exception e) {
			log.error("Error processing daily payroll report ", e);
		}

		log.info("Daily Payroll report extract generation has completed");
	}

	@Scheduled(cron = "0 0 7 1 * *")
	public void monthlyPayrollReportExtract() {

		log.info("Monthly Payroll report extract generation has started");

		try {
			var previousMonth = YearMonth.now().minusMonths(1);
			var startDateTime = previousMonth.atDay(1).atStartOfDay();
			var endDateTime = previousMonth.atEndOfMonth().atTime(LocalTime.MAX);
			var monthYear = previousMonth.format(DateTimeFormatter.ofPattern("MMMM-yyyy"));

			var transactions = transactionService.getPayrollTransactions(startDateTime, endDateTime);
			try (var out = new ByteArrayOutputStream();
			     var csvPrinter = new CSVPrinter(new PrintWriter(out),
					     CSVFormat.DEFAULT.builder().setHeader(PayrollReportCsvHeader.class).build())) {

				var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");
				transactions.stream()
						.forEach(tran -> {
							var beneficiaryBank = isExternalBankTransfer(tran) ? tran.getBeneficiaryBankName() : "InnBucks";

							try {
								csvPrinter.printRecord(
										tran.getProcessed().format(formatter),
										StringUtils.defaultString(tran.getSourceAccountName(), ""),
										tran.getExtendedType(),
										tran.getCurrency(),
										tran.getAmount(),
										beneficiaryBank,
										tran.getBeneficiaryAccount(),
										tran.getReference()
								);
							} catch (IOException e) {
								log.error("Error generating monthly payroll report ", e);
							}
						});

				csvPrinter.flush();
				var exportData = new ByteArrayInputStream(out.toByteArray());
				var subject = String.format("Online Banking Monthly Payroll Transactions - %s", monthYear);
				var attachmentName = String.format("Payroll-Monthly-%s-Transactions-Extract.csv", monthYear);
				var emailText = "Please find the attached monthly payroll report";
				notificationService.sendEmail(serviceConfig.getPayrollReportRecipients().toArray(new String[0]),
						serviceConfig.getPayrollReportCcRecipients().toArray(new String[0]),
						new String[]{}, subject, emailText, exportData, attachmentName);

			} catch (Exception e) {
				log.error("Error generating monthly payroll report ", e);
			}

		} catch (Exception e) {
			log.error("Error processing monthly payroll report ", e);
		}

		log.info("Monthly Payroll report extract generation has completed");
	}

	@Scheduled(cron = "0 30 6 * * *")
	public void dailyTransactionsExtract() {

		var yesterdayDate = LocalDate.now().minusDays(1);
		var startDateTime = yesterdayDate.atStartOfDay();
		var endDateTime = yesterdayDate.atTime(LocalTime.MAX);

		log.info("Daily transaction report extract generation has started");

		try {
			var transactions = transactionService.getProcessedTransactions(startDateTime, endDateTime);

			try (var out = new ByteArrayOutputStream();
			     var csvPrinter = new CSVPrinter(new PrintWriter(out),
					     CSVFormat.DEFAULT.builder().setHeader(ReconReportCsvHeader.class).build())) {

				var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");
				transactions.stream()
						.forEach(tran -> {

							var beneficiaryBank = isExternalBankTransfer(tran) ?
									tran.getBeneficiaryBankName() : "InnBucks";

							try {
								csvPrinter.printRecord(
										tran.getProcessed().format(formatter),
										tran.getExtendedType(),
										tran.getSourceAccount(),
										tran.getCurrency(),
										tran.getAmount(),
										beneficiaryBank,
										tran.getBeneficiaryAccount(),
										tran.getNarration(),
										tran.getReference(),
										// An entry of a bulk-debited basket carries its own system_reference AND
										// the shared reference of the one debit that funded it — recon needs both
										// to tie N payments back to a single line on the customer's statement.
										// ONLY a genuine bulk-debit child (DebitMode.BULK with a batch) gets a value:
										// for a standalone two-leg wallet transfer debitReference holds the DEBIT
										// LEG's upstream reference, which is NOT a bulk reference and must never
										// masquerade as one here. Blank for anything not funded by a basket debit.
										isBulkDebitChild(tran) ? StringUtils.defaultString(tran.getDebitReference()) : "",
										// What the OTHER side calls this payment — the ZimSwitch RRN for a
										// ZIPIT, the provider's reference for a utility payment. Recon matches
										// our row against theirs by this; our own reference means nothing to
										// them. Blank for a payment that never left us.
										StringUtils.defaultString(tran.getUpstreamReference()),
										tran.getResponseCode(),
										tran.getResponseDescription()
								);
							} catch (IOException e) {
								log.error("Error generating transaction report ", e);
							}
						});

				csvPrinter.flush();
				var exportData = new ByteArrayInputStream(out.toByteArray());
				var subject = String.format("Online Banking Transactions - %s", yesterdayDate);
				var attachmentName = String.format("%s-Transactions-Extract.csv", yesterdayDate);
				var emailText = "Please find the attached report";
				notificationService.sendEmail(serviceConfig.getTransactionsReportRecipients().toArray(new String[0]),
						serviceConfig.getTransactionsReportCcRecipients().toArray(new String[0]),
						new String[]{}, subject, emailText, exportData, attachmentName);

			} catch (Exception e) {
				log.error("Error generating report ", e);
			}

		} catch (Exception e) {
			log.error("Error processing daily payroll report ", e);
		}

		log.info("Daily transaction report extract generation has completed");
	}

	private void generateAndSendReport(Currency currency, List<Transaction> transactions) {

		try (var out = new ByteArrayOutputStream();
		     var csvPrinter = new CSVPrinter(new PrintWriter(out),
				     CSVFormat.DEFAULT.builder().setHeader(RtgsReportCsvHeader.class).build())) {

			var formatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");
			transactions.stream()
					.forEach(tran -> {
						try {
							csvPrinter.printRecord(
									tran.getProcessed().format(formatter),
									StringUtils.defaultString(tran.getSourceAccountName(), ""),
									tran.getSourceAccount(),
									tran.getCurrency(),
									tran.getAmount(),
									tran.getBeneficiaryBankName(),
									tran.getBeneficiaryAccount(),
									tran.getBeneficiaryName(),
									tran.getNarration(),
									tran.getReference()
							);
						} catch (IOException e) {
							log.error("Error generating report ", e);
						}
					});

			csvPrinter.flush();
			var exportData = new ByteArrayInputStream(out.toByteArray());
			var subject = String.format("Online Banking RTGS %s Transactions - %s", currency.name(), LocalDate.now());
			var attachmentName = String.format("RTGS-%s-Transactions-Extract-%s.csv", currency.name(),
					LocalDate.now());
			var emailText = "Please find the attached report";
			notificationService.sendEmail(serviceConfig.getRtgsReportRecipients().toArray(new String[0]),
					serviceConfig.getRtgsReportCcRecipients().toArray(new String[0]),
					new String[]{}, subject, emailText, exportData, attachmentName);

		} catch (Exception e) {
			log.error("Error generating report ", e);
		}

	}

	private void processReportExtract(LocalDateTime startDateTime, LocalDateTime endDateTime) {

		log.info("Daily RTGS report extract generation has started");

		try {

			var transactions = transactionService.getTransactions(TranType.TRANSFER, ExtendedType.RTGS,
					startDateTime.plusNanos(1), endDateTime);

			var transByCurrency = transactions.stream().collect(Collectors.groupingBy(Transaction::getCurrency));
			transByCurrency.forEach(this::generateAndSendReport);

			if (!transByCurrency.containsKey(Currency.USD)) {
				generateAndSendReport(Currency.USD, new ArrayList<>());
			}

			if (!transByCurrency.containsKey(Currency.ZWG)) {
				generateAndSendReport(Currency.ZWG, new ArrayList<>());
			}

		} catch (Exception e) {
			log.error("Error processing daily report ", e);
		}

		log.info("Daily RTGS report extract generation has completed");
	}

	@Scheduled(cron = "0 45 6 * * MON")
	public void weeklyPrivateBankingUsageReport() {

		log.info("Weekly online banking activity report generation has started");

		try {
			var accountType = "MPA";
			var transactions = transactionService.getOnlineBankingActivity(accountType);

			try (var out = new ByteArrayOutputStream();
			     var csvPrinter = new CSVPrinter(new PrintWriter(out),
					     CSVFormat.DEFAULT.builder().setHeader(ActivityReportCsvHeader.class).build())) {

				transactions
						.forEach(tran -> {
							try {
								csvPrinter.printRecord(
										tran.getAccountNumber(),
										tran.getName(),
										tran.getEmail(),
										tran.getMobileNumber(),
										tran.getRegisteredOn(),
										tran.getLastLoginOn(),
										tran.getLastTransactionOn()
								);
							} catch (IOException e) {
								log.error("Error generating online banking activity report ", e);
							}
						});

				csvPrinter.flush();
				var exportData = new ByteArrayInputStream(out.toByteArray());
				var subject = String.format("Online Banking %s Activity - %s", accountType, LocalDate.now());
				var attachmentName = String.format("Online-Banking-%s-Activity-%s.csv", accountType, LocalDate.now());
				var emailText = "Please find the attached report";
				notificationService.sendEmail(serviceConfig.getPrivateBankingActivityReportRecipients().toArray(new String[0]),
						serviceConfig.getPrivateBankingActivityReportCcRecipients().toArray(new String[0]),
						new String[]{},
						subject, emailText, exportData, attachmentName);

			} catch (Exception e) {
				log.error("Error generating report ", e);
			}

		} catch (Exception e) {
			log.error("Error processing weekly online banking activity report ", e);
		}

		log.info("Weekly online banking activity report generation has completed");
	}

	@Scheduled(cron = "0 0 5 1 * *")
	public void monthlyTransactionSummaryReport() {

		log.info("Monthly transaction summary report generation has started");

		try {
			var previousMonth = YearMonth.now().minusMonths(1);
			var startDate = previousMonth.atDay(1).atStartOfDay();
			var endDate = previousMonth.atEndOfMonth().plusDays(1).atStartOfDay();
			var monthYear = previousMonth.format(DateTimeFormatter.ofPattern("MMMM-yyyy"));

			var summaries = transactionService.getTransactionSummary(startDate, endDate);

			try (var out = new ByteArrayOutputStream();
			     var csvPrinter = new CSVPrinter(new PrintWriter(out),
					     CSVFormat.DEFAULT.builder().setHeader(TransactionSummaryReportCsvHeader.class).build())) {

				summaries.forEach(summary -> {
					try {
						csvPrinter.printRecord(
								summary.getType(),
								summary.getCurrency(),
								summary.getTotalAmount(),
								summary.getCount(),
								summary.getImttWaiverReason()
						);
					} catch (IOException e) {
						log.error("Error generating transaction summary report ", e);
					}
				});

				csvPrinter.flush();
				var exportData = new ByteArrayInputStream(out.toByteArray());
				var subject = String.format("Online Banking Transaction Summary - %s", monthYear);
				var attachmentName = String.format("Transaction-Summary-%s.csv", monthYear);
				var emailText = "Please find the attached monthly transaction summary report";
				notificationService.sendEmail(serviceConfig.getTransactionSummaryReportRecipients().toArray(new String[0]),
						serviceConfig.getTransactionSummaryReportCcRecipients().toArray(new String[0]),
						new String[]{},
						subject, emailText, exportData, attachmentName);

			} catch (Exception e) {
				log.error("Error generating transaction summary report ", e);
			}

		} catch (Exception e) {
			log.error("Error processing monthly transaction summary report ", e);
		}

		log.info("Monthly transaction summary report generation has completed");
	}

	/**
	 * True for transfers that leave InnBucks to another bank (RTGS, ZIPIT) — their beneficiary bank is
	 * a real external institution and is reported as such; all other types settle within InnBucks.
	 */
	private static boolean isExternalBankTransfer(zw.co.innbucks.online.banking.domain.model.Transaction tran) {
		return tran.getExtendedType() == ExtendedType.RTGS || tran.getExtendedType() == ExtendedType.ZIPIT;
	}

	/**
	 * True only when the entry was funded by a basket's single bulk debit, in which case debitReference is
	 * the shared bulk-debit reference. For a standalone transfer it is empty; for a standalone two-leg wallet
	 * transfer it is the DEBIT LEG's upstream reference — neither is a bulk reference, so the recon report's
	 * bulk_debit_reference column stays blank for them.
	 */
	private static boolean isBulkDebitChild(Transaction tran) {
		return DebitMode.BULK == tran.getDebitMode() && StringUtils.isNotBlank(tran.getBatchId());
	}
}
