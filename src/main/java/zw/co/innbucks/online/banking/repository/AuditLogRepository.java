package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.online.banking.domain.model.AuditLog;

/**
 * Append-and-read only. Every delete method is overridden to throw, so no code path — including a
 * well-meaning future service or a Spring Data derived query — can remove an audit record. Ageing
 * data leaves the table by DROPPING a whole monthly partition (see AuditPartitionManagementJob),
 * which never travels through this repository.
 *
 * Does not extend the core JpaCrudRepository: AuditLog is not an AbstractEntity (no soft delete,
 * no updated column), and JpaCrudService would offer an update path that must not exist.
 */
@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, String>, JpaSpecificationExecutor<AuditLog> {

	String IMMUTABLE = "Audit records are immutable — they are never deleted, only aged out by dropping a partition";

	@Override
	default void delete(AuditLog entity) {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteById(String id) {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteAll() {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteAll(Iterable<? extends AuditLog> entities) {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteAllById(Iterable<? extends String> ids) {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteAllInBatch() {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteAllInBatch(Iterable<AuditLog> entities) {

		throw new UnsupportedOperationException(IMMUTABLE);
	}

	@Override
	default void deleteAllByIdInBatch(Iterable<String> ids) {

		throw new UnsupportedOperationException(IMMUTABLE);
	}
}
