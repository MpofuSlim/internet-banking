package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReviewEvent;
import zw.co.innbucks.online.banking.repository.BackOfficeReviewEventRepository;
import zw.co.innbucks.online.banking.repository.BackOfficeReviewRepository;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Per-endpoint role gating (TELEGRAPHIC_TRANSFER_PROCESS vs _APPROVE) now lives in
 * SecurityConfig and is locked in by SecurityConfigCoverageTest — these tests cover the
 * subsystem's own responsibilities: state machine, the userId-based maker-checker rule, the
 * audit/notes trail, and the read queries. The OFFICER/SUPERVISOR authorities below are set
 * only for realism; the subsystem itself no longer reads them.
 */
@ExtendWith(MockitoExtension.class)
class BackOfficeReviewServiceImplTest {

	private static final String OFFICER_ROLE    = "TELEGRAPHIC_TRANSFER_PROCESS";
	private static final String SUPERVISOR_ROLE = "TELEGRAPHIC_TRANSFER_APPROVE";
	private static final String ADMIN_ROLE      = "ROLE_ADMIN";

	@Mock
	private BackOfficeReviewRepository reviewRepository;
	@Mock
	private BackOfficeReviewEventRepository eventRepository;

	private BackOfficeReviewServiceImpl service;

	private BackOfficeReview review;

