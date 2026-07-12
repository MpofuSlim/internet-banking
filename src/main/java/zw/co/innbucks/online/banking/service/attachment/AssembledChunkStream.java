package zw.co.innbucks.online.banking.service.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class AssembledChunkStream extends InputStream {

	private final Path        dir;
	private final int         totalChunks;
	private int               currentChunk = 0;
	private InputStream       active;

	public AssembledChunkStream(Path dir, int totalChunks) throws IOException {
		this.dir         = dir;
		this.totalChunks = totalChunks;
		this.active      = openChunk(0);
	}

	@Override
	public int read() throws IOException {
		while (true) {
			if (active == null) {
				return -1;
			}
			int b = active.read();
			if (b != -1) {
				return b;
			}
			active.close();
			currentChunk++;
			active = currentChunk < totalChunks ? openChunk(currentChunk) : null;
		}
	}

	@Override
	public int read(byte[] buf, int off, int len) throws IOException {
		while (true) {
			if (active == null) {
				return -1;
			}
			int n = active.read(buf, off, len);
			if (n != -1) {
				return n;
			}
			active.close();
			currentChunk++;
			active = currentChunk < totalChunks ? openChunk(currentChunk) : null;
		}
	}

	@Override
	public void close() throws IOException {
		if (active != null) {
			active.close();
			active = null;
		}
	}

	private InputStream openChunk(int n) throws IOException {
		Path p = dir.resolve(Integer.toString(n));
		if (!Files.exists(p)) {
			throw new IOException("Missing chunk " + n + " in session " + dir);
		}
		return Files.newInputStream(p);
	}
}
