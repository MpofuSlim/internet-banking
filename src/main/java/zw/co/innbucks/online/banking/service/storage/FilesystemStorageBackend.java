package zw.co.innbucks.online.banking.service.storage;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.config.AttachmentsConfig;
import zw.co.innbucks.online.banking.domain.enums.StorageKind;
import zw.co.innbucks.online.banking.service.attachment.MagicByteSniffer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

@Slf4j
@Component
@ConditionalOnProperty(name = "attachments.backend", havingValue = "filesystem", matchIfMissing = true)
public class FilesystemStorageBackend implements StorageBackend {

	private static final DateTimeFormatter YEAR  = DateTimeFormatter.ofPattern("yyyy");
	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM");

	private final Path root;

	public FilesystemStorageBackend(AttachmentsConfig config) {
		this.root = Paths.get(config.getFs().getRoot());
	}

	@Override
	public StorageKind kind() {
		return StorageKind.FILESYSTEM;
	}

	@Override
	@SneakyThrows
	public String put(InputStream in, long size, String attachmentId, String contentType) {

		String filename = MagicByteSniffer.extensionFor(contentType)
				.map(ext -> attachmentId + "." + ext)
				.orElse(attachmentId);

		Path dir    = resolveDir(LocalDate.now());
		Path target = dir.resolve(filename);
		Path tmp    = dir.resolve(filename + ".tmp");

		Files.createDirectories(dir);

		try (OutputStream out = Files.newOutputStream(tmp)) {
			in.transferTo(out);
			out.flush();
		}

		Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		log.debug("Stored attachment id={} bytes={} at {}", attachmentId, size, target);

		return target.toUri().toString();
	}

	@Override
	@SneakyThrows
	public InputStream open(String storageUri) {
		return Files.newInputStream(toPath(storageUri));
	}

	@Override
	public Optional<URI> presignedUrl(String storageUri, Duration ttl) {
		return Optional.empty();
	}

	@Override
	@SneakyThrows
	public void delete(String storageUri) {
		Path p = toPath(storageUri);
		try {
			Files.deleteIfExists(p);
		} catch (IOException e) {
			log.warn("Failed to delete attachment at {}: {}", p, e.getMessage());
			throw e;
		}
	}

	private Path resolveDir(LocalDate date) {
		return root.resolve(YEAR.format(date)).resolve(MONTH.format(date));
	}

	private Path toPath(String storageUri) {
		return Paths.get(URI.create(storageUri));
	}
}
