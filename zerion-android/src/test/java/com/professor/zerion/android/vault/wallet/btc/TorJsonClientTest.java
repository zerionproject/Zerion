package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.net.TorSockets;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TorJsonClientTest {

	private static final int PORT = 9050;
	private static final String TAG = "eth-read-a";
	private static final String ONION =
			"oracle4oracle4oracle4oracle4oracle4oracle4oracle4oracle4.onion";
	private static final String URL = "http://" + ONION + "/";
	private static final String OTHER_URL = "http://" + ONION + ":8545/rpc";
	private static final String CALL =
			"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"eth_chainId\","
					+ "\"params\":[]}";
	private static final String REPLY = "{\"jsonrpc\":\"2.0\",\"id\":1,"
			+ "\"result\":\"0x1\"}";
	private static final String SPACED = "{\"jsonrpc\": \"2.0\", \"id\": 1, "
			+ "\"result\": \"0x1\"}";
	private static final String REFUSED = "{\"jsonrpc\":\"2.0\",\"error\":"
			+ "{\"code\":-32602,\"message\":\"invalid\"},\"id\":1}";
	private static final int MAX = 64 * 1024;

	private static final class Request {

		final int connection;
		final int number;
		final String head;
		final byte[] body;

		Request(int connection, int number, String head, byte[] body) {
			this.connection = connection;
			this.number = number;
			this.head = head;
			this.body = body;
		}
	}

	private interface Script {
		boolean serve(Request r, OutputStream out) throws Exception;
	}

	private ServerSocket server;
	private final List<Socket> sockets = new CopyOnWriteArrayList<>();
	private final List<String> credentials = new CopyOnWriteArrayList<>();
	private final List<String> targets = new CopyOnWriteArrayList<>();
	private final List<Request> requests = new CopyOnWriteArrayList<>();
	private final AtomicInteger accepted = new AtomicInteger();
	private final AtomicInteger ended = new AtomicInteger();
	private final AtomicLong clock = new AtomicLong(1_000_000);
	private volatile boolean refuseConnect;
	private volatile long stallSocksMs;
	private volatile Script script = (r, out) -> {
		out.write(ok(REPLY));
		out.flush();
		return true;
	};
	private TorJsonClient client;

	@Before
	public void setUp() throws IOException {
		server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
		InetSocketAddress proxy = new InetSocketAddress(
				InetAddress.getLoopbackAddress(), server.getLocalPort());
		TorSockets.install(timeoutMs -> {
			Socket s = new Socket();
			s.connect(proxy, timeoutMs);
			return s;
		});
		Thread t = new Thread(this::accept);
		t.setDaemon(true);
		t.start();
		client = new TorJsonClient(() -> PORT, clock::get);
	}

	@After
	public void tearDown() throws IOException {
		client.closeAll();
		TorSockets.install(timeoutMs -> {
			throw new IOException("Tor proxy not available");
		});
		server.close();
		for (Socket s : sockets) s.close();
	}

	private void accept() {
		while (!server.isClosed()) {
			try {
				Socket s = server.accept();
				sockets.add(s);
				int index = accepted.getAndIncrement();
				Thread t = new Thread(() -> {
					try {
						handle(s, index);
					} catch (Exception ignored) {
					} finally {
						try {
							s.close();
						} catch (IOException ignored) {
						}
						ended.incrementAndGet();
					}
				});
				t.setDaemon(true);
				t.start();
			} catch (IOException e) {
				if (server.isClosed()) return;
			}
		}
	}

	private void handle(Socket s, int index) throws Exception {
		s.setSoTimeout(20_000);
		DataInputStream in = new DataInputStream(s.getInputStream());
		OutputStream out = s.getOutputStream();
		in.readFully(new byte[3]);
		if (stallSocksMs > 0) {
			Thread.sleep(stallSocksMs);
			return;
		}
		out.write(new byte[] {5, 2});
		in.readUnsignedByte();
		String user = new String(read(in, in.readUnsignedByte()),
				StandardCharsets.US_ASCII);
		String pass = new String(read(in, in.readUnsignedByte()),
				StandardCharsets.US_ASCII);
		credentials.add(user + "/" + pass);
		out.write(new byte[] {1, 0});
		in.readFully(new byte[4]);
		String host = new String(read(in, in.readUnsignedByte()),
				StandardCharsets.US_ASCII);
		targets.add(host + ":" + in.readUnsignedShort());
		if (refuseConnect) {
			out.write(new byte[] {5, 5, 0, 1, 0, 0, 0, 0, 0, 0});
			out.flush();
			return;
		}
		out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
		out.flush();
		for (int number = 0; ; number++) {
			ByteArrayOutputStream head = new ByteArrayOutputStream();
			while (!head.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
				head.write(in.readUnsignedByte());
			}
			String text = head.toString("ISO-8859-1");
			int length = 0;
			for (String line : text.split("\r\n")) {
				if (line.toLowerCase(Locale.ROOT).startsWith(
						"content-length:")) {
					length = Integer.parseInt(line.substring(15).trim());
				}
			}
			Request r = new Request(index, number, text, read(in, length));
			requests.add(r);
			if (!script.serve(r, out)) return;
		}
	}

	private static byte[] read(DataInputStream in, int n) throws IOException {
		byte[] b = new byte[n];
		in.readFully(b);
		return b;
	}

	private static byte[] ascii(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] answer(int status, String type, String body,
			String extra) {
		return ascii("HTTP/1.1 " + status + " X\r\nContent-Type: " + type
				+ "\r\n" + extra + "Content-Length: " + ascii(body).length
				+ "\r\n\r\n" + body);
	}

	private static byte[] ok(String body) {
		return answer(200, "application/json", body, "");
	}

	private static byte[] chunked(String body, int piece) {
		StringBuilder sb = new StringBuilder("HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/json; charset=utf-8\r\n"
				+ "Transfer-Encoding: chunked\r\n\r\n");
		for (int at = 0; at < body.length(); at += piece) {
			String part = body.substring(at, Math.min(body.length(),
					at + piece));
			sb.append(Integer.toHexString(part.length())).append(";x=1\r\n")
					.append(part).append("\r\n");
		}
		sb.append("0\r\nX-Trailer: 1\r\n\r\n");
		return ascii(sb.toString());
	}

	private static TorJsonClient.Limits limits() {
		return new TorJsonClient.Limits(5_000, 5_000, 5_000, 0);
	}

	private TorJsonClient.Reply ask() {
		return client.ask(URL, CALL, TAG, MAX, limits(), true);
	}

	private void replies(byte[] bytes, boolean keep) {
		script = (r, out) -> {
			out.write(bytes);
			out.flush();
			return keep;
		};
	}

	private static void sent(TorJsonClient.Reply r, String body) {
		assertEquals(TorJsonClient.Failure.NONE, r.failure);
		assertEquals(200, r.status);
		assertEquals(body, r.body);
	}

	private static void failed(TorJsonClient.Failure f,
			TorJsonClient.Reply r) {
		assertEquals(f, r.failure);
		assertNull(r.body);
	}

	private void awaitEnded(int n) throws InterruptedException {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (ended.get() < n && System.nanoTime() < end) Thread.sleep(5);
		assertEquals(n, ended.get());
	}

	@Test
	public void severalRequestsUseOneConnection() {
		for (int i = 0; i < 3; i++) sent(ask(), REPLY);
		assertEquals(1, accepted.get());
		assertEquals(3, requests.size());
		assertEquals(2, requests.get(2).number);
		assertEquals(1, client.openConnections());
		assertEquals(1, client.idleConnections());
		assertEquals(Arrays.asList("zw-" + TAG + "/" + TAG), credentials);
		assertEquals(Arrays.asList(ONION + ":80"), targets);
		String head = requests.get(0).head;
		assertTrue(head.startsWith("POST / HTTP/1.1\r\n"));
		assertTrue(head.contains("\r\nHost: " + ONION + "\r\n"));
		assertTrue(head.contains("\r\nConnection: keep-alive\r\n"));
		assertTrue(head.contains("\r\nAccept-Encoding: identity\r\n"));
		assertTrue(head.contains("\r\nContent-Type: application/json\r\n"));
		assertArrayEquals(ascii(CALL), requests.get(0).body);
	}

	@Test
	public void anotherTagOrAddressNeverSharesAConnection() {
		sent(ask(), REPLY);
		sent(client.ask(URL, CALL, "eth-read-b", MAX, limits(), true), REPLY);
		sent(client.ask(OTHER_URL, CALL, TAG, MAX, limits(), true), REPLY);
		assertEquals(3, accepted.get());
		assertEquals(3, client.idleConnections());
		assertEquals("zw-eth-read-b/eth-read-b", credentials.get(1));
		assertEquals(ONION + ":8545", targets.get(2));
		assertTrue(requests.get(2).head.startsWith("POST /rpc HTTP/1.1\r\n"));
		assertTrue(requests.get(2).head.contains("\r\nHost: " + ONION
				+ ":8545\r\n"));
		sent(ask(), REPLY);
		assertEquals(3, accepted.get());
	}

	@Test
	public void chunkedAndCountedBodiesAreReadAndTheConnectionIsKept() {
		replies(chunked(SPACED, 7), true);
		sent(ask(), SPACED);
		replies(ok(REPLY), true);
		sent(ask(), REPLY);
		replies(chunked(REPLY, 1000), true);
		sent(ask(), REPLY);
		assertEquals(1, accepted.get());
	}

	@Test
	public void anAnswerWithSpacesIsHandedOnUnchanged() {
		replies(ok(SPACED), true);
		sent(ask(), SPACED);
	}

	@Test
	public void aDeadReusedConnectionIsAskedOnceMoreOnANewOne()
			throws Exception {
		script = (r, out) -> {
			out.write(ok(REPLY));
			out.flush();
			return r.connection != 0;
		};
		sent(ask(), REPLY);
		awaitEnded(1);
		assertEquals(1, client.idleConnections());
		sent(ask(), REPLY);
		assertEquals(2, accepted.get());
		assertEquals(2, requests.size());
		assertEquals(1, requests.get(1).connection);
		assertEquals(1, client.openConnections());
	}

	@Test
	public void aDeadReusedConnectionIsNotAskedAThirdTime() throws Exception {
		script = (r, out) -> {
			if (r.connection == 0) {
				out.write(ok(REPLY));
				out.flush();
			}
			return false;
		};
		sent(ask(), REPLY);
		awaitEnded(1);
		TorJsonClient.Reply r = ask();
		failed(TorJsonClient.Failure.BAD_ANSWER, r);
		assertTrue(r.written);
		assertEquals(2, accepted.get());
		assertEquals(0, client.openConnections());
	}

	@Test
	public void aNewConnectionThatDiesIsNotAskedAgain() {
		script = (r, out) -> false;
		failed(TorJsonClient.Failure.BAD_ANSWER, ask());
		assertEquals(1, accepted.get());
		assertEquals(1, requests.size());
	}

	@Test
	public void aReusedConnectionThatStaysSilentIsNotAskedAgain() {
		script = (r, out) -> {
			if (r.number == 0) {
				out.write(ok(REPLY));
				out.flush();
				return true;
			}
			Thread.sleep(3_000);
			return false;
		};
		sent(ask(), REPLY);
		failed(TorJsonClient.Failure.TIMEOUT, client.ask(URL, CALL, TAG, MAX,
				new TorJsonClient.Limits(5_000, 200, 5_000, 0), true));
		assertEquals(1, accepted.get());
		assertEquals(2, requests.size());
		assertEquals(0, client.openConnections());
	}

	@Test
	public void aBroadcastUsesItsOwnConnectionEveryTimeAndIsNeverKept() {
		sent(ask(), REPLY);
		for (int i = 0; i < 2; i++) {
			TorJsonClient.Reply r = TorJsonClient.send(URL, CALL, PORT, TAG,
					MAX, limits());
			assertTrue(r.written);
			sent(r, REPLY);
		}
		assertEquals(3, accepted.get());
		assertEquals(1, client.openConnections());
		assertTrue(requests.get(1).head.contains("\r\nConnection: close\r\n"));
		assertEquals(0, requests.get(2).number);
	}

	@Test
	public void aBroadcastWithoutAnAnswerIsWrittenOnceAndNotRepeated() {
		script = (r, out) -> false;
		TorJsonClient.Reply r = TorJsonClient.send(URL, CALL, PORT, TAG, MAX,
				limits());
		assertTrue(r.written);
		failed(TorJsonClient.Failure.BAD_ANSWER, r);
		assertEquals(1, accepted.get());
		assertEquals(1, requests.size());
		script = (q, out) -> {
			Thread.sleep(3_000);
			return false;
		};
		r = TorJsonClient.send(URL, CALL, PORT, TAG, MAX,
				new TorJsonClient.Limits(5_000, 200, 5_000, 0));
		assertTrue(r.written);
		failed(TorJsonClient.Failure.TIMEOUT, r);
		assertEquals(2, requests.size());
	}

	@Test
	public void aBroadcastThatCannotConnectIsNotWritten() {
		refuseConnect = true;
		TorJsonClient.Reply r = TorJsonClient.send(URL, CALL, PORT, TAG, MAX,
				limits());
		assertFalse(r.written);
		failed(TorJsonClient.Failure.CONNECT, r);
		r = TorJsonClient.send(URL, CALL, 0, TAG, MAX, limits());
		assertFalse(r.written);
		failed(TorJsonClient.Failure.LOCAL, r);
		assertTrue(requests.isEmpty());
	}

	@Test
	public void aBroadcastRefusedWithStatus400StillHandsOverTheAnswer() {
		replies(answer(400, "application/json", REFUSED, ""), false);
		TorJsonClient.Reply r = TorJsonClient.send(URL, CALL, PORT, TAG, MAX,
				limits());
		assertTrue(r.written);
		assertEquals(TorJsonClient.Failure.NONE, r.failure);
		assertEquals(400, r.status);
		assertEquals(REFUSED, r.body);
	}

	private static long millisSince(long startNanos) {
		return (System.nanoTime() - startNanos) / 1_000_000L;
	}

	@Test
	public void connectingHasItsOwnLimit() {
		stallSocksMs = 4_000;
		long start = System.nanoTime();
		TorJsonClient.Reply r = client.ask(URL, CALL, TAG, MAX,
				new TorJsonClient.Limits(250, 5_000, 5_000, 0), true);
		long took = millisSince(start);
		failed(TorJsonClient.Failure.TIMEOUT, r);
		assertFalse(r.written);
		assertTrue(took >= 200 && took < 2_500);
		assertEquals(0, client.openConnections());
	}

	@Test
	public void aRefusedConnectionAndAMissingProxyAreToldApart() {
		refuseConnect = true;
		failed(TorJsonClient.Failure.CONNECT, ask());
		assertEquals(0, client.openConnections());
		TorJsonClient noPort = new TorJsonClient(() -> 0);
		failed(TorJsonClient.Failure.LOCAL, noPort.ask(URL, CALL, TAG, MAX,
				limits(), true));
		TorSockets.install(timeoutMs -> {
			throw new IOException("Tor proxy not available");
		});
		failed(TorJsonClient.Failure.LOCAL, ask());
		assertTrue(requests.isEmpty());
	}

	@Test
	public void silenceWhileWaitingForTheAnswerHasItsOwnLimit() {
		script = (r, out) -> {
			out.write(ascii("HTTP/1.1 200 OK\r\nContent-Type: "));
			out.flush();
			Thread.sleep(4_000);
			return false;
		};
		long start = System.nanoTime();
		TorJsonClient.Reply r = client.ask(URL, CALL, TAG, MAX,
				new TorJsonClient.Limits(5_000, 250, 5_000, 0), true);
		long took = millisSince(start);
		failed(TorJsonClient.Failure.TIMEOUT, r);
		assertTrue(r.written);
		assertTrue(took >= 200 && took < 2_500);
		assertEquals(0, client.openConnections());
	}

	@Test
	public void aSlowlyDrippedAnswerEndsAtTheWholeAnswerLimit() {
		byte[] whole = ok(REPLY);
		script = (r, out) -> {
			for (byte b : whole) {
				out.write(b);
				out.flush();
				Thread.sleep(40);
			}
			return true;
		};
		long start = System.nanoTime();
		TorJsonClient.Reply r = client.ask(URL, CALL, TAG, MAX,
				new TorJsonClient.Limits(5_000, 2_000, 400, 0), true);
		long took = millisSince(start);
		failed(TorJsonClient.Failure.TIMEOUT, r);
		assertTrue(took >= 350 && took < 2_500);
	}

	@Test
	public void theOverallBudgetCutsEveryOtherLimitShort() {
		script = (r, out) -> {
			Thread.sleep(4_000);
			return false;
		};
		long start = System.nanoTime();
		TorJsonClient.Reply r = client.ask(URL, CALL, TAG, MAX,
				new TorJsonClient.Limits(5_000, 5_000, 5_000, 300), true);
		long took = millisSince(start);
		failed(TorJsonClient.Failure.TIMEOUT, r);
		assertTrue(took >= 250 && took < 2_500);
		start = System.nanoTime();
		r = TorJsonClient.send(URL, CALL, PORT, TAG, MAX,
				new TorJsonClient.Limits(5_000, 5_000, 5_000, 300));
		took = millisSince(start);
		assertTrue(r.written);
		failed(TorJsonClient.Failure.TIMEOUT, r);
		assertTrue(took >= 250 && took < 2_500);
	}

	@Test
	public void limitedRefusedAndTroubledSourcesAreToldApart() {
		replies(answer(429, "application/json", REFUSED, ""), true);
		failed(TorJsonClient.Failure.LIMITED, ask());
		replies(answer(403, "text/html", "no", ""), true);
		failed(TorJsonClient.Failure.LIMITED, ask());
		replies(answer(500, "application/json", REFUSED, ""), true);
		failed(TorJsonClient.Failure.TROUBLE, ask());
		replies(answer(503, "text/plain", "busy", ""), true);
		failed(TorJsonClient.Failure.TROUBLE, ask());
		replies(answer(200, "text/html", "<html></html>", ""), true);
		failed(TorJsonClient.Failure.BAD_ANSWER, ask());
		replies(answer(404, "text/plain", "none", ""), true);
		failed(TorJsonClient.Failure.BAD_ANSWER, ask());
		assertEquals(6, accepted.get());
		assertEquals(0, client.openConnections());
	}

	@Test
	public void anErrorStatusWithAJsonAnswerIsHandedOnAndNotKept() {
		replies(answer(400, "application/json", REFUSED, ""), true);
		TorJsonClient.Reply r = ask();
		assertEquals(TorJsonClient.Failure.NONE, r.failure);
		assertEquals(400, r.status);
		assertEquals(REFUSED, r.body);
		assertEquals(0, client.openConnections());
		r = ask();
		assertEquals(400, r.status);
		assertEquals(2, accepted.get());
	}

	@Test
	public void theOtherSideClosingIsHonoured() {
		replies(answer(200, "application/json", REPLY,
				"Connection: close\r\n"), true);
		sent(ask(), REPLY);
		assertEquals(0, client.openConnections());
		sent(ask(), REPLY);
		assertEquals(2, accepted.get());
		replies(ascii("HTTP/1.1 200 OK\r\nContent-Type: application/json"
				+ "\r\n\r\n" + REPLY), false);
		sent(ask(), REPLY);
		assertEquals(0, client.openConnections());
		replies(ascii("HTTP/1.0 200 OK\r\nContent-Type: application/json"
				+ "\r\nContent-Length: " + REPLY.length() + "\r\n\r\n"
				+ REPLY), true);
		sent(ask(), REPLY);
		assertEquals(0, client.openConnections());
	}

	@Test
	public void sizeLimitsHoldForEveryKindOfBody() {
		String big = "\"" + new String(new char[2_000]).replace('\0', 'a')
				+ "\"";
		replies(ok(big), true);
		failed(TorJsonClient.Failure.BAD_ANSWER, client.ask(URL, CALL, TAG,
				1_000, limits(), true));
		replies(chunked(big, 300), true);
		failed(TorJsonClient.Failure.BAD_ANSWER, client.ask(URL, CALL, TAG,
				1_000, limits(), true));
		replies(ascii("HTTP/1.1 200 OK\r\nContent-Type: application/json"
				+ "\r\n\r\n" + big), false);
		failed(TorJsonClient.Failure.BAD_ANSWER, client.ask(URL, CALL, TAG,
				1_000, limits(), true));
		replies(answer(200, "application/json", REPLY, "X-Pad: "
				+ new String(new char[TorJsonClient.MAX_HEADER])
				.replace('\0', 'p') + "\r\n"), true);
		failed(TorJsonClient.Failure.BAD_ANSWER, ask());
		assertEquals(0, client.openConnections());
		int before = accepted.get();
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL, CALL, TAG,
				TorJsonClient.MAX_BODY + 1, limits(), true));
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL, CALL, TAG, 0,
				limits(), true));
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL,
				new String(new char[TorJsonClient.MAX_REQUEST_BODY + 1])
						.replace('\0', 'a'), TAG, MAX, limits(), true));
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL, "", TAG, MAX,
				limits(), true));
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL, CALL, "", MAX,
				limits(), true));
		failed(TorJsonClient.Failure.LOCAL, client.ask("http://example.org/",
				CALL, TAG, MAX, limits(), true));
		assertEquals(before, accepted.get());
	}

	@Test
	public void answersThatBreakTheRulesAreRefused() {
		String[] heads = {
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Content-Length: 5\r\nContent-Length: 6\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Content-Length: 5\r\nTransfer-Encoding: chunked"
						+ "\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Content-Encoding: gzip\r\nContent-Length: 5\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Transfer-Encoding: gzip, chunked\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Content-Type: application/json\r\n"
						+ "Content-Length: 5\r\n\r\n",
				"HTTP/2 200\r\nContent-Type: application/json\r\n"
						+ "Content-Length: 5\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Content-Length: x\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent Type: application/json\r\n"
						+ "Content-Length: 5\r\n\r\n",
				"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
						+ "Transfer-Encoding: chunked\r\n\r\nzz\r\n"};
		for (String head : heads) {
			replies(ascii(head + "12345"), false);
			failed(TorJsonClient.Failure.BAD_ANSWER, ask());
		}
		byte[] broken = ok("\"ab\"");
		broken[broken.length - 2] = (byte) 0xff;
		replies(broken, false);
		failed(TorJsonClient.Failure.BAD_ANSWER, ask());
		assertEquals(0, client.openConnections());
	}

	@Test
	public void closingThePoolClosesEveryConnectionAndForgetsThem()
			throws Exception {
		sent(ask(), REPLY);
		sent(client.ask(URL, CALL, "eth-read-b", MAX, limits(), true), REPLY);
		assertEquals(2, client.openConnections());
		client.closeAll();
		assertEquals(0, client.openConnections());
		assertEquals(0, client.idleConnections());
		awaitEnded(2);
		sent(ask(), REPLY);
		assertEquals(3, accepted.get());
		assertEquals(1, client.openConnections());
	}

	@Test
	public void closingThePoolEndsARequestThatIsUnderWay() throws Exception {
		CountDownLatch arrived = new CountDownLatch(1);
		script = (r, out) -> {
			arrived.countDown();
			Thread.sleep(4_000);
			return false;
		};
		AtomicReference<TorJsonClient.Reply> got = new AtomicReference<>();
		Thread t = new Thread(() -> got.set(ask()));
		t.start();
		assertTrue(arrived.await(5, TimeUnit.SECONDS));
		long start = System.nanoTime();
		client.closeAll();
		t.join(3_000);
		assertFalse(t.isAlive());
		assertTrue(millisSince(start) < 2_500);
		failed(TorJsonClient.Failure.LOCAL, got.get());
		assertEquals(0, client.openConnections());
	}

	@Test
	public void anAnswerThatArrivesAfterClosingIsNotKept() throws Exception {
		CountDownLatch arrived = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		script = (r, out) -> {
			arrived.countDown();
			go.await(5, TimeUnit.SECONDS);
			out.write(ok(REPLY));
			out.flush();
			return true;
		};
		AtomicReference<TorJsonClient.Reply> got = new AtomicReference<>();
		Thread t = new Thread(() -> got.set(client.ask(URL, CALL, TAG, MAX,
				limits(), false)));
		t.start();
		assertTrue(arrived.await(5, TimeUnit.SECONDS));
		client.closeAll();
		go.countDown();
		t.join(5_000);
		assertNotEquals(TorJsonClient.Failure.NONE, got.get().failure);
		assertEquals(0, client.openConnections());
	}

	@Test
	public void aOneOffRequestIsNeverKeptButIsClosedWithThePool() {
		sent(client.ask(URL, CALL, TAG, MAX, limits(), false), REPLY);
		assertEquals(0, client.openConnections());
		assertTrue(requests.get(0).head.contains("\r\nConnection: close\r\n"));
		sent(ask(), REPLY);
		sent(client.ask(URL, CALL, TAG, MAX, limits(), false), REPLY);
		assertEquals(3, accepted.get());
		assertEquals(1, client.openConnections());
	}

	@Test
	public void idleConnectionsAreClosedAfterAMinute() throws Exception {
		sent(ask(), REPLY);
		clock.addAndGet(TorJsonClient.IDLE_MS - 1);
		client.sweep();
		assertEquals(1, client.idleConnections());
		sent(ask(), REPLY);
		assertEquals(1, accepted.get());
		clock.addAndGet(TorJsonClient.IDLE_MS);
		client.sweep();
		assertEquals(0, client.idleConnections());
		assertEquals(0, client.openConnections());
		awaitEnded(1);
		sent(ask(), REPLY);
		assertEquals(2, accepted.get());
		clock.addAndGet(TorJsonClient.IDLE_MS);
		sent(ask(), REPLY);
		assertEquals(3, accepted.get());
		assertEquals(1, client.openConnections());
	}

	@Test
	public void droppingOneKeyLeavesTheOthersOpen() throws Exception {
		sent(ask(), REPLY);
		sent(client.ask(URL, CALL, "eth-read-b", MAX, limits(), true), REPLY);
		client.drop(URL, TAG);
		assertEquals(1, client.openConnections());
		awaitEnded(1);
		sent(client.ask(URL, CALL, "eth-read-b", MAX, limits(), true), REPLY);
		assertEquals(2, accepted.get());
		sent(ask(), REPLY);
		assertEquals(3, accepted.get());
	}

	@Test
	public void aWatchdogThatRunsAfterTheAnswerLeavesTheKeptConnectionOpen() {
		sent(ask(), REPLY);
		client.lateWatchdogs();
		assertEquals(1, client.idleConnections());
		sent(ask(), REPLY);
		client.lateWatchdogs();
		sent(ask(), REPLY);
		assertEquals(1, accepted.get());
		assertEquals(3, requests.size());
		assertEquals(0, requests.get(2).connection);
		assertEquals(2, requests.get(2).number);
		assertEquals(1, client.openConnections());
	}

	@Test
	public void aConnectionAttemptThatThrowsDoesNotUseUpAPlace() {
		AtomicBoolean broken = new AtomicBoolean(true);
		TorJsonClient other = new TorJsonClient(() -> {
			if (broken.get()) throw new IllegalStateException("port");
			return PORT;
		}, clock::get);
		try {
			int thrown = 0;
			for (int i = 0; i < TorJsonClient.MAX_PER_KEY + 1; i++) {
				try {
					other.ask(URL, CALL, TAG, MAX, limits(), true);
				} catch (IllegalStateException expected) {
					thrown++;
				}
			}
			assertEquals(TorJsonClient.MAX_PER_KEY + 1, thrown);
			assertEquals(0, other.openConnections());
			broken.set(false);
			long start = System.nanoTime();
			sent(other.ask(URL, CALL, TAG, MAX, limits(), true), REPLY);
			assertTrue(millisSince(start) < 2_500);
			assertEquals(1, other.openConnections());
		} finally {
			other.closeAll();
		}
	}

	@Test
	public void aStoppedRequestEndsAtOnceAndTheOtherKeptConnectionStaysUsable()
			throws Exception {
		CountDownLatch both = new CountDownLatch(2);
		CountDownLatch stalled = new CountDownLatch(1);
		CountDownLatch never = new CountDownLatch(1);
		AtomicInteger phase = new AtomicInteger();
		script = (r, out) -> {
			int p = phase.get();
			if (p == 0) {
				both.countDown();
				if (!both.await(5, TimeUnit.SECONDS)) return false;
			}
			if (p == 1) {
				stalled.countDown();
				never.await(8, TimeUnit.SECONDS);
				return false;
			}
			out.write(ok(REPLY));
			out.flush();
			return true;
		};
		List<TorJsonClient.Reply> first = new CopyOnWriteArrayList<>();
		Thread a = new Thread(() -> first.add(ask()));
		Thread b = new Thread(() -> first.add(ask()));
		a.start();
		b.start();
		a.join(10_000);
		b.join(10_000);
		assertEquals(2, first.size());
		for (TorJsonClient.Reply r : first) sent(r, REPLY);
		assertEquals(2, accepted.get());
		assertEquals(2, client.idleConnections());
		phase.set(1);
		TorJsonClient.Stop stop = new TorJsonClient.Stop();
		AtomicReference<TorJsonClient.Reply> got = new AtomicReference<>();
		Thread t = new Thread(() -> got.set(client.ask(URL, CALL, TAG, MAX,
				limits(), true, stop)));
		t.start();
		assertTrue(stalled.await(5, TimeUnit.SECONDS));
		assertFalse(stop.stopped());
		long start = System.nanoTime();
		stop.stop();
		t.join(3_000);
		assertFalse(t.isAlive());
		assertTrue(millisSince(start) < 1_000);
		failed(TorJsonClient.Failure.LOCAL, got.get());
		assertTrue(stop.stopped());
		assertEquals(1, client.idleConnections());
		assertEquals(1, client.openConnections());
		assertEquals(3, requests.size());
		phase.set(2);
		never.countDown();
		sent(ask(), REPLY);
		assertEquals(2, accepted.get());
		assertEquals(4, requests.size());
		assertNotEquals(requests.get(2).connection,
				requests.get(3).connection);
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL, CALL, TAG, MAX,
				limits(), true, stop));
		failed(TorJsonClient.Failure.LOCAL, client.ask(URL, CALL, TAG, MAX,
				limits(), false, stop));
		assertEquals(4, requests.size());
		assertEquals(2, accepted.get());
		assertEquals(1, client.idleConnections());
	}

	@Test
	public void aStoppedRequestThatIsStillConnectingEndsAtOnce()
			throws Exception {
		stallSocksMs = 4_000;
		for (boolean keep : new boolean[] {true, false}) {
			int before = accepted.get();
			TorJsonClient.Stop stop = new TorJsonClient.Stop();
			AtomicReference<TorJsonClient.Reply> got = new AtomicReference<>();
			Thread t = new Thread(() -> got.set(client.ask(URL, CALL, TAG,
					MAX, limits(), keep, stop)));
			t.start();
			long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
			while (accepted.get() == before && System.nanoTime() < end) {
				Thread.sleep(5);
			}
			assertEquals(before + 1, accepted.get());
			Thread.sleep(100);
			long start = System.nanoTime();
			stop.stop();
			t.join(3_000);
			assertFalse(t.isAlive());
			assertTrue(millisSince(start) < 1_000);
			failed(TorJsonClient.Failure.LOCAL, got.get());
			assertEquals(0, client.openConnections());
		}
		stallSocksMs = 0;
		sent(ask(), REPLY);
		assertEquals(1, client.openConnections());
	}

	@Test
	public void oneKeyNeverHoldsMoreThanFourConnections() throws Exception {
		AtomicInteger busy = new AtomicInteger();
		AtomicInteger most = new AtomicInteger();
		script = (r, out) -> {
			int now = busy.incrementAndGet();
			most.accumulateAndGet(now, Math::max);
			Thread.sleep(150);
			busy.decrementAndGet();
			out.write(ok(REPLY));
			out.flush();
			return true;
		};
		List<Thread> threads = new ArrayList<>();
		List<TorJsonClient.Reply> got = new CopyOnWriteArrayList<>();
		for (int i = 0; i < 10; i++) {
			Thread t = new Thread(() -> got.add(ask()));
			threads.add(t);
			t.start();
		}
		for (Thread t : threads) t.join(10_000);
		assertEquals(10, got.size());
		for (TorJsonClient.Reply r : got) sent(r, REPLY);
		assertTrue(accepted.get() <= TorJsonClient.MAX_PER_KEY);
		assertTrue(most.get() <= TorJsonClient.MAX_PER_KEY);
		assertTrue(client.openConnections() <= TorJsonClient.MAX_PER_KEY);
	}
}
