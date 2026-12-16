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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TorHttpWriteReportTest {

	private static final int PORT = 9050;
	private static final String TAG = "eth-send";
	private static final String ONION =
			"oracle4oracle4oracle4oracle4oracle4oracle4oracle4oracle4.onion";
	private static final String URL = "http://" + ONION + "/";
	private static final String CALL =
			"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":"
					+ "\"eth_sendRawTransaction\",\"params\":[\"0x02\"]}";
	private static final String REPLY = "{\"jsonrpc\":\"2.0\",\"id\":1,"
			+ "\"result\":\"0x01\"}";

	private ServerSocket server;
	private volatile String response = "";
	private volatile boolean refuseConnect;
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
		read(in, in.readUnsignedByte());
		read(in, in.readUnsignedByte());
		out.write(new byte[] {1, 0});
		in.readFully(new byte[4]);
		read(in, in.readUnsignedByte());
		in.readUnsignedShort();
		if (refuseConnect) {
			out.write(new byte[] {5, 5, 0, 1, 0, 0, 0, 0, 0, 0});
			out.flush();
			return;
		}
		out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
		ByteArrayOutputStream request = new ByteArrayOutputStream();
		while (!request.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
			request.write(in.readUnsignedByte());
		}
		int length = 0;
		for (String line : request.toString("ISO-8859-1").split("\r\n")) {
			if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
				length = Integer.parseInt(line.substring(15).trim());
			}
		}
		bodies.add(read(in, length));
		out.write(response.getBytes(StandardCharsets.UTF_8));
		out.flush();
	}

	private static byte[] read(DataInputStream in, int n) throws IOException {
		byte[] b = new byte[n];
		in.readFully(b);
		return b;
	}

	private static String ok(String body) {
		return "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length
				+ "\r\n\r\n" + body;
	}

	private TorHttp.Posted post(int port) {
		return TorHttp.postJsonReportingWrite(URL, CALL, port, TAG,
				TorHttp.POST_MAX_BODY);
	}

	@Test
	public void aReplyIsReturnedAndTheBodyCountsAsWritten() {
		response = ok(REPLY);
		TorHttp.Posted p = post(PORT);
		assertTrue(p.written);
		assertEquals(REPLY, p.body);
		assertEquals(CALL, new String(bodies.get(0), StandardCharsets.UTF_8));
	}

	@Test
	public void aRefusedReplyAfterWritingIsStillWritten() {
		response = "HTTP/1.1 500 Internal Server Error\r\n\r\n";
		TorHttp.Posted p = post(PORT);
		assertTrue(p.written);
		assertNull(p.body);
		assertEquals(1, bodies.size());
	}

	@Test
	public void noTorPortOrNoCircuitMeansNothingWasWritten() {
		TorHttp.Posted p = post(0);
		assertFalse(p.written);
		assertNull(p.body);
		refuseConnect = true;
		p = post(PORT);
		assertFalse(p.written);
		assertNull(p.body);
		TorSockets.install(timeoutMs -> {
			throw new IOException("Tor proxy not available");
		});
		assertFalse(post(PORT).written);
		assertTrue(bodies.isEmpty());
	}

	@Test
	public void anInvalidRequestIsNeverWritten() {
		assertFalse(TorHttp.postJsonReportingWrite(URL, "", PORT, TAG,
				TorHttp.POST_MAX_BODY).written);
		assertFalse(TorHttp.postJsonReportingWrite("http://example.org/",
				CALL, PORT, TAG, TorHttp.POST_MAX_BODY).written);
		assertFalse(TorHttp.postJsonReportingWrite(URL, CALL, PORT, TAG,
				TorHttp.POST_MAX_BODY_LARGE + 1).written);
		assertTrue(bodies.isEmpty());
	}

	@Test
	public void theExistingPostStillReturnsOnlyTheBody() {
		response = ok(REPLY);
		assertEquals(REPLY, TorHttp.postJson(URL, CALL, PORT, TAG));
	}
}
