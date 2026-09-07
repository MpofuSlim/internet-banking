package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InvoiceDisbursementProcessorTest {

	@Mock
	private InvoiceDiscountingService invoiceDiscountingService;

	@InjectMocks
	private InvoiceDisbursementProcessor processor;

	@Test
	@DisplayName("the job only drives the service — all disbursement logic lives behind it")
	void delegatesToTheService() {

		processor.processPendingDisbursements();

		verify(invoiceDiscountingService).processPendingDisbursements();
	}

	/**
	 * Credit's UAT answer to I7 was "anytime upon approval", so this job stopped being a
	 * banking-hours cron. Two things are pinned here because getting either wrong is expensive and
	 * silent until deploy day:
	 *
	 * <p><b>1. It must not be a cron again.</b> A cron expression restores the Friday-16:58 invoice
	 * that waits until Monday — the exact complaint the change answers, and nothing else in the
	 * suite would notice.
	 *
	 * <p><b>2. It must not use the OLD key.</b> {@code app.job.schedule.invoice-disbursement} was
	 * documented as a cron override, so an environment's config server may still carry a cron
	 * STRING on it. {@code fixedDelayString} resolves to a long: point this annotation back at that
	 * key and the context fails to refresh on any such environment — the application does not start
	 * at all, and no test that mocks the service could ever tell you.
	 */
	@Test
	@DisplayName("runs 24/7 on a fixedDelay, under the new property key — never the old cron key")
	void schedulesRoundTheClockOnTheNewKey() throws NoSuchMethodException {

		var scheduled = InvoiceDisbursementProcessor.class
				.getMethod("processPendingDisbursements")
				.getAnnotation(Scheduled.class);

		assertThat(scheduled).as("the disbursement job must stay scheduled").isNotNull();

		assertThat(scheduled.cron())
				.as("a cron here is a banking-hours window by another name — credit asked for "
						+ "'anytime upon approval'")
				.isEmpty();

		assertThat(scheduled.fixedDelayString())
				.as("must poll on a fixedDelay under the NEW key; the old "
						+ "app.job.schedule.invoice-disbursement key may still hold a cron string in "
						+ "config server, which stops the application booting")
				.contains("app.job.schedule.invoice-disbursement-delay")
				.doesNotContain("app.job.schedule.invoice-disbursement:");
	}
}
