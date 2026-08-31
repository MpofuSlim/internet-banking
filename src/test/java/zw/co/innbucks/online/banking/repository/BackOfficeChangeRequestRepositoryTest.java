package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The reads behind the checker queue and its badge.
 *
 * <p>These are the queries that decide what a second officer is shown, so a wrong one does not break
 * a screen — it hides work. A captured change that never appears in anybody's queue is a change that
 * is never applied and never refused; it simply stops, with the maker believing it is in progress.
 */
@DataJpaTest
@ActiveProfiles("test")
class BackOfficeChangeRequestRepositoryTest {

	private static final String OPS_DEPARTMENT    = "group-ops";
	private static final String CREDIT_DEPARTMENT = "group-credit";

	@Autowired
	private TestEntityManager entityManager;

	@Autowired
	private BackOfficeChangeRequestRepository repository;

	private BackOfficeChangeRequest persist(BackOfficeChangeRequestStatus status, String targetId, String groupId) {

		return persist(status, targetId, groupId, BackOfficeOperation.UPDATE_USER_DETAILS);
	}

	private BackOfficeChangeRequest persist(BackOfficeChangeRequestStatus status, String targetId, String groupId,
	                                        BackOfficeOperation operation) {

		var request = BackOfficeChangeRequest.builder()
				.operation(operation)
				.status(status)
				.clientId("client-1")
				.clientName("Acme Corp")
				.targetId(targetId)
				.createdBy("maker-1")
				.groupId(groupId)
				.displayName("jsmith")
				.build();
		return entityManager.persistFlushFind(request);
	}

	/**
	 * Forces a row's capture time. Every insert in a single test lands on the same clock reading, so
	 * an "oldest first" assertion built on the natural timestamps would be a coin toss — green today,
	 * red on a faster machine. Written natively because the column is insert-only at the JPA layer.
	 */
	private void capturedAt(BackOfficeChangeRequest request, LocalDateTime created) {

		entityManager.getEntityManager()
				.createNativeQuery("update back_office_change_requests set created = :created where id = :id")
				.setParameter("created", created)
				.setParameter("id", request.getId())
				.executeUpdate();
		entityManager.flush();
		entityManager.clear();
	}

	@Nested
	@DisplayName("the one-in-flight guard")
	class PendingByTarget {

		@Test
		void findsThePendingRequestStandingAgainstATarget() {

			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-42", OPS_DEPARTMENT);

			assertThat(repository.findFirstByTargetIdAndOperationAndStatus("user-42",
					BackOfficeOperation.UPDATE_USER_DETAILS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)).isPresent();
		}

		@Test
		void ignoresRequestsThatHaveAlreadyBeenDecided() {

			// A decided request must stop blocking its target, or the first rejection on a user
			// locks that user's record out of every future edit with no way to clear it.
			persist(BackOfficeChangeRequestStatus.REJECTED, "user-43", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.COMPLETED, "user-43", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.CANCELLED, "user-43", OPS_DEPARTMENT);

			assertThat(repository.findFirstByTargetIdAndOperationAndStatus("user-43",
					BackOfficeOperation.UPDATE_USER_DETAILS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)).isEmpty();
		}

		@Test
		void doesNotConfuseOneTargetWithAnother() {

			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-44", OPS_DEPARTMENT);

			assertThat(repository.findFirstByTargetIdAndOperationAndStatus("user-45",
					BackOfficeOperation.UPDATE_USER_DETAILS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)).isEmpty();
		}

		/**
		 * Several operations target the client id itself, so a guard keyed on the record alone would
		 * let a routine details edit sitting in the queue block an urgent deactivation of the same
		 * client — the one change nobody can afford to have queued behind another.
		 */
		@Test
		void doesNotLetOneKindOfChangeBlockAnotherOnTheSameRecord() {

			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "client-77", OPS_DEPARTMENT,
					BackOfficeOperation.UPDATE_CLIENT_DETAILS);

			assertThat(repository.findFirstByTargetIdAndOperationAndStatus("client-77",
					BackOfficeOperation.CHANGE_CLIENT_STATUS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION))
					.as("a pending details edit must not hold up deactivating the same client")
					.isEmpty();

