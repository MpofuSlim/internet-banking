package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionStatus;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionType;

import java.math.BigDecimal;

/**
 * The LOCAL half of a maker-checker action on an STP message that lives upstream in
 * trustlink-integration. {@code QueuedAction.resourceId} must resolve to a local entity, and the
 * maker's proposal needs a home between initiate and approval — trustlink deliberately has no
 * pending/actor concept, so this row carries the reason (and, for repairs, the proposed changes)
 * until a checker decides, then records how the upstream call went.
 * <p>
 * Amount/currency/reference are DISPLAY SNAPSHOTS taken at request time so lists, emails and the
 * approval panel never need a trustlink round-trip per row; the message itself stays upstream.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "stp_message_action_requests",
		indexes = {
				@Index(name = "sar_swift_message_id_index", columnList = "swiftMessageId"),
				@Index(name = "sar_status_index", columnList = "status"),
				@Index(name = "sar_status_group_index", columnList = "status, groupId"),
				@Index(name = "sar_created_index", columnList = "created"),
				@Index(name = "sar_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class StpMessageActionRequest extends AbstractEntity {

	/** trustlink-integration's id for the message this action targets. */
	@Column(nullable = false)
	private String swiftMessageId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private StpMessageActionType actionType;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private StpMessageActionStatus status;

	/** Display snapshot of the message's payment reference AT REQUEST TIME (resubmits change it upstream). */
	@Column(nullable = false)
	private String paymentReference;

	private BigDecimal amount;
	private String     currency;

	/** The maker's user id — drives maker ≠ checker UI hints and the cancel-own-request rule. */
	@Column(nullable = false)
	private String createdBy;

	/**
	 * The maker's department at request time — the SAME value the linked {@code QueuedAction} carries,
	 * captured in the same instant so the two can never disagree. Snapshotted here rather than joined
	 * so the approval queue can be listed AND counted with one indexed predicate: a tile whose number
	 * disagrees with the list it opens is worse than no tile.
	 * <p>
	 * NULLABLE on purpose, and null means "not department-scoped" — matching
	 * {@code AuthorizationServiceImpl.validateDepartmentSegregation}, which only refuses when maker and
	 * checker BOTH have a department and they differ. Rows written before this column existed read null
	 * and so stay visible to every approver, which is the safe direction: work stays findable.
	 */
	private String groupId;

	/** The maker's justification — mandatory; travels to trustlink and onto the message timeline. */
	@Column(nullable = false, length = 500)
	private String reason;

	/** Whitelist-filtered JSON of proposed field changes; REPAIR only, null otherwise. */
	@Lob
	@Column(columnDefinition = "TEXT")
	private String proposedChanges;

	/** The friendly upstream error when the approved call to trustlink failed. */
	private String failureMessage;
}
