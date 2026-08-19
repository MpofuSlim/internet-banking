package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageSummaryDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.service.BackOfficeStpMessageService;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Thin read-only proxy onto trustlink-integration's STP message search. Exposes no mutating
 * endpoint at all — that is what makes the portal safe to ship ahead of resend/repair/return.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/stp/messages")
public class BackOfficeStpMessageApiController {

	/** Mirrors the upstream page-size cap so the "All" entry cannot ask for a page it will refuse. */
	private static final int MAX_PAGE_SIZE = 200;

	private final BackOfficeStpMessageService service;
	private final BackOfficeStpHolidayService holidayService;
	private final SystemSettingService systemSettingService;

	/**
	 * The DataTables server-side contract. Unlike the holiday calendar this list is genuinely large,
	 * so paging is delegated to the upstream: DataTables' row offset becomes a page number.
	 */
	@GetMapping("/paginated")
	ResponseEntity<DataTableDto<SwiftMessageSummaryDto>> getMessages(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(value = "direction", required = false) String direction,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "currency", required = false) String currency,
			@RequestParam(value = "reference", required = false) String reference,
			@RequestParam(value = "account", required = false) String account,
			@RequestParam(value = "bic", required = false) String bic) throws ValidationException {

		validateRange(from, to);

		// length = -1 is the DataTables "All" entry. There is no "all" against a paged upstream, so it
		// resolves to the biggest page the search allows rather than looping the whole table into memory.
		int size = length > 0 ? length : MAX_PAGE_SIZE;
		int page = start / size;

		var result = service.searchMessages(page, size, from, to, direction, status, currency,
				reference, account, bic);

		// recordsTotal == recordsFiltered on purpose: the upstream applies the filters, so the only
		// total it can report is the filtered one — and DataTables reads recordsFiltered for paging.
		long total = result != null ? result.getTotalElements() : 0;
		List<SwiftMessageSummaryDto> content = result != null && result.getContent() != null
				? result.getContent() : List.of();

		return ResponseEntity.ok(DataTableDto.<SwiftMessageSummaryDto>builder()
				.draw(draw).start(start)
				.recordsTotal(total)
				.recordsFiltered(total)
				.data(content)
				.build());
	}

	/**
	 * Same calendar the holidays screen reads, exposed under the messages permission: a messages-only
	 * viewer still needs "outbound is held today" to make sense of a list full of PENDING rows.
	 */
	@GetMapping("/business-day-status")
	ResponseEntity<BusinessDayStatusDto> getBusinessDayStatus() throws ValidationException {

		return ResponseEntity.ok(holidayService.getBusinessDayStatus());
	}

	/**
	 * The filtered list as a CSV download. Same filter params as {@code /paginated} — an export that
	 * quietly ignored the screen's filters would hand over every message under a filename that
	 * claims otherwise. Gated on {@code STP_MESSAGES_EXPORT} in SecurityConfig, ABOVE the view rule.
	 *
	 * The date range is REQUIRED and capped, like the RTGS review queue's download and the audit
	 * export: the export is a date-windowed extract, never "the whole table" — an unbounded sweep
	 * is exactly the upstream query that times out.
	 */
	@GetMapping("/export")
	ResponseEntity<byte[]> export(
			@RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(value = "direction", required = false) String direction,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "currency", required = false) String currency,
			@RequestParam(value = "reference", required = false) String reference,
			@RequestParam(value = "account", required = false) String account,
			@RequestParam(value = "bic", required = false) String bic) throws ValidationException {

		validateRange(from, to);

		byte[] csv = service.exportCsv(from, to, direction, status, currency, reference, account, bic);

		var filename = String.format("stp-messages-%s-to-%s.csv", from, to);

		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("text/csv"))
				.body(csv);
	}

	@GetMapping("/{messageId}")
	ResponseEntity<SwiftMessageDetailDto> getMessage(@PathVariable String messageId) throws ValidationException {

		return ResponseEntity.ok(service.getMessage(messageId));
	}

	/**
	 * One ceiling for the search and the export alike, read live from system settings
	 * ({@code STP_MESSAGES_MAX_RANGE_DAYS}) — the same value the page hands the date picker, so
	 * the UI can never offer a window the server will refuse. The range itself is optional on the
	 * search (no dates = page the whole history); the export makes both dates required.
	 */
	private void validateRange(LocalDate from, LocalDate to) throws ValidationException {

		if (from == null || to == null) {
			return;
		}
		if (from.isAfter(to)) {
			throw new ValidationException("From date cannot be after to date");
		}
		int maxRangeDays = systemSettingService.getStpMessagesMaxRangeDays();
		if (ChronoUnit.DAYS.between(from, to) > maxRangeDays) {
			throw new ValidationException(String.format("Date range cannot exceed %d days", maxRangeDays));
		}
	}
}
