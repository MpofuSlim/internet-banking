package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeLikeWildcards;

@DataJpaTest
@ActiveProfiles("test")
class StandingOrderRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private StandingOrderRepository repository;

	private static final String CLIENT_ID = "client-1";

	private StandingOrder buildOrder(StandingOrderStatus status, LocalDate nextExecution) {
		LocalDate start = LocalDate.now().plusDays(1);
		return StandingOrder.builder()
				.clientId(CLIENT_ID)
				.frequency(RecurringFrequency.MONTHLY)
				.startDate(start)
				.totalOccurrences(12)
				.completedOccurrences(0)
				.currentRetryCount(0)
				.consecutiveFailures(0)
				.executionDay(start.getDayOfMonth())
				.nextExecutionDate(nextExecution)
				.nextMonthlyDate(nextExecution)
				.requireAuthPerExecution(false)
				.status(status)
				.extendedType(ExtendedType.INTERNAL)
				.amount(BigDecimal.TEN)
				.currency(Currency.USD)
				.sourceAccount("1111")
				.beneficiaryAccount("2222")
				.beneficiaryName("Jane Doe")
				.narration("Monthly rent")
				.initiatedBy("user-1")
				.initiatorName("John Smith")
				.build();
	}

	private StandingOrder save(StandingOrderStatus status, LocalDate nextExecution) {
		return em.persistFlushFind(buildOrder(status, nextExecution));
	}

	@BeforeEach
	void cleanSlate() {
		em.getEntityManager().createQuery("delete from StandingOrder").executeUpdate();
	}

	@Nested
	@DisplayName("findFirstByIdAndClientId — client scoping")
	class ScopedById {

		@Test
		void positiveLookupReturnsOrder() {
			StandingOrder so = save(StandingOrderStatus.ACTIVE, LocalDate.now());

			assertThat(repository.findFirstByIdAndClientId(so.getId(), CLIENT_ID)).isPresent();
		}

		@Test
		void crossClientLookupReturnsEmpty() {
			StandingOrder so = save(StandingOrderStatus.ACTIVE, LocalDate.now());

			assertThat(repository.findFirstByIdAndClientId(so.getId(), "other-client")).isEmpty();
		}
	}

	@Nested
	@DisplayName("findAllByStatusInAndNextExecutionDateLessThanEqual — scheduler query")
	class DueOrders {

		@Test
		void returnsOnlyActiveAndRetryingOrdersDueByDate() {
			LocalDate today = LocalDate.now();

			save(StandingOrderStatus.ACTIVE, today.minusDays(1));     // due
			save(StandingOrderStatus.RETRYING, today);                 // due
			save(StandingOrderStatus.ACTIVE, today.plusDays(1));       // future, excluded
			save(StandingOrderStatus.PAUSED, today.minusDays(1));      // wrong status
			save(StandingOrderStatus.COMPLETED, today.minusDays(1));   // wrong status
			save(StandingOrderStatus.INITIATED, today.minusDays(1));   // wrong status

			List<StandingOrder> due = repository.findAllByStatusInAndNextExecutionDateLessThanEqual(
					List.of(StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING), today, PageRequest.of(0, 200));

			assertThat(due).hasSize(2);
			assertThat(due).extracting(StandingOrder::getStatus)
					.containsExactlyInAnyOrder(StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING);
		}

		@Test
		void exactlyDueOrderIsIncluded() {
			LocalDate today = LocalDate.now();
			save(StandingOrderStatus.ACTIVE, today);

			List<StandingOrder> due = repository.findAllByStatusInAndNextExecutionDateLessThanEqual(
					List.of(StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING), today, PageRequest.of(0, 200));

			assertThat(due).hasSize(1);
		}

		@Test
		void emptyResultWhenNoneDue() {
			save(StandingOrderStatus.ACTIVE, LocalDate.now().plusDays(5));

			List<StandingOrder> due = repository.findAllByStatusInAndNextExecutionDateLessThanEqual(
					List.of(StandingOrderStatus.ACTIVE, StandingOrderStatus.RETRYING), LocalDate.now(), PageRequest.of(0, 200));

			assertThat(due).isEmpty();
		}
	}

	@Nested
	@DisplayName("findAllByClientId")
	class ClientScopedListing {

		@Test
		void pagedReturnsOnlyMatchingClient() {
			save(StandingOrderStatus.ACTIVE, LocalDate.now());
			StandingOrder other = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			other.setClientId("other-client");
			em.persistFlushFind(other);

			Page<StandingOrder> page = repository.findAllByClientId(CLIENT_ID, PageRequest.of(0, 10));

			assertThat(page.getTotalElements()).isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("searchClientStandingOrders — LIKE search with wildcard escape")
	class Search {

		@Test
		void caseInsensitiveSearchAcrossNarrationAndBeneficiaryFields() {
			StandingOrder a = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			a.setNarration("Gym subscription");
			em.persistFlushFind(a);

			StandingOrder b = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			b.setBeneficiaryName("Jane Doe");
			em.persistFlushFind(b);

			Page<StandingOrder> matchByNarration = repository.searchClientStandingOrders(
					CLIENT_ID, escapeLikeWildcards("gym"), PageRequest.of(0, 10));
			assertThat(matchByNarration.getContent())
					.extracting(StandingOrder::getId).containsExactly(a.getId());

			Page<StandingOrder> matchByName = repository.searchClientStandingOrders(
					CLIENT_ID, escapeLikeWildcards("JANE"), PageRequest.of(0, 10));
			assertThat(matchByName.getContent())
					.extracting(StandingOrder::getId).contains(b.getId());
		}

		@Test
		void searchScopedToClient() {
			StandingOrder mine = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			mine.setNarration("Gym subscription");
			em.persistFlushFind(mine);

			StandingOrder other = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			other.setClientId("other-client");
			other.setNarration("Gym subscription");
			em.persistFlushFind(other);

			Page<StandingOrder> page = repository.searchClientStandingOrders(
					CLIENT_ID, escapeLikeWildcards("gym"), PageRequest.of(0, 10));

			assertThat(page.getContent()).extracting(StandingOrder::getId).containsExactly(mine.getId());
		}

		@Test
		void literalPercentDoesNotMatchEverything() {
			StandingOrder literal = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			literal.setNarration("100% rent");
			em.persistFlushFind(literal);

			StandingOrder plain = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			plain.setNarration("Monthly subscription");
			em.persistFlushFind(plain);

			Page<StandingOrder> page = repository.searchClientStandingOrders(
					CLIENT_ID, escapeLikeWildcards("%"), PageRequest.of(0, 10));

			// Without wildcard escape this would match every row.
			assertThat(page.getContent()).extracting(StandingOrder::getId).containsExactly(literal.getId());
		}

		@Test
		void emptyResultsForNonMatchingTerm() {
			save(StandingOrderStatus.ACTIVE, LocalDate.now());

			Page<StandingOrder> page = repository.searchClientStandingOrders(
					CLIENT_ID, escapeLikeWildcards("nothing-matches"), PageRequest.of(0, 10));

			assertThat(page.getContent()).isEmpty();
		}
	}

	@Nested
	@DisplayName("beneficiaryName nullability")
	class BeneficiaryNameNullability {

		/**
		 * ZIPIT standing orders carry no beneficiary name — the destination bank resolves it.
		 * The column was NOT NULL, so the insert blew up with a constraint violation. Guards the
		 * entity mapping; the live column is relaxed by
		 * docs/db/zipit-standing-order-beneficiary-name-nullable.sql (ddl-auto never drops NOT NULL).
		 */
		@Test
		void zipitOrderPersistsWithoutBeneficiaryName() {
			StandingOrder order = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			order.setExtendedType(ExtendedType.ZIPIT);
			order.setBeneficiaryName(null);
			order.setBeneficiaryBankId("516261");
			order.setBeneficiaryBankName("Ecocash");

			StandingOrder saved = em.persistFlushFind(order);

			assertThat(saved.getId()).isNotNull();
			assertThat(saved.getBeneficiaryName()).isNull();
			assertThat(saved.getExtendedType()).isEqualTo(ExtendedType.ZIPIT);
		}

		@Test
		void rtgsOrderStillPersistsWithBeneficiaryName() {
			StandingOrder order = buildOrder(StandingOrderStatus.ACTIVE, LocalDate.now());
			order.setExtendedType(ExtendedType.RTGS);
			order.setBeneficiaryBankId("999");

			StandingOrder saved = em.persistFlushFind(order);

			assertThat(saved.getBeneficiaryName()).isEqualTo("Jane Doe");
		}
	}
}
