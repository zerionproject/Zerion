package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.net.TorSocksGate;
import com.professor.zerion.android.vault.net.TorSockets;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.core.socks.TcpTorSocksConnector;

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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ThorTorReaderTest {

	private static final String TAG = "swapA";
	private static final String ONION =
			"oracle4oracle4oracle4oracle4oracle4oracle4oracle4oracle4.onion";
	private static final String BODY = "{\"a\":1}";

	private ServerSocket server;
	private TorSocksGate gate;
	private volatile boolean silent;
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
		gate = new TorSocksGate(new TcpTorSocksConnector(proxy), p -> false);
		Thread t = new Thread(this::serve);
		t.setDaemon(true);
		t.start();
	}

	@After
	public void tearDown() throws IOException {
		TorSockets.install(timeoutMs -> {
			throw new IOException("Tor proxy not available");
		});
		gate.close();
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
		if (silent) {
			while (in.read() != -1) {
				request.reset();
			}
			return;
		}
		out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
				+ "Content-Length: " + BODY.length() + "\r\n\r\n" + BODY)
				.getBytes(StandardCharsets.ISO_8859_1));
		out.flush();
	}

	private static byte[] read(DataInputStream in, int n) throws IOException {
		byte[] b = new byte[n];
		in.readFully(b);
		return b;
	}

	@Test
	public void theNameLimitIsFifteenSeconds() {
		assertEquals(15_000, ThorSwapService.NAME_LIMIT_MS);
	}

	@Test
	public void bothReadsGoOverTheSameIsolatedCircuit() {
		ThorClient.Reader reader = ThorSwapService.torReader(gate);
		ThorClient.Answer plain = reader.read(
				"http://" + ONION + "/thorchain/lastblock", TAG);
		assertNotNull(plain);
		assertEquals(200, plain.status);
		assertEquals(BODY, plain.body);
		ThorClient.Answer brief = reader.readBriefly(
				"http://" + ONION + "/thorchain/thorname/x", TAG);
		assertNotNull(brief);
		assertEquals(200, brief.status);
		assertEquals(BODY, brief.body);
		assertEquals(Arrays.asList("zw-" + TAG + "/" + TAG,
				"zw-" + TAG + "/" + TAG), credentials);
		assertEquals(Arrays.asList("GET /thorchain/lastblock HTTP/1.0",
				"GET /thorchain/thorname/x HTTP/1.0"), requestLines);
	}

	@Test
	public void theBriefReadOfTheTorReaderGivesUpAtItsLimit() {
		ThorClient.Reader reader = ThorSwapService.torReader(gate, 700);
		silent = true;
		long start = System.nanoTime();
		assertNull(reader.readBriefly(
				"http://" + ONION + "/thorchain/thorname/x", TAG));
		long tookMs = (System.nanoTime() - start) / 1_000_000L;
		assertTrue(tookMs >= 600);
		assertTrue(tookMs < 4_000);
		assertEquals(1, requestLines.size());
		silent = false;
		ThorClient.Answer after = reader.readBriefly(
				"http://" + ONION + "/thorchain/thorname/x", TAG);
		assertNotNull(after);
		assertEquals(BODY, after.body);
	}
}
