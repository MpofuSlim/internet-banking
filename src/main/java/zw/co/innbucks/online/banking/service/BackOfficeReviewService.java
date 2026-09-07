package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReviewEvent;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.List;

/**
 * Generic back-office maker-checker workflow — the BO sibling of the client-side
 * QueuedAction system. Owns workflow state, the audit/notes event trail, and maker-checker
 * enforcement. Per-endpoint role gating lives in SecurityConfig (the single source of
 * back-office authorization). Does NOT own the resource's data or lifecycle status, emails,
 * or HTTP endpoints — those stay with the consuming feature.
 */
public interface BackOfficeReviewService {

	/**
	 * Opens a review at PENDING_PROCESSING with an OPENED event. Call inside the feature's
	 * own transaction at the moment the resource becomes client-approved. One review per
	 * resource — a second open for the same (type, resourceId) is rejected.
	 */
	BackOfficeReview openReview(ReviewResourceType resourceType, String resourceId,
			String participantId, String participantName, String reference);

	/** PENDING_PROCESSING → PENDING_APPROVAL. The processor role gate lives in SecurityConfig. */
	BackOfficeReview process(String reviewId, String comment);

	/**
	 * PENDING_APPROVAL → APPROVED. The approver role gate lives in SecurityConfig; this method
	 * still enforces that the caller is not the actor of the latest PROCESSED event
	 * (maker-checker — ROLE_ADMIN does not bypass it).
	 */
	BackOfficeReview approve(String reviewId, String comment);

	/**
	 * APPROVED → SETTLED. The post-approval settlement confirmation: International Banking has settled
	 * the wire off-system and attached the SWIFT proof, so the client is told the transfer is complete.
	 * Records a client-visible SETTLED event. The role gate lives in SecurityConfig.
	 */
	BackOfficeReview confirmSettlement(String reviewId, String comment);

	/** Any non-terminal state → REJECTED. Reason is mandatory. */
	BackOfficeReview reject(String reviewId, String reason);

	/** PENDING_PROCESSING/PENDING_APPROVAL → PENDING_CLIENT_ACTION. Message is mandatory and client-visible. */
	BackOfficeReview requestClientAction(String reviewId, String message);

	/**
	 * PENDING_CLIENT_ACTION → PENDING_PROCESSING. No role gate — the trigger is the
	 * feature's concern (a client respond endpoint, or a BO officer recording an offline
	 * response). actorType records who un-parked it.
	 */
	BackOfficeReview resume(String reviewId, String comment, ReviewActorType actorType);

	/** Appends a NOTE event; no state change. Either role. */
	void addNote(String reviewId, String message, ReviewVisibility visibility);

	/**
	 * Appends a TYPED event to a resource's timeline without touching review state — the shape the
	 * legs that happen AFTER approval need (a disbursement outcome, an officer's retry). Addressed
	 * by resource rather than review id so a caller that never holds one does not have to look it
	 * up, and a resource with NO review row (anything created before its feature was wired to this
	 * service) is a silent no-op rather than an error: a missing timeline must never fail the
	 * business step that was trying to write to it.
	 */
	void recordEvent(ReviewResourceType resourceType, String resourceId, ReviewEventType eventType,
			String message, ReviewVisibility visibility);

	Optional<BackOfficeReview> findByResource(ReviewResourceType resourceType, String resourceId);

	/** BO list query. Null/empty filters mean "no filter" for that dimension. */
	Page<BackOfficeReview> findReviews(ReviewResourceType resourceType,
			Collection<BackOfficeReviewStatus> statuses,
			String reference, String participantName,
			LocalDateTime from, LocalDateTime to, Pageable pageable);

	/** Event timeline for a details page. includeInternal=false returns CLIENT_VISIBLE events only. */
	List<BackOfficeReviewEvent> timeline(String reviewId, boolean includeInternal);
}
