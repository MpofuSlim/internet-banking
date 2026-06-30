package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReviewEvent;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@ActiveProfiles("test")
class BackOfficeReviewRepositoryTest {

	private static final LocalDateTime FROM = LocalDateTime.of(2000, 1, 1, 0, 0);
	private static final LocalDateTime TO   = LocalDateTime.now().plusDays(1);

	@Autowired
	private TestEntityManager entityManager;
	@Autowired
	private BackOfficeReviewRepository reviewRepository;
	@Autowired
	private BackOfficeReviewEventRepository eventRepository;

	private BackOfficeReview persistReview(String resourceId, String participantName,
			String reference, BackOfficeReviewStatus status) {
		var review = BackOfficeReview.builder()
				.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
				.resourceId(resourceId)
				.participantId("participant-1")
				.participantName(participantName)
				.reference(reference)
				.status(status)
				.reviewEvents(new ArrayList<>())
				.build();
		return entityManager.persistFlushFind(review);
	}

	private BackOfficeReviewEvent persistEvent(BackOfficeReview review, ReviewEventType type,
			ReviewVisibility visibility) {
		var event = BackOfficeReviewEvent.builder()
				.review(review)
				.eventType(type)
				.actorId("user-1")
				.actorName("Test User")
				.actorType(ReviewActorType.BACK_OFFICE)
				.visibility(visibility)
				.message(type.name().toLowerCase())
				.build();
		var persisted = entityManager.persistFlushFind(event);
		entityManager.flush();
		return persisted;
	}

	@Test
	void uniqueConstraintAllowsOneReviewPerResource() {
		persistReview("tx-1", "Acme Ltd", "TT-0001", BackOfficeReviewStatus.PENDING_PROCESSING);

		assertThatThrownBy(() ->
				persistReview("tx-1", "Acme Ltd", "TT-0001", BackOfficeReviewStatus.PENDING_PROCESSING))
				.isInstanceOf(Exception.class);
	}

	@Test
	void optimisticLockBlocksConcurrentStatusTransition() {
		// Two back-office actors (e.g. two supervisors) transition the same review off PENDING_APPROVAL
		// at once. With @Version, only the first commit wins; the second — working from a stale snapshot —
		// fails instead of silently last-write-winning into a contradictory review/transaction state.
		var review = persistReview("tx-lock", "Acme Ltd", "TT-LOCK", BackOfficeReviewStatus.PENDING_APPROVAL);
		assertThat(review.getVersion()).isZero();
		entityManager.clear();

		// snapshot A — loaded at version 0, then detached
		var staleA = reviewRepository.findById(review.getId()).orElseThrow();
		entityManager.clear();

		// snapshot B — also version 0; commits first and bumps the row to version 1
		var freshB = reviewRepository.findById(review.getId()).orElseThrow();
		freshB.setStatus(BackOfficeReviewStatus.APPROVED);
		reviewRepository.saveAndFlush(freshB);
		entityManager.clear();

		// A now writes from the stale version-0 snapshot — must be rejected
		staleA.setStatus(BackOfficeReviewStatus.REJECTED);
		assertThatThrownBy(() -> reviewRepository.saveAndFlush(staleA))
				.isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
	}

	@Test
	void findFirstByResourceReturnsTheReview() {
		persistReview("tx-2", "Acme Ltd", "TT-0002", BackOfficeReviewStatus.PENDING_PROCESSING);

		var found = reviewRepository.findFirstByResourceTypeAndResourceId(
				ReviewResourceType.TELEGRAPHIC_TRANSFER, "tx-2");

		assertThat(found).isPresent();
		assertThat(found.get().getReference()).isEqualTo("TT-0002");
	}

	@Test
	void findReviewsFiltersByStatus() {
		persistReview("tx-3", "Acme Ltd", "TT-0003", BackOfficeReviewStatus.PENDING_PROCESSING);
		persistReview("tx-4", "Acme Ltd", "TT-0004", BackOfficeReviewStatus.APPROVED);

		var page = reviewRepository.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER,
				EnumSet.of(BackOfficeReviewStatus.APPROVED), FROM, TO, "", "", PageRequest.of(0, 10));

