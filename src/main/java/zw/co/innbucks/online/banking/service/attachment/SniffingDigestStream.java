package zw.co.innbucks.online.banking.service.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;

/** Single pass — digest + magic-byte header captured while bytes flow to the storage backend. */
public final class SniffingDigestStream extends InputStream {

	private final InputStream  delegate;
	private final MessageDigest digest;
	private final byte[]       header = new byte[AttachmentConstants.SNIFF_BYTES];
	private int                headerLen = 0;
	private long               bytesRead = 0;

	public SniffingDigestStream(InputStream delegate, MessageDigest digest) {
		this.delegate = delegate;
		this.digest   = digest;
	}

	@Override
	public int read() throws IOException {
		int b = delegate.read();
		if (b == -1) {
			return -1;
		}
		digest.update((byte) b);
		if (headerLen < header.length) {
			header[headerLen++] = (byte) b;
		}
		bytesRead++;
		return b;
	}

	@Override
	public int read(byte[] buf, int off, int len) throws IOException {
		int n = delegate.read(buf, off, len);
		if (n <= 0) {
			return n;
		}
		digest.update(buf, off, n);
		if (headerLen < header.length) {
			int copy = Math.min(header.length - headerLen, n);
			System.arraycopy(buf, off, header, headerLen, copy);
			headerLen += copy;
		}
		bytesRead += n;
		return n;
	}

	@Override
	public void close() throws IOException {
		delegate.close();
	}

	public long bytesRead() {
		return bytesRead;
	}

	public byte[] header() {
		if (headerLen == header.length) {
			return header;
		}
		byte[] trimmed = new byte[headerLen];
		System.arraycopy(header, 0, trimmed, 0, headerLen);
		return trimmed;
	}
}
