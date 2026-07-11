package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;

import java.util.List;

/**
 * Replays audit records that could not reach the database when they happened.
 *
 * The order is ROTATE → READ → SAVE → DISCARD, and it is not negotiable. The listener is still
 * appending to the live file while this runs, so reading it in place would either lose the lines
 * that arrive mid-read or replay them twice. Rotating first gives us a file nobody else is touching.
 *
 * A replay that fails puts its records BACK on the live file rather than dropping them: the audit
 * trail's whole promise is that a record survives the outage that delayed it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditFallbackRetryJob {

	private final AuditFallbackService auditFallbackService;
	private final AuditLogRepository   auditLogRepository;

	/** A fallback file bigger than this means the database has been unreachable for a long time. */
	private static final long ALERT_SIZE_BYTES = 10L * 1024 * 1024;

	@Scheduled(cron = "${app.job.schedule.audit-fallback-retry:0 */5 * * * *}")
	public void replayFallbackRecords() {

		var workFile = auditFallbackService.rotate();
		if (workFile.isEmpty()) {
			return;
		}

		List<AuditLog> auditLogs = auditFallbackService.read(workFile.get());

		if (auditLogs.isEmpty()) {
			// Nothing salvageable (an empty or wholly corrupt file) — drop it, or it is rotated forever.
			auditFallbackService.discard(workFile.get());
			return;
		}

		log.info("Replaying {} audit record(s) from the fallback file", auditLogs.size());

		try {
			auditLogRepository.saveAll(auditLogs);
			auditFallbackService.discard(workFile.get());
			log.info("Replayed {} audit record(s) into the audit trail", auditLogs.size());

		} catch (Exception e) {
			// The database is still unwell. Put them back and let the next run try again — discarding
			// the work file here would destroy exactly the records the fallback exists to protect.
			log.error("Could not replay {} audit record(s) — returning them to the fallback file",
					auditLogs.size(), e);
			auditFallbackService.restore(auditLogs);
			auditFallbackService.discard(workFile.get());
		}

		alertIfFileIsGrowing();
	}

	private void alertIfFileIsGrowing() {

		long size = auditFallbackService.fallbackFileSize();

		if (size > ALERT_SIZE_BYTES) {
			log.error("The audit fallback file is {} MB — audit records are NOT reaching the database. "
					+ "Check the database before the disk fills.", size / (1024 * 1024));
		}
	}
}