	@BeforeEach
	void setUp() {
		service = new BackOfficeReviewServiceImpl(reviewRepository, eventRepository);

		review = BackOfficeReview.builder()
				.resourceType(ReviewResourceType.TELEGRAPHIC_TRANSFER)
				.resourceId("tx-1")
				.participantId("participant-1")
				.participantName("Acme Ltd")
				.reference("TT-0001")
				.status(BackOfficeReviewStatus.PENDING_PROCESSING)
				.reviewEvents(new ArrayList<>())
				.build();
		review.setId("review-1");

		lenient().when(reviewRepository.findById("review-1")).thenReturn(Optional.of(review));
		lenient().when(reviewRepository.saveAndFlush(any(BackOfficeReview.class)))
				.thenAnswer(i -> {
					BackOfficeReview r = i.getArgument(0);
					if (r.getId() == null) {
						r.setId("generated-id");
					}
					return r;
				});
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private void asUser(String userId, String... roles) {
		var user = TestFixtures.authenticatedUser();
		user.setId(userId);
		user.setAuthorities(Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
		MockSecurityContext.setCurrentUser(user);
	}

	private BackOfficeReviewEvent lastEvent() {
		return review.getReviewEvents().get(review.getReviewEvents().size() - 1);
	}

	@Nested
	class OpenReview {

		@Test
		void opensAtPendingProcessingWithOpenedEvent() {
			asUser("client-user-1");
			when(reviewRepository.findFirstByResourceTypeAndResourceId(
					ReviewResourceType.TELEGRAPHIC_TRANSFER, "tx-9")).thenReturn(Optional.empty());

			var opened = service.openReview(ReviewResourceType.TELEGRAPHIC_TRANSFER,
					"tx-9", "participant-1", "Acme Ltd", "TT-0009");

			assertThat(opened.getStatus()).isEqualTo(BackOfficeReviewStatus.PENDING_PROCESSING);
			assertThat(opened.getReviewEvents()).hasSize(1);
			var event = opened.getReviewEvents().get(0);
			assertThat(event.getEventType()).isEqualTo(ReviewEventType.OPENED);
			assertThat(event.getActorType()).isEqualTo(ReviewActorType.CLIENT);
			assertThat(event.getVisibility()).isEqualTo(ReviewVisibility.CLIENT_VISIBLE);
			assertThat(event.getActorId()).isEqualTo("client-user-1");
		}

		@Test
		void rejectsDuplicateForSameResource() {
			when(reviewRepository.findFirstByResourceTypeAndResourceId(
					ReviewResourceType.TELEGRAPHIC_TRANSFER, "tx-1")).thenReturn(Optional.of(review));

			assertThatThrownBy(() -> service.openReview(ReviewResourceType.TELEGRAPHIC_TRANSFER,
					"tx-1", "participant-1", "Acme Ltd", "TT-0001"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
		}
	}

	@Nested
	class Process {

		@Test
		void advancesToPendingApprovalAndRecordsProcessedEvent() {
			asUser("officer-1", OFFICER_ROLE);

			var processed = service.process("review-1", "documents verified");

			assertThat(processed.getStatus()).isEqualTo(BackOfficeReviewStatus.PENDING_APPROVAL);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.PROCESSED);
			assertThat(lastEvent().getVisibility()).isEqualTo(ReviewVisibility.INTERNAL);
			// capacity lives in the event TYPE now; actorRole only flags the admin bypass
			assertThat(lastEvent().getActorRole()).isNull();
			assertThat(lastEvent().getMessage()).isEqualTo("documents verified");
		}

		@Test
		void adminActionRecordsAdminRole() {
			asUser("admin-1", ADMIN_ROLE);

			var processed = service.process("review-1", null);

			assertThat(processed.getStatus()).isEqualTo(BackOfficeReviewStatus.PENDING_APPROVAL);
			assertThat(lastEvent().getActorRole()).isEqualTo(ADMIN_ROLE);
		}

		@Test
		void rejectedFromWrongState() {
			asUser("officer-1", OFFICER_ROLE);
			review.setStatus(BackOfficeReviewStatus.PENDING_APPROVAL);

			assertThatThrownBy(() -> service.process("review-1", "x"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not allowed");
		}

		@Test
		void unknownReviewIsNotFound() {
			when(reviewRepository.findById("missing")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.process("missing", "x"))
					.isInstanceOf(ResourceNotFoundException.class);
		}
	}

	@Nested
	class Approve {

		@BeforeEach
		void processedByOfficer() {
			asUser("officer-1", OFFICER_ROLE);
			service.process("review-1", "checked");
		}

		@Test
		void supervisorApproves() {
			asUser("supervisor-1", SUPERVISOR_ROLE);

			var approved = service.approve("review-1", "all good");

			assertThat(approved.getStatus()).isEqualTo(BackOfficeReviewStatus.APPROVED);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.APPROVED);
			assertThat(lastEvent().getActorRole()).isNull();
		}

		@Test
		void processorCannotApproveTheirOwnWork() {
			// same user — the maker-checker rule must block regardless of authorities held
			asUser("officer-1", OFFICER_ROLE, SUPERVISOR_ROLE);

			assertThatThrownBy(() -> service.approve("review-1", "x"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("cannot also approve");
		}

		@Test
		void adminDoesNotBypassMakerChecker() {
			asUser("officer-1", ADMIN_ROLE);

			assertThatThrownBy(() -> service.approve("review-1", "x"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("cannot also approve");
		}

		@Test
		void makerCheckerUsesTheLatestProcessedActor() {
			// park + resume + re-process by a second officer; the FIRST officer may approve
			asUser("officer-1", OFFICER_ROLE);
			service.requestClientAction("review-1", "need invoice");
			service.resume("review-1", "client emailed it", ReviewActorType.BACK_OFFICE);
			asUser("officer-2", OFFICER_ROLE);
			service.process("review-1", "re-checked");

			asUser("officer-2", SUPERVISOR_ROLE);
			assertThatThrownBy(() -> service.approve("review-1", "x"))
					.isInstanceOf(ValidationException.class);

			asUser("officer-1", SUPERVISOR_ROLE);
			var approved = service.approve("review-1", "fine now");
			assertThat(approved.getStatus()).isEqualTo(BackOfficeReviewStatus.APPROVED);
		}
	}

	@Nested
	class ConfirmSettlement {

		@Test
		void approvedReviewSettlesWithClientVisibleEvent() {
			review.setStatus(BackOfficeReviewStatus.APPROVED);
			asUser("officer-1", OFFICER_ROLE);

			var settled = service.confirmSettlement("review-1", "SWIFT ref ABC123");

			assertThat(settled.getStatus()).isEqualTo(BackOfficeReviewStatus.SETTLED);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.SETTLED);
			assertThat(lastEvent().getVisibility()).isEqualTo(ReviewVisibility.CLIENT_VISIBLE);
		}

		@Test
		void onlyFromApprovedState() {
			// still awaiting approval — cannot jump straight to settled
			review.setStatus(BackOfficeReviewStatus.PENDING_APPROVAL);
			asUser("officer-1", OFFICER_ROLE);

			assertThatThrownBy(() -> service.confirmSettlement("review-1", "x"))
					.isInstanceOf(ValidationException.class);
		}
	}

	@Nested
	class Reject {

		@Test
		void rejectsWithReasonClientVisible() {
			asUser("officer-1", OFFICER_ROLE);

			var rejected = service.reject("review-1", "documents do not match the amount");

			assertThat(rejected.getStatus()).isEqualTo(BackOfficeReviewStatus.REJECTED);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.REJECTED);
			assertThat(lastEvent().getVisibility()).isEqualTo(ReviewVisibility.CLIENT_VISIBLE);
		}

		@Test
		void reasonIsMandatory() {
			asUser("officer-1", OFFICER_ROLE);

			assertThatThrownBy(() -> service.reject("review-1", "  "))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("reason");
		}

		@Test
		void rejectsFromPendingApproval() {
			review.setStatus(BackOfficeReviewStatus.PENDING_APPROVAL);
			asUser("supervisor-1", SUPERVISOR_ROLE);

			assertThat(service.reject("review-1", "out of policy").getStatus())
					.isEqualTo(BackOfficeReviewStatus.REJECTED);
		}

		@Test
		void rejectFromParkedStateWorks() {
			review.setStatus(BackOfficeReviewStatus.PENDING_CLIENT_ACTION);
			asUser("officer-1", OFFICER_ROLE);

			assertThat(service.reject("review-1", "no response").getStatus())
					.isEqualTo(BackOfficeReviewStatus.REJECTED);
		}

		@Test
		void terminalReviewCannotBeRejectedAgain() {
			// SETTLED, not APPROVED. This test used to assert APPROVED was terminal, which is what left an
			// authorised-but-unsendable wire with no way out — see the test below.
			review.setStatus(BackOfficeReviewStatus.SETTLED);
			asUser("officer-1", OFFICER_ROLE);

			assertThatThrownBy(() -> service.reject("review-1", "x"))
					.isInstanceOf(ValidationException.class);
		}

		@Test
		void anAuthorisedTransferCanStillBeRejectedBeforeTheWireIsSent() {
			// APPROVED is the gap between authorisation and the wire actually going out, and the
			// correspondent can refuse it in that window. Settlement used to be the only transition out, so
			// such a transfer was stuck forever with the client reading "Submitted for Processing".
			review.setStatus(BackOfficeReviewStatus.APPROVED);
			asUser("officer-1", OFFICER_ROLE);

			var rejected = service.reject("review-1", "correspondent refused the wire");

			assertThat(rejected.getStatus()).isEqualTo(BackOfficeReviewStatus.REJECTED);
		}
	}

	@Nested
	class ClientActionLoop {

		@Test
		void requestParksTheReviewWithClientVisibleMessage() {
			asUser("officer-1", OFFICER_ROLE);

			var parked = service.requestClientAction("review-1", "please upload the bill of entry");

			assertThat(parked.getStatus()).isEqualTo(BackOfficeReviewStatus.PENDING_CLIENT_ACTION);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.CLIENT_ACTION_REQUESTED);
			assertThat(lastEvent().getVisibility()).isEqualTo(ReviewVisibility.CLIENT_VISIBLE);
		}

		@Test
		void messageIsMandatory() {
			asUser("officer-1", OFFICER_ROLE);

			assertThatThrownBy(() -> service.requestClientAction("review-1", null))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("message");
		}

		@Test
		void clientResumeIsClientVisible() {
			asUser("officer-1", OFFICER_ROLE);
			service.requestClientAction("review-1", "need more info");

			asUser("client-user-1");
			var resumed = service.resume("review-1", "uploaded the documents", ReviewActorType.CLIENT);

			assertThat(resumed.getStatus()).isEqualTo(BackOfficeReviewStatus.PENDING_PROCESSING);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.RESUMED);
			assertThat(lastEvent().getActorType()).isEqualTo(ReviewActorType.CLIENT);
			assertThat(lastEvent().getVisibility()).isEqualTo(ReviewVisibility.CLIENT_VISIBLE);
		}

		@Test
		void backOfficeResumeIsInternal() {
			review.setStatus(BackOfficeReviewStatus.PENDING_CLIENT_ACTION);
			asUser("officer-1", OFFICER_ROLE);

			service.resume("review-1", "client responded by email", ReviewActorType.BACK_OFFICE);

			assertThat(lastEvent().getActorType()).isEqualTo(ReviewActorType.BACK_OFFICE);
			assertThat(lastEvent().getVisibility()).isEqualTo(ReviewVisibility.INTERNAL);
		}

		@Test
		void resumeOnlyFromParkedState() {
			asUser("officer-1", OFFICER_ROLE);

			assertThatThrownBy(() -> service.resume("review-1", "x", ReviewActorType.CLIENT))
					.isInstanceOf(ValidationException.class);
		}
	}

	@Nested
	class Notes {

		@Test
		void noteAppendsWithoutStateChange() {
			asUser("officer-1", OFFICER_ROLE);

			service.addNote("review-1", "called the client", ReviewVisibility.INTERNAL);

			assertThat(review.getStatus()).isEqualTo(BackOfficeReviewStatus.PENDING_PROCESSING);
			assertThat(lastEvent().getEventType()).isEqualTo(ReviewEventType.NOTE);
			verify(reviewRepository).saveAndFlush(review);
		}

		@Test
		void notesAllowedOnTerminalReviews() {
			review.setStatus(BackOfficeReviewStatus.APPROVED);
			asUser("supervisor-1", SUPERVISOR_ROLE);

			service.addNote("review-1", "SWIFT sent, ref ABC123", ReviewVisibility.INTERNAL);

			assertThat(lastEvent().getMessage()).isEqualTo("SWIFT sent, ref ABC123");
		}
	}

	@Nested
	class Reads {

		@Test
		@SuppressWarnings("unchecked")
		void findReviewsNormalizesEmptyFiltersToAllStatusesAndDefaults() {
			when(reviewRepository.findReviews(any(), any(), any(), any(), anyString(), anyString(), any()))
					.thenReturn(new PageImpl<>(List.of(review)));

			service.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER, null,
					null, null, null, null, PageRequest.of(0, 10));

			var statusCaptor = ArgumentCaptor.forClass(Collection.class);
			var fromCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
			verify(reviewRepository).findReviews(eq(ReviewResourceType.TELEGRAPHIC_TRANSFER),
					statusCaptor.capture(), fromCaptor.capture(), any(), eq(""), eq(""), any());
			assertThat(statusCaptor.getValue())
					.containsExactlyInAnyOrderElementsOf(EnumSet.allOf(BackOfficeReviewStatus.class));
			assertThat(fromCaptor.getValue()).isBefore(LocalDateTime.now().minusYears(10));
		}

		@Test
		void clientTimelineFiltersToClientVisible() {
			service.timeline("review-1", false);

			verify(eventRepository).findAllByReviewIdAndVisibilityOrderByCreatedAsc(
					"review-1", ReviewVisibility.CLIENT_VISIBLE);
		}

		@Test
		void backOfficeTimelineIncludesEverything() {
			service.timeline("review-1", true);

			verify(eventRepository).findAllByReviewIdOrderByCreatedAsc("review-1");
		}
	}
}