		assertThat(page.getContent()).extracting(BackOfficeReview::getResourceId)
				.containsExactly("tx-4");
	}

	@Test
	void findReviewsFiltersByReferenceCaseInsensitively() {
		persistReview("tx-5", "Acme Ltd", "TT-ALPHA-1", BackOfficeReviewStatus.PENDING_PROCESSING);
		persistReview("tx-6", "Acme Ltd", "TT-BETA-1", BackOfficeReviewStatus.PENDING_PROCESSING);

		var page = reviewRepository.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER,
				EnumSet.allOf(BackOfficeReviewStatus.class), FROM, TO, "alpha", "", PageRequest.of(0, 10));

		assertThat(page.getContent()).extracting(BackOfficeReview::getResourceId)
				.containsExactly("tx-5");
	}

	@Test
	void findReviewsFiltersByParticipantName() {
		persistReview("tx-7", "Northwind Traders", "TT-0007", BackOfficeReviewStatus.PENDING_PROCESSING);
		persistReview("tx-8", "Acme Ltd", "TT-0008", BackOfficeReviewStatus.PENDING_PROCESSING);

		var page = reviewRepository.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER,
				EnumSet.allOf(BackOfficeReviewStatus.class), FROM, TO, "", "northwind", PageRequest.of(0, 10));

		assertThat(page.getContent()).extracting(BackOfficeReview::getResourceId)
				.containsExactly("tx-7");
	}

	@Test
	void findReviewsHonoursTheDateWindow() {
		persistReview("tx-9", "Acme Ltd", "TT-0009", BackOfficeReviewStatus.PENDING_PROCESSING);

		var outsideWindow = reviewRepository.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER,
				EnumSet.allOf(BackOfficeReviewStatus.class),
				FROM, LocalDateTime.now().minusDays(1), "", "", PageRequest.of(0, 10));

		assertThat(outsideWindow.getContent()).isEmpty();
	}

	@Test
	void findReviewsScopesToResourceType() {
		persistReview("tx-10", "Acme Ltd", "TT-0010", BackOfficeReviewStatus.PENDING_PROCESSING);

		var page = reviewRepository.findReviews(ReviewResourceType.INVOICE_DISCOUNTING,
				EnumSet.allOf(BackOfficeReviewStatus.class), FROM, TO, "", "", PageRequest.of(0, 10));

		assertThat(page.getContent()).isEmpty();
	}

	@Test
	void eventTimelineOrdersByCreatedAscending() {
		var review = persistReview("tx-11", "Acme Ltd", "TT-0011", BackOfficeReviewStatus.PENDING_APPROVAL);
		persistEvent(review, ReviewEventType.OPENED, ReviewVisibility.CLIENT_VISIBLE);
		persistEvent(review, ReviewEventType.PROCESSED, ReviewVisibility.INTERNAL);
		persistEvent(review, ReviewEventType.NOTE, ReviewVisibility.INTERNAL);

		var timeline = eventRepository.findAllByReviewIdOrderByCreatedAsc(review.getId());

		assertThat(timeline).extracting(BackOfficeReviewEvent::getEventType)
				.containsExactly(ReviewEventType.OPENED, ReviewEventType.PROCESSED, ReviewEventType.NOTE);
	}

	@Test
	void clientTimelineReturnsOnlyClientVisibleEvents() {
		var review = persistReview("tx-12", "Acme Ltd", "TT-0012", BackOfficeReviewStatus.PENDING_CLIENT_ACTION);
		persistEvent(review, ReviewEventType.OPENED, ReviewVisibility.CLIENT_VISIBLE);
		persistEvent(review, ReviewEventType.PROCESSED, ReviewVisibility.INTERNAL);
		persistEvent(review, ReviewEventType.CLIENT_ACTION_REQUESTED, ReviewVisibility.CLIENT_VISIBLE);

		var clientTimeline = eventRepository.findAllByReviewIdAndVisibilityOrderByCreatedAsc(
				review.getId(), ReviewVisibility.CLIENT_VISIBLE);

		assertThat(clientTimeline).extracting(BackOfficeReviewEvent::getEventType)
				.containsExactly(ReviewEventType.OPENED, ReviewEventType.CLIENT_ACTION_REQUESTED);
	}
}
