package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.LocalDate;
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

	@GetMapping("/{messageId}")
	ResponseEntity<SwiftMessageDetailDto> getMessage(@PathVariable String messageId) throws ValidationException {

		return ResponseEntity.ok(service.getMessage(messageId));
	}
}
