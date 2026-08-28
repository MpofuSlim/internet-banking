package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;

/**
 * Drives BankersRealm disbursement for BO-approved invoices. The BO confirm click only
 * marks BANK_APPROVED — this job does the money movement, so a BR outage can never block
 * or hang back-office approvals; failed attempts retry on the next tick until the
 * configured attempt cap lands the invoice in ERROR.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InvoiceDisbursementProcessor {

	private final InvoiceDiscountingService invoiceDiscountingService;

	// 24/7 cadence, on the money-path paved shape (fixedDelay, like processPendingBulkDebitBatches).
	// This used to be a banking-hours cron on the reasoning that BR had to be operational anyway;
	// credit's UAT answer to I7 was "anytime upon approval" and the bank integration is in fact
	// always available, so a supplier approved at 18:05 on a Friday no longer waits until Monday.
	//
	// ⚠️ The property key is DELIBERATELY NOT the old `app.job.schedule.invoice-disbursement`. That
	// key was documented as a cron override, so an environment may still carry a cron STRING for it;
	// fixedDelayString resolves to a long, and a cron expression here fails context refresh and the
	// app does not start. Remove the old key from config server rather than reusing it.
	//
	// The attempt cap is unchanged (serviceConfig.invoiceDisbursementMaxAttempts): five attempts
	// five minutes apart still burn in ~25 minutes — they can now simply burn at 03:00 on a Saturday,
	// which is why the terminal-failure recipients must actually be configured per environment.
	@Scheduled(fixedDelayString = "${app.job.schedule.invoice-disbursement-delay:300000}",
			initialDelayString = "5000")
	public void processPendingDisbursements() {
		invoiceDiscountingService.processPendingDisbursements();
	}
}
