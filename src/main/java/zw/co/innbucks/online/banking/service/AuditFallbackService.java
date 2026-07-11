package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.model.AuditLog;

/**
 * The audit trail's safety net: when the database write fails, the record goes to a local file
 * instead of being lost. One JSON object per line (JSONL), appended.
 *
 * AuditFallbackRetryJob rotates the file and replays it once the database is healthy again.
 */
public interface AuditFallbackService {

	/** Append one audit record to the fallback file. Never throws — this is already the failure path. */
	void write(AuditLog auditLog);
}
