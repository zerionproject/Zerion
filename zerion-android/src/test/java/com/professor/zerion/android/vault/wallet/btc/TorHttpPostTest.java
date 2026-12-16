package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.util.LegacyTlsDefault;
import com.professor.zerion.android.vault.net.TorSockets;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class TorHttpPostTest {

	private static final int PORT = 9050;
	private static final String TAG = "eth-read-a";
	private static final String ONION =
			"oracle4oracle4oracle4oracle4oracle4oracle4oracle4oracle4.onion";
	private static final String CALL =
			"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"eth_chainId\","
					+ "\"params\":[]}";
	private static final String REPLY = "{\"jsonrpc\":\"2.0\",\"id\":1,"
			+ "\"result\":\"0x1\"}";

	private ServerSocket server;
	private volatile byte[] response = new byte[0];
	private volatile long dripDelayMs = 0;
	private volatile boolean holdOpen = false;
	private volatile boolean hangUpAfterConnect = false;
	private final List<String> targets = new CopyOnWriteArrayList<>();
	private final List<String> credentials = new CopyOnWriteArrayList<>();
	private final List<String> heads = new CopyOnWriteArrayList<>();
	private final List<byte[]> bodies = new CopyOnWriteArrayList<>();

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
		Thread t = new Thread(this::serve);
		t.setDaemon(true);
		t.start();
	}

	@After
	public void tearDown() throws IOException {
		TorSockets.install(timeoutMs -> {
			throw new IOException("Tor proxy not available");
		});
		server.close();
	}

	private void serve() {
		while (!server.isClosed()) {
			try (Socket s = server.accept()) {
				handle(s);
			} catch (IOException e) {
				if (server.isClosed()) return;
			}
		}
	}

	private void handle(Socket s) throws IOException {
		s.setSoTimeout(10_000);
		DataInputStream in = new DataInputStream(s.getInputStream());
		OutputStream out = s.getOutputStream();
		in.readFully(new byte[3]);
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
		out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
		if (hangUpAfterConnect) {
			return;
		}
		ByteArrayOutputStream request = new ByteArrayOutputStream();
		while (!request.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
			request.write(in.readUnsignedByte());
		}
		String head = request.toString("ISO-8859-1");
		heads.add(head);
		int length = 0;
		for (String line : head.split("\r\n")) {
			if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
				length = Integer.parseInt(line.substring(15).trim());
			}
		}
		bodies.add(read(in, length));
		byte[] r = response;
		if (dripDelayMs > 0) {
			for (byte b : r) {
				out.write(b);
				out.flush();
				try {
					Thread.sleep(dripDelayMs);
				} catch (InterruptedException e) {
					return;
				}
			}
		} else {
			out.write(r);
			out.flush();
		}
		if (holdOpen) {
			while (in.read() >= 0) {
			}
		}
	}

	private static byte[] read(DataInputStream in, int n) throws IOException {
		byte[] b = new byte[n];
		in.readFully(b);
		return b;
	}

	private static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.ISO_8859_1);
	}

	private static byte[] concat(byte[] a, byte[] b) {
		byte[] out = Arrays.copyOf(a, a.length + b.length);
		System.arraycopy(b, 0, out, a.length, b.length);
		return out;
	}

	private static byte[] filled(int n) {
		byte[] b = new byte[n];
		Arrays.fill(b, (byte) 'a');
		return b;
	}

	private static String ok(String body) {
		return "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length
				+ "\r\n\r\n" + body;
	}

	private String post(String rawResponse) {
		response = rawResponse.getBytes(StandardCharsets.UTF_8);
		return TorHttp.postJson("http://" + ONION + "/rpc", CALL, PORT, TAG);
	}

	@Test
	public void aJsonCallIsPostedOverTheIsolatedCircuitAndItsReplyReturned() {
		assertEquals(REPLY, post(ok(REPLY)));
		assertEquals(Collections.singletonList(ONION + ":80"), targets);
		assertEquals(Collections.singletonList("zw-" + TAG + "/" + TAG),
				credentials);
		byte[] sent = CALL.getBytes(StandardCharsets.UTF_8);
		assertEquals("POST /rpc HTTP/1.0\r\n"
						+ "Host: " + ONION + "\r\n"
						+ "Content-Type: application/json\r\n"
						+ "Accept: application/json\r\n"
						+ "Content-Length: " + sent.length + "\r\n"
						+ "Connection: close\r\n\r\n",
				heads.get(0));
		assertTrue(Arrays.equals(sent, bodies.get(0)));
	}

	@Test
	public void theRequestCarriesNoIdentifyingHeaders() {
		assertEquals(REPLY, post(ok(REPLY)));
		String head = heads.get(0).toLowerCase(Locale.ROOT);
		assertFalse(head.contains("user-agent"));
		assertFalse(head.contains("x-client"));
		assertFalse(head.contains("cookie"));
		assertFalse(head.contains("authorization"));
		assertFalse(head.contains("origin"));
		assertFalse(head.contains("referer"));
		assertEquals(6, heads.get(0).split("\r\n").length);
	}

	@Test
	public void aJsonContentTypeWithParametersIsAccepted() {
		assertEquals(REPLY, post("HTTP/1.1 200 OK\r\n"
				+ "content-type: Application/JSON; charset=utf-8\r\n\r\n"
				+ REPLY));
	}

	@Test
	public void aReplyThatIsNotDeclaredJsonIsRefused() {
		assertNull(post("HTTP/1.1 200 OK\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n"
				+ REPLY));
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: application/jsonx"
				+ "\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Type: application/json\r\n\r\n" + REPLY));
	}

	@Test
	public void aStatusOtherThanExactly200IsRefusedAndRedirectsAreNotFollowed() {
		assertNull(post("HTTP/1.1 301 Moved Permanently\r\n"
				+ "Location: http://" + ONION + "/other\r\n"
				+ "Content-Type: application/json\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 307 Temporary Redirect\r\n"
				+ "Location: https://oracle.example.org/\r\n\r\n"));
		assertNull(post("HTTP/1.1 429 Too Many Requests\r\n"
				+ "Content-Type: application/json\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 500 Internal Server Error\r\n"
				+ "Content-Type: application/json\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 204 No Content\r\n\r\n"));
		assertEquals(5, targets.size());
		for (String head : heads) {
			assertTrue(head.startsWith("POST /rpc "));
		}
	}

	@Test
	public void plainHttpIsPostedOnlyToAnOnion() {
		response = bytes(ok(REPLY));
		assertNull(TorHttp.postJson("http://rpc.example.org/", CALL, PORT, TAG));
		assertNull(TorHttp.postJson("http://203.0.113.7/", CALL, PORT, TAG));
		assertNull(TorHttp.postJson("http://x.onion.example.org/", CALL, PORT,
				TAG));
		assertNull(TorHttp.postJson("ftp://" + ONION + "/", CALL, PORT, TAG));
		assertNull(TorHttp.postJson(ONION + "/", CALL, PORT, TAG));
		assertNull(TorHttp.postJson("https://user@rpc.example.org/", CALL,
				PORT, TAG));
		assertTrue("nothing was sent to Tor", targets.isEmpty());
	}

	@Test
	public void nothingIsPostedWithoutTor() {
		response = bytes(ok(REPLY));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, 0, TAG));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, -1, TAG));
		assertNull(TorHttp.postJson("https://rpc.example.org/", CALL, 0, TAG));
		assertTrue(targets.isEmpty());
	}

	@Test
	public void theCallerChoosesTheBodyCapUpToFourMebibytes() {
		String big = "\"" + new String(filled(TorHttp.POST_MAX_BODY))
				+ "\"";
		response = concat(bytes("HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/json\r\n\r\n"), bytes(big));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG));
		assertEquals(big, TorHttp.postJson("http://" + ONION + "/", CALL,
				PORT, TAG, TorHttp.POST_MAX_BODY_LARGE));
		response = bytes("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: " + (TorHttp.POST_MAX_BODY + 1)
				+ "\r\n\r\n{}");
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG));
		int before = targets.size();
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG,
				TorHttp.POST_MAX_BODY_LARGE + 1));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG,
				0));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG,
				-1));
		assertEquals(before, targets.size());
	}

	@Test
	public void theDefaultBodyCapIsOneMebibyteExactly() {
		response = concat(bytes("HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/json\r\n\r\n"),
				filled(TorHttp.POST_MAX_BODY));
		assertEquals(TorHttp.POST_MAX_BODY, TorHttp.postJson(
				"http://" + ONION + "/", CALL, PORT, TAG).length());
		response = concat(bytes("HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/json\r\n\r\n"),
				filled(TorHttp.POST_MAX_BODY + 1));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG));
	}

	@Test
	public void anEmptyOversizedOrUnencodableRequestIsNotSent() {
		response = bytes(ok(REPLY));
		assertNull(TorHttp.postJson("http://" + ONION + "/", "", PORT, TAG));
		assertNull(TorHttp.postJson("http://" + ONION + "/",
				new String(filled(TorHttp.MAX_REQUEST_BODY + 1)), PORT, TAG));
		assertNull(TorHttp.postJson("http://" + ONION + "/",
				"{\"a\":\"\ud800\"}", PORT, TAG));
		assertTrue(targets.isEmpty());
		String exact = "\"" + new String(filled(TorHttp.MAX_REQUEST_BODY - 2))
				+ "\"";
		assertEquals(REPLY, TorHttp.postJson("http://" + ONION + "/", exact,
				PORT, TAG));
		assertEquals(TorHttp.MAX_REQUEST_BODY, bodies.get(0).length);
	}

	@Test
	public void aNonAsciiBodyIsSentAsUtf8WithItsByteLength() {
		String call = "{\"id\":1,\"memo\":\"é€\"}";
		response = bytes(ok(REPLY));
		assertEquals(REPLY, TorHttp.postJson("http://" + ONION + "/", call,
				PORT, TAG));
		byte[] utf8 = call.getBytes(StandardCharsets.UTF_8);
		assertTrue(Arrays.equals(utf8, bodies.get(0)));
		assertTrue(heads.get(0).contains("Content-Length: " + utf8.length
				+ "\r\n"));
	}

	@Test
	public void aReplyThatIsChunkedEncodedTruncatedOrNotUtf8IsRefused() {
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Transfer-Encoding: chunked\r\n\r\n7\r\n{\"a\":1}\r\n0\r\n\r\n"));
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Encoding: gzip\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: 100\r\n\r\n" + REPLY));
		assertNull(post("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: 4\r\n\r\n" + REPLY));
		response = concat(bytes("HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/json\r\nContent-Length: 4\r\n\r\n"),
				new byte[] {'[', (byte) 0xC3, (byte) 0x28, ']'});
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG));
	}

	@Test
	public void anOversizedHeaderIsRefused() {
		response = concat(bytes("HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/json\r\nX: "),
				filled(TorHttp.MAX_HEADER));
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG));
		assertThrows(IOException.class, () -> TorHttp.readResponse(
				new ByteArrayInputStream(concat(bytes("HTTP/1.1 200 OK\r\n"
						+ "Content-Type: application/json\r\nX: "),
						filled(TorHttp.MAX_HEADER))), 100, true));
	}

	@Test(timeout = 20_000)
	public void aStalledReplyFailsClosedWhenTheReadTimesOut() {
		holdOpen = true;
		response = bytes("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: 40\r\n\r\n{\"a\":");
		long start = System.nanoTime();
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG,
				TorHttp.POST_MAX_BODY, 300, 10_000));
		assertTrue((System.nanoTime() - start) / 1_000_000L < 5_000);
	}

	@Test(timeout = 20_000)
	public void aSlowDripPastTheOverallDeadlineFailsClosed() {
		dripDelayMs = 40;
		response = bytes(ok("[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16]"));
		long start = System.nanoTime();
		assertNull(TorHttp.postJson("http://" + ONION + "/", CALL, PORT, TAG,
				TorHttp.POST_MAX_BODY, 1000, 600));
		long took = (System.nanoTime() - start) / 1_000_000L;
		assertTrue("took " + took + " ms", took < 3_000);
	}

	@Test(timeout = 20_000)
	public void aClearnetPostUsesOnlyTls12OrTls13() throws Exception {
		hangUpAfterConnect = true;
		try (LegacyTlsDefault tls = LegacyTlsDefault.install()) {
			assertNull(TorHttp.postJson("https://rpc.example.org/", CALL, PORT,
					TAG, TorHttp.POST_MAX_BODY, 1000, 5000));
			assertEquals(1, tls.sockets().size());
			assertTrue(LegacyTlsDefault.onlyModernProtocols(
					tls.sockets().get(0)));
		}
		assertEquals(Collections.singletonList("rpc.example.org:443"), targets);
		assertTrue("nothing was written in the clear", heads.isEmpty());
	}

	@Test
	public void theGetPathStillSendsAGetAndIgnoresTheContentType() {
		response = bytes("HTTP/1.1 200 OK\r\n\r\n" + REPLY);
		assertEquals(REPLY, TorHttp.get("http://" + ONION + "/x", PORT, TAG));
		assertTrue(heads.get(0).startsWith("GET /x HTTP/1.0\r\n"));
		assertEquals(0, bodies.get(0).length);
	}
}
