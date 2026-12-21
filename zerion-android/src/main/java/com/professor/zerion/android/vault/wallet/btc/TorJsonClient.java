package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.util.TlsProtocols;
import com.professor.zerion.android.vault.net.TorSockets;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

@NotNullByDefault
public final class TorJsonClient {

	public enum Failure {
		NONE,
		LOCAL,
		CONNECT,
		TIMEOUT,
		LIMITED,
		TROUBLE,
		BAD_ANSWER
	}

	public static final class Limits {

		public final int connectMs;
		public final int silenceMs;
		public final int answerMs;
		public final long budgetMs;

		public Limits(int connectMs, int silenceMs, int answerMs,
				long budgetMs) {
			if (connectMs <= 0 || silenceMs <= 0 || answerMs <= 0
					|| budgetMs < 0) {
				throw new IllegalArgumentException("limits");
			}
			this.connectMs = connectMs;
			this.silenceMs = silenceMs;
			this.answerMs = answerMs;
			this.budgetMs = budgetMs;
		}
	}

	public static final class Reply {

		public final boolean written;
		public final int status;
		@Nullable
		public final String body;
		public final Failure failure;

		Reply(boolean written, int status, @Nullable String body,
				Failure failure) {
			this.written = written;
			this.status = status;
			this.body = body;
			this.failure = failure;
		}

		static Reply failed(boolean written, Failure failure) {
			return new Reply(written, 0, null, failure);
		}
	}

	public static final class Stop {

		private final Set<Runnable> open = new HashSet<>();
		private boolean stopped;

		public void stop() {
			List<Runnable> closing;
			synchronized (this) {
				if (stopped) return;
				stopped = true;
				closing = new ArrayList<>(open);
				open.clear();
			}
			for (Runnable r : closing) {
				try {
					r.run();
				} catch (RuntimeException ignored) {
				}
			}
		}

		public synchronized boolean stopped() {
			return stopped;
		}

		public synchronized boolean add(Runnable onStop) {
			if (stopped) return false;
			open.add(onStop);
			return true;
		}

		public synchronized boolean remove(Runnable onStop) {
			open.remove(onStop);
			return !stopped;
		}
	}

	public static final int MAX_PER_KEY = 4;
	static final int MAX_IDLE = 16;
	public static final long IDLE_MS = 60_000;
	static final int MAX_HEADER = 16 * 1024;
	static final int MAX_LINE = 1024;
	static final int MAX_REQUEST_BODY = 1024 * 1024;
	static final int MAX_BODY = 4 * 1024 * 1024;
	private static final String JSON = "application/json";

	private static final Pattern STATUS = Pattern.compile(
			"HTTP/1\\.([01]) ([1-5][0-9]{2})(?: [^\\r\\n]*)?");
	private static final Pattern DIGITS = Pattern.compile("[0-9]{1,10}");
	private static final Pattern CHUNK = Pattern.compile("[0-9A-Fa-f]{1,7}");
	private static final Pattern TOKEN =
			Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
	private static final ScheduledExecutorService TIMER = timer();

	private static final class Fail extends Exception {

		final Failure failure;

		Fail(Failure failure) {
			super(failure.name());
			this.failure = failure;
		}
	}

	private static final class Stale extends IOException {

		Stale() {
			super("stale");
		}
	}

	private static final class Timed extends InputStream {

		private final Socket socket;
		private final InputStream in;
		private int silenceMs = 1;
		private long endNanos;
		private boolean gotByte;

		Timed(Socket socket) throws IOException {
			this.socket = socket;
			this.in = socket.getInputStream();
		}

		void arm(int silenceMs, long endNanos) {
			this.silenceMs = silenceMs;
			this.endNanos = endNanos;
			this.gotByte = false;
		}

		boolean gotByte() {
			return gotByte;
		}

		private void before() throws IOException {
			long left = (endNanos - System.nanoTime()) / 1_000_000L;
			if (left <= 0) throw new SocketTimeoutException("answer limit");
			socket.setSoTimeout((int) Math.max(1, Math.min(silenceMs, left)));
		}

		@Override
		public int read() throws IOException {
			before();
			int b = in.read();
			if (b >= 0) gotByte = true;
			return b;
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			before();
			int r = in.read(b, off, len);
			if (r > 0) gotByte = true;
			return r;
		}

