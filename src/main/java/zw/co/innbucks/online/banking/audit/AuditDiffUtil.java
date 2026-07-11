package zw.co.innbucks.online.banking.audit;

import lombok.extern.slf4j.Slf4j;
import zw.co.innbucks.core.util.Util;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Turns a before/after pair into the list of fields that actually changed, so an audit record says
 * "status: PENDING → AUTH_APPROVED" instead of dumping two whole objects.
 *
 * Call this on the thread that owns the entity (inside the business transaction), never from the
 * async listener — converting a managed entity walks its fields and a lazy association would blow
 * up once the Hibernate session is closed. Prefer handing it plain snapshots (a small Map or a DTO)
 * over passing entities with associations.
 */
@Slf4j
public final class AuditDiffUtil {

	/**
	 * Noise that changes on every write or must never be recorded. Compared case-insensitively so
	 * {@code passwordHash} and {@code PasswordHash} are both dropped.
	 */
	private static final Set<String> IGNORED_FIELDS = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

	static {
		IGNORED_FIELDS.addAll(Set.of("created", "updated", "deleted", "version", "password", "pin", "token",
				"secret", "otp", "clearToken"));
	}

	public static final String BEFORE = "before";
	public static final String AFTER  = "after";

	private AuditDiffUtil() {

	}

	/**
	 * Changed fields as {@code {field: {before: x, after: y}}} — empty when nothing changed, which is
	 * itself worth knowing (an approval that altered nothing).
	 */
	public static Map<String, Object> diff(Object before, Object after) {

		return diff(toMap(before), toMap(after));
	}

	public static Map<String, Object> diff(Map<String, Object> before, Map<String, Object> after) {

		Map<String, Object> changes = new LinkedHashMap<>();

		// A creation has no before state and a deletion no after state — both are ordinary calls here.
		before = before == null ? Map.of() : before;
		after = after == null ? Map.of() : after;

		// Union of both key sets — Jackson drops null-valued fields, so a value cleared to null only
		// shows up as a key present in "before" and absent from "after" (and vice versa for a value set).
		Set<String> fields = new TreeSet<>();
		fields.addAll(before.keySet());
		fields.addAll(after.keySet());

		for (String field : fields) {

			if (IGNORED_FIELDS.contains(field)) {
				continue;
			}

			Object oldValue = before.get(field);
			Object newValue = after.get(field);

			if (Objects.equals(oldValue, newValue)) {
				continue;
			}

			Map<String, Object> change = new LinkedHashMap<>();
			change.put(BEFORE, oldValue);
			change.put(AFTER, newValue);
			changes.put(field, change);
		}

		return changes;
	}

	private static Map<String, Object> toMap(Object value) {

		if (value == null) {
			return new HashMap<>();
		}
		if (value instanceof Map<?, ?> map) {
			Map<String, Object> copy = new HashMap<>();
			map.forEach((k, v) -> copy.put(String.valueOf(k), v));
			return copy;
		}

		try {
			return Util.toJsonMap(value);
		} catch (Exception e) {
			// A diff is never worth failing a business flow for — record that we could not read it.
			log.warn("Could not convert {} for audit diff", value.getClass().getSimpleName(), e);
			return new HashMap<>();
		}
	}
}
