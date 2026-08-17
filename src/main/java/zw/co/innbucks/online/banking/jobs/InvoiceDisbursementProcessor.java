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

	// banking-hours cadence — disbursement transfers need BR operational anyway
	@Scheduled(cron = "${app.job.schedule.invoice-disbursement:0 */5 8-17 ? * MON-FRI}")
	public void processPendingDisbursements() {
		invoiceDiscountingService.processPendingDisbursements();
	}
}
