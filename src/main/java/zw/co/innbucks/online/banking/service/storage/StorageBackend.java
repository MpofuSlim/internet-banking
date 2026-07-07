package zw.co.innbucks.online.banking.service.storage;

import zw.co.innbucks.online.banking.domain.enums.StorageKind;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;

public interface StorageBackend {

	StorageKind kind();

	String put(InputStream in, long size, String attachmentId, String contentType);

	InputStream open(String storageUri);

	Optional<URI> presignedUrl(String storageUri, Duration ttl);

	void delete(String storageUri);
}
