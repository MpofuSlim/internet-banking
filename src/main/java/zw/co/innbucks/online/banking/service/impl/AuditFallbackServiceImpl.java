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
import java.nio.file.StandardOpenOption;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditFallbackServiceImpl implements AuditFallbackService {

	private final ServiceConfig serviceConfig;

	/**
	 * Appends are serialised: audit writes fan out across the audit executor's threads, and two
	 * interleaved appends would produce a half-written line that the retry job could never parse.
	 */
	private final Object writeLock = new Object();

	@Override
	public void write(AuditLog auditLog) {

		String line = AuditJson.toJson(auditLog);
		if (line == null) {
			log.error("Could not serialise audit record for the fallback file — record lost");
			return;
		}

		try {
			Path file = Path.of(serviceConfig.getAuditFallbackFile());

			synchronized (writeLock) {
				if (file.getParent() != null) {
					Files.createDirectories(file.getParent());
				}
				Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			}

		} catch (IOException | RuntimeException e) {
			// Last resort — the record only survives in the application log now. Nothing above this
			// catch may throw: we are already handling a failed audit write inside a business flow.
			log.error("Audit fallback file write failed — record survives only here: {}", line, e);
		}
	}
}
