package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.audit.AuditJson;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.service.AuditFallbackService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditFallbackServiceImpl implements AuditFallbackService {

	private final ServiceConfig serviceConfig;

	/**
	 * Appends are serialised: audit writes fan out across the audit executor's threads, and two
	 * interleaved appends would produce a half-written line that the retry job could never parse.
	 * Rotation takes the same lock, so no line is ever split across the live file and a work file.
	 */
	private final Object fileLock = new Object();

	@Override
	public void write(AuditLog auditLog) {

		String line = AuditJson.toJson(auditLog);
		if (line == null) {
			log.error("Could not serialise audit record for the fallback file — record lost");
			return;
		}

		try {
			synchronized (fileLock) {
				append(fallbackFile(), List.of(line));
			}

		} catch (IOException | RuntimeException e) {
			// Last resort — the record only survives in the application log now. Nothing above this
			// catch may throw: we are already handling a failed audit write inside a business flow.
			log.error("Audit fallback file write failed — record survives only here: {}", line, e);
		}
	}

	@Override
	public Optional<Path> rotate() {

		try {
			synchronized (fileLock) {
				Path live = fallbackFile();

				if (!Files.exists(live) || Files.size(live) == 0) {
					return Optional.empty();
				}

				// A fixed work-file name, not a timestamped one: if a previous run died mid-replay, its
				// work file is still here and must be finished before we take more. ATOMIC_MOVE so a
				// concurrent append cannot land between the two halves of a copy-then-delete.
				Path work = live.resolveSibling(live.getFileName() + ".processing");

				if (Files.exists(work)) {
					log.warn("A previous audit fallback replay left {} behind — finishing it first", work);
					return Optional.of(work);
				}

				Files.move(live, work, StandardCopyOption.ATOMIC_MOVE);
				return Optional.of(work);
			}

		} catch (IOException | RuntimeException e) {
			log.error("Could not rotate the audit fallback file", e);
			return Optional.empty();
		}
	}

	@Override
	public List<AuditLog> read(Path workFile) {

		List<AuditLog> auditLogs = new ArrayList<>();

		try {
			for (String line : Files.readAllLines(workFile, StandardCharsets.UTF_8)) {
				if (line.isBlank()) {
					continue;
				}
				try {
					auditLogs.add(AuditJson.fromJson(line, AuditLog.class));
				} catch (Exception e) {
					// One corrupt line must not strand every good record behind it.
					log.error("Skipping unparseable audit fallback line: {}", line, e);
				}
			}

		} catch (IOException e) {
			log.error("Could not read the audit fallback work file {}", workFile, e);
		}

		return auditLogs;
	}

	@Override
	public void discard(Path workFile) {

		try {
			Files.deleteIfExists(workFile);
		} catch (IOException e) {
			log.error("Could not delete the audit fallback work file {} — it will be replayed again, "
					+ "which would DUPLICATE its records. Remove it by hand.", workFile, e);
		}
	}

	@Override
	public void restore(List<AuditLog> auditLogs) {

		if (auditLogs == null || auditLogs.isEmpty()) {
			return;
		}

		List<String> lines = auditLogs.stream()
				.map(AuditJson::toJson)
				.filter(java.util.Objects::nonNull)
				.toList();

		try {
			synchronized (fileLock) {
				append(fallbackFile(), lines);
			}
			log.warn("Returned {} audit record(s) to the fallback file for a later retry", lines.size());

		} catch (IOException | RuntimeException e) {
			log.error("Could not return {} audit record(s) to the fallback file — they survive only in "
					+ "this log", lines.size(), e);
		}
	}

	@Override
	public void quarantine(List<AuditLog> auditLogs) {

		if (auditLogs == null || auditLogs.isEmpty()) {
			return;
		}

		List<String> lines = auditLogs.stream()
				.map(AuditJson::toJson)
				.filter(java.util.Objects::nonNull)
				.toList();

		Path rejected = fallbackFile().resolveSibling(fallbackFile().getFileName() + ".rejected");

		try {
			// NOT under fileLock's live file: this is a separate sink, and it must never be picked up by
			// rotate() again — that is the whole point.
			append(rejected, lines);

			log.error("QUARANTINED {} audit record(s) the database will not accept — they are in {} and "
							+ "are NOT in the audit trail. This is unexplained audit loss: read the file, find out "
							+ "why the rows were rejected, and replay them by hand.",
					lines.size(), rejected);

		} catch (IOException | RuntimeException e) {
			log.error("Could not quarantine {} audit record(s) — they survive only in this log: {}",
					lines.size(), lines, e);
		}
	}

	@Override
	public long fallbackFileSize() {

		try {
			Path live = fallbackFile();
			return Files.exists(live) ? Files.size(live) : 0L;
		} catch (IOException e) {
			return 0L;
		}
	}

	private void append(Path file, List<String> lines) throws IOException {

		if (file.getParent() != null) {
			Files.createDirectories(file.getParent());
		}

		StringBuilder content = new StringBuilder();
		lines.forEach(line -> content.append(line).append(System.lineSeparator()));

		Files.writeString(file, content.toString(), StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}

	private Path fallbackFile() {

		return Path.of(serviceConfig.getAuditFallbackFile());
	}
}