		@Override
		public int available() throws IOException {
			return in.available();
		}
	}

	private static final class Watch {

		private boolean done;
		private boolean fired;

		synchronized boolean fire() {
			if (done) return false;
			fired = true;
			return true;
		}

		synchronized boolean finish() {
			done = true;
			return fired;
		}

		synchronized boolean fired() {
			return fired;
		}
	}

	private static final class Conn {

		final String key;
		final Socket raw;
		final long epoch;
		final boolean pooled;
		@Nullable
		Runnable late;
		@Nullable
		Timed timed;
		@Nullable
		InputStream in;
		@Nullable
		OutputStream out;
		long idleSince;
		boolean reused;
		boolean reusable;

		Conn(String key, Socket raw, long epoch, boolean pooled) {
			this.key = key;
			this.raw = raw;
			this.epoch = epoch;
			this.pooled = pooled;
		}
	}

	private static final class Head {

		int status;
		boolean http10;
		long length = -1;
		boolean chunked;
		boolean json;
		boolean close;
		boolean keepAlive;
	}

	private final IntSupplier socksPort;
	private final LongSupplier clockMs;
	private final Object lock = new Object();
	private final Map<String, ArrayDeque<Conn>> idle = new HashMap<>();
	private final Map<String, Integer> counts = new HashMap<>();
	private final Set<Conn> live = new HashSet<>();
	private long epoch;
	private int idleTotal;
	private boolean sweepPlanned;

	public TorJsonClient(IntSupplier socksPort) {
		this(socksPort, () -> System.nanoTime() / 1_000_000L);
	}

	TorJsonClient(IntSupplier socksPort, LongSupplier clockMs) {
		this.socksPort = socksPort;
		this.clockMs = clockMs;
	}

	private static ScheduledExecutorService timer() {
		ScheduledThreadPoolExecutor e = new ScheduledThreadPoolExecutor(1,
				r -> {
					Thread t = new Thread(r, "TorJsonTimer");
					t.setDaemon(true);
					return t;
				});
		e.setRemoveOnCancelPolicy(true);
		return e;
	}

	public Reply ask(String url, String body, String isolationTag,
			int maxResponseBody, Limits limits, boolean keep) {
		return ask(url, body, isolationTag, maxResponseBody, limits, keep,
				null);
	}

	public Reply ask(String url, String body, String isolationTag,
			int maxResponseBody, Limits limits, boolean keep,
			@Nullable Stop stop) {
		byte[] payload = payload(body, maxResponseBody);
		TorHttp.Target target = payload == null ? null : TorHttp.parseUrl(url);
		if (payload == null || target == null || isolationTag.isEmpty()
				|| stopped(stop)) {
			return Reply.failed(false, Failure.LOCAL);
		}
		long hardEnd = hardEnd(limits);
		if (!keep) {
			return once(target, payload, isolationTag, maxResponseBody,
					limits, hardEnd, stop);
		}
		String key = key(url, isolationTag);
		for (int attempt = 0; ; attempt++) {
			Conn c;
			try {
				c = lease(key, target, isolationTag, limits, hardEnd,
						attempt == 0, stop);
			} catch (Fail f) {
				return Reply.failed(false, stopped(stop) ? Failure.LOCAL
						: f.failure);
			}
			boolean wasReused = c.reused;
			Runnable closer = () -> closeQuietly(c.raw);
			boolean kept = false;
			try {
				if (stop != null && !stop.add(closer)) {
					return Reply.failed(false, Failure.LOCAL);
				}
				Reply r = exchange(c, target, payload, maxResponseBody,
						limits, hardEnd, true, null);
				if ((stop == null || stop.remove(closer)) && reusable(c)) {
					release(c);
					kept = true;
				}
				return r;
			} catch (Stale s) {
				if (stopped(stop)) return Reply.failed(true, Failure.LOCAL);
				if (wasReused && attempt == 0 && current(c)) continue;
				return Reply.failed(true, current(c) ? Failure.BAD_ANSWER
						: Failure.LOCAL);
			} catch (Fail f) {
				return Reply.failed(true, current(c) && !stopped(stop)
						? f.failure : Failure.LOCAL);
			} finally {
				if (stop != null) stop.remove(closer);
				if (!kept) discard(c);
			}
		}
	}

