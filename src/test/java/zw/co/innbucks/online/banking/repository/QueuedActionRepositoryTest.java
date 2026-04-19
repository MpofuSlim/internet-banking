package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class QueuedActionRepositoryTest {

	@Autowired private TestEntityManager em;
	@Autowired private QueuedActionRepository repository;

	private QueuedAction saveAction(String user, Action action, ActionStatus status, String resourceId) {
		QueuedAction qa = QueuedAction.builder()
				.createdBy(user)
				.action(action)
				.status(status)
				.authType(AuthType.BASIC)
				.clientId("client-1")
				.resourceId(resourceId)
				.build();
		return em.persistFlushFind(qa);
	}

	@Nested
	@DisplayName("findAllByCreatedByAndActionAndStatus")
	class FilteredList {

		@Test
		void matchesAllThreeFilters() {
			QueuedAction match = saveAction("user-1", Action.TRANSACTION, ActionStatus.PENDING, "tx-1");
			saveAction("user-1", Action.TRANSACTION, ActionStatus.APPROVED, "tx-2"); // wrong status
			saveAction("user-1", Action.ADD_BENEFICIARY, ActionStatus.PENDING, "bene-1"); // wrong action
			saveAction("user-2", Action.TRANSACTION, ActionStatus.PENDING, "tx-3"); // wrong user

			List<QueuedAction> result = repository.findAllByCreatedByAndActionAndStatus(
					"user-1", Action.TRANSACTION, ActionStatus.PENDING);

			assertThat(result).extracting(QueuedAction::getId).containsExactly(match.getId());
		}

		@Test
		void returnsEmptyWhenNoMatches() {
			List<QueuedAction> result = repository.findAllByCreatedByAndActionAndStatus(
					"nobody", Action.TRANSACTION, ActionStatus.PENDING);
			assertThat(result).isEmpty();
		}
	}

	@Nested
	@DisplayName("findFirstByResourceIdAndClientId")
	class ByResource {

		@Test
		void findsBasedOnResourceAndClientScope() {
			QueuedAction qa = saveAction("user-1", Action.ADD_BENEFICIARY, ActionStatus.PENDING, "bene-xyz");

			assertThat(repository.findFirstByResourceIdAndClientId("bene-xyz", "client-1")).isPresent();
			assertThat(repository.findFirstByResourceIdAndClientId("bene-xyz", "other-client")).isEmpty();
		}
	}

	@Nested
	@DisplayName("findFirstByIdAndClientId")
	class ById {

		@Test
		void scopedById() {
			QueuedAction qa = saveAction("user-1", Action.ADD_BENEFICIARY, ActionStatus.PENDING, "bene-1");

			assertThat(repository.findFirstByIdAndClientId(qa.getId(), "client-1")).isPresent();
			assertThat(repository.findFirstByIdAndClientId(qa.getId(), "other")).isEmpty();
		}
	}

	@Nested
	@DisplayName("deleteAllByCreatedByAndActionAndStatus")
	class BulkDelete {

		@Test
		void deletesMatchingActionsOnly() {
			QueuedAction target = saveAction("user-1", Action.AUTH, ActionStatus.PENDING, "auth-1");
			QueuedAction preserve = saveAction("user-1", Action.TRANSACTION, ActionStatus.PENDING, "tx-1");

			repository.deleteAllByCreatedByAndActionAndStatus("user-1", Action.AUTH, ActionStatus.PENDING);
			em.flush();
			em.clear();

			assertThat(repository.findById(target.getId())).isEmpty();
			assertThat(repository.findById(preserve.getId())).isPresent();
		}
	}
}
