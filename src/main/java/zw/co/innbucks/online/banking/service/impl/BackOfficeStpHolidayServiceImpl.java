package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.trustlink.BusinessDayStatusDto;
import zw.co.innbucks.core.dto.trustlink.HolidayDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.service.BackOfficeStpHolidayService;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class BackOfficeStpHolidayServiceImpl implements BackOfficeStpHolidayService {

	/** Every audit record about a holiday names it the same way. */
	private static final String AUDIT_RESOURCE_TYPE = "RtgsHoliday";

	/** What the calendar screen shows: last year's dates for context, two years ahead to plan. */
	private static final int LOOKBACK_YEARS  = 1;
	private static final int LOOKAHEAD_YEARS = 2;

	private static final String UPSTREAM_UNAVAILABLE =
			"The RTGS holiday calendar is unavailable at the moment, please try again later.";

	private final TrustlinkClient     trustlinkClient;
	private final AuditEventPublisher auditEventPublisher;

	@Override
	public List<HolidayDto> getHolidays(LocalDate from, LocalDate to) throws ValidationException {

		var holidays = call("list " + from + ".." + to, () -> trustlinkClient.getHolidays(from, to));

		// Most recent first: at ~15 rows a year over a three-year window, ascending order would bury
		// the dates ops actually care about (today's and the next few) pages deep behind last year's.
		return holidays.stream()
				.sorted(Comparator.comparing(HolidayDto::getDate,
						Comparator.nullsLast(Comparator.reverseOrder())))
				.toList();
	}

	@Override
	public List<HolidayDto> getManagedHolidays() throws ValidationException {

		var today = LocalDate.now();
		return getHolidays(today.minusYears(LOOKBACK_YEARS), today.plusYears(LOOKAHEAD_YEARS));
	}

	@Override
	public HolidayDto createHoliday(HolidayDto request) throws ValidationException {

		if (request == null || request.getDate() == null) {
			throw new ValidationException("Holiday date is required");
		}
		if (!StringUtils.hasText(request.getName())) {
			throw new ValidationException("Holiday name is required");
		}

		// Never let a caller dictate the identity of a new row — trustlink mints it.
		var holiday = HolidayDto.builder()
				.date(request.getDate())
				.name(request.getName().trim())
				.build();

		var created = call("create " + holiday.getDate(), () -> trustlinkClient.createHoliday(holiday));

		publishChange(created != null ? created.getId() : null, holiday.getDate(), holiday.getName(), "added");

		return created;
	}

	@Override
	public void deleteHoliday(String id) throws ValidationException {

		if (!StringUtils.hasText(id)) {
			throw new ValidationException("Holiday id is required");
		}

		// Resolve what is about to disappear BEFORE deleting it — after the call the date and name
		// are gone, and "a holiday was removed" answers none of the questions the trail exists for.
		var removed = findInManagedWindow(id);

		call("delete " + id, () -> {
			trustlinkClient.deleteHoliday(id);
			return null;
		});

		publishChange(id,
				removed != null ? removed.getDate() : null,
				removed != null ? removed.getName() : null,
				"removed");
	}

	@Override
	public BusinessDayStatusDto getBusinessDayStatus() throws ValidationException {

		return call("business-day-status", trustlinkClient::getBusinessDayStatus);
	}

	/**
	 * Best-effort lookup of the row a delete is about to remove. A failure here must not block the
	 * delete — the audit record simply carries less detail than it would have.
	 */
	private HolidayDto findInManagedWindow(String id) {

		try {
			return getManagedHolidays().stream()
					.filter(holiday -> id.equals(holiday.getId()))
					.findFirst()
					.orElse(null);
		} catch (Exception e) {
			log.warn("Could not resolve holiday {} before deletion — auditing without its details", id);
			return null;
		}
	}

	private void publishChange(String resourceId, LocalDate date, String name, String change) {

		var event = AuditEvent.builder()
				.action(AuditAction.CONFIG_CHANGED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(resourceId)
				.build();
		event.with("change", change);
		event.with("date", date != null ? date.toString() : null);
		event.with("name", name);
		auditEventPublisher.publish(event);
	}

	/**
	 * Runs one trustlink call and converts anything it throws into the exception the controller
	 * layer already surfaces as a readable message. Feign's own exceptions carry upstream URLs and
	 * response bodies — never worth putting in front of a user, always worth having in the log.
	 */
	private <T> T call(String description, Supplier<T> upstreamCall) throws ValidationException {

		try {
			return upstreamCall.get();
		} catch (Exception e) {
			log.error("Trustlink holiday calendar call failed [{}]: {}", description, e.getMessage(), e);
			throw new ValidationException(UPSTREAM_UNAVAILABLE);
		}
	}
}
