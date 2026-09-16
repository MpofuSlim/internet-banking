package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.InvoiceBoReviewRequest;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.dto.InvoiceRetryDisbursementRequest;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeReviewMapper;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/invoice-discounting")
public class BackOfficeInvoiceDiscountingApiController {

	private final InvoiceDiscountingService service;
	private final InvoiceRepository         invoiceRepository;
	private final InvoiceMapper             mapper;
	private final SystemSettingService      systemSettingService;
	private final BackOfficeReviewService   backOfficeReviewService;
	private final BackOfficeReviewMapper    reviewMapper;

	@GetMapping
	ResponseEntity<DataTableDto<InvoiceDto>> getAllInvoices(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "from", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(value = "to", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws ValidationException {

		validateRange(from, to);

		Pageable pageable = PageUtil.toPageable(start, length, "created");

		var invoiceStatus = (status != null && !status.isBlank()) ? parseStatus(status) : null;
		var invoicesPage = service.getInvoicesByStatus(invoiceStatus, search, from, to, pageable);

		var dataTable = DataTableDto.<InvoiceDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(invoicesPage.getTotalElements())
				.recordsFiltered(invoicesPage.getTotalElements())
				.data(mapper.mapFromDomainList(invoicesPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping("/pending-review/count")
	ResponseEntity<Long> getPendingReviewCount() {
		return ResponseEntity.ok(invoiceRepository.countByStatus(InvoiceStatus.APPROVED));
	}

	@GetMapping("/pending-approval/count")
	ResponseEntity<Long> getPendingApprovalCount() {
		return ResponseEntity.ok(invoiceRepository.countByStatus(InvoiceStatus.PENDING_BANK_APPROVAL));
	}

	@GetMapping("/on-hold/count")
	ResponseEntity<Long> getOnHoldCount() {
		return ResponseEntity.ok(invoiceRepository.countByStatus(InvoiceStatus.ON_HOLD));
	}

	/**
	 * Invoices whose disbursement did not complete. The badge and the tab it opens MUST stay driven
	 * by this ONE predicate — a count that disagrees with the list it promises is worse than no
	 * count, because it is trusted.
	 */
	@GetMapping("/needs-attention/count")
	ResponseEntity<Long> getNeedsAttentionCount() {
		return ResponseEntity.ok(invoiceRepository.countByStatus(InvoiceStatus.ERROR));
	}

	@SneakyThrows
	@GetMapping("/{invoiceId}")
	ResponseEntity<InvoiceDto> getInvoice(@PathVariable String invoiceId) {

		var invoice = service.get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	/**
	 * The invoice's review timeline. Returns 200 with an empty body when the invoice has no review
	 * row — every invoice raised before the timeline was wired is in that state, and the page must
	 * show an empty timeline rather than an error.
	 */
	@GetMapping("/{invoiceId}/review")
	ResponseEntity<BackOfficeReviewDto> getReview(@PathVariable String invoiceId) {

		// findByResource fetches the event trail eagerly — full timeline for back office.
		return backOfficeReviewService.findByResource(ReviewResourceType.INVOICE_DISCOUNTING, invoiceId)
				.map(review -> ResponseEntity.ok(reviewMapper.mapFromDomain(review)))
				.orElseGet(() -> ResponseEntity.ok().build());
	}

	@PostMapping("/{invoiceId}/review")
	ResponseEntity<InvoiceDto> review(@PathVariable String invoiceId,
			@Valid @RequestBody InvoiceBoReviewRequest request) {

		var invoice = service.boReview(invoiceId, request);
		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	@PostMapping("/{invoiceId}/approve")
	ResponseEntity<InvoiceDto> approve(@PathVariable String invoiceId) {

		var invoice = service.boApprove(invoiceId);
		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	@PostMapping("/{invoiceId}/reject")
	ResponseEntity<InvoiceDto> reject(@PathVariable String invoiceId,
			@RequestBody Map<String, String> body) {

		var invoice = service.boReject(invoiceId, body.get("reason"));
		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	@PostMapping("/{invoiceId}/hold")
	ResponseEntity<InvoiceDto> hold(@PathVariable String invoiceId,
			@RequestBody Map<String, String> body) {

		var invoice = service.boHold(invoiceId, body.get("reason"));
		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	@PostMapping("/{invoiceId}/release-hold")
	ResponseEntity<InvoiceDto> releaseHold(@PathVariable String invoiceId) {

		var invoice = service.boReleaseHold(invoiceId);
		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	/**
	 * Re-queues a failed disbursement for the scheduled job. Gated by the existing
	 * {@code /api/back-office/invoice-discounting/**} → {@code INVOICE_DISCOUNTING_PROCESS} matcher
	 * in SecurityConfig — do not add a @PreAuthorize here, the URL matchers are the whole gate.
	 */
	@PostMapping("/{invoiceId}/retry-disbursement")
	ResponseEntity<InvoiceDto> retryDisbursement(@PathVariable String invoiceId,
			@Valid @RequestBody InvoiceRetryDisbursementRequest request) {

		var invoice = service.retryDisbursement(invoiceId, request.getReason(), request.isVerifiedAtBank());
		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
	}

	/**
	 * Re-drives a debtor confirmation the debtor's own approval rules refused to queue (a TIERED anchor
	 * whose tiers did not cover the amount), once credit has fixed those rules. Single
	 * {@code INVOICE_DISCOUNTING_PROCESS} permission via the {@code /**} matcher: nothing is decided
	 * here — the debtor still confirms — so there is no second pair of eyes to require.
	 */
	@PostMapping("/{invoiceId}/resend-to-debtor")
	ResponseEntity<InvoiceDto> resendToDebtor(@PathVariable String invoiceId) {
		return ResponseEntity.ok(mapper.mapFromDomain(service.resendToDebtor(invoiceId)));
	}

	/**
	 * The filtered list as a CSV file. The filters are passed through rather than quietly ignored —
	 * a download under a filename that names a window must not hand over every invoice. Gated on
	 * {@code INVOICE_DISCOUNTING_EXPORT} in SecurityConfig, ABOVE the view rule.
	 * <p>
	 * The date range is REQUIRED here (it is optional on the list): the export is a windowed
	 * extract, never "the whole table".
	 */
	@GetMapping("/export")
	ResponseEntity<byte[]> export(
			@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "search", required = false) String search) throws ValidationException {

		validateRange(from, to);

		var invoiceStatus = (status != null && !status.isBlank()) ? parseStatus(status) : null;
		byte[] csv = service.exportCsv(invoiceStatus, search, from, to);

		var filename = String.format("invoices-%s-to-%s.csv", from, to);

		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("text/csv"))
				.body(csv);
	}

	/**
	 * One ceiling for the list and the export alike, read live from system settings
	 * ({@code INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS}) — the same value the page hands its date
	 * picker, so the UI can never offer a window the server will refuse.
	 */
	private void validateRange(LocalDate from, LocalDate to) throws ValidationException {

		if (from == null || to == null) {
			return;
		}
		if (from.isAfter(to)) {
			throw new ValidationException("From date cannot be after to date");
		}
		int maxRangeDays = systemSettingService.getInvoiceDiscountingExportMaxRangeDays();
		if (ChronoUnit.DAYS.between(from, to) > maxRangeDays) {
			throw new ValidationException(String.format("Date range cannot exceed %d days", maxRangeDays));
		}
	}

	private InvoiceStatus parseStatus(String status) {
		try {
			return InvoiceStatus.valueOf(status);
		} catch (IllegalArgumentException e) {
			log.warn("Invalid invoice status filter: {}", status);
			return null;
		}
	}
}

