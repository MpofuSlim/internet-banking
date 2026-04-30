package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.service.RecurringPaymentService;

import java.time.LocalDate;
import java.time.ZoneId;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecurringPaymentProcessor {

	private static final ZoneId HARARE = ZoneId.of("Africa/Harare");

	final RecurringPaymentService recurringPaymentService;

	// Mon-Fri 07:00–17:59, every minute. 07:00 start gives ~2h cushion before
	// Trustlink's 09:00 RTGS dispatch window so same-day RTGS settlement is achievable.
	@Scheduled(cron = "${app.job.schedule.recurring-payments:0 */1 7-17 * * MON-FRI}")
	public void processRecurringPayments() {

		LocalDate today = LocalDate.now(HARARE);
		var duePayments = recurringPaymentService.getDuePayments(today);

		if (duePayments.isEmpty()) {
			log.debug("No recurring payments due on {}", today);
			return;
		}

		log.info("Processing {} due recurring payment(s) for {}", duePayments.size(), today);

		for (var payment : duePayments) {
			try {
				recurringPaymentService.executePayment(payment);
				log.info("Recurring payment dispatched: {} for client: {}",
						payment.getId(), payment.getClientId());
			} catch (Exception e) {
				// Per-payment failures are normally handled inside executePayment (retry logic).
				// This catch is a safety net for unexpected errors that escape that handling.
				log.error("Unexpected error processing recurring payment: {}", payment.getId(), e);
			}
		}
	}
}