	private static boolean stopped(@Nullable Stop stop) {
		return stop != null && stop.stopped();
	}

	public static Reply send(String url, String body, int socksPort,
			String isolationTag, int maxResponseBody, Limits limits) {
		byte[] payload = payload(body, maxResponseBody);
		TorHttp.Target target = payload == null ? null : TorHttp.parseUrl(url);
		if (payload == null || target == null || isolationTag.isEmpty()) {
			return Reply.failed(false, Failure.LOCAL);
		}
		AtomicBoolean written = new AtomicBoolean();
		Conn c;
		long hardEnd = hardEnd(limits);
		try {
			c = connect(key(url, isolationTag), target, isolationTag,
					socksPort, limits, hardEnd, 0, false, null, null);
		} catch (Fail f) {
			return Reply.failed(false, f.failure);
		}
		try {
			Reply r = exchange(c, target, payload, maxResponseBody, limits,
					hardEnd, false, written);
			return new Reply(written.get(), r.status, r.body, r.failure);
		} catch (Stale s) {
			return Reply.failed(written.get(), Failure.BAD_ANSWER);
		} catch (Fail f) {
			return Reply.failed(written.get(), f.failure);
		} finally {
			closeQuietly(c.raw);
		}
	}

	public void drop(String url, String isolationTag) {
		List<Conn> closing = new ArrayList<>();
		synchronized (lock) {
			ArrayDeque<Conn> d = idle.remove(key(url, isolationTag));
			if (d == null) return;
			for (Conn c : d) {
				idleTotal--;
				forgetLocked(c);
				closing.add(c);
			}
			lock.notifyAll();
		}
		for (Conn c : closing) closeQuietly(c.raw);
	}

	public void closeAll() {
		List<Conn> closing;
		synchronized (lock) {
			epoch++;
			closing = new ArrayList<>(live);
			live.clear();
			idle.clear();
			counts.clear();
			idleTotal = 0;
			lock.notifyAll();
		}
		for (Conn c : closing) closeQuietly(c.raw);
	}

	public int openConnections() {
		synchronized (lock) {
			return live.size();
		}
	}

	int idleConnections() {
		synchronized (lock) {
			return idleTotal;
		}
	}

	void sweep() {
		List<Conn> closing = new ArrayList<>();
		synchronized (lock) {
			sweepPlanned = false;
			sweepLocked(closing);
			planSweepLocked();
		}
		for (Conn c : closing) closeQuietly(c.raw);
	}

	void lateWatchdogs() {
		List<Runnable> late = new ArrayList<>();
		synchronized (lock) {
			for (ArrayDeque<Conn> d : idle.values()) {
				for (Conn c : d) {
					Runnable r = c.late;
					if (r != null) late.add(r);
				}
			}
		}
		for (Runnable r : late) r.run();
	}

	private Reply once(TorHttp.Target target, byte[] payload, String tag,
			int maxResponseBody, Limits limits, long hardEnd,
			@Nullable Stop stop) {
		Conn c;
		long at;
		synchronized (lock) {
			at = epoch;
		}
		try {
			c = connect("", target, tag, socksPort.getAsInt(), limits, hardEnd,
					at, false, this, stop);
		} catch (Fail f) {
			return Reply.failed(false, stopped(stop) ? Failure.LOCAL
					: f.failure);
		}
		Runnable closer = () -> closeQuietly(c.raw);
		try {
			if (stop != null && !stop.add(closer)) {
				return Reply.failed(false, Failure.LOCAL);
			}
			return exchange(c, target, payload, maxResponseBody, limits,
					hardEnd, false, null);
		} catch (Stale s) {
			return Reply.failed(true, current(c) && !stopped(stop)
					? Failure.BAD_ANSWER : Failure.LOCAL);
		} catch (Fail f) {
			return Reply.failed(true, current(c) && !stopped(stop)
					? f.failure : Failure.LOCAL);
		} finally {
			if (stop != null) stop.remove(closer);
			discard(c);
		}
	}

