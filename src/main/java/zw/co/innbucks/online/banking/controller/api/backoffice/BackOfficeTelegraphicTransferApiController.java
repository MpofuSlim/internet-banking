package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.dto.TelegraphicTransferSettlementRequest;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.mapper.BackOfficeReviewMapper;
import zw.co.innbucks.online.banking.service.BackOfficeTelegraphicTransferService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Map;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/transactions/telegraphic-transfer")
public class BackOfficeTelegraphicTransferApiController {

	private final BackOfficeTelegraphicTransferService service;
	private final BackOfficeReviewMapper               reviewMapper;
	private final SystemSettingService                 systemSettingService;

	@GetMapping
	ResponseEntity<DataTableDto<BackOfficeReviewDto>> getReviews(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "fromDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
			@RequestParam(value = "toDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {

		Pageable pageable = PageUtil.toPageable(start, length, "created");

		var statuses = StringUtils.hasText(status) ? parseStatus(status) : null;
		// The single search box covers both the reference and the client name; the service
		// ANDs its filters, so probe reference first and fall back to client name.
		var page = service.findReviews(statuses, search, null,
				fromDate != null ? fromDate.atStartOfDay() : null,
				toDate != null ? toDate.atTime(LocalTime.MAX) : null, pageable);
		if (page.isEmpty() && StringUtils.hasText(search)) {
			page = service.findReviews(statuses, null, search,
					fromDate != null ? fromDate.atStartOfDay() : null,
					toDate != null ? toDate.atTime(LocalTime.MAX) : null, pageable);
		}

		// Rows are enriched with amount + destination currency via a single batch fetch; the list
		// query itself doesn't fetch the LAZY event trail (the list doesn't need it).
		var rows = service.toDisplayRows(page.getContent());

		return ok(DataTableDto.<BackOfficeReviewDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(page.getTotalElements())
				.recordsFiltered(page.getTotalElements())
				.data(rows)
				.build());
	}

	@GetMapping("/{transactionId}/review")
	ResponseEntity<BackOfficeReviewDto> getReview(@PathVariable String transactionId) {
		// findByResource fetches the event trail eagerly — full timeline for back office.
		return ok(reviewMapper.mapFromDomain(service.reviewFor(transactionId)));
	}

	@PostMapping("/{transactionId}/process")
	ResponseEntity<Void> process(@PathVariable String transactionId,
			@RequestBody(required = false) Map<String, String> body) {
		service.process(transactionId, value(body, "comment"));
		return ok().build();
	}

	@PostMapping("/{transactionId}/approve")
	ResponseEntity<Void> approve(@PathVariable String transactionId,
			@RequestBody(required = false) Map<String, String> body) {
		service.approve(transactionId, value(body, "comment"));
		return ok().build();
	}

	@PostMapping("/{transactionId}/confirm-settlement")
	ResponseEntity<Void> confirmSettlement(@PathVariable String transactionId,
			@Valid @RequestBody TelegraphicTransferSettlementRequest request) {
		service.confirmSettlement(transactionId, request.getComment(), request.getSwiftMessageSessionIds());
		return ok().build();
	}

	@PostMapping("/{transactionId}/reject")
	ResponseEntity<Void> reject(@PathVariable String transactionId,
			@RequestBody Map<String, String> body) {
		service.reject(transactionId, value(body, "reason"));
		return ok().build();
	}

	@PostMapping("/{transactionId}/request-info")
	ResponseEntity<Void> requestInfo(@PathVariable String transactionId,
			@RequestBody Map<String, String> body) {
		service.requestInfo(transactionId, value(body, "message"));
		return ok().build();
	}

	@PostMapping("/{transactionId}/resume")
	ResponseEntity<Void> resume(@PathVariable String transactionId,
			@RequestBody(required = false) Map<String, String> body) {
		service.resume(transactionId, value(body, "comment"));
		return ok().build();
	}

	@PostMapping("/{transactionId}/notes")
	ResponseEntity<Void> addNote(@PathVariable String transactionId,
			@RequestBody Map<String, String> body) {
		var visibility = "CLIENT_VISIBLE".equalsIgnoreCase(value(body, "visibility"))
				? ReviewVisibility.CLIENT_VISIBLE : ReviewVisibility.INTERNAL;
		service.addNote(transactionId, value(body, "note"), visibility);
		return ok().build();
	}

	@SneakyThrows
	@GetMapping("/download")
	ResponseEntity<Resource> downloadCsvReport(
			@RequestParam("fromDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
			@RequestParam("toDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {

		if (fromDate.isAfter(toDate)) {
			throw new ValidationException("From date cannot be after to date");
		}
		// The live ceiling — the same value the page hands the picker (key
		// TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS in admin System Settings; changes bite without a restart).
		int maxRangeDays = systemSettingService.getTelegraphicTransferMaxRangeDays();
		if (ChronoUnit.DAYS.between(fromDate, toDate) > maxRangeDays) {
			throw new ValidationException(String.format("Date range cannot exceed %d days", maxRangeDays));
		}

		var stream = service.generateTelegraphicTransferCsvReport(fromDate.atStartOfDay(), toDate.atTime(LocalTime.MAX));
		var filename = String.format("Telegraphic-Transfers-%s-to-%s.csv", fromDate, toDate);

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("text/csv"))
				.body(new InputStreamResource(stream));
	}

	/** Printable copy of the telegraphic transfer application (PDF) for the reviewer. */
	@SneakyThrows
	@GetMapping("/{transactionId}/telegraphic-transfer-application")
	ResponseEntity<Resource> downloadApplication(@PathVariable String transactionId) {

		// reviewFor also asserts this transaction actually has a TT review (404 otherwise) and
		// gives us the reference for a friendly filename without exposing the transaction here.
		var reference = service.reviewFor(transactionId).getReference();
		var file = new InputStreamResource(service.generateApplicationPdf(transactionId));
		var filename = String.format("Telegraphic-Transfer-Application-%s.pdf",
				reference != null ? reference : transactionId);

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.APPLICATION_PDF)
				.body(file);
	}

	private EnumSet<BackOfficeReviewStatus> parseStatus(String status) {
		try {
			return EnumSet.of(BackOfficeReviewStatus.valueOf(status));
		} catch (IllegalArgumentException e) {
			log.warn("Invalid TT review status filter: {}", status);
			return null;
		}
	}

	private String value(Map<String, String> body, String key) {
		return body != null ? body.get(key) : null;
	}
}
