package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.HolidayDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;

import java.util.List;
import java.util.Locale;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Thin proxy onto trustlink-integration's holiday calendar. No local entity, no local table —
 * see {@link BackOfficeStpHolidayService} for why the calendar lives at the terminal hop.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/stp/holidays")
public class BackOfficeStpHolidayApiController {

	private final BackOfficeStpHolidayService service;

	/**
	 * The DataTables server-side contract. Trustlink has no paging (≈15 rows a year, so the whole
	 * managed window is a couple of dozen rows) — fetch it once and slice here rather than teaching
	 * the upstream API to page a list this small.
	 */
	@GetMapping("/paginated")
	ResponseEntity<DataTableDto<HolidayDto>> getHolidays(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) throws ValidationException {

		var holidays = filter(service.getManagedHolidays(), search);

		// length = -1 is the DataTables "All" entry; anything past the end must yield an empty page,
		// not an IndexOutOfBounds.
		int from = Math.min(Math.max(start, 0), holidays.size());
		int to = length < 0 ? holidays.size() : Math.min(from + length, holidays.size());

		return ResponseEntity.ok(DataTableDto.<HolidayDto>builder()
				.draw(draw).start(start)
				.recordsTotal(holidays.size())
				.recordsFiltered(holidays.size())
				.data(holidays.subList(from, to))
				.build());
	}

	@PostMapping
	ResponseEntity<HolidayDto> createHoliday(@RequestBody HolidayDto request) throws ValidationException {

		return ResponseEntity.ok(service.createHoliday(request));
	}

	@DeleteMapping("/{holidayId}")
	ResponseEntity<Void> deleteHoliday(@PathVariable String holidayId) throws ValidationException {

		service.deleteHoliday(holidayId);
		return ResponseEntity.ok().build();
	}

	@GetMapping("/business-day-status")
	ResponseEntity<BusinessDayStatusDto> getBusinessDayStatus() throws ValidationException {

		return ResponseEntity.ok(service.getBusinessDayStatus());
	}

	/** Free-text match over what the table actually renders: the date and the name. */
	private List<HolidayDto> filter(List<HolidayDto> holidays, String search) {

		if (!StringUtils.hasText(search)) {
			return holidays;
		}

		var term = search.trim().toLowerCase(Locale.ROOT);
		return holidays.stream()
				.filter(holiday -> contains(holiday.getName(), term)
						|| contains(holiday.getDate() != null ? holiday.getDate().toString() : null, term))
				.toList();
	}

	private boolean contains(String value, String term) {

		return value != null && value.toLowerCase(Locale.ROOT).contains(term);
	}
}
