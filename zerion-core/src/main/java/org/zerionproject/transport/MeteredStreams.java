package org.zerionproject.transport;

import org.zerionproject.core.api.connection.TrafficMeter;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

@NotNullByDefault
final class MeteredStreams {

	private MeteredStreams() {
	}

	static InputStream in(InputStream in, TrafficMeter.Counter counter) {
		if (counter == TrafficMeter.NO_COUNT) return in;
		return new MeteredInputStream(in, counter);
	}

	static OutputStream out(OutputStream out, TrafficMeter.Counter counter) {
		if (counter == TrafficMeter.NO_COUNT) return out;
		return new MeteredOutputStream(out, counter);
	}

	static final class MeteredInputStream extends FilterInputStream {

		private final TrafficMeter.Counter counter;

		MeteredInputStream(InputStream in, TrafficMeter.Counter counter) {
			super(in);
			this.counter = counter;
		}

		@Override
		public int read() throws IOException {
			int b = in.read();
			if (b >= 0) counter.received(1);
			return b;
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			int n = in.read(b, off, len);
			if (n > 0) counter.received(n);
			return n;
		}

		@Override
		public long skip(long n) throws IOException {
			long skipped = in.skip(n);
			if (skipped > 0) counter.received(skipped);
			return skipped;
		}

		@Override
		public boolean markSupported() {
			return false;
		}

		@Override
		public synchronized void mark(int readLimit) {
		}

		@Override
		public synchronized void reset() throws IOException {
			throw new IOException("mark not supported");
		}
	}

	static final class MeteredOutputStream extends FilterOutputStream {

		private final TrafficMeter.Counter counter;

		MeteredOutputStream(OutputStream out, TrafficMeter.Counter counter) {
			super(out);
			this.counter = counter;
		}

		@Override
		public void write(int b) throws IOException {
			out.write(b);
			counter.sent(1);
		}

		@Override
		public void write(byte[] b, int off, int len) throws IOException {
			out.write(b, off, len);
			if (len > 0) counter.sent(len);
		}

		@Override
		public void flush() throws IOException {
			out.flush();
		}

		@Override
		public void close() throws IOException {
			out.close();
		}
	}
}
