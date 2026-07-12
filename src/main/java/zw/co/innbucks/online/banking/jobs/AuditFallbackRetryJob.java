package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;

import java.util.ArrayList;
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
			log.info("Replayed {} audit record(s) into the audit trail", auditLogs.size());

		} catch (Exception e) {
			// saveAll is ONE transaction, so this told us nothing about WHICH record it choked on — and
			// rolled back the good ones with it. Go again, one at a time, to find out.
			log.warn("Bulk replay of {} audit record(s) failed — retrying them individually to isolate "
					+ "the cause", auditLogs.size(), e);
			replayIndividually(auditLogs);
		}

		auditFallbackService.discard(workFile.get());
		alertIfFileIsGrowing();
	}

	/**
	 * Replays record by record, so one unwritable record cannot take the batch down with it, and sorts
	 * the failures into the two cases that need opposite treatment:
	 *
	 * DATABASE UNWELL — nothing lands. The records are fine; put them back and try again next run.
	 * Discarding them here would destroy exactly what the fallback exists to protect.
	 *
	 * POISON RECORD — some land and some do not. A database that just accepted its neighbour is not
	 * down, so the fault is in the record itself (a value too long for its column, a timestamp outside
	 * every partition) and no amount of retrying will change that. Left on the live file it would be
	 * replayed forever, and every good record queued behind it would never be written — one malformed
	 * row would silently cost us the whole trail. Quarantine it instead.
	 *
	 * Whether anything else succeeded is a better discriminator than the exception type: PostgreSQL
	 * reports "no partition of relation found for row" as an integrity violation, exactly like a
	 * value-too-long — but the first is a recoverable operational fault (create the partition, replay)
	 * and the second is not. When the partitions run out EVERY record fails, so this rule correctly
	 * keeps them for retry rather than quarantining the lot.
	 */
	private void replayIndividually(List<AuditLog> auditLogs) {

		List<AuditLog> failed = new ArrayList<>();
		int replayed = 0;

		for (AuditLog auditLog : auditLogs) {
			try {
				auditLogRepository.save(auditLog);
				replayed++;

			} catch (Exception e) {
				log.error("Audit record [{}] from {} could not be replayed", auditLog.getAction(),
						auditLog.getCreated(), e);
				failed.add(auditLog);
			}
		}

		if (failed.isEmpty()) {
			log.info("Replayed {} audit record(s) into the audit trail", replayed);
			return;
		}

		if (replayed == 0) {
			log.error("The database accepted NONE of the {} audit record(s) — it is still unwell. "
					+ "Returning them to the fallback file for the next run.", failed.size());
			auditFallbackService.restore(failed);
			return;
		}

		log.error("Replayed {} audit record(s), but {} were REFUSED by a database that is otherwise "
						+ "healthy — the fault is in those records, so retrying them would jam the replay of "
						+ "every record behind them. Quarantining them.", replayed, failed.size());
		auditFallbackService.quarantine(failed);
	}

	private void alertIfFileIsGrowing() {

		long size = auditFallbackService.fallbackFileSize();

		if (size > ALERT_SIZE_BYTES) {
			log.error("The audit fallback file is {} MB — audit records are NOT reaching the database. "
					+ "Check the database before the disk fills.", size / (1024 * 1024));
		}
	}
}
