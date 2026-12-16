package com.professor.zerion.android.vault.wallet.btc;

import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.Utils;
import org.junit.After;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ElectrumClientFramingTest {

	private static final Pattern ID = Pattern.compile("\"id\":(\\d+)");
	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";

	private interface Script {
		List<byte[]> reply(long id, String request);
	}

	private final class FakeServer implements AutoCloseable {
		private final ServerSocket ss;
		private final Thread thread;
		private volatile Socket client;
		final java.util.concurrent.CountDownLatch clientGone =
				new java.util.concurrent.CountDownLatch(1);

		FakeServer(Script script) throws IOException {
			ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
			thread = new Thread(() -> {
				try {
					client = ss.accept();
					BufferedReader in = new BufferedReader(new InputStreamReader(
							client.getInputStream(), StandardCharsets.UTF_8));
					OutputStream out = client.getOutputStream();
					String line;
					while ((line = in.readLine()) != null) {
						Matcher m = ID.matcher(line);
						long id = m.find() ? Long.parseLong(m.group(1)) : -1;
						List<byte[]> chunks = script.reply(id, line);
						if (chunks == null) {
							client.close();
							return;
						}
						for (byte[] c : chunks) {
							out.write(c);
							out.flush();
							Thread.sleep(5);
						}
					}
				} catch (IOException | InterruptedException ignored) {
				} finally {
					clientGone.countDown();
				}
			}, "fake-electrum");
			thread.setDaemon(true);
			thread.start();
		}

		int port() {
			return ss.getLocalPort();
		}

		@Override
		public void close() throws IOException {
			ss.close();
			Socket c = client;
			if (c != null) c.close();
		}
	}

	private final List<AutoCloseable> closeables = new ArrayList<>();

	@After
	public void tearDown() throws Exception {
		for (AutoCloseable c : closeables) c.close();
	}

	@Test(timeout = 30_000)
	public void repliesSplitAcrossWritesAndInterleavedWithOtherLinesAreRead()
			throws Exception {
		FakeServer server = server((id, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + id + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			if (request.contains("headers.subscribe")) {
				List<byte[]> chunks = new ArrayList<>();
				chunks.add(bytes("{\"id\":9999,\"result\":{\"height\":1}}\n"));
				chunks.add(bytes("{\"method\":\"blockchain.headers.subscribe\","
						+ "\"params\":[{\"height\":2}]}\n"));
				chunks.add(bytes("garbage without an id\n"));
				chunks.addAll(split("{\"id\":" + id
						+ ",\"result\":{\"height\":123456}}\n"));
				return chunks;
			}
			return null;
		});
		ElectrumClient client = connect(server);
		assertEquals(123456, client.blockHeight());
	}

	@Test(timeout = 60_000)
	public void anOverlongLineIsRefusedAtTheBound() throws Exception {
		byte[] filler = new byte[1 << 20];
		Arrays.fill(filler, (byte) 'x');
		FakeServer server = server((id, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + id + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			List<byte[]> chunks = new ArrayList<>();
			chunks.add(bytes("{\"id\":" + id + ",\"result\":\""));
			for (int i = 0; i < 9; i++) chunks.add(filler);
			chunks.add(bytes("\"}\n"));
			return chunks;
		});
		ElectrumClient client = connect(server);
		try {
			client.blockHeight();
			fail();
		} catch (IOException expected) {
			assertTrue(expected.getMessage(), expected.getMessage()
					.contains("too large"));
		}
	}

	@Test(timeout = 30_000)
	public void aReplyCutOffByACloseIsAConnectionError() throws Exception {
		FakeServer server = server((id, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + id + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			return null;
		});
		ElectrumClient client = connect(server);
		try {
			client.blockHeight();
			fail();
		} catch (IOException expected) {
		}
	}

	@Test(timeout = 30_000)
	public void anErrorObjectIsAServerRejection() throws Exception {
		FakeServer server = server((id, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + id + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			return split("{\"id\":" + id + ",\"error\":{\"code\":1,"
					+ "\"message\":\"nope\"}}\n");
		});
		ElectrumClient client = connect(server);
		try {
			client.broadcast("00");
			fail();
		} catch (ElectrumClient.BroadcastRejectedException expected) {
			assertEquals("the server's text is not in the message",
					"broadcast refused", expected.getMessage());
			assertEquals("nope", expected.rpcMessage);
		}
	}

	private FakeServer erroring(String method, String error) throws IOException {
		return server((id, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + id + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			if (request.contains(method)) {
				return split("{\"id\":" + id + ",\"error\":" + error + "}\n");
			}
			return split("{\"id\":" + id + ",\"result\":null}\n");
		});
	}

	@Test(timeout = 30_000)
	public void onlyTheNotFoundAnswerCountsAsNotFound() throws Exception {
		String txid = "ab".repeat(32);
		String[] notFound = {
				"{\"code\":2,\"message\":\"daemon error: DaemonError({'code': -5, "
						+ "'message': 'No such mempool or blockchain transaction. "
						+ "Use gettransaction for wallet transactions.'})\"}",
				"{\"code\":-5,\"message\":\"No such mempool or blockchain "
						+ "transaction\"}",
				"\"missing transaction\"",
				"{\"code\":-32603,\"message\":\"missing transaction\"}",
				"{\"code\":2,\"message\":\"No such mempool or blockchain "
						+ "transaction. Use gettransaction for wallet "
						+ "transactions.\"}",
				"{\"code\":2,\"message\":\"No such mempool transaction. Use "
						+ "-txindex or provide a block hash to enable blockchain "
						+ "transaction queries. Use gettransaction for wallet "
						+ "transactions.\"}",
				"{\"code\":-5,\"message\":\"No such mempool transaction. Use "
						+ "-txindex or provide a block hash.\"}",
				"{\"code\":2,\"message\":\"daemon error: DaemonError({'code': -5, "
						+ "'message': 'No such mempool transaction. Use -txindex "
						+ "or provide a block hash.'})\"}"};
		for (String error : notFound) {
			try {
				connect(erroring("transaction.get", error)).getTransaction(txid);
				fail();
			} catch (ElectrumClient.TxNotFoundException expected) {
			}
		}
		String[] unknown = {
				"{\"code\":-101,\"message\":\"excessive resource usage\"}",
				"{\"code\":-32600,\"message\":\"No such mempool or blockchain "
						+ "transaction\"}",
				"{\"code\":1,\"message\":\"rate limited\"}",
				"\"No such mempool or blockchain transaction\"",
				"{\"code\":1,\"message\":\"No such mempool or blockchain "
						+ "transaction\"}",
				"{\"code\":2,\"message\":\"daemon error: DaemonError({'code': "
						+ "-28, 'message': 'Loading block index... No such mempool "
						+ "or blockchain transaction'})\"}",
				"{\"code\":2,\"message\":\"daemon error: No such mempool or "
						+ "blockchain transaction\"}",
				"{\"code\":2,\"message\":\"daemon error: DaemonError({'code': -5, "
						+ "'message': 'Block not found'})\"}",
				"{\"code\":-5,\"message\":\"Invalid address or key: No such "
						+ "mempool transaction\"}",
				"\"No such mempool transaction\"",
				"\"missing transaction: timeout\"",
				"\"Missing Transaction\"",
				"{\"code\":-32603,\"message\":\"missing transactions\"}",
				"{\"code\":2,\"message\":\"missing transaction\"}",
				"{\"message\":\"missing transaction\"}",
				"{\"code\":-32603,\"message\":\"daemon unavailable\"}"};
		for (String error : unknown) {
			try {
				connect(erroring("transaction.get", error)).getTransaction(txid);
				fail();
			} catch (ElectrumClient.TxNotFoundException wrong) {
				fail("counted as not found: " + error);
			} catch (ElectrumClient.ServerRejectedException expected) {
			}
		}
	}

	@Test(timeout = 30_000)
	public void aRefusedHandshakeIsNeitherNotFoundNorARejectedBroadcast()
			throws Exception {
		FakeServer server = server((id, request) -> split("{\"id\":" + id
				+ ",\"error\":{\"code\":-5,\"message\":\"No such mempool or "
				+ "blockchain transaction\"}}\n"));
		ElectrumEndpoint ep = new ElectrumEndpoint("127.0.0.1", server.port(),
				ElectrumEndpoint.Mode.PLAINTEXT, true, null);
		try {
			new ElectrumClient(ep, 0, "w").close();
			fail();
		} catch (ElectrumClient.TxNotFoundException
				| ElectrumClient.BroadcastRejectedException wrong) {
			fail("a handshake error was classified");
		} catch (IOException expected) {
		}
	}

	@Test(timeout = 30_000)
	public void aBroadcastErrorKeepsTheServerTextOutOfItsMessage()
			throws Exception {
		try {
			connect(erroring("transaction.broadcast",
					"{\"code\":1,\"message\":\"min relay fee not met\"}"))
					.broadcast("00");
			fail();
		} catch (ElectrumClient.BroadcastRejectedException expected) {
			assertEquals("broadcast refused", expected.getMessage());
			assertEquals("min relay fee not met", expected.rpcMessage);
		}
	}

	@Test(timeout = 30_000)
	public void anUnansweredCallIsCutOffAndAFailedConstructionCloses()
			throws Exception {
		FakeServer server = server((id, request) -> {
			List<byte[]> chunks = new ArrayList<>();
			for (int i = 0; i < ElectrumClient.MAX_SKIPPED_LINES + 2; i++) {
				chunks.add(bytes("{\"id\":999,\"result\":1}\n"));
			}
			return chunks;
		});
		ElectrumEndpoint ep = new ElectrumEndpoint("127.0.0.1", server.port(),
				ElectrumEndpoint.Mode.PLAINTEXT, true, null);
		try {
			new ElectrumClient(ep, 0, "w");
			fail();
		} catch (IOException expected) {
			assertEquals("no reply from server", expected.getMessage());
		}
		assertTrue("the stream was closed on failure",
				server.clientGone.await(10, java.util.concurrent.TimeUnit
						.SECONDS));
	}

	@Test(timeout = 30_000)
	public void aTransactionWhoseIdDoesNotMatchIsRefused() throws Exception {
		String hexA = signed(0);
		String hexB = signed(1);
		String txidA = txid(hexA);
		String txidB = txid(hexB);
		FakeServer server = server((id, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + id + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			return split("{\"id\":" + id + ",\"result\":\"" + hexB + "\"}\n");
		});
		ElectrumClient client = connect(server);
		try {
			client.getTransaction(txidA);
			fail();
		} catch (IOException expected) {
			assertTrue(expected.getMessage(), expected.getMessage()
					.contains("mismatch"));
		}
		assertEquals(hexB, client.getTransaction(txidB));
	}

	@Test(timeout = 30_000)
	public void aMatchingTransactionIsReturned() throws Exception {
		String hex = signed(2);
		String id = txid(hex);
		FakeServer server = server((reqId, request) -> {
			if (request.contains("server.version")) {
				return split("{\"id\":" + reqId + ",\"result\":[\"x\",\"1.4\"]}\n");
			}
			return split("{\"id\":" + reqId + ",\"result\":\"" + hex + "\"}\n");
		});
		assertEquals(hex, connect(server).getTransaction(id));
	}

	private FakeServer server(Script script) throws IOException {
		FakeServer s = new FakeServer(script);
		closeables.add(s);
		return s;
	}

	private ElectrumClient connect(FakeServer server) throws IOException {
		ElectrumEndpoint ep = new ElectrumEndpoint("127.0.0.1", server.port(),
				ElectrumEndpoint.Mode.PLAINTEXT, true, null);
		ElectrumClient client = new ElectrumClient(ep, 0, "w");
		closeables.add(client::close);
		return client;
	}

	private static List<byte[]> split(String line) {
		byte[] all = bytes(line);
		int cut = all.length / 2;
		return Arrays.asList(Arrays.copyOfRange(all, 0, 3),
				Arrays.copyOfRange(all, 3, cut),
				Arrays.copyOfRange(all, cut, all.length));
	}

	private static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	private static String signed(int index) {
		List<BtcTx.Input> inputs = Collections.singletonList(new BtcTx.Input(
				"000000000000000000000000000000000000000000000000000000000000000"
						+ (index + 1), 0, 100_000L,
				TestKeys.receiveKey(MNEMONIC, 0, index)));
		List<BtcTx.Output> outputs = Collections.singletonList(
				new BtcTx.Output(TestKeys.address(MNEMONIC, 0, index + 3),
						90_000L));
		return BtcTx.buildAndSign(inputs, outputs);
	}

	private static String txid(String hex) {
		return new Transaction(BtcKeys.PARAMS, Utils.HEX.decode(hex))
				.getTxId().toString();
	}
}
