package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Immutable;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * One immutable record of something that happened: who did what, to which resource, from where,
 * and how it turned out.
 *
 * Deliberately does NOT extend AbstractEntity: an audit record is never updated and never soft
 * deleted, so it carries no {@code updated}/{@code deleted} columns and no {@code @Where} filter.
 * {@link Immutable} makes Hibernate ignore UPDATE on a managed instance, backing up the delete
 * restrictions on the repository.
 *
 * {@code created} is the time the event HAPPENED, not the time the row was written — the listener
 * writes asynchronously and the fallback retry job can replay events hours later, so a write-time
 * timestamp would lie and could even land the row in the wrong monthly partition.
 *
 * In production the table is created by docs/db/audit-trail.sql as a monthly-RANGE partitioned
 * table whose primary key is (id, created) — PostgreSQL requires the partition key in the PK. The
 * single {@code @Id} here and that composite PK coexist because ddl-auto=update never alters a
 * primary key; H2 (repository tests) just gets a plain single-PK table.
 *
 * Indexes are declared in that script, NOT here. PostgreSQL does not report indexes on a partitioned
 * parent the way Hibernate's schema check expects, so a mapped {@code @Index} is judged missing and
 * re-issued as CREATE INDEX on every single boot — eight failing DDL statements and twenty-four
 * lines of stack trace in the log, every time.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog implements Serializable {

	@Id
	@GeneratedValue(generator = "UUID")
	@GenericGenerator(name = "UUID", strategy = "org.hibernate.id.UUIDGenerator")
	private String id;

	// ----- who -----
	private String userId;
	private String username;
	private String userFullName;
	private String participantId;
	private String participantName;

	// ----- what -----
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 50)
	private AuditAction action;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private AuditCategory category;

	// ----- on what -----
	@Column(length = 50)
	private String resourceType;

	private String resourceId;

	// ----- from where -----
	@Column(length = 45)
	private String ipAddress;

	@Column(length = 500)
	private String userAgent;

	@Column(length = 100)
	private String sessionId;

	// ----- how it turned out -----
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private AuditResult result;

	@Column(length = 500)
	private String failureReason;

	/** Sanitised JSON: extra context and any before/after field changes. */
	@Column(columnDefinition = "TEXT")
	private String details;

	/** When the event happened (set by the listener from the event, never by the DB clock). */
	@Column(updatable = false, nullable = false)
	private LocalDateTime created;
}
