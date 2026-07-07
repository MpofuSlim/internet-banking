package zw.co.innbucks.online.banking.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Slf4j
@Data
@Configuration
@ConfigurationProperties("attachments")
public class AttachmentsConfig {

	private String backend = "filesystem";

	private final Fs     fs     = new Fs();
	private final Upload upload = new Upload();

	@Data
	public static class Fs {
		private String root = "/opt/innbucks/blobs";
	}

	@Data
	public static class Upload {
		private String root = "/opt/innbucks/uploads";
	}

	@PostConstruct
	void verifyRoots() {
		if ("filesystem".equalsIgnoreCase(backend)) {
			warnIfNotWritable("attachments.fs.root", fs.getRoot());
			warnIfNotWritable("attachments.upload.root", upload.getRoot());
		}
	}

	private void warnIfNotWritable(String key, String pathStr) {
		Path path = Paths.get(pathStr);
		Path probe = path;
		while (probe != null && !Files.exists(probe)) {
			probe = probe.getParent();
		}
		if (probe == null || !Files.isWritable(probe)) {
			log.warn("{} = '{}' — closest existing parent '{}' is not writable; uploads will fail",
					key, pathStr, probe);
		}
	}
}
