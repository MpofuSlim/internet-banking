package zw.co.innbucks.online.banking.audit;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Masks anything in an audit detail map that we must not store in clear.
 *
 * The audit trail exists to answer "who moved money where", which needs enough of an account number
 * to recognise it — so identifiers are PARTIALLY masked (last four digits kept) while credentials
 * are dropped entirely. Runs over nested maps and lists too: before/after diffs nest one level down
 * ({@code {account: {before: …, after: …}}}) and a masked field must stay masked inside them.
 */
public final class AuditSanitizer {

	private static final String MASK    = "****";
	private static final int    VISIBLE = 4;

	/** Key fragments whose value keeps its last four characters — enough to identify, not to reuse. */
	private static final Set<String> PARTIALLY_MASKED = caseInsensitive(
			"account", "accountnumber", "cardnumber", "card", "pan", "phone", "phonenumber", "mobile",
			"msisdn", "wallet", "iban");

	/** Key fragments whose value is dropped entirely — never useful in an audit record. */
	private static final Set<String> FULLY_MASKED = caseInsensitive(
			"password", "pin", "token", "cleartoken", "secret", "otp", "authcode", "apikey", "authorization");

	private AuditSanitizer() {

	}

	public static Map<String, Object> sanitize(Map<String, Object> details) {

		if (details == null || details.isEmpty()) {
			return details;
		}

		Map<String, Object> clean = new LinkedHashMap<>();
		details.forEach((key, value) -> clean.put(key, sanitizeValue(key, value)));
		return clean;
	}

	@SuppressWarnings("unchecked")
	private static Object sanitizeValue(String key, Object value) {

		if (value == null) {
			return null;
		}

		// A nested map inherits the OUTER key's sensitivity: in {"sourceAccount": {"before": …}} the
		// inner keys are "before"/"after" and carry no hint of their own.
		if (value instanceof Map<?, ?> map) {
			Map<String, Object> clean = new LinkedHashMap<>();
			map.forEach((k, v) -> {
				String childKey = String.valueOf(k);
				clean.put(childKey, sanitizeValue(isSensitive(childKey) ? childKey : key, v));
			});
			return clean;
		}

		if (value instanceof Iterable<?> items) {
			List<Object> clean = new ArrayList<>();
			items.forEach(item -> clean.add(sanitizeValue(key, item)));
			return clean;
		}

		if (matches(FULLY_MASKED, key)) {
			return MASK;
		}
		if (matches(PARTIALLY_MASKED, key)) {
			return maskAllButLast(String.valueOf(value));
		}

		return value;
	}

	private static boolean isSensitive(String key) {

		return matches(FULLY_MASKED, key) || matches(PARTIALLY_MASKED, key);
	}

	private static boolean matches(Set<String> fragments, String key) {

		if (!StringUtils.hasText(key)) {
			return false;
		}
		String normalised = key.toLowerCase();
		return fragments.stream().anyMatch(normalised::contains);
	}

	private static String maskAllButLast(String value) {

		if (!StringUtils.hasText(value)) {
			return value;
		}
		if (value.length() <= VISIBLE) {
			return MASK;
		}
		return MASK + value.substring(value.length() - VISIBLE);
	}

	private static Set<String> caseInsensitive(String... values) {

		Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		set.addAll(Set.of(values));
		return set;
	}
}
