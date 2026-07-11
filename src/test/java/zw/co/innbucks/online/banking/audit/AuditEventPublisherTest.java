package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditEventPublisherTest {

	@Mock
	private ApplicationEventPublisher eventPublisher;

	@Mock
	private SystemSettingService systemSettingService;

	private AuditEventPublisher publisher;

	@BeforeEach
	void setUp() {

		publisher = new AuditEventPublisher(eventPublisher, systemSettingService);
	}

	@AfterEach
	void tearDown() {

		MockSecurityContext.clear();
	}

	private void auditEnabled(boolean enabled) {

		when(systemSettingService.isFeatureEnabled(SystemSettingService.AUDIT_ENABLED_KEY)).thenReturn(enabled);
	}

	private AuditEvent published() {

		var captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(eventPublisher).publishEvent(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("the current user is copied into the event — the listener thread cannot read it later")
	void capturesUserContextAtPublishTime() {

		auditEnabled(true);
		var user = MockSecurityContext.setDefaultUser();

		publisher.publishSuccess(AuditAction.LOGIN_SUCCESS);

		var event = published();
		assertThat(event.getUserId()).isEqualTo(user.getId());
		assertThat(event.getUsername()).isEqualTo(user.getUsername());
		assertThat(event.getParticipantId()).isEqualTo(user.getParticipantId());
		assertThat(event.getOccurred()).isNotNull();
		assertThat(event.getResult()).isEqualTo(AuditResult.SUCCESS);
	}

	@Test
	@DisplayName("a caller-supplied username survives — a failed login has no principal to read one from")
	void doesNotOverwriteCallerSuppliedUsername() {

		auditEnabled(true);

		publisher.publish(AuditEvent.builder()
				.action(AuditAction.LOGIN_FAILED)
				.result(AuditResult.FAILURE)
				.username("attacker")
				.failureReason("Bad credentials")
				.build());

		assertThat(published().getUsername()).isEqualTo("attacker");
	}

	@Test
	@DisplayName("published outside a transaction, the event routes to the plain listener")
	void marksEventNonTransactionalWhenNoTransactionIsActive() {

		auditEnabled(true);

		publisher.publishFailure(AuditAction.LOGIN_FAILED, "Bad credentials", Map.of());

		assertThat(published().isTransactional()).isFalse();
	}

	@Test
	@DisplayName("AUDIT_ENABLED off — nothing is published at all")
	void killSwitchSuppressesPublishing() {

		auditEnabled(false);

		publisher.publishSuccess(AuditAction.LOGIN_SUCCESS);

		verify(eventPublisher, never()).publishEvent(any(AuditEvent.class));
	}

	@Test
	@DisplayName("a broken kill-switch read never breaks the business flow")
	void swallowsFailuresFromTheKillSwitchLookup() {

		when(systemSettingService.isFeatureEnabled(anyString()))
				.thenThrow(new RuntimeException("database is down"));

		publisher.publishSuccess(AuditAction.TRANSACTION_INITIATED);

		verify(eventPublisher, never()).publishEvent(any(AuditEvent.class));
	}

	@Test
	@DisplayName("a success inside a transaction waits for the commit — a rolled-back change is not audited")
	void successInsideATransactionWaitsForTheCommit() {

		auditEnabled(true);
		TransactionSynchronizationManager.setActualTransactionActive(true);

		try {
			publisher.publishSuccess(AuditAction.TRANSACTION_INITIATED, "Transaction", "txn-1", Map.of());
			assertThat(published().isTransactional()).isTrue();
		} finally {
			TransactionSynchronizationManager.setActualTransactionActive(false);
		}
	}

	@Test
	@DisplayName("a failure inside a transaction is written immediately — the rollback must not erase it")
	void failureInsideATransactionIsNotHeldForTheCommit() {

		auditEnabled(true);
		TransactionSynchronizationManager.setActualTransactionActive(true);

		try {
			publisher.publishFailure(AuditAction.MFA_FAILED, "Invalid token", Map.of());
			assertThat(published().isTransactional()).isFalse();
		} finally {
			TransactionSynchronizationManager.setActualTransactionActive(false);
		}
	}

	@Test
	@DisplayName("a change is published as the fields that actually changed")
	void publishesChangesAsADiff() {

		auditEnabled(true);

		publisher.publishChange(AuditAction.TRANSACTION_APPROVED, "Transaction", "txn-1",
				Map.of("status", "INITIATED"), Map.of("status", "AUTH_APPROVED"));

		var event = published();
		assertThat(event.getResourceId()).isEqualTo("txn-1");

		@SuppressWarnings("unchecked")
		var changes = (Map<String, Object>) event.getDetails().get("changes");
		assertThat(changes).containsOnlyKeys("status");
	}
}
