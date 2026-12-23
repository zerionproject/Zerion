package com.professor.zerion.android.vault.wallet.btc;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ElectrumNestedAnswerTest {

	private static final Pattern ID = Pattern.compile("\"id\":(\\d+)");
	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String DEST =
			"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
	private static final String TX0 =
			"2222222222222222222222222222222222222222222222222222222222222222";
	private static final int DEPTH = 200_000;

	private ServerSocket listening;
	private volatile Socket accepted;

	@After
	public void tearDown() throws IOException {
		if (listening != null) listening.close();
		Socket c = accepted;
		if (c != null) c.close();
	}

	private static String nested(String id) {
		StringBuilder sb = new StringBuilder(2 * DEPTH + 64);
		sb.append("{\"id\":").append(id).append(",\"result\":");
		for (int i = 0; i < DEPTH; i++) sb.append('[');
		for (int i = 0; i < DEPTH; i++) sb.append(']');
		return sb.append("}\n").toString();
	}

	private ElectrumClient connect(boolean answerAfterTheNestedLine)
			throws IOException {
		listening = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
		Thread t = new Thread(() -> {
			try {
				Socket client = listening.accept();
				accepted = client;
				BufferedReader in = new BufferedReader(new InputStreamReader(
						client.getInputStream(), StandardCharsets.UTF_8));
				OutputStream out = client.getOutputStream();
				String line;
				while ((line = in.readLine()) != null) {
					Matcher m = ID.matcher(line);
					String id = m.find() ? m.group(1) : "0";
					if (line.contains("server.version")) {
						out.write(("{\"id\":" + id
								+ ",\"result\":[\"x\",\"1.4\"]}\n")
								.getBytes(StandardCharsets.UTF_8));
						out.flush();
						continue;
					}
					out.write(nested(id).getBytes(StandardCharsets.UTF_8));
					if (answerAfterTheNestedLine) {
						out.write(("{\"id\":" + id
								+ ",\"result\":{\"height\":123456}}\n")
								.getBytes(StandardCharsets.UTF_8));
						out.flush();
						continue;
					}
					out.flush();
					client.close();
					return;
				}
			} catch (IOException ignored) {
			}
		}, "nested-electrum");
		t.setDaemon(true);
		t.start();
		ElectrumEndpoint ep = new ElectrumEndpoint("127.0.0.1",
				listening.getLocalPort(), ElectrumEndpoint.Mode.PLAINTEXT,
				true, null);
		return new ElectrumClient(ep, 0, "w");
	}

	@Test(timeout = 60_000)
	public void aDeeplyNestedBroadcastAnswerEndsAsAnUnreadableAnswer()
			throws Exception {
		ElectrumClient client = connect(false);
		try {
			client.broadcast("00");
			fail("the answer cannot be read");
		} catch (ElectrumClient.BroadcastRejectedException refused) {
			fail("an unreadable answer is not a refusal");
		} catch (IOException unreadable) {
			assertFalse(unreadable
					instanceof ElectrumClient.ServerRejectedException);
		} finally {
			client.close();
		}
	}

	@Test(timeout = 60_000)
	public void aDeeplyNestedLineIsPassedOverLikeAnyUnreadableLine()
			throws Exception {
		ElectrumClient client = connect(true);
		try {
			assertEquals(123456, client.blockHeight());
		} finally {
			client.close();
		}
	}

	@Test
	public void onlyANumberEqualToTheRequestIdAnswersIt() {
		assertTrue(ElectrumClient.answers(new java.math.BigDecimal("7"), 7));
		assertTrue(ElectrumClient.answers(new java.math.BigDecimal("7.0"), 7));
		assertFalse(ElectrumClient.answers(new java.math.BigDecimal("8"), 7));
		assertFalse(ElectrumClient.answers("7", 7));
		assertFalse(ElectrumClient.answers(null, 7));
		assertFalse(ElectrumClient.answers(StrictJson.NULL, 7));
	}

	private static BtcWallet wallet(FakeElectrum e, PendingLog log) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("host:50001"),
				ElectrumEndpoint.parse("other.example:50001"), "walletA",
				new FakeElectrum.RecordingFactory(e), (url, tag) -> null);
		w.setPendingLog(log);
		return w;
	}

	private static void staysUncertain(FakeElectrum e) {
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		BroadcastDurabilityTest.MemLog log =
				new BroadcastDurabilityTest.MemLog();
		try {
			wallet(e, log).send(DEST, 50000, 1.0, false);
			fail("the outcome is not known");
		} catch (BroadcastUncertainException uncertain) {
			assertEquals(e.lastBroadcastTxid(), uncertain.txid);
		} catch (IOException other) {
			fail("an unreadable answer must stay uncertain, not failed");
		}
		assertEquals(1, e.broadcasts.size());
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		assertFalse(log.stateHistory.contains(PendingTx.FAILED));
	}

	@Test
	public void aBroadcastAnswerThatBreaksTheReaderMayHaveBeenSent() {
		FakeElectrum e = new FakeElectrum();
		e.broadcastUnreadable = new IllegalStateException("unreadable");
		staysUncertain(e);
	}

	@Test
	public void aBroadcastAnswerThatOverflowsTheStackMayHaveBeenSent() {
		FakeElectrum e = new FakeElectrum();
		e.broadcastOverflows = true;
		staysUncertain(e);
	}
}
