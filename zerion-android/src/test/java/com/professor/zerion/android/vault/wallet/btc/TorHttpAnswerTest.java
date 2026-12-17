package com.professor.zerion.android.vault.wallet.btc;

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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

public class TorHttpAnswerTest {

	private static final int PORT = 9050;
	private static final String TAG = "swapA";
	private static final String ONION =
			"oracle4oracle4oracle4oracle4oracle4oracle4oracle4oracle4.onion";
	private static final String REFUSAL =
			"{\"code\":3,\"message\":\"invalid request\",\"details\":[]}";

	private ServerSocket server;
	private volatile byte[] response = new byte[0];
	private final List<String> credentials = new CopyOnWriteArrayList<>();
	private final List<String> requestLines = new CopyOnWriteArrayList<>();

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
		read(in, in.readUnsignedByte());
		in.readUnsignedShort();
		out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
		ByteArrayOutputStream request = new ByteArrayOutputStream();
		while (!request.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
			request.write(in.readUnsignedByte());
		}
		requestLines.add(request.toString("ISO-8859-1").split("\r\n")[0]);
		out.write(response);
		out.flush();
	}

	private static byte[] read(DataInputStream in, int n) throws IOException {
		byte[] b = new byte[n];
		in.readFully(b);
		return b;
	}

	private static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.ISO_8859_1);
	}

	private TorHttp.Answer answer(String rawResponse) {
		response = bytes(rawResponse);
		return TorHttp.getAnswer("http://" + ONION + "/quote?x=1", PORT, TAG);
	}

	private static String json(String status, String body) {
		return "HTTP/1.1 " + status + "\r\nContent-Type: application/json\r\n"
				+ "Content-Length: " + body.length() + "\r\n\r\n" + body;
	}

	@Test
	public void anAnswerCarriesItsStatusAndBodyOverTheIsolatedCircuit() {
		TorHttp.Answer ok = answer(json("200 OK", "{\"a\":1}"));
		assertNotNull(ok);
		assertEquals(200, ok.status);
		assertEquals("{\"a\":1}", ok.body);
		assertEquals(Collections.singletonList("zw-" + TAG + "/" + TAG),
				credentials);
		assertEquals(Collections.singletonList("GET /quote?x=1 HTTP/1.0"),
				requestLines);
		TorHttp.Answer refused = answer(json("400 Bad Request", REFUSAL));
		assertNotNull(refused);
		assertEquals(400, refused.status);
		assertEquals(REFUSAL, refused.body);
		TorHttp.Answer failed = answer(json("500 Internal Server Error",
				REFUSAL));
		assertNotNull(failed);
		assertEquals(500, failed.status);
		assertEquals(REFUSAL, failed.body);
		TorHttp.Answer missing = answer("HTTP/1.0 404\r\n\r\n" + REFUSAL);
		assertNotNull(missing);
		assertEquals(404, missing.status);
		assertEquals(REFUSAL, missing.body);
	}

	@Test
	public void thePlainReadStillTakesNothingButExactly200() {
		response = bytes(json("400 Bad Request", REFUSAL));
		assertNull(TorHttp.get("http://" + ONION + "/quote?x=1", PORT, TAG));
		response = bytes(json("500 Internal Server Error", REFUSAL));
		assertNull(TorHttp.get("http://" + ONION + "/quote?x=1", PORT, TAG));
		response = bytes(json("200 OK", "{\"a\":1}"));
		assertEquals("{\"a\":1}", TorHttp.get("http://" + ONION + "/quote?x=1",
				PORT, TAG));
	}

	@Test
	public void aStatusLineThatIsNotHttpOneWithThreeDigitsGivesNoAnswer() {
		assertNull(answer("HTTP/1.1 2000 OK\r\n\r\n{}"));
		assertNull(answer("HTTP/1.1 40 Bad\r\n\r\n{}"));
		assertNull(answer("HTTP/1.1 600 Odd\r\n\r\n{}"));
		assertNull(answer("HTTP/1.1 099 Odd\r\n\r\n{}"));
		assertNull(answer("HTTP/2 400 Bad Request\r\n\r\n{}"));
		assertNull(answer("XHTTP/1.1 400 Bad Request\r\n\r\n{}"));
		assertNull(answer("HTTP/1.1 400Bad\r\n\r\n{}"));
		assertNull(answer("garbage 400\r\n\r\n{}"));
		assertNull(answer(""));
	}

	@Test
	public void aRefusalIsHeldToTheSameBodyRulesAsAnyAnswer() {
		assertNull(answer("HTTP/1.1 400 Bad Request\r\n"
				+ "Transfer-Encoding: chunked\r\n\r\n2\r\n{}\r\n0\r\n\r\n"));
		assertNull(answer("HTTP/1.1 400 Bad Request\r\n"
				+ "Content-Encoding: gzip\r\n\r\n{}"));
		assertNull(answer("HTTP/1.1 400 Bad Request\r\n"
				+ "Content-Length: 50\r\n\r\n{}"));
		assertNull(answer("HTTP/1.1 400 Bad Request\r\n"
				+ "Content-Length: 2\r\n\r\n{}extra"));
		assertNull(answer("HTTP/1.1 400 Bad Request\r\nno colon\r\n\r\n{}"));
		assertNull(TorHttp.getAnswer("http://" + ONION + "/quote?x=1", 0, TAG));
		assertNull(TorHttp.getAnswer("ftp://" + ONION + "/quote", PORT, TAG));
		assertNull(TorHttp.getAnswer("http://example.org/quote", PORT, TAG));
	}

	@Test
	public void theParserReportsTheStatusOnlyWhenAsked() throws IOException {
		int[] status = new int[1];
		assertEquals("{}", TorHttp.readResponse(new ByteArrayInputStream(bytes(
				"HTTP/1.1 400 Bad Request\r\n\r\n{}")), 100, false, status));
		assertEquals(400, status[0]);
		assertEquals("{}", TorHttp.readResponse(new ByteArrayInputStream(bytes(
				"HTTP/1.0 503\r\n\r\n{}")), 100, false, status));
		assertEquals(503, status[0]);
		assertEquals("{}", TorHttp.readResponse(new ByteArrayInputStream(bytes(
				"HTTP/1.1 200 OK\r\n\r\n{}")), 100, false, status));
		assertEquals(200, status[0]);
		assertThrows(IOException.class, () -> TorHttp.readResponse(
				new ByteArrayInputStream(bytes(
						"HTTP/1.1 400 Bad Request\r\n\r\n{}")), 100, false,
				null));
		assertThrows(IOException.class, () -> TorHttp.readResponse(
				new ByteArrayInputStream(bytes(
						"HTTP/1.1 400 Bad Request\r\n\r\n{}")), 100));
		assertThrows(IOException.class, () -> TorHttp.readResponse(
				new ByteArrayInputStream(bytes(
						"HTTP/1.1 400 Bad Request\r\n\r\n{}")), 1, false,
				new int[1]));
		assertThrows(IOException.class, () -> TorHttp.readResponse(
				new ByteArrayInputStream(bytes(
						"HTTP/1.1 4000 Bad\r\n\r\n{}")), 100, false,
				new int[1]));
	}
}
