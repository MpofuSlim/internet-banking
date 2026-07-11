package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditFallbackService;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditFallbackRetryJobTest {

	@Mock
	private AuditFallbackService auditFallbackService;

	@Mock
	private AuditLogRepository auditLogRepository;

	@InjectMocks
	private AuditFallbackRetryJob job;

	private final Path workFile = Path.of("audit-fallback.jsonl.processing");

	private AuditLog auditLog() {

		return AuditLog.builder()
				.action(AuditAction.LOGIN_SUCCESS)
				.category(AuditAction.LOGIN_SUCCESS.getCategory())
				.result(AuditResult.SUCCESS)
				.created(LocalDateTime.now())
				.build();
	}

	@Test
	@DisplayName("nothing to replay — the database is not touched")
	void doesNothingWhenThereIsNoFallbackFile() {

		when(auditFallbackService.rotate()).thenReturn(Optional.empty());

		job.replayFallbackRecords();

		verifyNoInteractions(auditLogRepository);
	}

	@Test
	@DisplayName("records are replayed into the audit trail and the work file is then discarded")
	void replaysAndDiscards() {

		var records = List.of(auditLog(), auditLog());
		when(auditFallbackService.rotate()).thenReturn(Optional.of(workFile));
		when(auditFallbackService.read(workFile)).thenReturn(records);

		job.replayFallbackRecords();

		verify(auditLogRepository).saveAll(records);
		verify(auditFallbackService).discard(workFile);
		verify(auditFallbackService, never()).restore(anyList());
	}

	/**
	 * The promise the fallback exists to keep: a record survives the outage that delayed it. If the
	 * replay itself fails, the records go BACK on the file rather than being dropped with the work file.
	 */
	@Test
	@DisplayName("a failed replay returns the records to the fallback file — it never drops them")
	void aFailedReplayReturnsTheRecords() {

		var records = List.of(auditLog());
		when(auditFallbackService.rotate()).thenReturn(Optional.of(workFile));
		when(auditFallbackService.read(workFile)).thenReturn(records);
		when(auditLogRepository.saveAll(anyList())).thenThrow(new RuntimeException("database is still down"));

		job.replayFallbackRecords();

		verify(auditFallbackService).restore(records);
		verify(auditFallbackService).discard(workFile);
	}

	@Test
	@DisplayName("an unreadable work file is discarded, not rotated forever")
	void discardsAnUnsalvageableWorkFile() {

		when(auditFallbackService.rotate()).thenReturn(Optional.of(workFile));
		when(auditFallbackService.read(workFile)).thenReturn(List.of());

		job.replayFallbackRecords();

		verify(auditFallbackService).discard(workFile);
		verify(auditLogRepository, never()).saveAll(anyList());
	}

	@Test
	@DisplayName("the job never reads the live file — it rotates first, or the listener's concurrent "
			+ "appends would be lost or duplicated")
	void alwaysRotatesBeforeReading() {

		when(auditFallbackService.rotate()).thenReturn(Optional.of(workFile));
		when(auditFallbackService.read(any(Path.class))).thenReturn(List.of(auditLog()));

		job.replayFallbackRecords();

		var order = org.mockito.Mockito.inOrder(auditFallbackService);
		order.verify(auditFallbackService).rotate();
		order.verify(auditFallbackService).read(workFile);
	}
}
