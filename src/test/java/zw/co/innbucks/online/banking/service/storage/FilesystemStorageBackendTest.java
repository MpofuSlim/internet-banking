package zw.co.innbucks.online.banking.service.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import zw.co.innbucks.online.banking.config.AttachmentsConfig;
import zw.co.innbucks.online.banking.domain.enums.StorageKind;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FilesystemStorageBackendTest {

	@TempDir
	Path tempRoot;

	FilesystemStorageBackend backend;

	@BeforeEach
	void setUp() {
		AttachmentsConfig cfg = new AttachmentsConfig();
		cfg.getFs().setRoot(tempRoot.toString());
		backend = new FilesystemStorageBackend(cfg);
	}

	@Test
	void putWritesBytesAndReturnsUri() throws Exception {

		byte[] payload = "%PDF-1.4 hello".getBytes();
		String id      = UUID.randomUUID().toString();

		String uri = backend.put(new ByteArrayInputStream(payload), payload.length, id, "application/pdf");

		assertThat(uri).startsWith("file:");
		try (InputStream in = backend.open(uri)) {
			assertThat(in.readAllBytes()).isEqualTo(payload);
		}
	}

	@Test
	void putUsesYearMonthLayoutWithExtension() throws Exception {

		byte[] payload = "%PDF-1.4".getBytes();
		String id      = "test-id-" + UUID.randomUUID();

		String uri = backend.put(new ByteArrayInputStream(payload), payload.length, id, "application/pdf");

		// URI should encode root/<yyyy>/<mm>/<id>.<ext>
		Path stored = Path.of(java.net.URI.create(uri));
		assertThat(stored.getFileName().toString()).isEqualTo(id + ".pdf");
		assertThat(stored.getParent().getFileName().toString()).matches("\\d{2}");
		assertThat(stored.getParent().getParent().getFileName().toString()).matches("\\d{4}");
	}

	@Test
	void putOmitsExtensionForUnknownContentType() throws Exception {

		byte[] payload = "anything".getBytes();
		String id      = "test-id-" + UUID.randomUUID();

		String uri = backend.put(new ByteArrayInputStream(payload), payload.length, id,
				"application/octet-stream");

		Path stored = Path.of(java.net.URI.create(uri));
		assertThat(stored.getFileName().toString()).isEqualTo(id);
	}

	@Test
	void deleteRemovesStoredBytes() throws Exception {

		byte[] payload = "%PDF-1.4".getBytes();
		String id      = UUID.randomUUID().toString();
		String uri     = backend.put(new ByteArrayInputStream(payload), payload.length, id, "application/pdf");

		backend.delete(uri);

		Path stored = Path.of(java.net.URI.create(uri));
		assertThat(Files.exists(stored)).isFalse();
	}

	@Test
	void presignedUrlIsAlwaysEmptyForFs() {
		assertThat(backend.presignedUrl("file:///x", Duration.ofMinutes(5))).isEmpty();
	}

	@Test
	void kindIsFilesystem() {
		assertThat(backend.kind()).isEqualTo(StorageKind.FILESYSTEM);
	}

	@Test
	void putOverwritesExistingId() throws Exception {

		String id      = UUID.randomUUID().toString();
		byte[] first   = "%PDF first".getBytes();
		byte[] second  = "%PDF second longer".getBytes();

		String uri1 = backend.put(new ByteArrayInputStream(first), first.length, id, "application/pdf");
		String uri2 = backend.put(new ByteArrayInputStream(second), second.length, id, "application/pdf");

		assertThat(uri1).isEqualTo(uri2);
		try (InputStream in = backend.open(uri2)) {
			assertThat(in.readAllBytes()).isEqualTo(second);
		}
	}
}