	private Conn lease(String key, TorHttp.Target target, String tag,
			Limits limits, long hardEnd, boolean allowIdle,
			@Nullable Stop stop) throws Fail {
		long waitEnd = Math.min(hardEnd, System.nanoTime()
				+ limits.connectMs * 1_000_000L);
		long at;
		List<Conn> closing = new ArrayList<>();
		Conn found = null;
		Runnable wake = () -> {
			synchronized (lock) {
				lock.notifyAll();
			}
		};
		if (stop != null && !stop.add(wake)) throw new Fail(Failure.LOCAL);
		try {
			synchronized (lock) {
				while (true) {
					sweepLocked(closing);
					ArrayDeque<Conn> d = allowIdle ? idle.get(key) : null;
					if (d != null && !d.isEmpty()) {
						Conn next = d.pollFirst();
						idleTotal--;
						if (d.isEmpty()) idle.remove(key);
						if (next.raw.isClosed()) {
							forgetLocked(next);
							closing.add(next);
							continue;
						}
						found = next;
						found.reused = true;
						break;
					}
					Integer n = counts.get(key);
					int open = n == null ? 0 : n;
					if (open < MAX_PER_KEY) {
						counts.put(key, open + 1);
						break;
					}
					long left = (waitEnd - System.nanoTime()) / 1_000_000L;
					if (left <= 0 || stopped(stop)) {
						throw new Fail(Failure.LOCAL);
					}
					try {
						lock.wait(left);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new Fail(Failure.LOCAL);
					}
				}
				at = epoch;
			}
		} finally {
			if (stop != null) stop.remove(wake);
			for (Conn c : closing) closeQuietly(c.raw);
		}
		if (found != null) return found;
		boolean made = false;
		try {
			Conn c = connect(key, target, tag, socksPort.getAsInt(), limits,
					hardEnd, at, true, this, stop);
			made = true;
			return c;
		} finally {
			if (!made) {
				synchronized (lock) {
					if (at == epoch) lowerLocked(key);
					lock.notifyAll();
				}
			}
		}
	}

	private static Conn connect(String key, TorHttp.Target target, String tag,
			int port, Limits limits, long hardEnd, long epoch, boolean pooled,
			@Nullable TorJsonClient owner, @Nullable Stop stop) throws Fail {
		long end = Math.min(hardEnd, System.nanoTime()
				+ limits.connectMs * 1_000_000L);
		int left = (int) Math.min(Integer.MAX_VALUE,
				(end - System.nanoTime()) / 1_000_000L);
		if (left <= 0) throw new Fail(Failure.TIMEOUT);
		if (port <= 0) throw new Fail(Failure.LOCAL);
		Socket raw;
		try {
			raw = TorSockets.open(port, left);
		} catch (IOException e) {
			throw new Fail(Failure.LOCAL);
		}
		Conn c = new Conn(key, raw, epoch, pooled);
		Runnable closer = () -> closeQuietly(raw);
		if (stop != null && !stop.add(closer)) {
			closeQuietly(raw);
			throw new Fail(Failure.LOCAL);
		}
		if (owner != null && !owner.adopt(c)) {
			if (stop != null) stop.remove(closer);
			closeQuietly(raw);
			throw new Fail(Failure.LOCAL);
		}
		Watch watch = new Watch();
		ScheduledFuture<?> watchdog = TIMER.schedule(() -> {
			if (watch.fire()) closeQuietly(raw);
		}, left, TimeUnit.MILLISECONDS);
		boolean ready = false;
		try {
			raw.setSoTimeout(left);
			TorSocks.connect(raw, target.host, target.port, "zw-" + tag, tag);
			Socket stream = raw;
			if (target.https) {
				SSLSocket ssl = (SSLSocket) ((SSLSocketFactory)
						SSLSocketFactory.getDefault())
						.createSocket(raw, target.host, target.port, true);
				TlsProtocols.restrict(ssl);
				ssl.startHandshake();
				if (!HttpsURLConnection.getDefaultHostnameVerifier()
						.verify(target.host, ssl.getSession())) {
					throw new IOException("host name");
				}
				stream = ssl;
			}
			Timed timed = new Timed(stream);
			c.timed = timed;
			c.in = new BufferedInputStream(timed);
			c.out = stream.getOutputStream();
			if (watch.finish()) throw new SocketTimeoutException("connect");
			ready = true;
			return c;
		} catch (IOException | RuntimeException e) {
			boolean timeout = e instanceof SocketTimeoutException
					|| watch.fired();
			throw new Fail(timeout ? Failure.TIMEOUT : Failure.CONNECT);
		} finally {
			watchdog.cancel(false);
			watch.finish();
			if (stop != null) stop.remove(closer);
			if (!ready) {
				if (owner != null) {
					owner.abandon(c);
				} else {
					closeQuietly(raw);
				}
			}
		}
	}

