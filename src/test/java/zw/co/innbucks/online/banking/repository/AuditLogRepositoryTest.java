package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H2 gives a plain table here, not the monthly-partitioned one the deploy SQL creates in
 * PostgreSQL — that difference is invisible to JPA, which is the point of keeping the entity on a
 * single @Id.
 */
@DataJpaTest
@ActiveProfiles("test")
class AuditLogRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private AuditLogRepository repository;

	private AuditLog auditLog(AuditAction action) {

		return AuditLog.builder()
				.action(action)
				.category(action.getCategory())
				.result(AuditResult.SUCCESS)
				.userId("user-1")
				.username("john.doe")
				.participantId("participant-1")
				.resourceType("Transaction")
				.resourceId("txn-1")
				.ipAddress("192.168.1.100")
				.created(LocalDateTime.now())
				.build();
	}

	@Test
	@DisplayName("a record round-trips with its generated id")
	void savesAndReadsBack() {

		var saved = repository.save(auditLog(AuditAction.LOGIN_SUCCESS));
		em.flush();
		em.clear();

		assertThat(saved.getId()).isNotBlank();

		var found = repository.findById(saved.getId()).orElseThrow();
		assertThat(found.getAction()).isEqualTo(AuditAction.LOGIN_SUCCESS);
		assertThat(found.getCategory()).isEqualTo(AuditAction.LOGIN_SUCCESS.getCategory());
		assertThat(found.getUsername()).isEqualTo("john.doe");
		assertThat(found.getCreated()).isNotNull();
	}

	@Test
	@DisplayName("audit records cannot be deleted through the repository")
	void deletesAreRefused() {

		var saved = repository.save(auditLog(AuditAction.TRANSACTION_INITIATED));
		em.flush();

		assertThatThrownBy(() -> repository.delete(saved)).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> repository.deleteById(saved.getId())).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> repository.deleteAll()).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> repository.deleteAllInBatch()).isInstanceOf(UnsupportedOperationException.class);

		assertThat(repository.findById(saved.getId())).isPresent();
	}

	/**
	 * The dashboard aggregates run as real queries, so they are tested as real queries. HOUR() in
	 * particular is a Hibernate function that either translates or blows up at runtime — a mock would
	 * never tell us which.
	 */
	@Test
	@DisplayName("the dashboard aggregates run: counts by action, by user and by hour")
	void dashboardAggregatesRun() {

		var morning = LocalDateTime.now().toLocalDate().atTime(9, 30);
		var afternoon = LocalDateTime.now().toLocalDate().atTime(14, 15);

		repository.save(withCreated(AuditAction.LOGIN_SUCCESS, morning));
		repository.save(withCreated(AuditAction.LOGIN_FAILED, morning));
		repository.save(withCreated(AuditAction.LOGIN_FAILED, afternoon));
		em.flush();

		var from = LocalDateTime.now().toLocalDate().atStartOfDay();
		var to = LocalDateTime.now().toLocalDate().atTime(23, 59, 59);

		assertThat(repository.countByActionInAndCreatedBetween(
				List.of(AuditAction.LOGIN_FAILED), from, to)).isEqualTo(2);

		assertThat(repository.countByAction(from, to))
				.anySatisfy(row -> {
					assertThat(row[0]).isEqualTo(AuditAction.LOGIN_FAILED);
					assertThat(row[1]).isEqualTo(2L);
				});

		assertThat(repository.countByUsernameForAction(AuditAction.LOGIN_FAILED, from, to))
				.singleElement()
				.satisfies(row -> {
					assertThat(row[0]).isEqualTo("john.doe");
					assertThat(row[1]).isEqualTo(2L);
				});

		assertThat(repository.countByHour(from, to))
				.anySatisfy(row -> {
					assertThat(((Number) row[0]).intValue()).isEqualTo(9);
					assertThat(row[1]).isEqualTo(2L);   // one success + one failure, both at 09:30
				});
	}

	private AuditLog withCreated(AuditAction action, LocalDateTime created) {

		var auditLog = auditLog(action);
		auditLog.setCreated(created);
		return auditLog;
	}

	@Test
	@DisplayName("an update to a persisted record is ignored — the entity is immutable")
	void updatesAreIgnored() {

		var saved = repository.save(auditLog(AuditAction.LOGIN_SUCCESS));
		em.flush();

		var managed = repository.findById(saved.getId()).orElseThrow();
		managed.setUsername("tampered");
		em.flush();
		em.clear();

		assertThat(repository.findById(saved.getId()).orElseThrow().getUsername()).isEqualTo("john.doe");
	}
}
