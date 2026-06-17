package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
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
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.InvoiceBoReviewRequest;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.InvoiceStatus;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.repository.InvoiceRepository;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;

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

	@GetMapping
	ResponseEntity<DataTableDto<InvoiceDto>> getAllInvoices(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "status", required = false) String status) {

		Pageable pageable = PageUtil.toPageable(start, length, "created");

		var invoiceStatus = (status != null && !status.isBlank()) ? parseStatus(status) : null;
		var invoicesPage = invoiceStatus != null
				? service.getInvoicesByStatus(invoiceStatus, search, pageable)
				: service.getAllInvoices(search, pageable);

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

	@SneakyThrows
	@GetMapping("/{invoiceId}")
	ResponseEntity<InvoiceDto> getInvoice(@PathVariable String invoiceId) {

		var invoice = service.get(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));

		return ResponseEntity.ok(mapper.mapFromDomain(invoice));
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

	private InvoiceStatus parseStatus(String status) {
		try {
			return InvoiceStatus.valueOf(status);
		} catch (IllegalArgumentException e) {
			log.warn("Invalid invoice status filter: {}", status);
			return null;
		}
	}
}

