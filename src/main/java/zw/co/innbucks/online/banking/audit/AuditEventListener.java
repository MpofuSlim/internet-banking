package zw.co.innbucks.online.banking.audit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;

import java.util.Map;

/**
 * Writes published events to the audit table, off the caller's thread.
 *
 * TWO ENTRY POINTS, EXACTLY ONE FIRES PER EVENT. An AFTER_COMMIT listener never runs when there is
 * no transaction — a failed login would vanish. A plain listener always runs — but it would record
 * a business change that a later rollback undid. So the publisher stamps each event with whether a
 * transaction was actually active, and each method here ignores the events that are not its own.
 *
 * The event carries everything needed; this class touches no thread-local (SecurityContext and the
 * request are long gone on the executor thread).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditEventListener {

	private final AuditLogRepository   auditLogRepository;
	private final AuditFallbackService auditFallbackService;

	/** Business changes — recorded only once the change they describe is actually committed. */
	@Async("auditExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onTransactionalEvent(AuditEvent event) {

		if (!event.isTransactional()) {
			return;
		}
		persist(event);
	}

	/** Everything outside a transaction — failed logins, access denials, session events. */
	@Async("auditExecutor")
	@EventListener
	public void onNonTransactionalEvent(AuditEvent event) {

		if (event.isTransactional()) {
			return;
		}
		persist(event);
	}

	private void persist(AuditEvent event) {

		AuditLog auditLog = toAuditLog(event);

		try {
			auditLogRepository.save(auditLog);

		} catch (Exception e) {
			// The database is the primary sink, not the only one: spill to a file so a DB outage delays
			// audit records rather than destroying them. AuditFallbackRetryJob replays them later.
			log.error("Could not persist audit record [{}] — writing to the fallback file",
					event.getAction(), e);
			auditFallbackService.write(auditLog);
		}
	}

	private AuditLog toAuditLog(AuditEvent event) {

		Map<String, Object> details = AuditSanitizer.sanitize(event.getDetails());

		return AuditLog.builder()
				.userId(event.getUserId())
				.username(event.getUsername())
				.userFullName(event.getUserFullName())
				.participantId(event.getParticipantId())
				.participantName(event.getParticipantName())
				.action(event.getAction())
				.category(event.getAction().getCategory())
				.resourceType(event.getResourceType())
				.resourceId(event.getResourceId())
				.ipAddress(event.getIpAddress())
				// Column-width guards: a spoofed User-Agent or a long downstream error message would
				// otherwise fail the insert and cost us the whole record.
				.userAgent(truncate(event.getUserAgent(), 500))
				.sessionId(truncate(event.getSessionId(), 100))
				.result(event.getResult())
				.failureReason(truncate(event.getFailureReason(), 500))
				.details(AuditJson.toJson(details))
				.created(event.getOccurred())
				.build();
	}

	private String truncate(String value, int max) {

		if (value == null || value.length() <= max) {
			return value;
		}
		return value.substring(0, max);
	}
}
