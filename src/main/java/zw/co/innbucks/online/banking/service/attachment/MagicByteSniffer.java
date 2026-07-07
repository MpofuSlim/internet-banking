package zw.co.innbucks.online.banking.service.attachment;

import java.util.Optional;

public final class MagicByteSniffer {

	private MagicByteSniffer() {}

	private static final byte[] PDF_SIG  = { '%', 'P', 'D', 'F' };
	private static final byte[] JPEG_SIG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF };
	private static final byte[] PNG_SIG  = { (byte) 0x89, 'P', 'N', 'G',
	                                          0x0D, 0x0A, 0x1A, 0x0A };

	public static Optional<String> sniff(byte[] header) {

		if (header == null || header.length < 4) {
			return Optional.empty();
		}

		if (startsWith(header, PDF_SIG)) {
			return Optional.of("application/pdf");
		}
		if (startsWith(header, JPEG_SIG)) {
			return Optional.of("image/jpeg");
		}
		if (startsWith(header, PNG_SIG)) {
			return Optional.of("image/png");
		}
		return Optional.empty();
	}

	public static Optional<String> extensionFor(String contentType) {
		if (contentType == null) return Optional.empty();
		return switch (contentType) {
			case "application/pdf" -> Optional.of("pdf");
			case "image/jpeg"      -> Optional.of("jpg");
			case "image/png"       -> Optional.of("png");
			default                -> Optional.empty();
		};
	}

	private static boolean startsWith(byte[] data, byte[] sig) {
		if (data.length < sig.length) {
			return false;
		}
		for (int i = 0; i < sig.length; i++) {
			if (data[i] != sig[i]) {
				return false;
			}
		}
		return true;
	}
}
