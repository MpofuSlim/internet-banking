package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.model.AuditLog;

import java.nio.file.Path;
import java.util.List;

/**
 * The audit trail's safety net: when the database write fails, the record goes to a local file
 * instead of being lost. One JSON object per line (JSONL), appended.
 *
 * AuditFallbackRetryJob rotates the file and replays it once the database is healthy again.
 */
public interface AuditFallbackService {

	/** Append one audit record to the fallback file. Never throws — this is already the failure path. */
	void write(AuditLog auditLog);

	/**
	 * Renames the live fallback file out of the way and returns the work file, or empty when there is
	 * nothing to replay.
	 *
	 * ROTATE, THEN READ — never read the live file. The listener keeps appending to it while the retry
	 * job runs, and reading a file that is being written to either loses the lines that arrive during
	 * the read or replays them twice.
	 */
	java.util.Optional<Path> rotate();

	/** Parses a rotated work file into records. Unparseable lines are logged and skipped, not fatal. */
	List<AuditLog> read(Path workFile);

	/** Deletes a work file whose records are all safely persisted. */
	void discard(Path workFile);

	/** Puts records back on the live fallback file after a failed replay, so the next run retries them. */
	void restore(List<AuditLog> auditLogs);

	/**
	 * Sets aside records the database will never accept, however often they are retried.
	 *
	 * They go to a .rejected file rather than back on the live one: a record the database keeps
	 * refusing would otherwise be replayed forever and block every good record queued behind it. This
	 * is a dead-letter queue, not a bin — the records are still on disk, and the log says to go and
	 * look at them.
	 */
	void quarantine(List<AuditLog> auditLogs);

	/** Size of the live fallback file in bytes — 0 when it does not exist. Used for alerting. */
	long fallbackFileSize();
}
