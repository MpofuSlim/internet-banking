package zw.co.innbucks.online.banking.jobs;

import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.io.ByteArrayInputStream;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The daily invoice-discounting disbursement register (D7 / Q4, 2026-09-16): what was paid out on the
 * previous business day, emailed as a CSV to the credit team at 07:00 Monday to Friday.
 *
 * <p>Its own job class rather than a method on {@code ReportsProcessor}, which is {@code @Profile prod}
 * and would leave the register unexercisable anywhere else. Windows are [00:00 of the first covered
 * day, 00:00 today): Monday's run covers Friday, Saturday and Sunday, so weekend payouts (the window
 * guard makes them rare, a manual retry can still produce one) are never lost. It is NOT suppressed on
 * an RTGS holiday — a run on a holiday reports the day before it, and the next run the holiday itself,
 * so no day falls through. An empty window still sends: silence must never look like a quiet day.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InvoiceDisbursementReportProcessor {

	// Locale.US pinned: the default CLDR data abbreviates September as "Sept", while every screen in the
	// app (and the CSV inside this email) renders it "Sep".
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.US);

	private final InvoiceDiscountingService invoiceDiscountingService;
	private final NotificationService       notificationService;
	private final SystemSettingService      systemSettingService;
	private final HazelcastInstance         hazelcastInstance;

	@Scheduled(cron = "${app.job.schedule.invoice-disbursement-register:0 0 7 * * MON-FRI}")
	public void sendDailyRegister() {

		// Multi-node: one register per morning, not one per node.
		var lock = hazelcastInstance.getCPSubsystem().getLock("invoice-disbursement-register");
		if (!lock.tryLock()) {
			log.debug("Another node is sending the invoice disbursement register");
			return;
		}
		try {
			sendRegisterFor(LocalDate.now());
		} catch (Exception exception) {
			log.error("Failed to send the invoice disbursement register", exception);
		} finally {
			lock.unlock();
		}
	}

	/** The window ending at 00:00 on {@code runDate}: one day back, or three on a Monday. */
	static LocalDate windowStart(LocalDate runDate) {
		return runDate.minusDays(runDate.getDayOfWeek() == DayOfWeek.MONDAY ? 3 : 1);
	}

	void sendRegisterFor(LocalDate runDate) {

		var recipients = systemSettingService.getRecipients(RecipientList.INVOICE_DISBURSEMENT_REGISTER);
		if (recipients.to().isEmpty() && recipients.cc().isEmpty()) {
			log.warn("No recipients configured for the invoice disbursement register — nothing sent");
			return;
		}

		var from = windowStart(runDate);
		var disbursed = invoiceDiscountingService.getDisbursedBetween(from.atStartOfDay(), runDate.atStartOfDay());
		var csv = invoiceDiscountingService.disbursementRegisterCsv(disbursed);

		var period = from.equals(runDate.minusDays(1))
				? from.format(DAY)
				: from.format(DAY) + " to " + runDate.minusDays(1).format(DAY);
		var subject = String.format("Invoice Discounting Disbursement Register - %s", period);
		var body = disbursed.isEmpty()
				? String.format("No invoice discounting payouts were made on %s.", period)
				: String.format("Please find attached the register of the %d invoice discounting payout(s) made on %s.",
						disbursed.size(), period);
		var attachmentName = String.format("Invoice-Disbursement-Register-%s.csv", runDate.minusDays(1));

		notificationService.sendEmail(recipients.toArray(), recipients.ccArray(), new String[]{},
				subject, body, new ByteArrayInputStream(csv), attachmentName);

		log.info("Sent the invoice disbursement register for {} ({} payout(s)) to {} recipient(s)",
				period, disbursed.size(), recipients.to().size() + recipients.cc().size());
	}
}
