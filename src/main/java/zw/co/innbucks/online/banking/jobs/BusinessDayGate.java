package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;

/**
 * The one answer to "is today an RTGS business day?" for every job that holds work over holidays.
 *
 * <p>FAIL-OPEN by design. trustlink-integration runs the same gate at the terminal hop and is the actual
 * enforcement point for RTGS, so a network blip here costs nothing — while failing closed would silently
 * hold every RTGS payment (and every invoice payout) of the day on an outage that has nothing to do with
 * the calendar. The worst case of proceeding is a message trustlink then holds itself.
 *
 * <p>Asked fresh on every run, never cached: holidays can be DELETED same-day (a date entered in error),
 * and a verdict cached at 09:00 would keep holding the whole day's work after the calendar is corrected —
 * while trustlink's live gate and every screen say the gate is open.
 *
 * <p>The static form exists for the two older processors whose constructors tests build positionally;
 * new jobs inject the component.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BusinessDayGate {

	private final BackOfficeStpHolidayService holidayService;

	public boolean isBusinessDay() {
		return isBusinessDay(holidayService);
	}

	public static boolean isBusinessDay(BackOfficeStpHolidayService holidayService) {
		try {
			var status = holidayService.getBusinessDayStatus();
			return status == null || status.isBusinessDay();
		} catch (Exception e) {
			log.warn("Could not read the RTGS business-day status — proceeding (trustlink enforces the gate): {}",
					e.getMessage());
			return true;
		}
	}
}
