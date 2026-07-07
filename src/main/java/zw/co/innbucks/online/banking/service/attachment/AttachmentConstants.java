package zw.co.innbucks.online.banking.service.attachment;

import java.time.Duration;

public final class AttachmentConstants {

	private AttachmentConstants() {}

	private static final long MB = 1024L * 1024L;

	public static final int      CHUNK_SIZE_BYTES        = (int) (5 * MB);
	public static final Duration SESSION_TTL             = Duration.ofHours(24);
	public static final long     CORPORATE_QUOTA_BYTES   = 500 * MB;
	public static final long     INDIVIDUAL_QUOTA_BYTES  = 50  * MB;
	public static final Duration PRESIGNED_URL_TTL       = Duration.ofMinutes(5);
	public static final int      SNIFF_BYTES             = 16;
}
