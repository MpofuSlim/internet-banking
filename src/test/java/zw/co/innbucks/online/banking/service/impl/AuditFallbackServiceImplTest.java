package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuditLog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercised against a real filesystem, not a mock: the whole point of this class is what happens to
 * bytes on disk when the database is unavailable.
 */
class AuditFallbackServiceImplTest {

	@TempDir
	Path tempDir;

	private AuditFallbackServiceImpl service;
	private Path                     fallbackFile;

	@BeforeEach
	void setUp() {

		fallbackFile = tempDir.resolve("audit-fallback.jsonl");

		var serviceConfig = new ServiceConfig();
		serviceConfig.setAuditFallbackFile(fallbackFile.toString());

		service = new AuditFallbackServiceImpl(serviceConfig);
	}

	private AuditLog auditLog(AuditAction action) {

		return AuditLog.builder()
				.action(action)
				.category(action.getCategory())
				.result(AuditResult.SUCCESS)
				.username("john.doe")
				.created(LocalDateTime.of(2026, 7, 11, 9, 30))
				.build();
	}

	@Test
	@DisplayName("a record survives the round trip to disk and back")
	void writesAndReadsBackARecord() {

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));

		var workFile = service.rotate().orElseThrow();
		var records = service.read(workFile);

		assertThat(records).singleElement().satisfies(record -> {
			assertThat(record.getAction()).isEqualTo(AuditAction.LOGIN_SUCCESS);
			assertThat(record.getUsername()).isEqualTo("john.doe");
			assertThat(record.getCreated()).isEqualTo(LocalDateTime.of(2026, 7, 11, 9, 30));
		});
	}

	@Test
	@DisplayName("each record is one line — the retry job reads the file line by line")
	void writesOneLinePerRecord() throws Exception {

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));
		service.write(auditLog(AuditAction.LOGIN_FAILED));

		assertThat(Files.readAllLines(fallbackFile)).hasSize(2);
	}

	@Test
	@DisplayName("rotating moves the live file aside, so the listener can keep appending to a fresh one")
	void rotateMovesTheLiveFileAside() {

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));

		var workFile = service.rotate().orElseThrow();

		assertThat(Files.exists(workFile)).isTrue();
		assertThat(Files.exists(fallbackFile)).isFalse();

		// A record arriving mid-replay starts a clean live file and is NOT swept into the work file.
		service.write(auditLog(AuditAction.LOGOUT));
		assertThat(service.read(fallbackFile)).singleElement()
				.satisfies(record -> assertThat(record.getAction()).isEqualTo(AuditAction.LOGOUT));
		assertThat(service.read(workFile)).singleElement()
				.satisfies(record -> assertThat(record.getAction()).isEqualTo(AuditAction.LOGIN_SUCCESS));
	}

	@Test
	@DisplayName("nothing to rotate when there is no fallback file")
	void rotateIsEmptyWhenThereIsNothingToReplay() {

		assertThat(service.rotate()).isEmpty();
	}

	@Test
	@DisplayName("a work file left behind by a dead run is finished before any new records are taken")
	void picksUpAnAbandonedWorkFile() throws Exception {

		Path abandoned = fallbackFile.resolveSibling(fallbackFile.getFileName() + ".processing");
		Files.writeString(abandoned, "");

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));

		assertThat(service.rotate()).contains(abandoned);
		// The live file is untouched — its records are still waiting for the next run.
		assertThat(Files.exists(fallbackFile)).isTrue();
	}

	@Test
	@DisplayName("one corrupt line does not strand the good records behind it")
	void skipsUnparseableLines() throws Exception {

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));
		Files.writeString(fallbackFile, "{ this is not json" + System.lineSeparator(),
				java.nio.file.StandardOpenOption.APPEND);
		service.write(auditLog(AuditAction.LOGOUT));

		var records = service.read(service.rotate().orElseThrow());

		assertThat(records).extracting(AuditLog::getAction)
				.containsExactly(AuditAction.LOGIN_SUCCESS, AuditAction.LOGOUT);
	}

	@Test
	@DisplayName("restoring puts records back on the live file for the next run")
	void restorePutsRecordsBack() {

		service.restore(List.of(auditLog(AuditAction.LOGIN_SUCCESS)));

		assertThat(service.read(fallbackFile)).hasSize(1);
	}

	@Test
	@DisplayName("discarding removes the work file so its records are never replayed twice")
	void discardRemovesTheWorkFile() {

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));
		var workFile = service.rotate().orElseThrow();

		service.discard(workFile);

		assertThat(Files.exists(workFile)).isFalse();
	}

	@Test
	@DisplayName("the file size is reported for alerting, and reads zero when there is no file")
	void reportsTheFallbackFileSize() {

		assertThat(service.fallbackFileSize()).isZero();

		service.write(auditLog(AuditAction.LOGIN_SUCCESS));

		assertThat(service.fallbackFileSize()).isPositive();
	}
}
