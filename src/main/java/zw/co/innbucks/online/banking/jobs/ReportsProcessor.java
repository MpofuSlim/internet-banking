package zw.co.innbucks.online.banking.jobs;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.online.banking.domain.enums.CsvHeader;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

@Slf4j
@Service
@AllArgsConstructor
public class ReportsProcessor {

	private final NotificationService notificationService;
	private final ParticipantService  participantService;
	private final TransactionService  transactionService;

	@Scheduled(cron = "0 5 13 * * MON-FRI")
	public void dailyReportExtract() {

		log.info("Daily report extract generation has started");

		try (ByteArrayOutputStream out = new ByteArrayOutputStream();
		     CSVPrinter csvPrinter = new CSVPrinter(new PrintWriter(out),
				     CSVFormat.DEFAULT.builder().setHeader(CsvHeader.class).build())) {

			LocalDateTime endDateTime = LocalDateTime.now().with(LocalTime.of(13, 0));

			LocalDateTime startDateTime;
			if (endDateTime.getDayOfWeek() == DayOfWeek.MONDAY) {
				// Set the start time to Friday at 1 PM
				startDateTime = endDateTime.minus(3, ChronoUnit.DAYS);
			} else {
				// Set the start time to 1 PM the previous day
				startDateTime = endDateTime.minus(1, ChronoUnit.DAYS);
			}

			var transactions = transactionService.getTransactions(TranType.TRANSFER, ExtendedType.RTGS,
					startDateTime, endDateTime);

			for (Transaction tran : transactions) {

				var participantOptional = participantService.get(tran.getClientId());
				var participantName = participantOptional.isPresent() ? participantOptional.get().getName() : "";

				DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss");
				csvPrinter.printRecord(
						tran.getProcessed().toLocalDate(), tran.getProcessed().toLocalTime().format(timeFormatter),
						participantName,
						tran.getSourceAccount(),
						tran.getCurrency(),
						TransactionUtil.getAmountInMajorCurrency(tran.getAmount()),
						tran.getBeneficiaryBankName(),
						tran.getBeneficiaryBankId(),
						tran.getBeneficiaryAccount(),
						tran.getBeneficiaryName(),
						tran.getNarration(),
						tran.getUpstreamReference()
				);
			}

			csvPrinter.flush();
			ByteArrayInputStream exportData = new ByteArrayInputStream(out.toByteArray());

			var subject = String.format("Online Banking RTGS Transactions - %s", LocalDate.now());
			String attachmentName = String.format("RTGS-Transactions-Extract-%s.csv", LocalDate.now());
			var emailText = "Please find the attached report";
			notificationService.sendEmail(new String[]{"operations@innbucks.co.zw", "retail@innbucks.co.zw"},
					new String[]{"perrence@innbucks.co.zw"}, subject, emailText, exportData, attachmentName);

		} catch (Exception e) {
			log.error("Error generating report ", e);
		}
	}
}
