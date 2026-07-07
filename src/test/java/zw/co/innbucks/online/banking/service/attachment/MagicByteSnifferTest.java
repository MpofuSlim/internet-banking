package zw.co.innbucks.online.banking.service.attachment;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MagicByteSnifferTest {

	@Nested
	class HappyPath {

		@Test
		void detectsPdf() {
			byte[] header = bytes('%', 'P', 'D', 'F', '-', '1', '.', '4', '\n');
			assertThat(MagicByteSniffer.sniff(header)).contains("application/pdf");
		}

		@Test
		void detectsJpeg() {
			byte[] header = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 'J', 'F', 'I', 'F');
			assertThat(MagicByteSniffer.sniff(header)).contains("image/jpeg");
		}

		@Test
		void detectsPng() {
			byte[] header = bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00);
			assertThat(MagicByteSniffer.sniff(header)).contains("image/png");
		}
	}

	@Nested
	class Rejection {

		@Test
		void rejectsExeRenamedToPdf() {
			byte[] mzHeader = bytes('M', 'Z', 0x90, 0x00, 0x03, 0x00);
			assertThat(MagicByteSniffer.sniff(mzHeader)).isEmpty();
		}

		@Test
		void rejectsZipDisguisedAsImage() {
			byte[] zipHeader = bytes('P', 'K', 0x03, 0x04, 0x14, 0x00);
			assertThat(MagicByteSniffer.sniff(zipHeader)).isEmpty();
		}

		@Test
		void rejectsTooShortBuffer() {
			assertThat(MagicByteSniffer.sniff(new byte[] { '%', 'P' })).isEmpty();
		}

		@Test
		void rejectsNull() {
			assertThat(MagicByteSniffer.sniff(null)).isEmpty();
		}
	}

	private static byte[] bytes(int... vals) {
		byte[] out = new byte[vals.length];
		for (int i = 0; i < vals.length; i++) {
			out[i] = (byte) vals[i];
		}
		return out;
	}
}
