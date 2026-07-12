package zw.co.innbucks.online.banking.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditCategory;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditEventListenerTest {

	@Mock
	private AuditLogRepository auditLogRepository;

	@Mock
	private AuditFallbackService auditFallbackService;

	@InjectMocks
	private AuditEventListener listener;

	private AuditEvent event(AuditAction action, boolean transactional) {

		var event = AuditEvent.builder()
				.action(action)
				.result(AuditResult.SUCCESS)
				.resourceType("Transaction")
				.resourceId("txn-1")
				.build();
		event.setOccurred(LocalDateTime.now());
		event.setTransactional(transactional);
		return event;
	}

	private AuditLog saved() {

		var captor = ArgumentCaptor.forClass(AuditLog.class);
		verify(auditLogRepository).save(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("a non-transactional event is written by the plain listener")
	void plainListenerPersistsNonTransactionalEvents() {

		listener.onNonTransactionalEvent(event(AuditAction.LOGIN_FAILED, false));

		assertThat(saved().getAction()).isEqualTo(AuditAction.LOGIN_FAILED);
		verifyNoInteractions(auditFallbackService);
	}

	@Test
	@DisplayName("a transactional event is written by the after-commit listener")
	void afterCommitListenerPersistsTransactionalEvents() {

		listener.onTransactionalEvent(event(AuditAction.TRANSACTION_INITIATED, true));

		assertThat(saved().getAction()).isEqualTo(AuditAction.TRANSACTION_INITIATED);
	}

	@Test
	@DisplayName("each listener ignores the other's events — an event is never recorded twice")
	void listenersDoNotDoubleRecord() {

		listener.onNonTransactionalEvent(event(AuditAction.TRANSACTION_INITIATED, true));
		listener.onTransactionalEvent(event(AuditAction.LOGIN_FAILED, false));

		verify(auditLogRepository, never()).save(any(AuditLog.class));
	}

	@Test
	@DisplayName("the record carries the event's category, timestamp and sanitised details")
	void mapsEventOntoTheRecord() {

		var event = event(AuditAction.TRANSACTION_INITIATED, true);
		event.with("sourceAccount", "2002256793030");
		event.with("amount", "100.00");

		listener.onTransactionalEvent(event);

		var auditLog = saved();
		assertThat(auditLog.getCategory()).isEqualTo(AuditCategory.TRANSACTION);
		assertThat(auditLog.getCreated()).isEqualTo(event.getOccurred());
		assertThat(auditLog.getDetails()).contains("****3030").doesNotContain("2002256793030");
		assertThat(auditLog.getDetails()).contains("100.00");
	}

	@Test
	@DisplayName("oversized context is truncated rather than costing us the whole record")
	void truncatesOversizedColumns() {

		var event = event(AuditAction.LOGIN_FAILED, false);
		event.setUserAgent("x".repeat(900));
		event.setFailureReason("y".repeat(900));

		listener.onNonTransactionalEvent(event);

		var auditLog = saved();
		assertThat(auditLog.getUserAgent()).hasSize(500);
		assertThat(auditLog.getFailureReason()).hasSize(500);
	}

	@Test
	@DisplayName("an over-long username is truncated — an attacker cannot delete their own footprint")
	void truncatesAnAttackerControlledUsername() {

		// The username on a LOGIN_FAILED is whatever was typed into the login box by someone who never
		// had to authenticate. Untruncated it is longer than its column, PostgreSQL REJECTS the insert
		// (it does not silently trim), and the record of the attempt is destroyed by the attempt itself.
		var event = event(AuditAction.LOGIN_FAILED, false);
		event.setUsername("a".repeat(400));
		event.setUserFullName("b".repeat(400));
		event.setParticipantName("c".repeat(400));
		event.setResourceId("d".repeat(400));
		event.setResourceType("e".repeat(80));
		event.setIpAddress("f".repeat(60));

		listener.onNonTransactionalEvent(event);

		var auditLog = saved();
		assertThat(auditLog.getUsername()).hasSize(255);
		assertThat(auditLog.getUserFullName()).hasSize(255);
		assertThat(auditLog.getParticipantName()).hasSize(255);
		assertThat(auditLog.getResourceId()).hasSize(255);
		assertThat(auditLog.getResourceType()).hasSize(50);
		assertThat(auditLog.getIpAddress()).hasSize(45);
	}

	@Test
	@DisplayName("a failed database write spills to the fallback file instead of losing the record")
	void fallsBackToFileWhenTheDatabaseWriteFails() {

		when(auditLogRepository.save(any(AuditLog.class))).thenThrow(new RuntimeException("database is down"));

		listener.onNonTransactionalEvent(event(AuditAction.LOGIN_SUCCESS, false));

		var captor = ArgumentCaptor.forClass(AuditLog.class);
		verify(auditFallbackService).write(captor.capture());
		assertThat(captor.getValue().getAction()).isEqualTo(AuditAction.LOGIN_SUCCESS);
	}

	@Test
	@DisplayName("empty details serialise to nothing, not to an empty object")
	void emptyDetailsAreNotStored() {

		listener.onNonTransactionalEvent(event(AuditAction.LOGOUT, false));

		assertThat(saved().getDetails()).isNull();
	}

	@Test
	@DisplayName("details are only what the caller passed — sanitised, never dropped wholesale")
	void keepsBusinessDetails() {

		var event = event(AuditAction.BATCH_UPLOADED, true);
		event.with("recordCount", 42);

		listener.onTransactionalEvent(event);

		assertThat(saved().getDetails()).contains("recordCount").contains("42");
	}

	@Test
	@DisplayName("a null detail value is dropped rather than stored as null")
	void dropsNullDetailValues() {

		var event = event(AuditAction.LOGOUT, false);
		event.with("reason", null);

		listener.onNonTransactionalEvent(event);

		assertThat(saved().getDetails()).isNull();
	}

	@Test
	@DisplayName("Map.of details from a caller are never mutated in place")
	void doesNotMutateCallerDetails() {

		var event = AuditEvent.builder()
				.action(AuditAction.LOGIN_SUCCESS)
				.result(AuditResult.SUCCESS)
				.details(Map.of("password", "hunter2"))
				.build();
		event.setOccurred(LocalDateTime.now());

		listener.onNonTransactionalEvent(event);

		assertThat(saved().getDetails()).contains("****").doesNotContain("hunter2");
		assertThat(event.getDetails()).containsEntry("password", "hunter2");
	}
}
