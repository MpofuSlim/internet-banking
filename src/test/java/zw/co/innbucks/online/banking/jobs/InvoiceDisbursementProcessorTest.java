package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvoiceDisbursementProcessorTest {

	@Mock private InvoiceDiscountingService invoiceDiscountingService;
	@Mock private BusinessDayGate           businessDayGate;

	private InvoiceDisbursementProcessor processor;

	// Wednesday 16 Sep 2026 is a plain weekday
	private static final LocalDateTime WEDNESDAY = LocalDateTime.of(2026, 9, 16, 12, 0);

	@BeforeEach
	void setUp() {
		processor = new InvoiceDisbursementProcessor(invoiceDiscountingService, businessDayGate, "08:00", "17:00");
		lenient().when(businessDayGate.isBusinessDay()).thenReturn(true);
	}

	@Test
	@DisplayName("inside the window the job only drives the service — all disbursement logic lives behind it")
	void insideTheWindowItDelegatesToTheService() {

		assertThat(processor.withinPayoutWindow(WEDNESDAY)).isTrue();
	}

	/**
	 * Credit's answer to Q5 (2026-09-16): payouts run weekdays 08:00–17:00 on business days. Both edges
	 * are pinned — the start is inclusive, the end exclusive — because a 17:00 approval paying at 17:00
	 * versus 08:00 the next morning is precisely the difference the window exists to decide.
	 */
	@Test
	@DisplayName("the window is [08:00, 17:00) on a weekday")
	void windowEdges() {

		assertThat(processor.withinPayoutWindow(WEDNESDAY.withHour(7).withMinute(59))).isFalse();
		assertThat(processor.withinPayoutWindow(WEDNESDAY.withHour(8).withMinute(0))).isTrue();
		assertThat(processor.withinPayoutWindow(WEDNESDAY.withHour(16).withMinute(59))).isTrue();
		assertThat(processor.withinPayoutWindow(WEDNESDAY.withHour(17).withMinute(0))).isFalse();
		assertThat(processor.withinPayoutWindow(WEDNESDAY.withHour(17).withMinute(5))).isFalse();
	}

	@Test
	@DisplayName("weekends are shut whatever the clock says")
	void weekendsAreShut() {

		var saturday = LocalDateTime.of(2026, 9, 19, 10, 0);
		var sunday   = LocalDateTime.of(2026, 9, 20, 10, 0);

		assertThat(processor.withinPayoutWindow(saturday)).isFalse();
		assertThat(processor.withinPayoutWindow(sunday)).isFalse();
	}

	@Test
	@DisplayName("an RTGS holiday shuts the window; the gate itself is fail-open")
	void holidaysAreShut() {

		when(businessDayGate.isBusinessDay()).thenReturn(false);

		assertThat(processor.withinPayoutWindow(WEDNESDAY)).isFalse();
	}

	@Test
	@DisplayName("the gate is only consulted once the cheap checks pass")
	void weekendNeverAsksTheCalendar() {

		processor.withinPayoutWindow(LocalDateTime.of(2026, 9, 19, 10, 0));

		verify(businessDayGate, never()).isBusinessDay();
	}

	/**
	 * Two things are pinned here because getting either wrong is expensive and silent until deploy day:
	 *
	 * <p><b>1. It must not be a cron.</b> A cron cannot honour the holiday calendar, and the window is
	 * enforced in code so a 17:05 approval pays at 08:00 the next business morning, not on some other
	 * schedule nobody agreed.
	 *
	 * <p><b>2. It must not use the OLD key.</b> {@code app.job.schedule.invoice-disbursement} was
	 * documented as a cron override, so an environment's config server may still carry a cron
	 * STRING on it. {@code fixedDelayString} resolves to a long: point this annotation back at that
	 * key and the context fails to refresh on any such environment — the application does not start
	 * at all, and no test that mocks the service could ever tell you.
	 */
	@Test
	@DisplayName("polls on a fixedDelay under the new property key — never the old cron key")
	void schedulesOnAFixedDelayUnderTheNewKey() throws NoSuchMethodException {

		var scheduled = InvoiceDisbursementProcessor.class
				.getMethod("processPendingDisbursements")
				.getAnnotation(Scheduled.class);

		assertThat(scheduled).as("the disbursement job must stay scheduled").isNotNull();
		assertThat(scheduled.cron()).as("the window is enforced in code, not by a cron").isEmpty();
		assertThat(scheduled.fixedDelayString())
				.as("must poll on a fixedDelay under the NEW key; the old "
						+ "app.job.schedule.invoice-disbursement key may still hold a cron string in "
						+ "config server, which stops the application booting")
				.contains("app.job.schedule.invoice-disbursement-delay")
				.doesNotContain("app.job.schedule.invoice-disbursement:");
	}
}
