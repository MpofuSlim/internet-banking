package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;

/**
 * One row per action on a review — appended, never updated. The cumulative state lives on
 * BackOfficeReview.status; this trail is the history, the audit record AND the notes
 * timeline (a note is just an event with eventType NOTE and no state change).
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "back_office_review_events",
		indexes = {
				@Index(name = "idx_bo_review_event_review", columnList = "review_id"),
				@Index(name = "idx_bo_review_event_deleted", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class BackOfficeReviewEvent extends AbstractEntity {

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "review_id", nullable = false)
	private BackOfficeReview review;

	@Enumerated(EnumType.STRING)
	@Column(name = "event_type", nullable = false, length = 40)
	private ReviewEventType eventType;

	@Column(name = "actor_id", nullable = false, length = 36)
	private String actorId;

	@Column(name = "actor_name", nullable = false)
	private String actorName;

	@Enumerated(EnumType.STRING)
	@Column(name = "actor_type", nullable = false, length = 20)
	private ReviewActorType actorType;

	// ROLE_ADMIN when the break-glass bypass was used, otherwise null. The acting capacity is
	// recorded by the event TYPE (PROCESSED = maker, APPROVED = checker); per-endpoint role
	// gating lives in SecurityConfig. Pure audit, never used for gating.
	@Column(name = "actor_role", length = 80)
	private String actorRole;

	@Enumerated(EnumType.STRING)
	@Column(name = "visibility", nullable = false, length = 20)
	private ReviewVisibility visibility;

	// Comment / rejection reason / note body / info-request text, depending on eventType.
	@Column(name = "message", columnDefinition = "TEXT")
	private String message;
}
