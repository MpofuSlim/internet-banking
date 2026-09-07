package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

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

	/** The sort the service applies for the OPEN queue — ordering now rides the Pageable, not the query. */
	private static PageRequest oldestFirst(int page, int size) {

		return PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "created"));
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

			var firstPage = repository.searchQueue(
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null, oldestFirst(0, 2));

			assertThat(firstPage.getTotalElements()).isEqualTo(3);
			assertThat(firstPage.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("user-old", "user-mid");

			var secondPage = repository.searchQueue(
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null, oldestFirst(1, 2));

			assertThat(secondPage.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("user-new");
		}
	}

	/**
	 * Free-text search — the queue used as a search tool, which is what ops actually does with it
	 * ("what did Fari capture for Acme, and why was it refused?").
	 *
	 * <p>Each searched field gets its own case: a field silently dropped from the OR breaks nothing
	 * visibly, it just makes some requests unfindable, and nobody discovers that until they are
	 * looking for one. WARNING: H2 cannot prove the CASTs are right — it tolerates the untyped nulls
	 * that make PostgreSQL 500 on the default empty-box load. Only the running app can.
	 */
	@Nested
	@DisplayName("free-text search")
	class Search {

		private BackOfficeChangeRequest row(String targetId) {

			return BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId("client-1")
					.targetId(targetId)
					.createdBy("maker-1")
					.build();
		}

		private List<String> found(String search) {

			return repository.searchQueue(null, null, search, null, null, oldestFirst(0, 50))
					.getContent().stream().map(BackOfficeChangeRequest::getTargetId).toList();
		}

		@BeforeEach
		void seedOneRowPerSearchableField() {

			var byClient = row("by-client");
			byClient.setClientName("Acme Corporation");
			entityManager.persistFlushFind(byClient);

			var byLabel = row("by-label");
			byLabel.setDisplayName("jsmith");
			entityManager.persistFlushFind(byLabel);

			var byMaker = row("by-maker");
			byMaker.setInitiatorName("Fari Retail Teller");
			entityManager.persistFlushFind(byMaker);

			var byApprover = row("by-approver");
			byApprover.setApprovedBy(List.of("Prod Ops Supervisor"));
			entityManager.persistFlushFind(byApprover);

			var byRejecter = row("by-rejecter");
			byRejecter.setRejectedBy(List.of("Beatrice Checker"));
			entityManager.persistFlushFind(byRejecter);

			var byReason = row("by-reason");
			byReason.setRejectedReason("The account belongs to a different company");
			entityManager.persistFlushFind(byReason);

			var byFailure = row("by-failure");
			byFailure.setFailureMessage("The username qa.mc.race is already taken");
			entityManager.persistFlushFind(byFailure);
		}

		@Test
		void findsOnTheClientName() {
			assertThat(found("acme")).containsExactly("by-client");
		}

		@Test
		void findsOnTheQueueLabel() {
			assertThat(found("jsmith")).containsExactly("by-label");
		}

		@Test
		void findsOnTheMakerName() {
			assertThat(found("fari")).containsExactly("by-maker");
		}

		/**
		 * approvedBy / rejectedBy are List&lt;String&gt; behind an AttributeConverter — one text column on
		 * disk. Searching them is how "who signed this off?" gets answered, and they are the pair most
		 * likely to be quietly dropped from the OR because they do not look like plain strings.
		 */
		@Test
		void findsOnWhoApproved() {
			assertThat(found("prod ops")).containsExactly("by-approver");
		}

		@Test
		void findsOnWhoRejected() {
			assertThat(found("beatrice")).containsExactly("by-rejecter");
		}

		@Test
		void findsOnTheRejectionReason() {
			assertThat(found("different company")).containsExactly("by-reason");
		}

		@Test
		void findsOnWhyItCouldNotBeApplied() {
			assertThat(found("already taken")).containsExactly("by-failure");
		}

		@Test
		void isCaseInsensitiveAndMatchesAnywhereInTheValue() {
			assertThat(found("CORPORAT")).containsExactly("by-client");
		}

		@Test
		void aBlankOrAbsentSearchFiltersNothing() {

			// The screen opens with an empty box. If null ever started meaning "match nothing", the queue
			// would open empty and every checker would be told there is no work.
			assertThat(repository.searchQueue(null, null, null, null, null, oldestFirst(0, 50))
					.getTotalElements()).isEqualTo(7);
		}

		@Test
		void aTermMatchingNothingReturnsNothingRatherThanEverything() {
			assertThat(found("zzz-no-such-thing")).isEmpty();
		}
	}

	/**
	 * The captured-date window. Half-open on the upper bound in the query, so the SERVICE passes the
	 * start of the day after {@code to} — the edge this fixes is a request captured late on the last
	 * day of the range, which a closed {@code <=} on a date-at-midnight silently drops.
	 */
	@Nested
	@DisplayName("the captured-date window")
	class DateWindow {

		private void at(String targetId, LocalDateTime created) {

			var request = entityManager.persistFlushFind(BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId("client-1").targetId(targetId).createdBy("maker-1").build());
			capturedAt(request, created);
		}

		@Test
		void aRowLateOnTheFinalDayIsStillInsideTheWindow() {

			var day = LocalDate.of(2026, 3, 10);
			at("just-before-midnight", day.atTime(23, 59));
			at("next-morning", day.plusDays(1).atTime(0, 1));

			// What the service passes: start of `from`, start of the day AFTER `to`.
			var page = repository.searchQueue(null, null, null,
					day.atStartOfDay(), day.plusDays(1).atStartOfDay(), oldestFirst(0, 50));

			assertThat(page.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("just-before-midnight");
		}

		@Test
		void theLowerBoundIsInclusive() {

			var day = LocalDate.of(2026, 3, 10);
			at("midnight-exactly", day.atStartOfDay());
			at("the-day-before", day.minusDays(1).atTime(12, 0));

			assertThat(repository.searchQueue(null, null, null,
					day.atStartOfDay(), null, oldestFirst(0, 50)).getContent())
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("midnight-exactly");
		}

		@Test
		void eitherBoundAloneStillFilters() {

			at("old", LocalDateTime.of(2026, 1, 1, 9, 0));
			at("new", LocalDateTime.of(2026, 6, 1, 9, 0));

			assertThat(repository.searchQueue(null, null, null,
					LocalDateTime.of(2026, 3, 1, 0, 0), null, oldestFirst(0, 50)).getContent())
					.extracting(BackOfficeChangeRequest::getTargetId).containsExactly("new");

			assertThat(repository.searchQueue(null, null, null,
					null, LocalDateTime.of(2026, 3, 1, 0, 0), oldestFirst(0, 50)).getContent())
					.extracting(BackOfficeChangeRequest::getTargetId).containsExactly("old");
		}
	}

	/**
	 * The department rule and the new filters have to hold TOGETHER. Search reads other people's work,
	 * so a scoped checker searching must not reach past their department — the filter bar would
	 * otherwise be a way around segregation.
	 */
	@Nested
	@DisplayName("search inside a department scope")
	class ScopedSearch {

		@Test
		void searchNeverReachesPastTheDepartment() {

			entityManager.persistFlushFind(BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId("c").targetId("mine").createdBy("m").groupId(OPS_DEPARTMENT)
					.clientName("Acme Corporation").build());
			entityManager.persistFlushFind(BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId("c").targetId("theirs").createdBy("m").groupId(CREDIT_DEPARTMENT)
					.clientName("Acme Corporation").build());

			assertThat(repository.searchQueueForGroup(OPS_DEPARTMENT, null, null, "acme", null, null,
					oldestFirst(0, 50)).getContent())
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("mine");
		}
	}

	/**
	 * The queue narrowed to one client — where an officer lands when they click the badge on that
	 * client's page. The narrowing is OPTIONAL on the same query, so the null case has to keep
	 * meaning "every client": if a null ever started matching nothing, the ordinary queue would go
	 * silently empty and every checker would be told there is no work.
	 */
	@Nested
	@DisplayName("the queue narrowed to one client")
	class ClientScopedQueue {

		private void persistFor(String clientId, String targetId) {

			entityManager.persistFlushFind(BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId(clientId)
					.clientName(clientId)
					.targetId(targetId)
					.createdBy("maker-1")
					.displayName("jsmith")
					.build());
		}

		@Test
		void narrowsToTheClientAskedFor() {

			persistFor("client-a", "a-1");
			persistFor("client-a", "a-2");
			persistFor("client-b", "b-1");

			assertThat(repository.searchQueue(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					"client-a", null, null, null, oldestFirst(0, 10)).getContent())
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactlyInAnyOrder("a-1", "a-2");
		}

		@Test
		void aNullClientStillMeansEveryClient() {

			persistFor("client-a", "a-1");
			persistFor("client-b", "b-1");

			assertThat(repository.searchQueue(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					null, null, null, null, oldestFirst(0, 10)).getTotalElements()).isEqualTo(2);
			// Status null too — "everything, every client", the history view's default.
			assertThat(repository.searchQueue(null, null, null, null, null, oldestFirst(0, 10))
					.getTotalElements()).isEqualTo(2);
		}

		@Test
		void narrowingSurvivesTheDepartmentScope() {

			// Both narrowings apply together — a scoped checker arriving from a client's page sees that
			// client's work AND only what their department may decide.
			entityManager.persistFlushFind(BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId("client-a").targetId("mine").createdBy("maker-1")
					.groupId(OPS_DEPARTMENT).build());
			entityManager.persistFlushFind(BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
					.clientId("client-a").targetId("theirs").createdBy("maker-2")
					.groupId(CREDIT_DEPARTMENT).build());
			persistFor("client-b", "other-client");

			assertThat(repository.searchQueueForGroup(OPS_DEPARTMENT,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "client-a", null, null, null, oldestFirst(0, 10)).getContent())
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("mine");
		}
	}

	/**
	 * What one client's own page says about itself. The banner this feeds is the only place an officer
	 * editing a client is told that a change is waiting on it, or that one was approved and never
	 * applied — the fields themselves simply read the old way, which looks exactly like a record with
	 * nothing outstanding.
	 */
	@Nested
	@DisplayName("outstanding changes for one client")
	class OutstandingForClient {

		/**
		 * The cutoff the service computes. Two days back, so a row stamped "yesterday" is inside it
		 * and one stamped "last week" is not.
		 */
		private static final LocalDateTime WINDOW_OPENED = LocalDateTime.now().minusDays(2);

		private BackOfficeChangeRequest persistFor(String clientId, BackOfficeChangeRequestStatus status,
		                                           String targetId) {

			return persistFor(clientId, status, targetId, null);
		}

		/**
		 * {@code processed} is the DECISION time — the only thing the FAILED half of the query reads.
		 * Set through the builder rather than natively: unlike {@code created} it is an ordinary
		 * writable column, so a test can stamp it the way the approval hook does.
		 */
		private BackOfficeChangeRequest persistFor(String clientId, BackOfficeChangeRequestStatus status,
		                                           String targetId, LocalDateTime processed) {

			var request = BackOfficeChangeRequest.builder()
					.operation(BackOfficeOperation.UPDATE_USER_DETAILS)
					.status(status)
					.clientId(clientId)
					.clientName("Acme Corp")
					.targetId(targetId)
					.createdBy("maker-1")
					.displayName("jsmith")
					.processed(processed)
					.build();
			return entityManager.persistFlushFind(request);
		}

		@Test
		void returnsOnlyTheStatesTheClientPageHasToDeclare() {

			// A settled request is the queue's history, not the client's problem. Listing a rejected or
			// cancelled capture here would leave a permanent banner on a record with nothing wrong.
			persistFor("client-1", BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-1");
			persistFor("client-1", BackOfficeChangeRequestStatus.FAILED, "user-2",
					LocalDateTime.now().minusHours(1));
			persistFor("client-1", BackOfficeChangeRequestStatus.COMPLETED, "user-3");
			persistFor("client-1", BackOfficeChangeRequestStatus.REJECTED, "user-4");
			persistFor("client-1", BackOfficeChangeRequestStatus.CANCELLED, "user-5");

			var outstanding = repository.findOutstandingForClient("client-1", WINDOW_OPENED);

			assertThat(outstanding).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactlyInAnyOrder("user-1", "user-2");
		}

		@Test
		void doesNotShowOneClientsChangesOnAnother() {

			// The banner names a client's own outstanding work; leaking another's would put a stranger's
			// username on a record where it means nothing and invites the wrong correction.
			persistFor("client-1", BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "mine");
			persistFor("client-2", BackOfficeChangeRequestStatus.FAILED, "theirs",
					LocalDateTime.now().minusHours(1));

			assertThat(repository.findOutstandingForClient("client-1", WINDOW_OPENED))
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("mine");
		}

		@Test
		void listsTheMostRecentCaptureFirst() {

			// Newest first, unlike the checker queue: this is not work to be taken oldest-first, it is
			// an answer to "what is outstanding here", and the latest capture is the one an officer is
			// most likely to be about to repeat.
			var oldest = persistFor("client-1", BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "old");
			var newest = persistFor("client-1", BackOfficeChangeRequestStatus.FAILED, "new",
					LocalDateTime.now().minusHours(1));

			capturedAt(oldest, LocalDateTime.now().minusDays(2));
			capturedAt(newest, LocalDateTime.now().minusHours(1));

			assertThat(repository.findOutstandingForClient("client-1", WINDOW_OPENED))
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("new", "old");
		}

		@Test
		void ignoresTheReadersDepartmentEntirely() {

			// Unscoped on purpose. The reader here is whoever may open the client, not a checker
			// deciding their own department's work — and a change that failed to apply is a fact about
			// the record in front of them whichever team captured it.
			persistFor("client-1", BackOfficeChangeRequestStatus.FAILED, "ops-captured",
					LocalDateTime.now().minusHours(1));
			persistFor("client-1", BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "credit-captured");

			assertThat(repository.findOutstandingForClient("client-1", WINDOW_OPENED)).hasSize(2);
		}

		/**
		 * The FAILED half is windowed on {@code processed}, the same way the count behind the queue's
		 * attention chip is. Unwindowed, a failure sat on a client's header for ever — long after the
		 * maker had captured the change again and it had applied — because FAILED is terminal and
		 * nothing ever moves a row out of it.
		 */
		@Test
		void announcesAFailureInsideTheWindowAndDropsOneOutsideIt() {

			persistFor("client-1", BackOfficeChangeRequestStatus.FAILED, "yesterday",
					LocalDateTime.now().minusDays(1));
			persistFor("client-1", BackOfficeChangeRequestStatus.FAILED, "last-week",
					LocalDateTime.now().minusDays(7));

			assertThat(repository.findOutstandingForClient("client-1", WINDOW_OPENED))
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("yesterday");
		}

		@Test
		void aWaitingRequestIsNeverWindowedOut() {

			// A capture nobody has decided is live work whatever its age, and it is windowed by
			// nothing: the badge that says so is the only thing telling an officer the record in
			// front of them is not the whole story.
			var ancient = persistFor("client-1", BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION,
					"still-waiting");
			capturedAt(ancient, LocalDateTime.now().minusMonths(6));

			assertThat(repository.findOutstandingForClient("client-1", WINDOW_OPENED))
					.extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("still-waiting");
		}

		@Test
		void anotherClientsRecentFailureIsNotBorrowed() {

			// The badge names a client's own outstanding work; the window must not widen it to
			// everybody else's recent failures.
			persistFor("client-2", BackOfficeChangeRequestStatus.FAILED, "theirs",
					LocalDateTime.now().minusHours(1));

			assertThat(repository.findOutstandingForClient("client-1", WINDOW_OPENED)).isEmpty();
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

			var queue = repository.searchQueueForGroup(OPS_DEPARTMENT,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null, oldestFirst(0, 10));

			assertThat(queue.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactlyInAnyOrder("mine", "departmentless");
		}

		@Test
		void appliesTheStatusFilterAsWell() {

			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "waiting", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.COMPLETED, "done", OPS_DEPARTMENT);
			persist(BackOfficeChangeRequestStatus.REJECTED, "refused", null);

			var queue = repository.searchQueueForGroup(OPS_DEPARTMENT,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null, oldestFirst(0, 10));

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

			var queue = repository.searchQueueForGroup(OPS_DEPARTMENT,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null, oldestFirst(0, 10));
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

			var queue = repository.searchQueueForGroup(null,
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, null, null, null, oldestFirst(0, 10));

			assertThat(queue.getContent()).extracting(BackOfficeChangeRequest::getTargetId)
					.containsExactly("departmentless");
			assertThat(repository.countQueueForGroup(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null))
					.isEqualTo(queue.getTotalElements());
		}
	}

	/**
	 * The capture-time username guard's read. A create targets no record, so the one-in-flight index
	 * cannot see two captures of the same new user — the pending creates themselves are the only
	 * place the collision can be found.
	 */
	@Nested
	class PendingCreates {

		@Test
		void listsOnlyPendingCreatesAcrossBothOperations() {

			var corporate = persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, OPS_DEPARTMENT,
					BackOfficeOperation.CREATE_CORPORATE_USER);
			var individual = persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, null, OPS_DEPARTMENT,
					BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT);
			// Decided creates and pending non-creates must both stay out of it.
			persist(BackOfficeChangeRequestStatus.COMPLETED, null, OPS_DEPARTMENT,
					BackOfficeOperation.CREATE_CORPORATE_USER);
			persist(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION, "user-9", OPS_DEPARTMENT,
					BackOfficeOperation.UPDATE_USER_DETAILS);

			var pending = repository.findAllByOperationInAndStatus(
					List.of(BackOfficeOperation.CREATE_CORPORATE_USER, BackOfficeOperation.CREATE_INDIVIDUAL_CLIENT),
					BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION);

			assertThat(pending).extracting(BackOfficeChangeRequest::getId)
					.containsExactlyInAnyOrder(corporate.getId(), individual.getId());
		}
	}
}
