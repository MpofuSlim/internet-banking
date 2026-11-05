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
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.HolidayDto;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportsProcessorTest {

	@Mock private NotificationService notificationService;
	@Mock private TransactionService transactionService;
	@Mock private ServiceConfig serviceConfig;
	@Mock private BackOfficeStpHolidayService holidayService;
	@Mock private SystemSettingService systemSettingService;

	private ReportsProcessor processor;

	private ReportsProcessor newProcessor() {
		return new ReportsProcessor(notificationService, transactionService, serviceConfig, holidayService,
				systemSettingService);
	}

	@Nested
	@DisplayName("previousBusinessDayCutoff()")
	class Cutoff {

		private LocalDateTime cutoff(LocalDateTime reference) {
			return ReflectionTestUtils.invokeMethod(processor, "previousBusinessDayCutoff", reference);
		}

		@Test
		void mondayRollsBackToFridayAt1210PM() throws Exception {
			processor = newProcessor();
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenReturn(Collections.emptyList());
			LocalDateTime monday = LocalDateTime.of(2026, 4, 20, 8, 0); // Monday
			assertThat(monday.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);

			LocalDateTime cutoff = cutoff(monday);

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
		void weekdayRollsBackOneDay(DayOfWeek weekday, String input, String expected) throws Exception {
			processor = newProcessor();
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenReturn(Collections.emptyList());
			LocalDateTime ref = LocalDateTime.parse(input);
			assertThat(ref.getDayOfWeek()).isEqualTo(weekday);

			LocalDateTime cutoff = cutoff(ref);

			assertThat(cutoff).isEqualTo(LocalDateTime.parse(expected));
			assertThat(cutoff.toLocalTime()).isEqualTo(LocalTime.of(12, 10));
		}

		// RTGS transactions still process internally on a holiday (only the SWIFT push is held)
		// while the holiday's own report runs are suppressed — so the first run afterwards must
		// anchor PAST the holiday or that day's traffic never appears in any sent report.
		@Test
		void anchorSkipsAHolidayBetweenRuns() throws Exception {
			processor = newProcessor();
			LocalDate holidayTuesday = LocalDate.of(2026, 4, 21);
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenReturn(List.of(HolidayDto.builder().date(holidayTuesday).name("Test Holiday").build()));

			LocalDateTime wednesday = LocalDateTime.of(2026, 4, 22, 8, 0);
			assertThat(cutoff(wednesday)).isEqualTo(LocalDateTime.of(2026, 4, 20, 12, 10)); // Monday
		}

		@Test
		void anchorSkipsAHolidayMondayBackToFriday() throws Exception {
			processor = newProcessor();
			LocalDate holidayMonday = LocalDate.of(2026, 4, 20);
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenReturn(List.of(HolidayDto.builder().date(holidayMonday).name("Test Holiday").build()));

			LocalDateTime tuesday = LocalDateTime.of(2026, 4, 21, 8, 0);
			assertThat(cutoff(tuesday)).isEqualTo(LocalDateTime.of(2026, 4, 17, 12, 10)); // Friday
		}

		@Test
		void holidayLookupFailureFallsBackToWeekdayOnlyAnchor() throws Exception {
			processor = newProcessor();
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenThrow(new RuntimeException("trustlink unavailable"));

			LocalDateTime tuesday = LocalDateTime.of(2026, 4, 21, 8, 0);
			assertThat(cutoff(tuesday)).isEqualTo(LocalDateTime.of(2026, 4, 20, 12, 10)); // Monday, fail-open
		}
	}

	@Nested
	@DisplayName("intra-day RTGS report holiday gate")
	class RtgsReportHolidayGate {

		@Test
		void holidaySuppressesTheReportEntirely() throws Exception {
			processor = newProcessor();
			when(holidayService.getBusinessDayStatus())
					.thenReturn(BusinessDayStatusDto.builder().businessDay(false).holidayName("Heroes Day").build());

			processor.morningRtgsReport();

			verifyNoInteractions(transactionService, notificationService);
		}

		@Test
		void businessDaySendsPerCurrencyReports() throws Exception {
			processor = newProcessor();
			when(holidayService.getBusinessDayStatus())
					.thenReturn(BusinessDayStatusDto.builder().businessDay(true).build());
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenReturn(Collections.emptyList());
			when(transactionService.getTransactions(any(), any(), any(), any()))
					.thenReturn(Collections.emptyList());
			when(systemSettingService.getRecipients(RecipientList.RTGS_REPORT))
					.thenReturn(new NotificationRecipients(List.of("ops@innbucks.co.zw"), Collections.emptyList()));

			processor.morningRtgsReport();

			// Empty day still emails an (empty) report per currency — USD and ZWG.
			verify(notificationService, times(2)).sendEmail(
					any(String[].class), any(String[].class), any(String[].class),
					anyString(), anyString(), any(ByteArrayInputStream.class), anyString());
		}

		// FAIL-OPEN: a trustlink blip must not kill the day's reports — mirrors the swift-push gate.
		@Test
		void statusLookupFailureStillSendsTheReport() throws Exception {
			processor = newProcessor();
			when(holidayService.getBusinessDayStatus()).thenThrow(new RuntimeException("trustlink down"));
			when(holidayService.getHolidays(any(LocalDate.class), any(LocalDate.class)))
					.thenReturn(Collections.emptyList());
			when(transactionService.getTransactions(any(), any(), any(), any()))
					.thenReturn(Collections.emptyList());
			when(systemSettingService.getRecipients(RecipientList.RTGS_REPORT))
					.thenReturn(new NotificationRecipients(List.of("ops@innbucks.co.zw"), Collections.emptyList()));

			processor.morningRtgsReport();

			verify(notificationService, times(2)).sendEmail(
					any(String[].class), any(String[].class), any(String[].class),
					anyString(), anyString(), any(ByteArrayInputStream.class), anyString());
		}
	}

	@Nested
	@DisplayName("monthlyPayrollReportExtract()")
	class MonthlyPayroll {

		@BeforeEach
		void setUp() {
			processor = newProcessor();
		}

		@Test
		void pullsPreviousMonthDateRangeAndEmailsCsv() {
			YearMonth previous = YearMonth.now().minusMonths(1);
			LocalDateTime expectedStart = previous.atDay(1).atStartOfDay();
			LocalDateTime expectedEnd = previous.atEndOfMonth().atTime(LocalTime.MAX);

			when(transactionService.getPayrollTransactions(any(LocalDateTime.class), any(LocalDateTime.class)))
					.thenReturn(Collections.emptyList());
			when(systemSettingService.getRecipients(RecipientList.PAYROLL_REPORT))
					.thenReturn(new NotificationRecipients(List.of("ops@innbucks.co.zw"), Collections.emptyList()));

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
			processor = newProcessor();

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
			when(systemSettingService.getRecipients(RecipientList.TRANSACTIONS_REPORT))
					.thenReturn(new NotificationRecipients(List.of("recon@innbucks.co.zw"), Collections.emptyList()));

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

		// A transfer still in flight is in the extract too: a held bulk wallet line (in-flight code, consent id)
		// and a ZIPIT whose reply was lost (no code, no upstream reference). Every column must cope with what
		// such a row lacks, or the blank shifts the rest of the row.
		@Test
		void aTransferStillInFlightIsAFullRowCarryingItsInFlightCodeOrBlanks() {
			processor = newProcessor();

			var held = TestFixtures.transferTransaction();
			held.setProcessed(LocalDateTime.of(2026, 7, 10, 9, 30));
			held.setExtendedType(ExtendedType.BANK_TO_WALLET);
			held.setStatus(zw.co.innbucks.online.banking.domain.enums.TranStatus.PROCESSING);
			held.setReference("OBBP-SHARED");
			held.setDebitMode(DebitMode.BULK);
			held.setBatchId("batch-1");
			held.setDebitReference("OBBP-SHARED");
			held.setUpstreamReference("consent-1");
			held.setResponseCode("009");
			held.setResponseDescription("Request is still being processed");

			var zipit = TestFixtures.transferTransaction();
			zipit.setProcessed(LocalDateTime.of(2026, 7, 10, 9, 31));
			zipit.setExtendedType(ExtendedType.ZIPIT);
			zipit.setStatus(zw.co.innbucks.online.banking.domain.enums.TranStatus.PROCESSING);
			zipit.setReference("ZIP-REF-1");
			zipit.setUpstreamReference(null);
			zipit.setResponseCode(null);
			zipit.setResponseDescription("Request is still being processed");

			when(transactionService.getProcessedTransactions(any(), any())).thenReturn(List.of(held, zipit));
			when(systemSettingService.getRecipients(RecipientList.TRANSACTIONS_REPORT))
					.thenReturn(new NotificationRecipients(List.of("recon@innbucks.co.zw"), Collections.emptyList()));

			processor.dailyTransactionsExtract();

			ArgumentCaptor<ByteArrayInputStream> csv = ArgumentCaptor.forClass(ByteArrayInputStream.class);
			verify(notificationService).sendEmail(any(String[].class), any(String[].class), any(String[].class),
					anyString(), anyString(), csv.capture(), anyString());

			String[] lines = new String(csv.getValue().readAllBytes(), StandardCharsets.UTF_8).split("\\R");
			List<String> header = List.of(lines[0].split(","));
			assertThat(lines).hasSize(3);

			String[] heldRow = lines[1].split(",", -1);
			assertThat(heldRow).hasSize(header.size());
			assertThat(heldRow[header.indexOf("system_reference")]).isEqualTo("OBBP-SHARED");
			assertThat(heldRow[header.indexOf("upstream_reference")]).isEqualTo("consent-1");
			assertThat(heldRow[header.indexOf("response_code")]).isEqualTo("009");

			String[] zipitRow = lines[2].split(",", -1);
			assertThat(zipitRow).hasSize(header.size());
			assertThat(zipitRow[header.indexOf("upstream_reference")]).isEmpty();
			assertThat(zipitRow[header.indexOf("response_code")]).isEmpty();
			assertThat(zipitRow[header.indexOf("response_description")]).isEqualTo("Request is still being processed");
		}
	}
}
