package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.HolidayDto;
import zw.co.innbucks.core.exception.ValidationException;

import java.time.LocalDate;
import java.util.List;

/**
 * The back office's window onto the RTGS holiday calendar. trustlink-integration owns the
 * calendar and the enforcement gate — this app keeps NO holiday table of its own, it proxies
 * every read and write through {@code TrustlinkClient} so the terminal hop stays the single
 * source of truth for every channel.
 *
 * Every method translates an upstream failure into a {@link ValidationException}, which core's
 * DefaultExceptionHandler renders as a plain-text 400 that helper.js {@code getSafeErrorMessage}
 * shows verbatim — a raw Feign exception would reach the user as a stack-trace-shaped 500.
 */
public interface BackOfficeStpHolidayService {

	/** Holidays with a date in {@code [from, to]}, most recent first. */
	List<HolidayDto> getHolidays(LocalDate from, LocalDate to) throws ValidationException;

	/** The calendar window the back office screen manages: a year back, two years forward. */
	List<HolidayDto> getManagedHolidays() throws ValidationException;

	HolidayDto createHoliday(HolidayDto request) throws ValidationException;

	void deleteHoliday(String id) throws ValidationException;

	BusinessDayStatusDto getBusinessDayStatus() throws ValidationException;
}
