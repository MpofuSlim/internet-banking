package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.UtilityInquiryRequest;
import zw.co.innbucks.online.banking.domain.dto.UtilityRegistrationRequest;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.UtilityService;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/utility")
public class BackOfficeUtilityApiController {

	private static final ZoneId HARARE = ZoneId.of("Africa/Harare");

	private final UtilityService             utilityService;
	private final StandingOrderService       standingOrderService;
	private final InvoiceDiscountingService  invoiceDiscountingService;
	private final ServiceConfig              serviceConfig;

	@PostMapping("inquiry")
	public ResponseEntity<TransactionDto> inquiry(@RequestBody UtilityInquiryRequest request) {

		var response = utilityService.backOfficeInquiry(request);
		return ResponseEntity.ok(response);
	}

	@PostMapping("register")
	public ResponseEntity<TransactionDto> registerAccounts(@RequestBody UtilityRegistrationRequest request) {

		var response = utilityService.registerAccounts(request);
		return ResponseEntity.ok(response);
	}

	/**
	 * Manually trigger the standing-order processor for a given execution date.
	 * Mirrors {@code StandingOrderProcessor#processStandingOrders} but lets QA / ops
	 * shift the date to drive cron behaviour without waiting for real time.
	 *
	 * @param date    optional ISO date (yyyy-MM-dd); defaults to today (Harare zone)
	 * @param orderId optional standing-order id; when present, only that single order
	 *                is executed regardless of its nextExecutionDate (useful for
	 *                isolating a deterministically-failing schedule from other due ones).
	 * @return summary of orders processed: {date, due, succeeded, failed}
	 */
	@PostMapping("standing-orders/run-now")
	public ResponseEntity<Map<String, Object>> runStandingOrdersNow(
			@RequestParam(value = "date", required = false) String date,
			@RequestParam(value = "orderId", required = false) String orderId) {

		// QA/ops back-door, OFF by default — it can double-execute standing orders, so it must never be
		// reachable in production. 404 (not 403) when disabled so prod doesn't reveal the route exists.
		if (!serviceConfig.isQaStandingOrderRunNowEnabled()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}

		LocalDate executionDate = (date == null || date.isBlank())
				? LocalDate.now(HARARE)
				: LocalDate.parse(date);

		List<? extends zw.co.innbucks.online.banking.domain.model.StandingOrder> dueOrders;
		if (orderId != null && !orderId.isBlank()) {
			dueOrders = standingOrderService.get(orderId)
					.map(List::of)
					.orElse(List.of());
		} else {
			dueOrders = standingOrderService.getDueOrders(executionDate, serviceConfig.getStandingOrderPollerLimit());
		}

		int succeeded = 0;
		int failed    = 0;
		for (var order : dueOrders) {
			try {
				standingOrderService.executeOrder(order);
				succeeded++;
			} catch (Exception e) {
				log.error("[QA run-now] error executing standing order {}", order.getId(), e);
				failed++;
			}
		}

		Map<String, Object> result = new HashMap<>();
		result.put("date", executionDate.toString());
		result.put("orderId", orderId);
		result.put("due", dueOrders.size());
		result.put("succeeded", succeeded);
		result.put("failed", failed);
		log.info("[QA run-now] {}", result);
		return ResponseEntity.ok(result);
	}

	/**
	 * Manually trigger the invoice-disbursement processor. Mirrors
	 * {@code InvoiceDisbursementProcessor#processPendingDisbursements} so QA / ops can drive
	 * disbursement of BANK_APPROVED invoices outside the cron window (the job runs Mon-Fri only).
	 * Processes every BANK_APPROVED / SUBMITTED invoice; check the invoice status + BR logs for outcome.
	 *
	 * <p>QA/ops back-door, OFF by default ({@code serviceConfig.qaInvoiceDisbursementRunNowEnabled})
	 * — mirrors the standing-orders run-now gate. 404 (not 403) when disabled so prod doesn't
	 * reveal the route exists; dev/UAT enable it per environment.
	 */
	@PostMapping("invoice-disbursement/run-now")
	public ResponseEntity<Map<String, Object>> runInvoiceDisbursementNow() {

		if (!serviceConfig.isQaInvoiceDisbursementRunNowEnabled()) {
			return ResponseEntity.notFound().build();
		}

		invoiceDiscountingService.processPendingDisbursements();

		Map<String, Object> result = new HashMap<>();
		result.put("triggered", true);
		log.info("[QA run-now] invoice disbursement processor invoked");
		return ResponseEntity.ok(result);
	}
}
