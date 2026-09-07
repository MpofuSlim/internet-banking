package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReviewEvent;
import zw.co.innbucks.online.banking.repository.BackOfficeReviewEventRepository;
import zw.co.innbucks.online.banking.repository.BackOfficeReviewRepository;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.util.ServiceUtils;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class BackOfficeReviewServiceImpl implements BackOfficeReviewService {

	// Earliest plausible review date — stands in for a null 'from' filter so the BETWEEN
	// in the repository query never sees a null timestamp parameter.
	private static final LocalDateTime FILTER_EPOCH = LocalDateTime.of(2000, 1, 1, 0, 0);

	private final BackOfficeReviewRepository      reviewRepository;
	private final BackOfficeReviewEventRepository eventRepository;

	@Override
	@SneakyThrows
	public BackOfficeReview openReview(ReviewResourceType resourceType, String resourceId,
			String participantId, String participantName, String reference) {

		// Fail fast on a duplicate; relying on the unique constraint alone would surface as
		// an opaque persistence error inside the feature's transaction.
		if (reviewRepository.findFirstByResourceTypeAndResourceId(resourceType, resourceId).isPresent()) {
			throw new ValidationException("A back-office review already exists for this request");
		}

		var review = BackOfficeReview.builder()
				.resourceType(resourceType)
				.resourceId(resourceId)
				.participantId(participantId)
				.participantName(participantName)
				.reference(reference)
				.status(BackOfficeReviewStatus.PENDING_PROCESSING)
				.build();

		// The opener is the client's final approver, acting inside the feature's flow —
		// client-visible so the client timeline starts at submission.
		appendEvent(review, ReviewEventType.OPENED, ReviewActorType.CLIENT,
				ReviewVisibility.CLIENT_VISIBLE, null, null);

		log.info("Opened back-office review for {} resource {}", resourceType, resourceId);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	public BackOfficeReview process(String reviewId, String comment) {

		var review = getReview(reviewId);
		requireState(review, BackOfficeReviewStatus.PENDING_PROCESSING);

		appendEvent(review, ReviewEventType.PROCESSED, ReviewActorType.BACK_OFFICE,
				ReviewVisibility.INTERNAL, comment, actingRole());
		review.setStatus(BackOfficeReviewStatus.PENDING_APPROVAL);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	@SneakyThrows
	public BackOfficeReview approve(String reviewId, String comment) {

		var review = getReview(reviewId);
		requireState(review, BackOfficeReviewStatus.PENDING_APPROVAL);

		// Maker-checker: the approver cannot be whoever performed the latest PROCESSED step.
		// Latest matters — after a client-action loop the review is re-processed, and it is
		// THAT actor the four-eyes rule must exclude. ROLE_ADMIN does not bypass this. The
		// per-endpoint role gate (TELEGRAPHIC_TRANSFER_APPROVE) lives in SecurityConfig.
		var processed = latestEvent(review, ReviewEventType.PROCESSED)
				.orElseThrow(() -> new ValidationException("Review has not been processed"));
		if (processed.getActorId().equalsIgnoreCase(WebUtil.getUserId())) {
			throw new ValidationException("You processed this request and cannot also approve it");
		}

		appendEvent(review, ReviewEventType.APPROVED, ReviewActorType.BACK_OFFICE,
				ReviewVisibility.INTERNAL, comment, actingRole());
		review.setStatus(BackOfficeReviewStatus.APPROVED);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	@SneakyThrows
	public BackOfficeReview confirmSettlement(String reviewId, String comment) {

		var review = getReview(reviewId);
		requireState(review, BackOfficeReviewStatus.APPROVED);

		// Client-visible — this is the event that tells the client the transfer actually completed.
		appendEvent(review, ReviewEventType.SETTLED, ReviewActorType.BACK_OFFICE,
				ReviewVisibility.CLIENT_VISIBLE, comment, actingRole());
		review.setStatus(BackOfficeReviewStatus.SETTLED);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	@SneakyThrows
	public BackOfficeReview reject(String reviewId, String reason) {

		var review = getReview(reviewId);
		// APPROVED is included deliberately: it is NOT terminal. A telegraphic transfer sits there between
		// authorisation and the wire actually being sent, and the correspondent can refuse it in that
		// window. Without this arm, confirmSettlement was the only way out and such a transfer was stuck
		// forever — the client left reading "Submitted for Processing" with no rejection and no email.
		requireState(review, BackOfficeReviewStatus.PENDING_PROCESSING,
				BackOfficeReviewStatus.PENDING_APPROVAL, BackOfficeReviewStatus.PENDING_CLIENT_ACTION,
				BackOfficeReviewStatus.APPROVED);

		if (!StringUtils.hasText(reason)) {
			throw new ValidationException("A rejection reason is required");
		}

		// Client-visible — the rejection reason is shown on the client's details page.
		appendEvent(review, ReviewEventType.REJECTED, ReviewActorType.BACK_OFFICE,
				ReviewVisibility.CLIENT_VISIBLE, reason, actingRole());
		review.setStatus(BackOfficeReviewStatus.REJECTED);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	@SneakyThrows
	public BackOfficeReview requestClientAction(String reviewId, String message) {

		var review = getReview(reviewId);
		requireState(review, BackOfficeReviewStatus.PENDING_PROCESSING,
				BackOfficeReviewStatus.PENDING_APPROVAL);

		if (!StringUtils.hasText(message)) {
			throw new ValidationException("A message for the client is required");
		}

		appendEvent(review, ReviewEventType.CLIENT_ACTION_REQUESTED, ReviewActorType.BACK_OFFICE,
				ReviewVisibility.CLIENT_VISIBLE, message, actingRole());
		review.setStatus(BackOfficeReviewStatus.PENDING_CLIENT_ACTION);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	public BackOfficeReview resume(String reviewId, String comment, ReviewActorType actorType) {

		var review = getReview(reviewId);
		requireState(review, BackOfficeReviewStatus.PENDING_CLIENT_ACTION);
		// No role gate: the caller is the feature — either its client respond endpoint
		// (already scoped to the resource owner) or its BO controller (already role-gated
		// in SecurityConfig).

		var visibility = ReviewActorType.CLIENT == actorType
				? ReviewVisibility.CLIENT_VISIBLE : ReviewVisibility.INTERNAL;
		appendEvent(review, ReviewEventType.RESUMED, actorType, visibility, comment, null);
		review.setStatus(BackOfficeReviewStatus.PENDING_PROCESSING);
		return reviewRepository.saveAndFlush(review);
	}

	@Override
	@SneakyThrows
	public void addNote(String reviewId, String message, ReviewVisibility visibility) {

		var review = getReview(reviewId);
		// Notes are allowed in any state, including terminal — post-decision annotations
		// (e.g. "SWIFT sent, ref XYZ") are part of the audit value.

		if (!StringUtils.hasText(message)) {
			throw new ValidationException("A note message is required");
		}

		appendEvent(review, ReviewEventType.NOTE, ReviewActorType.BACK_OFFICE,
				visibility == null ? ReviewVisibility.INTERNAL : visibility, message, actingRole());
		reviewRepository.saveAndFlush(review);
	}

	@Override
	public Optional<BackOfficeReview> findByResource(ReviewResourceType resourceType, String resourceId) {
		return reviewRepository.findFirstByResourceTypeAndResourceId(resourceType, resourceId);
	}

	@Override
	public Page<BackOfficeReview> findReviews(ReviewResourceType resourceType,
			Collection<BackOfficeReviewStatus> statuses,
			String reference, String participantName,
			LocalDateTime from, LocalDateTime to, Pageable pageable) {

		var effectiveStatuses = (statuses == null || statuses.isEmpty())
				? EnumSet.allOf(BackOfficeReviewStatus.class) : EnumSet.copyOf(statuses);

		return reviewRepository.findReviews(resourceType, effectiveStatuses,
				from == null ? FILTER_EPOCH : from,
				to == null ? LocalDateTime.now().plusDays(1) : to,
				normalizeSearch(reference), normalizeSearch(participantName), pageable);
	}

	@Override
	public List<BackOfficeReviewEvent> timeline(String reviewId, boolean includeInternal) {
		return includeInternal
				? eventRepository.findAllByReviewIdOrderByCreatedAsc(reviewId)
				: eventRepository.findAllByReviewIdAndVisibilityOrderByCreatedAsc(
						reviewId, ReviewVisibility.CLIENT_VISIBLE);
	}

	@SneakyThrows
	private BackOfficeReview getReview(String reviewId) {
		return reviewRepository.findById(reviewId)
				.orElseThrow(() -> new ResourceNotFoundException("Review not found"));
	}

	@SneakyThrows
	private void requireState(BackOfficeReview review, BackOfficeReviewStatus... allowed) {
		for (BackOfficeReviewStatus status : allowed) {
			if (review.getStatus() == status) {
				return;
			}
		}
		throw new ValidationException(String.format(
				"This action is not allowed while the review is %s",
				review.getStatus().name().replace('_', ' ').toLowerCase()));
	}

	/**
	 * The capacity recorded on the audit event's actorRole column. Per-endpoint authority
	 * gating is now the single responsibility of SecurityConfig (e.g. TELEGRAPHIC_TRANSFER_
	 * PROCESS vs _APPROVE), and the event TYPE already records the capacity (PROCESSED = maker,
	 * APPROVED = checker), so this only flags the ROLE_ADMIN break-glass path for the trail.
	 */
	@Override
	public void recordEvent(ReviewResourceType resourceType, String resourceId, ReviewEventType eventType,
			String message, ReviewVisibility visibility) {

		var reviewOptional = findByResource(resourceType, resourceId);

		if (reviewOptional.isEmpty()) {
			// Nothing to append to. Deliberately quiet at debug: resources that predate their
			// feature being wired to this service have no review row, and every one of them would
			// otherwise log a warning on every state change for the rest of its life.
			log.debug("No review for {} resource {} — timeline event {} not recorded",
					resourceType, resourceId, eventType);
			return;
		}

		var review = reviewOptional.get();
		// BACK_OFFICE, not a new SYSTEM actor: actorType records WHICH SIDE acted, and a scheduled
		// bank job is the bank acting. appendEvent already names an unauthenticated actor "System".
		appendEvent(review, eventType, ReviewActorType.BACK_OFFICE, visibility, message, actingRole());
		reviewRepository.saveAndFlush(review);
	}

	private String actingRole() {
		return WebUtil.hasPermission(SystemPermission.ROLE_ADMIN.name())
				? SystemPermission.ROLE_ADMIN.name() : null;
	}

	private void appendEvent(BackOfficeReview review, ReviewEventType eventType,
			ReviewActorType actorType, ReviewVisibility visibility, String message, String actorRole) {

		var event = BackOfficeReviewEvent.builder()
				.review(review)
				.eventType(eventType)
				.actorId(StringUtils.hasText(WebUtil.getUserId()) ? WebUtil.getUserId() : "SYSTEM")
				.actorName(StringUtils.hasText(WebUtil.getUserFullName()) ? WebUtil.getUserFullName() : "System")
				.actorType(actorType)
				.actorRole(actorRole)
				.visibility(visibility)
				.message(StringUtils.hasText(message) ? message.trim() : null)
				.build();
		review.getReviewEvents().add(event);
	}

	private String normalizeSearch(String value) {
		return StringUtils.hasText(value) ? ServiceUtils.escapeLikeWildcards(value.trim()) : "";
	}

	/**
	 * Latest by list position, not by timestamp — reviewEvents is ordered created ASC on
	 * load and appended in order in-memory, while created is null on not-yet-flushed events.
	 */
	private Optional<BackOfficeReviewEvent> latestEvent(BackOfficeReview review, ReviewEventType eventType) {
		return review.getReviewEvents().stream()
				.filter(e -> eventType == e.getEventType())
				.reduce((first, second) -> second);
	}
}
