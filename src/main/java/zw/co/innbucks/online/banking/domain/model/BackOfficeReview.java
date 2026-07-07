package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;

import java.util.ArrayList;
import java.util.List;

/**
 * The back-office sibling of the client-side QueuedAction: one review per
 * client-submitted resource, carrying ONLY workflow state and its event trail.
 * The resource's own data and lifecycle status stay on the feature's entity
 * (TelegraphicTransferRequest/Transaction, Invoice) — the feature syncs them after a terminal
 * transition. resourceId is a soft FK by design: no DB-level coupling to the
 * many tables this can point at.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "back_office_reviews",
		uniqueConstraints = @UniqueConstraint(name = "uq_bo_review_resource",
				columnNames = {"resource_type", "resource_id"}),
		indexes = {
				@Index(name = "idx_bo_review_type_status", columnList = "resource_type, status"),
				@Index(name = "idx_bo_review_participant", columnList = "participant_id"),
				// The BO list sorts by created and the date-range filter/CSV export scan it.
				@Index(name = "idx_bo_review_created", columnList = "created"),
				@Index(name = "idx_bo_review_deleted", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class BackOfficeReview extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	@Column(name = "resource_type", nullable = false, length = 50)
	private ReviewResourceType resourceType;

	@Column(name = "resource_id", nullable = false, length = 36)
	private String resourceId;

	@Column(name = "participant_id", nullable = false, length = 36)
	private String participantId;

	// Denormalized at open so the BO list filters/displays client name without a join.
	@Column(name = "participant_name")
	private String participantName;

	@Column(name = "reference", length = 100)
	private String reference;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 40)
	private BackOfficeReviewStatus status;

	@OrderBy("created ASC")
	@OneToMany(mappedBy = "review", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	@Builder.Default
	private List<BackOfficeReviewEvent> reviewEvents = new ArrayList<>();

	// Optimistic lock so two back-office actors transitioning the same review concurrently
	// (e.g. two supervisors both Approve, or Approve racing Reject) can't both commit and leave
	// the review and the synced transaction in contradictory terminal states with duplicate
	// client emails. The losing transaction fails with OptimisticLockException. Mirrors Transaction.
	// This is a NEW table, so a clean deploy CREATEs it with version already present (no backfill);
	// only envs that already ran the review subsystem need docs/db/back-office-review-optimistic-lock.sql.
	@Version
	private Long version;
}
