package zw.co.innbucks.online.banking.jobs;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;
import zw.co.innbucks.online.banking.domain.model.AttachmentUploadSession;
import zw.co.innbucks.online.banking.repository.AttachmentUploadSessionRepository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class AttachmentSessionCleanupJob {

	private final AttachmentUploadSessionRepository sessionRepository;

	@Scheduled(cron = "${app.job.schedule.attachment-session-cleanup:0 0 * * * *}")
	public void purgeExpiredSessions() {

		LocalDateTime now = LocalDateTime.now();
		List<AttachmentUploadSession> expired = sessionRepository
				.findAllByExpiresAtBeforeAndStatus(now, UploadSessionStatus.OPEN);

		if (expired.isEmpty()) {
			return;
		}
		log.info("Purging {} expired upload sessions", expired.size());

		for (AttachmentUploadSession session : expired) {
			try {
				deleteRecursively(Paths.get(session.getTempDir()));
				session.setStatus(UploadSessionStatus.EXPIRED);
				sessionRepository.saveAndFlush(session);
			} catch (Exception e) {
				log.warn("Failed to purge session {}: {}", session.getId(), e.getMessage());
			}
		}
	}

	@SneakyThrows
	private void deleteRecursively(Path dir) {
		if (dir == null || !Files.exists(dir)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(dir)) {
			walk.sorted(Comparator.reverseOrder()).forEach(p -> {
				try {
					Files.deleteIfExists(p);
				} catch (IOException e) {
					log.warn("Failed to delete {}: {}", p, e.getMessage());
				}
			});
		}
	}
}