			// ...while the SAME change is still held against a second maker.
			assertThat(repository.findFirstByTargetIdAndOperationAndStatus("client-77",
					BackOfficeOperation.UPDATE_CLIENT_DETAILS,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)).isPresent();
		}
	}

	@Nested
	@DisplayName("the unscoped queue and its badge")
	class UnscopedQueue {

		@Test
		void countByStatusCountsOnlyThatStatus() {

			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-1", null);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-2", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.COMPLETED, "user-3", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.REJECTED, "user-4", OPS_DEPARTMENT);

			assertThat(repository.countByStatus(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION))
					.isEqualTo(2);
			assertThat(repository.countByStatus(BackOfficeChangeRequestStatus.COMPLETED)).isEqualTo(1);
		}

		@Test
		void theQueuePagesOldestFirst() {

			// Oldest first is a fairness rule, not a display preference: newest-first buries the
			// request that has been waiting longest under every change captured since.
			var newest = persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-new", null);
			var middle = persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-mid", null);
			var oldest = persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-old", null);
			persist(BackOfficeChangeRequestStatus.COMPLETED, "user-done", null);

			capturedAt(oldest, LocalDateTime.now().minusDays(3));
			capturedAt(middle, LocalDateTime.now().minusDays(2));
			capturedAt(newest, LocalDateTime.now().minusDays(1));

			var firstPage = repository.findAllByStatusOrderByCreatedAsc(
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, PageRequest.of(0, 2));

			assertThat(firstPage.getTotalElements()).isEqualTo(3);
			assertThat(firstPage.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("user-old", "user-mid");

			var secondPage = repository.findAllByStatusOrderByCreatedAsc(
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, PageRequest.of(1, 2));

			assertThat(secondPage.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("user-new");
		}
	}

	@Nested
	@DisplayName("the department-scoped queue")
	class ScopedQueue {

		@Test
		void showsTheViewersOwnDepartmentAndTheRequestsCarryingNoDepartment() {

			// The null-department row is the case worth guarding. Department segregation only refuses
			// when maker and checker BOTH carry a department and the two differ, so a maker with no
			// department can be approved by anyone — hiding their work from every scoped queue would
			// leave it visible to nobody at all and strand it there.
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "mine", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "departmentless", null);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "theirs", CREDIT_DEPARTMENT);

			var queue = repository.findQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					OPS_DEPARTMENT, PageRequest.of(0, 10));

			assertThat(queue.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactlyInAnyOrder("mine", "departmentless");
		}

		@Test
		void appliesTheStatusFilterAsWell() {

			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "waiting", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.COMPLETED, "done", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.REJECTED, "refused", null);

			var queue = repository.findQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					OPS_DEPARTMENT, PageRequest.of(0, 10));

			assertThat(queue.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("waiting");
		}

		@Test
		void theCountAgreesWithTheListItOpens() {

			// The count feeds a badge the officer clicks through to the list. A badge saying three
			// that opens a queue of one teaches people to distrust the queue, which is the whole
			// mechanism for noticing outstanding work.
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "mine-1", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "mine-2", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "departmentless", null);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "theirs", CREDIT_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.COMPLETED, "done", OPS_DEPARTMENT);

			var queue = repository.findQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					OPS_DEPARTMENT, PageRequest.of(0, 10));
			long count = repository.countQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					OPS_DEPARTMENT);

			assertThat(count).isEqualTo(3);
			assertThat(queue.getTotalElements()).isEqualTo(count);
			assertThat(queue.getContent()).hasSize((int) count);
		}

		@Test
		void aCheckerWithNoDepartmentStillSeesTheDepartmentlessRequests() {

			// Passing a null department must not collapse the queue to nothing: an officer without a
			// department is exactly the person segregation never refuses.
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "departmentless", null);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "theirs", CREDIT_DEPARTMENT);

			var queue = repository.findQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					null, PageRequest.of(0, 10));

			assertThat(queue.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("departmentless");
			assertThat(repository.countQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null))
					.isEqualTo(queue.getTotalElements());
		}
	}
}
