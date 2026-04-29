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
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.io.ByteArrayInputStream;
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
}
