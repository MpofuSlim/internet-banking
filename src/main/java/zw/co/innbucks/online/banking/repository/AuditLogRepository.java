package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;

import java.time.LocalDateTime;
import java.util.List;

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

	// ----- dashboard aggregates -----
	// Every one of these is bounded by :from/:to. That is not decoration: audit_logs is partitioned by
	// created, so an unbounded aggregate reads every monthly partition ever written.

	long countByActionInAndCreatedBetween(List<AuditAction> actions, LocalDateTime from, LocalDateTime to);

	long countByResultAndCreatedBetween(AuditResult result, LocalDateTime from, LocalDateTime to);

	long countByCreatedBetween(LocalDateTime from, LocalDateTime to);

	/** The newest record in the window — how the dashboard tells "quiet" apart from "not recording". */
	@Query("SELECT MAX(a.created) FROM AuditLog a WHERE a.created BETWEEN :from AND :to")
	LocalDateTime latestEventBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

	/** The most recent records, newest first. Pageable caps the size — never read the whole window. */
	List<AuditLog> findByCreatedBetweenOrderByCreatedDesc(LocalDateTime from, LocalDateTime to, Pageable pageable);

	@Query("SELECT a.action, COUNT(a) FROM AuditLog a WHERE a.created BETWEEN :from AND :to "
			+ "GROUP BY a.action ORDER BY COUNT(a) DESC")
	List<Object[]> countByAction(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

	@Query("SELECT a.username, COUNT(a) FROM AuditLog a WHERE a.action = :action AND a.username IS NOT NULL "
			+ "AND a.created BETWEEN :from AND :to GROUP BY a.username ORDER BY COUNT(a) DESC")
	List<Object[]> countByUsernameForAction(@Param("action") AuditAction action,
	                                        @Param("from") LocalDateTime from,
	                                        @Param("to") LocalDateTime to);

	/** Activity per hour of the day. HOUR() is a Hibernate 6 built-in — portable across H2 and PostgreSQL. */
	@Query("SELECT HOUR(a.created), COUNT(a) FROM AuditLog a WHERE a.created BETWEEN :from AND :to "
			+ "GROUP BY HOUR(a.created) ORDER BY HOUR(a.created)")
	List<Object[]> countByHour(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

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