	private static Reply exchange(Conn c, TorHttp.Target target,
			byte[] payload, int maxBody, Limits limits, long hardEnd,
			boolean keep, @Nullable AtomicBoolean written)
			throws Fail, Stale {
		Timed timed = c.timed;
		InputStream in = c.in;
		OutputStream out = c.out;
		if (timed == null || in == null || out == null) {
			throw new Fail(Failure.CONNECT);
		}
		long end = Math.min(hardEnd, System.nanoTime()
				+ limits.answerMs * 1_000_000L);
		long left = (end - System.nanoTime()) / 1_000_000L;
		if (left <= 0) throw new Fail(Failure.TIMEOUT);
		timed.arm(limits.silenceMs, end);
		boolean defaultPort = target.port == (target.https ? 443 : 80);
		String request = "POST " + target.path + " HTTP/1.1\r\n"
				+ "Host: " + target.host
				+ (defaultPort ? "" : ":" + target.port) + "\r\n"
				+ "Content-Type: " + JSON + "\r\n"
				+ "Accept: " + JSON + "\r\n"
				+ "Accept-Encoding: identity\r\n"
				+ "Content-Length: " + payload.length + "\r\n"
				+ "Connection: " + (keep ? "keep-alive" : "close")
				+ "\r\n\r\n";
		byte[] head = request.getBytes(StandardCharsets.US_ASCII);
		byte[] whole = new byte[head.length + payload.length];
		System.arraycopy(head, 0, whole, 0, head.length);
		System.arraycopy(payload, 0, whole, head.length, payload.length);
		Watch watch = new Watch();
		Runnable late = () -> {
			if (watch.fire()) closeQuietly(c.raw);
		};
		c.late = late;
		ScheduledFuture<?> watchdog = TIMER.schedule(late, left,
				TimeUnit.MILLISECONDS);
		c.reusable = false;
		try {
			if (written != null) written.set(true);
			out.write(whole);
			out.flush();
			Head h = readHead(in);
			if (h.status == 429 || h.status == 403) {
				throw new Fail(Failure.LIMITED);
			}
			if (h.status >= 500) throw new Fail(Failure.TROUBLE);
			if (!h.json) throw new Fail(Failure.BAD_ANSWER);
			byte[] body = readBody(in, h, maxBody);
			String text = StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(body)).toString();
			c.reusable = keep && h.status == 200 && !h.close
					&& (!h.http10 || h.keepAlive)
					&& (h.chunked || h.length >= 0) && in.available() == 0;
			return new Reply(true, h.status, text, Failure.NONE);
		} catch (SocketTimeoutException e) {
			throw new Fail(Failure.TIMEOUT);
		} catch (CharacterCodingException e) {
			throw new Fail(Failure.BAD_ANSWER);
		} catch (IOException e) {
			if (watch.fired()) throw new Fail(Failure.TIMEOUT);
			if (!timed.gotByte()) throw new Stale();
			throw new Fail(Failure.BAD_ANSWER);
		} finally {
			watchdog.cancel(false);
			if (watch.finish()) c.reusable = false;
		}
	}

	private static Head readHead(InputStream in) throws IOException {
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		int matched = 0;
		while (matched < 4) {
			int b = in.read();
			if (b < 0) throw new IOException("incomplete header");
			if (buf.size() >= MAX_HEADER) {
				throw new IOException("header too large");
			}
			buf.write(b);
			if (b == ((matched % 2 == 0) ? '\r' : '\n')) {
				matched++;
			} else {
				matched = b == '\r' ? 1 : 0;
			}
		}
		byte[] raw = buf.toByteArray();
		String[] lines = new String(raw, 0, raw.length - 4,
				StandardCharsets.ISO_8859_1).split("\r\n", -1);
		Matcher status = STATUS.matcher(lines[0]);
		if (!status.matches()) throw new IOException("unexpected status");
		Head h = new Head();
		h.http10 = "0".equals(status.group(1));
		h.status = Integer.parseInt(status.group(2));
		String contentType = null;
		for (int i = 1; i < lines.length; i++) {
			String line = lines[i];
			int colon = line.indexOf(':');
			if (colon <= 0 || !TOKEN.matcher(line.substring(0, colon))
					.matches()) {
				throw new IOException("malformed header");
			}
			String name = line.substring(0, colon).toLowerCase(Locale.US);
			String value = line.substring(colon + 1).trim();
			if (name.equals("transfer-encoding")) {
				if (h.chunked || !value.equalsIgnoreCase("chunked")) {
					throw new IOException("unsupported transfer encoding");
				}
				h.chunked = true;
			}
			if (name.equals("content-encoding")
					&& !value.equalsIgnoreCase("identity")) {
				throw new IOException("unsupported content encoding");
			}
			if (name.equals("content-length")) {
				if (!DIGITS.matcher(value).matches()) {
					throw new IOException("malformed content length");
				}
				long length = Long.parseLong(value);
				if (h.length >= 0 && h.length != length) {
					throw new IOException("conflicting content length");
				}
				h.length = length;
			}
			if (name.equals("content-type")) {
				if (contentType != null) {
					throw new IOException("repeated content type");
				}
				contentType = value;
			}
			if (name.equals("connection")) {
				for (String option : value.split(",", -1)) {
					String o = option.trim();
					if (o.equalsIgnoreCase("close")) h.close = true;
					if (o.equalsIgnoreCase("keep-alive")) h.keepAlive = true;
				}
			}
		}
		if (h.chunked && h.length >= 0) {
			throw new IOException("two body lengths");
		}
		h.json = contentType != null && contentType.split(";", -1)[0].trim()
				.equalsIgnoreCase(JSON);
		return h;
	}

	private static byte[] readBody(InputStream in, Head h, int maxBody)
			throws IOException {
		if (h.chunked) return readChunked(in, maxBody);
		if (h.length > maxBody) throw new IOException("body too large");
		if (h.length >= 0) return readExactly(in, (int) h.length);
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		byte[] tmp = new byte[8192];
		int r;
		while ((r = in.read(tmp)) >= 0) {
			if (buf.size() + r > maxBody) {
				throw new IOException("body too large");
			}
			buf.write(tmp, 0, r);
		}
		return buf.toByteArray();
	}

	private static byte[] readChunked(InputStream in, int maxBody)
			throws IOException {
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		while (true) {
			String line = readLine(in);
			int semi = line.indexOf(';');
			String size = (semi < 0 ? line : line.substring(0, semi)).trim();
			if (!CHUNK.matcher(size).matches()) {
				throw new IOException("malformed chunk");
			}
			int n = Integer.parseInt(size, 16);
			if (n == 0) break;
			if (buf.size() + n > maxBody) {
				throw new IOException("body too large");
			}
			byte[] part = readExactly(in, n);
			buf.write(part, 0, part.length);
			if (in.read() != '\r' || in.read() != '\n') {
				throw new IOException("malformed chunk end");
			}
		}
		int trailers = 0;
		while (true) {
			String line = readLine(in);
			if (line.isEmpty()) break;
			trailers += line.length() + 2;
			if (trailers > MAX_HEADER) {
				throw new IOException("trailers too large");
			}
		}
		return buf.toByteArray();
	}

	private static String readLine(InputStream in) throws IOException {
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		while (true) {
			int b = in.read();
			if (b < 0) throw new IOException("truncated line");
			if (b == '\n') break;
			if (buf.size() >= MAX_LINE) throw new IOException("line too long");
			buf.write(b);
		}
		byte[] raw = buf.toByteArray();
		if (raw.length == 0 || raw[raw.length - 1] != '\r') {
			throw new IOException("malformed line");
		}
		return new String(raw, 0, raw.length - 1, StandardCharsets.ISO_8859_1);
	}

	private static byte[] readExactly(InputStream in, int length)
			throws IOException {
		byte[] body = new byte[length];
		int off = 0;
		while (off < length) {
			int r = in.read(body, off, length - off);
			if (r < 0) throw new IOException("truncated body");
			off += r;
		}
		return body;
	}

	private boolean adopt(Conn c) {
		synchronized (lock) {
			if (c.epoch != epoch) return false;
			live.add(c);
			return true;
		}
	}

	private void abandon(Conn c) {
		synchronized (lock) {
			live.remove(c);
		}
		closeQuietly(c.raw);
	}

	private boolean current(Conn c) {
		synchronized (lock) {
			return c.epoch == epoch;
		}
	}

	private boolean reusable(Conn c) {
		return c.reusable && !c.raw.isClosed();
	}

	private void release(Conn c) {
		List<Conn> closing = new ArrayList<>();
		boolean kept = false;
		synchronized (lock) {
			if (c.epoch == epoch && live.contains(c)) {
				c.idleSince = clockMs.getAsLong();
				ArrayDeque<Conn> d = idle.get(c.key);
				if (d == null) {
					d = new ArrayDeque<>();
					idle.put(c.key, d);
				}
				d.addFirst(c);
				idleTotal++;
				kept = true;
				while (idleTotal > MAX_IDLE) {
					Conn oldest = oldestIdleLocked();
					if (oldest == null) break;
					removeIdleLocked(oldest);
					closing.add(oldest);
				}
				planSweepLocked();
				lock.notifyAll();
			}
		}
		for (Conn x : closing) closeQuietly(x.raw);
		if (!kept) discard(c);
	}

	private void discard(Conn c) {
		synchronized (lock) {
			if (c.epoch == epoch && live.remove(c) && c.pooled) {
				lowerLocked(c.key);
			}
			lock.notifyAll();
		}
		closeQuietly(c.raw);
	}

	private void forgetLocked(Conn c) {
		if (live.remove(c) && c.pooled) lowerLocked(c.key);
	}

	private void lowerLocked(String key) {
		Integer n = counts.get(key);
		if (n == null) return;
		if (n <= 1) {
			counts.remove(key);
		} else {
			counts.put(key, n - 1);
		}
	}

	@Nullable
	private Conn oldestIdleLocked() {
		Conn oldest = null;
		for (ArrayDeque<Conn> d : idle.values()) {
			Conn last = d.peekLast();
			if (last != null && (oldest == null
					|| last.idleSince < oldest.idleSince)) {
				oldest = last;
			}
		}
		return oldest;
	}

	private void removeIdleLocked(Conn c) {
		ArrayDeque<Conn> d = idle.get(c.key);
		if (d != null && d.remove(c)) {
			idleTotal--;
			if (d.isEmpty()) idle.remove(c.key);
		}
		forgetLocked(c);
	}

	private void sweepLocked(List<Conn> closing) {
		long now = clockMs.getAsLong();
		Iterator<Map.Entry<String, ArrayDeque<Conn>>> keys =
				idle.entrySet().iterator();
		while (keys.hasNext()) {
			ArrayDeque<Conn> d = keys.next().getValue();
			Iterator<Conn> it = d.iterator();
			while (it.hasNext()) {
				Conn c = it.next();
				if (now - c.idleSince >= IDLE_MS || now < c.idleSince) {
					it.remove();
					idleTotal--;
					forgetLocked(c);
					closing.add(c);
				}
			}
			if (d.isEmpty()) keys.remove();
		}
		if (!closing.isEmpty()) lock.notifyAll();
	}

	private void planSweepLocked() {
		if (sweepPlanned || idleTotal == 0) return;
		sweepPlanned = true;
		TIMER.schedule(this::sweep, IDLE_MS + 1_000, TimeUnit.MILLISECONDS);
	}

	private static long hardEnd(Limits limits) {
		return limits.budgetMs <= 0 ? Long.MAX_VALUE
				: System.nanoTime() + limits.budgetMs * 1_000_000L;
	}

	private static String key(String url, String tag) {
		return url.trim() + "\n" + tag;
	}

	@Nullable
	private static byte[] payload(String body, int maxResponseBody) {
		if (maxResponseBody <= 0 || maxResponseBody > MAX_BODY) return null;
		try {
			ByteBuffer b = StandardCharsets.UTF_8.newEncoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.encode(CharBuffer.wrap(body));
			byte[] out = new byte[b.remaining()];
			b.get(out);
			return out.length == 0 || out.length > MAX_REQUEST_BODY ? null
					: out;
		} catch (CharacterCodingException e) {
			return null;
		}
	}

	private static void closeQuietly(Socket socket) {
		try {
			socket.close();
		} catch (IOException ignored) {
		}
	}
}
