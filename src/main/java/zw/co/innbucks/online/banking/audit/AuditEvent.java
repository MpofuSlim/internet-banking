package zw.co.innbucks.online.banking.audit;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * A single audited happening, carried from the calling thread to the async listener.
 *
 * The event is a SELF-CONTAINED snapshot. SecurityContext and the request attributes are
 * thread-locals that do not exist on the listener thread, so {@link AuditEventPublisher} copies
 * the user, IP, session and user agent INTO the event before publishing and the listener reads
 * nothing but this object. Same rule for {@code details}: it must hold plain values only — never a
 * lazily-loaded JPA entity, whose session is long gone by the time the listener runs.
 *
 * Callers only set the business fields (action, result, resource, details); the publisher fills the
 * context and {@code occurred}. {@code username} is the one context field a caller may set itself —
 * a failed login has no authenticated principal, only an attempted username.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditEvent {

	// ----- set by the caller -----
	private AuditAction  action;
	private AuditResult  result;
	private String       resourceType;
	private String       resourceId;
	private String       failureReason;
	@Builder.Default
	private Map<String, Object> details = new HashMap<>();

	// ----- set by the publisher (context snapshot) -----
	private String        userId;
	private String        username;
	private String        userFullName;
	private String        participantId;
	private String        participantName;
	private String        ipAddress;
	private String        userAgent;
	private String        sessionId;
	private LocalDateTime occurred;

	/**
	 * True when the publish happened inside an active database transaction. Routes the event to the
	 * AFTER_COMMIT listener so a rolled-back business change is never audited as if it happened;
	 * false (a failed login, an access denial) routes it to the plain listener, which always fires.
	 * Set from the actual transaction state at publish time — never guessed by the caller.
	 */
	private boolean transactional;

	/** Null-safe detail put — callers can chain without pre-creating the map. */
	public AuditEvent with(String key, Object value) {

		if (details == null) {
			details = new HashMap<>();
		}
		if (value != null) {
			details.put(key, value);
		}
		return this;
	}
}
