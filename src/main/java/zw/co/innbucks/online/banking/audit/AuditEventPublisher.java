package zw.co.innbucks.online.banking.audit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The single door into the audit trail. Services publish through this; nothing else touches
 * {@link AuditEvent}.
 *
 * Two guarantees callers can rely on:
 *
 * 1. AUDIT NEVER BREAKS A BUSINESS FLOW. Every publish is wrapped — a failure here is logged and
 *    swallowed. A payment must not fail because we could not describe it.
 * 2. THE EVENT IS SELF-CONTAINED. The current user, IP, session and user agent are copied into the
 *    event here, on the caller's thread. They live in thread-locals that no longer exist by the
 *    time the async listener runs, so anything not captured now is lost.
 *
 * Ops can silence a misbehaving pipeline at runtime with the AUDIT_ENABLED system setting (admin →
 * System Settings, no restart). It is the last remaining SystemSetting feature flag — a system-wide
 * pipeline switch, not a per-client-type capability, so it does NOT belong on the ClientFeature matrix.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditEventPublisher {

	private final ApplicationEventPublisher eventPublisher;
	private final SystemSettingService      systemSettingService;

	/**
	 * The kill switch is read on EVERY event — logins, approvals, every transaction — so unlike the
	 * per-request ZIPIT check it is memoised briefly rather than hitting the database each time. A
	 * toggle still takes effect within this window without a restart.
	 */
	private static final long   FLAG_CACHE_MILLIS = 10_000L;
	private volatile boolean    auditEnabled;
	private volatile long       flagReadAt;

	/**
	 * Actions the kill switch does NOT silence.
	 *
	 * The switch is off? Then somebody turned it off, and THAT is the one record you would most want to
	 * find afterwards. Left to the normal rule it would be the first thing suppressed — the trail would
	 * simply stop, with nothing in it to say who stopped it or when. A configuration change is also a
	 * handful of records a year, so exempting it costs nothing even when the pipeline is being silenced
	 * precisely because it is misbehaving.
	 */
	private static final Set<AuditAction> ALWAYS_RECORDED = EnumSet.of(AuditAction.CONFIG_CHANGED);

	public void publish(AuditEvent event) {

		try {
			if (event == null || event.getAction() == null) {
				return;
			}
			if (!isAuditEnabled() && !ALWAYS_RECORDED.contains(event.getAction())) {
				return;
			}

			captureContext(event);
			eventPublisher.publishEvent(event);

		} catch (Exception e) {
			// Deliberately swallowed — see the class javadoc. Log with the action so a systematically
			// failing publish is visible without breaking whatever the user was doing.
			log.error("Failed to publish audit event [{}] — business flow continues",
					event == null ? "null" : event.getAction(), e);
		}
	}

	/** Something succeeded, with no resource or extra detail worth naming. */
	public void publishSuccess(AuditAction action) {

		publish(AuditEvent.builder().action(action).result(AuditResult.SUCCESS).build());
	}

	/** Something succeeded against a specific resource. */
	public void publishSuccess(AuditAction action, String resourceType, String resourceId,
	                           Map<String, Object> details) {

		publish(AuditEvent.builder()
				.action(action)
				.result(AuditResult.SUCCESS)
				.resourceType(resourceType)
				.resourceId(resourceId)
				.details(details)
				.build());
	}

	/** Something was attempted and failed — the reason is the point of the record. */
	public void publishFailure(AuditAction action, String failureReason, Map<String, Object> details) {

		publish(AuditEvent.builder()
				.action(action)
				.result(AuditResult.FAILURE)
				.failureReason(failureReason)
				.details(details)
				.build());
	}

	/** Something was refused before it ran — no permission, feature switched off. */
	public void publishDenied(AuditAction action, String failureReason, Map<String, Object> details) {

		publish(AuditEvent.builder()
				.action(action)
				.result(AuditResult.DENIED)
				.failureReason(failureReason)
				.details(details)
				.build());
	}

	/**
	 * A state change on a resource, recorded as the fields that actually changed. Diffing happens
	 * here, on the caller's thread, while the entity's Hibernate session is still open.
	 */
	public void publishChange(AuditAction action, String resourceType, String resourceId,
	                          Object before, Object after) {

		var event = AuditEvent.builder()
				.action(action)
				.result(AuditResult.SUCCESS)
				.resourceType(resourceType)
				.resourceId(resourceId)
				.build();

		event.with("changes", AuditDiffUtil.diff(before, after));
		publish(event);
	}

	/**
	 * Fills in only what the caller left blank. Callers who know better than the security context MUST
	 * win: a failed login knows the attempted username but has no principal; an authentication-success
	 * event fires before the context is populated; a destroyed session names a user who is not the one
	 * on the current thread. Overwriting those would misattribute the record to the wrong person.
	 */
	private void captureContext(AuditEvent event) {

		var user = WebUtil.getCurrentUser();

		if (Objects.nonNull(user)) {
			event.setUserId(firstNonNull(event.getUserId(), user.getId()));
			event.setUsername(firstNonNull(event.getUsername(), user.getUsername()));
			event.setUserFullName(firstNonNull(event.getUserFullName(), user.getFullName()));
			event.setParticipantId(firstNonNull(event.getParticipantId(), user.getParticipantId()));
			event.setParticipantName(firstNonNull(event.getParticipantName(), user.getParticipantName()));
		}

		event.setIpAddress(firstNonNull(event.getIpAddress(), WebUtil.getClientIpAddress()));
		event.setUserAgent(firstNonNull(event.getUserAgent(), userAgent()));

		// Fingerprint whatever we end up with, INCLUDING a session id the caller set. Callers do set it
		// — a destroyed session knows its own id and the current thread does not (see
		// AuthenticationEventListener) — and firstNonNull leaves caller values alone, so fingerprinting
		// only inside the request-derived branch would quietly let the raw id straight through on
		// exactly the LOGOUT / SESSION_DESTROYED records. One choke point, no exceptions.
		event.setSessionId(fingerprint(firstNonNull(event.getSessionId(), requestSessionId())));

		event.setOccurred(LocalDateTime.now());

		event.setTransactional(recordOnlyIfCommitted(event));
	}

	/**
	 * Which listener takes the event.
	 *
	 * A SUCCESS published inside a transaction waits for the commit — a change undone by a rollback
	 * must not be recorded as if it happened. Everything else goes out immediately: a FAILURE or a
	 * DENIAL is very often the reason the surrounding transaction is about to roll back, and that is
	 * exactly the record we must not lose. An event published outside a transaction has no commit to
	 * wait for at all — an AFTER_COMMIT listener would simply never fire.
	 */
	private boolean recordOnlyIfCommitted(AuditEvent event) {

		return AuditResult.SUCCESS == event.getResult()
				&& TransactionSynchronizationManager.isActualTransactionActive();
	}

	private String firstNonNull(String callerValue, String contextValue) {

		return Objects.nonNull(callerValue) ? callerValue : contextValue;
	}

	/**
	 * WebUtil.getUserAgent() dereferences the request unconditionally, which NPEs on a background
	 * thread with no bound request — audit publishes from schedulers and async flows, so read it
	 * defensively here.
	 */
	private String userAgent() {

		var user = WebUtil.getCurrentUser();
		if (Objects.nonNull(user) && Objects.nonNull(user.getUserAgent())) {
			return user.getUserAgent();
		}

		var request = WebUtil.getHttpServletRequest();
		return Objects.isNull(request) ? null : request.getHeader("User-Agent");
	}

	/** The live session id, for {@link #fingerprint} to consume. NEVER let this reach an audit record. */
	private String requestSessionId() {

		var request = WebUtil.getHttpServletRequest();
		if (Objects.isNull(request)) {
			return null;
		}

		// Never create a session just to audit — false forces "existing session or nothing".
		var session = request.getSession(false);
		return Objects.isNull(session) ? null : session.getId();
	}

	/**
	 * What the audit trail stores in place of a session id.
	 *
	 * The raw id is the live JSESSIONID: anyone who can read it can replay it and become that user, no
	 * password and no 2FA. The audit trail is READ by people who are not that user — an Auditor holds
	 * AUDIT_VIEW precisely so they can look at everyone else's logins — so storing the raw id would
	 * hand every auditor a session-takeover primitive against every user they audit. It also reaches
	 * the fallback file and, on the last-resort path, the application log.
	 *
	 * A digest keeps the only property the trail actually needs — whether two records belong to the
	 * same session — and destroys the one it must not have. No salt: a session id is already 128+ bits
	 * of randomness, so there is nothing to brute-force, and an unsalted digest stays comparable across
	 * restarts and across nodes, which a per-instance salt would not.
	 */
	private String fingerprint(String sessionId) {

		if (Objects.isNull(sessionId)) {
			return null;
		}

		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(sessionId.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);

		} catch (NoSuchAlgorithmException e) {
			// SHA-256 is mandated by the JDK spec, so this cannot happen — but if it somehow did, the
			// one thing we must NOT do is fall back to the raw id.
			log.error("Could not fingerprint the session id for the audit record", e);
			return null;
		}
	}

	private boolean isAuditEnabled() {

		long now = System.currentTimeMillis();
		if (now - flagReadAt > FLAG_CACHE_MILLIS) {
			auditEnabled = systemSettingService.isFeatureEnabled(SystemSettingService.AUDIT_ENABLED_KEY);
			flagReadAt = now;
		}
		return auditEnabled;
	}
}
