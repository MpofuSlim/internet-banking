package zw.co.innbucks.online.banking.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * The filters the audit search screen offers. Every field is optional EXCEPT the date range, which
 * is always applied — see {@link #from()} / {@link #to()}.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditSearchCriteria {

	/** The longest window a single query may span. Beyond this, searches get expensive fast. */
	public static final int MAX_RANGE_DAYS = 30;

	/** What a search with no dates means: the last week, not the whole table. */
	public static final int DEFAULT_RANGE_DAYS = 7;

	private LocalDate     fromDate;
	private LocalDate     toDate;
	private String        username;
	private String        userId;
	private String        participantId;
	private AuditAction   action;
	private AuditCategory category;
	private AuditResult   result;
	private String        resourceId;
	private String        ipAddress;
	/** Free-text box on the screen — matched against username, resource id and IP. */
	private String        search;

	/**
	 * The date range is NOT optional, even when the user picks no dates: audit_logs is partitioned by
	 * {@code created}, so a query without a bounded range scans every monthly partition. Defaulting to
	 * the last week keeps the common case fast and the uncommon case honest.
	 */
	public LocalDateTime from() {

		LocalDate start = fromDate != null ? fromDate : to().toLocalDate().minusDays(DEFAULT_RANGE_DAYS);
		return start.atStartOfDay();
	}

	public LocalDateTime to() {

		LocalDate end = toDate != null ? toDate : LocalDate.now();
		return end.atTime(java.time.LocalTime.MAX);
	}

	/** True when the requested window is wider than we are prepared to scan in one query. */
	public boolean exceedsMaxRange() {

		return ChronoUnit.DAYS.between(from(), to()) > MAX_RANGE_DAYS;
	}
}
