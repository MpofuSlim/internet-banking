package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A back office change a maker has captured and a checker has yet to decide — the dual-control
 * (four-eyes) gate on client onboarding and maintenance.
 *
 * <p>The row holds the SERIALIZED PAYLOAD, never a half-built Participant/User/ClientAccount: real
 * entities are materialized only inside the approval callback, so nothing is half-activated and no
 * login credentials leave the bank until a second officer has approved.
 *
 * <p>Generic by design: the {@code operation} discriminator selects a handler, so the next
 * dual-controlled back office operation is one enum value and one handler bean.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "back_office_change_requests",
		indexes = {
				@Index(name = "bocr_status_group_index", columnList = "status, groupId"),
				@Index(name = "bocr_created_by_index", columnList = "createdBy"),
				@Index(name = "bocr_client_id_index", columnList = "clientId"),
				@Index(name = "bocr_target_id_index", columnList = "targetId"),
				@Index(name = "bocr_created_index", columnList = "created"),
				@Index(name = "bocr_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class BackOfficeChangeRequest extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BackOfficeOperation operation;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BackOfficeChangeRequestStatus status;

	/** The TARGET participant — the corporate or individual being changed. Null when the operation creates one. */
	private String clientId;

	/** The entity being edited (user, account, profile-access link). Null for creates. */
	private String targetId;

	/** The maker's user id — drives maker ≠ checker UI hints and the cancel-own-request rule. */
	@Column(nullable = false)
	private String createdBy;

	/**
	 * The maker's full name at capture time — the second half of the house initiator pair
	 * (Transaction/Batch/ServiceRequest carry {@code initiatedBy} + {@code initiatorName}). A
	 * snapshot so the queue can be SEARCHED by who captured a change without joining users, and so a
	 * renamed or deleted user still reads as whoever they were on the day.
	 */
	private String initiatorName;

	/**
	 * The maker's department at capture time — the SAME value the linked {@code QueuedAction} carries,
	 * read in the same instant so the two can never disagree. Snapshotted rather than joined so the
	 * checker queue can be listed AND counted with one indexed predicate.
	 *
	 * <p>NULLABLE on purpose, and null means "not department-scoped" — matching
	 * {@code AuthorizationServiceImpl.validateDepartmentSegregation}, which only refuses when maker and
	 * checker BOTH carry a department and they differ.
	 */
	private String groupId;

	/** Display snapshot for the queue and the emails — the username, client or account being changed. */
	private String displayName;

	/** The client's name at capture time, so the queue names a company rather than a UUID. */
	private String clientName;

	/** JSON of the DTO the maker submitted. The handler is the only thing that reads it back. */
	@Column(columnDefinition = "text")
	private String payload;

	/**
	 * JSON of the target's state at capture time. Two jobs: it drives the checker's old/new diff, and
	 * the handler re-compares it before applying — a target changed underneath a pending request is
	 * refused rather than silently overwritten with stale values.
	 */
	@Column(columnDefinition = "text")
	private String beforeSnapshot;

	/** The checker's mandatory rejection reason (or the auth-queue refusal that killed the capture). */
	@Column(columnDefinition = "text")
	private String rejectedReason;

	/** Id of the entity the approved handler created — the trail from request to real record. */
	private String createdResourceId;

	/** Why the post-approval handler failed (status = FAILED). */
	@Column(columnDefinition = "text")
	private String failureMessage;

	/**
	 * What became of each row of a file request (bulk onboarding), as JSON: one entry per row, applied
	 * or not, with the client it created. Null for every single-record operation.
	 */
	@Column(columnDefinition = "text")
	private String outcome;

	/** When the approval callback ran — decision time and execution time are not the same instant. */
	private LocalDateTime processed;

	/**
	 * WHO decided, newest first — the second half of the four-eyes record, on the resource itself
	 * like every other approvable (Transaction, Batch, ServiceRequest). The engine keeps its own
	 * per-vote event, but a screen answering "who approved this?" must not have to walk the queue.
	 * text, not varchar(255): a multi-approver mandate joins several names (see ServiceRequest).
	 */
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> approvedBy = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> rejectedBy = new ArrayList<>();
}
