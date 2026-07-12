package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.domain.dto.AuditSearchCriteria;
import zw.co.innbucks.online.banking.domain.model.AuditLog;

import java.util.Optional;

/** Read side of the audit trail — what the back office audit screen is built on. */
public interface AuditService {

	/**
	 * Paginated search, newest first. The criteria's date range is ALWAYS applied (defaulting to the
	 * last week) so PostgreSQL can prune partitions instead of scanning the whole table.
	 *
	 * @throws zw.co.innbucks.core.exception.ValidationException when the range exceeds
	 *         {@link AuditSearchCriteria#MAX_RANGE_DAYS}
	 */
	Page<AuditLog> search(AuditSearchCriteria criteria, Pageable pageable);

	Optional<AuditLog> get(String id);

	/** The same result set as {@link #search}, as CSV. Streams in pages — never loads it all at once. */
	byte[] exportCsv(AuditSearchCriteria criteria);
}
