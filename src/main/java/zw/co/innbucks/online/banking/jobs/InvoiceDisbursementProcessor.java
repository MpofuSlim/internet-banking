package zw.co.innbucks.online.banking.jobs;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Drives BankersRealm disbursement for BO-approved invoices. The BO confirm click only
 * marks BANK_APPROVED — this job does the money movement, so a BR outage can never block
 * or hang back-office approvals; failed attempts retry on the next tick until the
 * configured attempt cap lands the invoice in ERROR.
 *
 * <p>Runs on a money-path fixedDelay but only PAYS inside the payout window credit asked for
 * (business answer to Q5, 2026-09-16): weekdays between {@code window-start} and {@code window-end},
 * never on an RTGS holiday. Outside the window the tick returns without claiming anything, so an
 * invoice approved at 17:05 pays first thing the next business morning and the attempt cap cannot
 * burn overnight against an unattended bank.
 */
@Slf4j
@Component
public class InvoiceDisbursementProcessor {

	private final InvoiceDiscountingService invoiceDiscountingService;
	private final BusinessDayGate           businessDayGate;
	private final LocalTime                 windowStart;
	private final LocalTime                 windowEnd;

	public InvoiceDisbursementProcessor(InvoiceDiscountingService invoiceDiscountingService,
	                                    BusinessDayGate businessDayGate,
	                                    @Value("${app.job.invoice-disbursement.window-start:08:00}") String windowStart,
	                                    @Value("${app.job.invoice-disbursement.window-end:17:00}") String windowEnd) {
		this.invoiceDiscountingService = invoiceDiscountingService;
		this.businessDayGate = businessDayGate;
		this.windowStart = LocalTime.parse(windowStart);
		this.windowEnd = LocalTime.parse(windowEnd);
	}

	// fixedDelay, on the money-path paved shape (like processPendingBulkDebitBatches) — the WINDOW
	// is enforced below, not by a cron: a cron string cannot honour the holiday calendar, and a
	// tick that finds the window shut simply returns.
	//
	// ⚠️ The property key is DELIBERATELY NOT the old `app.job.schedule.invoice-disbursement`. That
	// key was documented as a cron override, so an environment may still carry a cron STRING for it;
	// fixedDelayString resolves to a long, and a cron expression here fails context refresh and the
	// app does not start. Remove the old key from config server rather than reusing it.
	@Scheduled(fixedDelayString = "${app.job.schedule.invoice-disbursement-delay:300000}",
			initialDelayString = "5000")
	public void processPendingDisbursements() {
		if (!withinPayoutWindow(LocalDateTime.now())) {
			log.debug("Outside the invoice payout window — disbursements held for the next business day window");
			return;
		}
		invoiceDiscountingService.processPendingDisbursements();
	}

	/**
	 * Weekday, inside [start, end), and not an RTGS holiday. The holiday read is fail-open (see
	 * {@link BusinessDayGate}); the weekday and clock checks need nothing external and never fail.
	 */
	boolean withinPayoutWindow(LocalDateTime now) {
		var day = now.getDayOfWeek();
		if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
			return false;
		}
		var time = now.toLocalTime();
		if (time.isBefore(windowStart) || !time.isBefore(windowEnd)) {
			return false;
		}
		return businessDayGate.isBusinessDay();
	}
}
