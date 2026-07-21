package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportsProcessorTest {

	@Mock private NotificationService notificationService;
	@Mock private TransactionService transactionService;
	@Mock private ServiceConfig serviceConfig;

	private ReportsProcessor processor;

	@Nested
	@DisplayName("previousWeekdayCutoff()")
	class Cutoff {

		@Test
		void mondayRollsBackToFridayAt1210PM() {
			processor = new ReportsProcessor(notificationService, transactionService, serviceConfig);
			LocalDateTime monday = LocalDateTime.of(2026, 4, 20, 8, 0); // Monday
			assertThat(monday.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);

			LocalDateTime cutoff = ReflectionTestUtils.invokeMethod(processor, "previousWeekdayCutoff", monday);

			assertThat(cutoff).isEqualTo(LocalDateTime.of(2026, 4, 17, 12, 10));
			assertThat(cutoff.getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
		}

		@ParameterizedTest(name = "{0} rolls back one day")
		@CsvSource({
				"TUESDAY,   2026-04-21T08:00, 2026-04-20T12:10",
				"WEDNESDAY, 2026-04-22T08:00, 2026-04-21T12:10",
				"THURSDAY,  2026-04-23T08:00, 2026-04-22T12:10",
				"FRIDAY,    2026-04-24T08:00, 2026-04-23T12:10"
		})
		void weekdayRollsBackOneDay(DayOfWeek weekday, String input, String expected) {
			processor = new ReportsProcessor(notificationService, transactionService, serviceConfig);
			LocalDateTime ref = LocalDateTime.parse(input);
			assertThat(ref.getDayOfWeek()).isEqualTo(weekday);

			LocalDateTime cutoff = ReflectionTestUtils.invokeMethod(processor, "previousWeekdayCutoff", ref);

			assertThat(cutoff).isEqualTo(LocalDateTime.parse(expected));
			assertThat(cutoff.toLocalTime()).isEqualTo(LocalTime.of(12, 10));
		}
	}

	@Nested
	@DisplayName("monthlyPayrollReportExtract()")
	class MonthlyPayroll {

		@BeforeEach
		void setUp() {
			processor = new ReportsProcessor(notificationService, transactionService, serviceConfig);
		}

		@Test
		void pullsPreviousMonthDateRangeAndEmailsCsv() {
			YearMonth previous = YearMonth.now().minusMonths(1);
			LocalDateTime expectedStart = previous.atDay(1).atStartOfDay();
			LocalDateTime expectedEnd = previous.atEndOfMonth().atTime(LocalTime.MAX);

			when(transactionService.getPayrollTransactions(any(LocalDateTime.class), any(LocalDateTime.class)))
					.thenReturn(Collections.emptyList());
			when(serviceConfig.getPayrollReportRecipients()).thenReturn(List.of("ops@innbucks.co.zw"));
			when(serviceConfig.getPayrollReportCcRecipients()).thenReturn(Collections.emptyList());

			processor.monthlyPayrollReportExtract();

			verify(transactionService).getPayrollTransactions(eq(expectedStart), eq(expectedEnd));

			ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
			ArgumentCaptor<String> attachmentName = ArgumentCaptor.forClass(String.class);
			verify(notificationService).sendEmail(
					any(String[].class), any(String[].class), any(String[].class),
					subject.capture(), anyString(), any(ByteArrayInputStream.class), attachmentName.capture());

			String monthYear = previous.format(DateTimeFormatter.ofPattern("MMMM-yyyy"));
			assertThat(subject.getValue()).contains("Monthly Payroll").contains(monthYear);
			assertThat(attachmentName.getValue())
					.startsWith("Payroll-Monthly-" + monthYear)
					.endsWith(".csv");
		}
	}

	@Nested
	@DisplayName("dailyTransactionsExtract() — the recon report")
	class DailyTransactionsExtract {

		// Recon reconciles N individual payments against the ONE bulk debit that funded them, so every row
		// must carry BOTH references: the entry's own system_reference and the basket's bulk_debit_reference.
		// Asserted on the emitted CSV, not the model, because the header enum and the printRecord() argument
		// order are two separate lists — a column added to one and not the other silently shifts every value
		// in the file one place to the left.
		@Test
		void everyRowCarriesItsOwnReferenceAndTheBulkDebitThatFundedIt() {
			processor = new ReportsProcessor(notificationService, transactionService, serviceConfig);

			var child = TestFixtures.transferTransaction();
			child.setProcessed(LocalDateTime.of(2026, 7, 10, 9, 30));
			child.setReference("CHILD-REF-1");
			child.setDebitMode(DebitMode.BULK);           // funded by the one basket debit
			child.setDebitReference("BULK-DEBIT-REF");
			child.setUpstreamReference("RRN-12345678");   // what ZimSwitch calls this payment
			child.setBatchId("batch-1");

			var standalone = TestFixtures.transferTransaction();
			standalone.setProcessed(LocalDateTime.of(2026, 7, 10, 9, 31));
			standalone.setReference("SOLO-REF-1");
			standalone.setDebitReference(null);       // not part of a basket
			standalone.setUpstreamReference(null);    // never left us / upstream never answered

			// A standalone (non-bulk) two-leg wallet transfer: debitReference holds the DEBIT LEG's upstream
			// reference (here the bank leg's batchId:serialId), NOT a bulk reference. It must NOT leak into
			// the bulk_debit_reference column just because the field is populated.
			var walletTransfer = TestFixtures.transferTransaction();
			walletTransfer.setProcessed(LocalDateTime.of(2026, 7, 10, 9, 32));
			walletTransfer.setExtendedType(ExtendedType.BANK_TO_WALLET);
			walletTransfer.setReference("OB-WALLET-1");
			walletTransfer.setDebitReference("7470:296755");                 // debit-leg upstream, not a bulk ref
			walletTransfer.setUpstreamReference("veengu-credit-id-9876");    // credit-leg upstream

			when(transactionService.getProcessedTransactions(any(), any()))
					.thenReturn(List.of(child, standalone, walletTransfer));
			when(serviceConfig.getTransactionsReportRecipients()).thenReturn(List.of("recon@innbucks.co.zw"));
			when(serviceConfig.getTransactionsReportCcRecipients()).thenReturn(Collections.emptyList());

			processor.dailyTransactionsExtract();

			ArgumentCaptor<ByteArrayInputStream> csv = ArgumentCaptor.forClass(ByteArrayInputStream.class);
			verify(notificationService).sendEmail(any(String[].class), any(String[].class), any(String[].class),
					anyString(), anyString(), csv.capture(), anyString());

			String[] lines = new String(csv.getValue().readAllBytes(), StandardCharsets.UTF_8).split("\\R");
			List<String> header = List.of(lines[0].split(","));
			int systemRef = header.indexOf("system_reference");
			int bulkRef = header.indexOf("bulk_debit_reference");
			int upstreamRef = header.indexOf("upstream_reference");

			assertThat(bulkRef).as("recon needs the bulk reference in the file").isNotNegative();
			assertThat(upstreamRef)
					.as("recon matches our row against the switch's by the upstream reference (the RRN)")
					.isNotNegative();

			String[] childRow = lines[1].split(",");
			assertThat(childRow[systemRef]).isEqualTo("CHILD-REF-1");
			assertThat(childRow[bulkRef]).isEqualTo("BULK-DEBIT-REF");
			assertThat(childRow[upstreamRef]).isEqualTo("RRN-12345678");

			// A standalone payment has no basket and may have no upstream reference: those columns must be
			// EMPTY, never absent — an absent value would shift response_code and response_description
			// across on that row alone.
			String[] standaloneRow = lines[2].split(",", -1);
			assertThat(standaloneRow[bulkRef]).isEmpty();
			assertThat(standaloneRow[upstreamRef]).isEmpty();
			assertThat(standaloneRow[systemRef]).isEqualTo("SOLO-REF-1");

			// The mislabel guard: a standalone wallet transfer's debit-leg upstream reference must NOT appear
			// in bulk_debit_reference. That column carries its own upstream (the credit leg) as always.
			String[] walletRow = lines[3].split(",", -1);
			assertThat(walletRow[systemRef]).isEqualTo("OB-WALLET-1");
			assertThat(walletRow[bulkRef])
					.as("a non-bulk wallet transfer must not show its debit-leg upstream ref as a bulk reference")
					.isEmpty();
			assertThat(walletRow[upstreamRef]).isEqualTo("veengu-credit-id-9876");
		}
	}
}
