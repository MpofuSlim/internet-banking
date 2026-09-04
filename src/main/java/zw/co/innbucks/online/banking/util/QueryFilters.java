package zw.co.innbucks.online.banking.util;

import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Turning what an officer typed into a filter bar into the values a null-tolerant query expects.
 *
 * <p>Three small conversions, together because they are always used together and because each one
 * has a wrong-looking-but-correct detail that is worth stating once rather than rediscovering:
 *
 * <ul>
 *   <li>an empty search box means NO filter, not a search for the empty string — which would match
 *       every row and look like it worked;</li>
 *   <li>a term a user typed is data, not syntax: an unescaped {@code %} or {@code _} is a wildcard
 *       that silently widens their search;</li>
 *   <li>the upper bound of a day range is the START of the next day, because a date is a point at
 *       midnight and a closed {@code <=} drops everything that happened during the final day.</li>
 * </ul>
 *
 * <p>The invoice-discounting back-office list has private copies of these three; they are left
 * alone deliberately — that is a live money-path service, and rewiring it buys nothing here. This
 * is where the next caller should come, and where invoice discounting can move when it is next
 * touched for a reason of its own.
 */
public final class QueryFilters {

	private QueryFilters() {
	}

	/** A LIKE term, or null when the officer typed nothing. Null MUST mean "no filter". */
	public static String likeTerm(String search) {

		return StringUtils.hasText(search) ? ServiceUtils.escapeLikeWildcards(search) : null;
	}

	/** Inclusive lower bound: the first instant of the day the officer picked. */
	public static LocalDateTime startOfDay(LocalDate date) {

		return date == null ? null : date.atStartOfDay();
	}

	/**
	 * EXCLUSIVE upper bound: the first instant of the day AFTER the one picked, so a row created at
	 * 23:59 on the last day of the range is still inside it. Queries pair this with {@code <}.
	 */
	public static LocalDateTime dayAfter(LocalDate date) {

		return date == null ? null : date.plusDays(1).atStartOfDay();
	}
}
