package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.filled;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.q;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthBlockMovesTest {

	private static final String WALLET = "wallet-0123456789";
	private static final EthAddress ME = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
	private static final EthAddress PAYER = EthAddress.parse(
			"0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359");
	private static final EthAddress STRANGER = EthAddress.parse(
			"0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	private static final String OWN_NODE =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545";
	private static final BigInteger ETH = new BigInteger("1000000000000000000");
	private static final BigInteger FLOOR = BigInteger.TEN.pow(14);
	private static final long NUMBER = 1002;
	private static final byte[] BLOCK = filled(32, 0x33);
	private static final byte[] TX = filled(32, 0x41);
	private static final byte[] NOISE = filled(32, 0x42);

	private static final class Source implements EthNetFake.Handler {

		final EthNetFake.Node base = new EthNetFake.Node();
		@Nullable
		String block;
		boolean refusesBlocks;
		final Map<String, String> txs = new HashMap<>();
		final Map<String, String> receipts = new HashMap<>();

		@Nullable
		@Override
		public String reply(String method, List<Object> params, long id) {
			if (method.equals("eth_getBlockByNumber")
					&& Boolean.TRUE.equals(params.get(1))) {
				if (refusesBlocks) return EthNetFake.error(id, -32005, "limit");
				String known = block;
				return EthNetFake.result(id, known == null ? "null" : known);
			}
			if (method.equals("eth_getTransactionByHash")) {
				String known = txs.get(String.valueOf(params.get(0)));
				return EthNetFake.result(id, known == null ? "null" : known);
			}
			if (method.equals("eth_getTransactionReceipt")) {
				String known = receipts.get(String.valueOf(params.get(0)));
				return EthNetFake.result(id, known == null ? "null" : known);
			}
			return base.reply(method, params, id);
		}

		void knows(byte[] hash, String tx, String receipt) {
			txs.put(EthRpc.hex(hash), tx);
			receipts.put(EthRpc.hex(hash), receipt);
		}
	}

	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health();
	private final Source a = new Source();
	private final Source b = new Source();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b);

	private static String tx(byte[] hash, EthAddress from,
			@Nullable EthAddress to, BigInteger value, long number,
			byte[] blockHash) {
		return "{\"hash\":" + hex(hash) + ",\"nonce\":\"0x1\",\"from\":\""
				+ from.toLowerHex() + "\",\"to\":"
				+ (to == null ? "null" : "\"" + to.toLowerHex() + "\"")
				+ ",\"value\":" + q(value) + ",\"input\":\"0x\",\"gas\":"
				+ q(21_000) + ",\"blockNumber\":" + q(number)
				+ ",\"blockHash\":" + hex(blockHash) + "}";
	}

	private static String block(long number, byte[] blockHash,
			String... txs) {
		StringBuilder sb = new StringBuilder("{\"number\":").append(q(number))
				.append(",\"hash\":").append(hex(blockHash))
				.append(",\"timestamp\":").append(q(1_700_000_000L))
				.append(",\"transactions\":[");
		for (int i = 0; i < txs.length; i++) {
			if (i > 0) sb.append(',');
			sb.append(txs[i]);
		}
		return sb.append("]}").toString();
	}

	private static String receipt(byte[] hash, byte[] blockHash, long number,
			int status, EthAddress from, EthAddress to) {
		return "{\"transactionHash\":" + hex(hash) + ",\"blockHash\":"
				+ hex(blockHash) + ",\"blockNumber\":" + q(number)
				+ ",\"status\":" + q(status) + ",\"gasUsed\":" + q(21_000)
				+ ",\"effectiveGasPrice\":" + q(3) + ",\"from\":\""
				+ from.toLowerHex() + "\",\"to\":\"" + to.toLowerHex()
				+ "\",\"logs\":[]}";
	}

	private static String incoming(BigInteger value) {
		return tx(TX, PAYER, ME, value, NUMBER, BLOCK);
	}

	private static String mined(int status) {
		return receipt(TX, BLOCK, NUMBER, status, PAYER, ME);
	}

	private void bothKnow(BigInteger value) {
		String noise = tx(NOISE, PAYER, STRANGER, ETH, NUMBER, BLOCK);
		a.block = block(NUMBER, BLOCK, noise, incoming(value));
		b.block = a.block;
		a.knows(TX, incoming(value), mined(1));
		b.knows(TX, incoming(value), mined(1));
	}

	private EthCrossCheck check() {
		EthCrossCheck c = EthCrossCheck.forPlan(cfg.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		c.chainIds();
		return c;
	}

	private EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> moves() {
		return check().blockMoves(ME, NUMBER, FLOOR);
	}

	private int asked(String url, String method) {
		int count = 0;
		for (EthNetFake.Call c : net.callsTo(url)) {
			if (c.method.equals(method)) count++;
		}
		return count;
	}

	@Test
	public void theBlockIsReadFromOneSourceAndNeverNamesTheAddress() {
		bothKnow(ETH.shiftLeft(1));
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
		EthCrossCheck.Incoming in = o.value.received.get(0);
		assertArrayEquals(TX, in.txHash);
		assertArrayEquals(BLOCK, in.blockHash);
		assertEquals(NUMBER, in.blockNumber);
		assertEquals(PAYER, in.from);
		assertEquals(ETH.shiftLeft(1), in.value);
		assertTrue(o.value.sent.isEmpty());
		assertEquals(1, asked(cfg.readAEndpoint().url, "eth_getBlockByNumber"));
		assertEquals(0, asked(cfg.readBEndpoint().url, "eth_getBlockByNumber"));
		String own = ME.toLowerHex().substring(2);
		for (EthNetFake.Call c : net.calls) {
			if (!c.method.equals("eth_getBlockByNumber")) continue;
			assertEquals(2, c.params.size());
			assertEquals("0x" + Long.toHexString(NUMBER), c.params.get(0));
			assertEquals(Boolean.TRUE, c.params.get(1));
			assertFalse(c.body.toLowerCase(java.util.Locale.ROOT)
					.contains(own));
			assertEquals(EthRpc.MAX_LOGS_RESPONSE, c.maxBody);
		}
		assertEquals(1, asked(cfg.readBEndpoint().url,
				"eth_getTransactionByHash"));
		assertEquals(1, asked(cfg.readAEndpoint().url,
				"eth_getTransactionReceipt"));
		assertEquals(1, asked(cfg.readBEndpoint().url,
				"eth_getTransactionReceipt"));
	}

	@Test
	public void aCandidateTheOtherSourceSeesDifferentlyIsNotAccepted() {
		bothKnow(ETH);
		b.knows(TX, tx(TX, PAYER, ME, ETH.add(BigInteger.ONE), NUMBER, BLOCK),
				mined(1));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);
		assertNull(moves().value);

		b.knows(TX, tx(TX, STRANGER, ME, ETH, NUMBER, BLOCK), mined(1));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		b.knows(TX, tx(TX, PAYER, STRANGER, ETH, NUMBER, BLOCK), mined(1));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		b.knows(TX, tx(TX, PAYER, ME, ETH, NUMBER, filled(32, 0x34)),
				mined(1));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		b.knows(TX, tx(TX, PAYER, ME, ETH, NUMBER + 1, BLOCK), mined(1));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		b.txs.clear();
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		b.knows(TX, incoming(ETH), mined(1));
		assertTrue(moves().agreed());
	}

	private static String withInput(String tx, int bytes) {
		StringBuilder input = new StringBuilder("\"input\":\"0x");
		for (int i = 0; i < bytes; i++) input.append("00");
		return tx.replace("\"input\":\"0x\"", input.append('"').toString());
	}

	private int askedAbout(byte[] hash) {
		int count = 0;
		for (EthNetFake.Call c : net.calls) {
			if (c.method.equals("eth_getBlockByNumber")) continue;
			if (c.params.contains(EthRpc.hex(hash))) count++;
		}
		return count;
	}

	private void bothStayInUse(EthCrossCheck c) {
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(cfg.readAEndpoint()));
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(cfg.readBEndpoint()));
		assertTrue(c.chainVerified());
	}

	@Test
	public void aCandidateTooLargeToReadIsLeftOutAndNoSourceIsBlamed() {
		String large = withInput(tx(NOISE, STRANGER, ME, ETH, NUMBER, BLOCK),
				EthTx.MAX_DATA + 1);
		a.block = block(NUMBER, BLOCK, large, incoming(ETH));
		b.block = a.block;
		for (Source s : new Source[] {a, b}) {
			s.knows(TX, incoming(ETH), mined(1));
			s.knows(NOISE, large, receipt(NOISE, BLOCK, NUMBER, 1, STRANGER,
					ME));
		}
		EthCrossCheck c = check();
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o =
				c.blockMoves(ME, NUMBER, FLOOR);
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
		assertArrayEquals(TX, o.value.received.get(0).txHash);
		assertEquals(0, askedAbout(NOISE));
		assertEquals(4, askedAbout(TX));
		bothStayInUse(c);
		assertTrue(c.receipt(TX).agreed());
	}

	@Test
	public void aCandidateAtTheSizeLimitIsStillNamed() {
		String full = withInput(incoming(ETH), EthTx.MAX_DATA);
		a.block = block(NUMBER, BLOCK, full);
		b.block = a.block;
		a.knows(TX, full, mined(1));
		b.knows(TX, full, mined(1));
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
	}

	@Test
	public void aCandidateWhoseAnswerCannotBeParsedIsLeftOutAndNoSourceIsBlamed() {
		String large = withInput(tx(NOISE, STRANGER, ME, ETH, NUMBER, BLOCK),
				EthTx.MAX_DATA + 1);
		String listed = tx(NOISE, STRANGER, ME, ETH, NUMBER, BLOCK);
		a.block = block(NUMBER, BLOCK, listed, incoming(ETH));
		b.block = a.block;
		for (Source s : new Source[] {a, b}) {
			s.knows(TX, incoming(ETH), mined(1));
			s.knows(NOISE, large, receipt(NOISE, BLOCK, NUMBER, 1, STRANGER,
					ME));
		}
		EthCrossCheck c = check();
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o =
				c.blockMoves(ME, NUMBER, FLOOR);
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
		assertArrayEquals(TX, o.value.received.get(0).txHash);
		assertTrue(askedAbout(NOISE) > 0);
		bothStayInUse(c);

		b.knows(NOISE, listed, receipt(NOISE, BLOCK, NUMBER, 1, STRANGER,
				ME));
		o = c.blockMoves(ME, NUMBER, FLOOR);
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
		bothStayInUse(c);

		String odd = receipt(NOISE, BLOCK, NUMBER, 2, STRANGER, ME);
		a.knows(NOISE, listed, odd);
		b.knows(NOISE, listed, odd);
		o = c.blockMoves(ME, NUMBER, FLOOR);
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
		assertArrayEquals(TX, o.value.received.get(0).txHash);
		bothStayInUse(c);
		assertTrue(c.receipt(TX).agreed());
	}

	@Test
	public void aSourceOutOfReachForACandidateStillFailsTheBlockRead() {
		bothKnow(ETH);
		EthCrossCheck c = check();
		net.on(cfg.readBEndpoint().url, (method, params, id) -> null);
		assertEquals(EthCrossCheck.Status.UNAVAILABLE,
				c.blockMoves(ME, NUMBER, FLOOR).status);
		assertFalse(c.chainVerified());
	}

	@Test
	public void aRevertedCandidateIsLeftOut() {
		bothKnow(ETH);
		a.knows(TX, incoming(ETH), mined(0));
		b.knows(TX, incoming(ETH), mined(0));
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertTrue(o.value.received.isEmpty());
	}

	@Test
	public void receiptsMustSayTheSameOnBothSources() {
		bothKnow(ETH);
		b.knows(TX, incoming(ETH), mined(0));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		b.knows(TX, incoming(ETH), receipt(TX, filled(32, 0x34), NUMBER, 1,
				PAYER, ME));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		a.receipts.clear();
		b.receipts.clear();
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);

		a.knows(TX, incoming(ETH), receipt(TX, BLOCK, NUMBER + 1, 1, PAYER,
				ME));
		b.knows(TX, incoming(ETH), receipt(TX, BLOCK, NUMBER + 1, 1, PAYER,
				ME));
		assertEquals(EthCrossCheck.Status.DISAGREE, moves().status);
	}

	@Test
	public void whenOneSourceRefusesTheBlockTheOtherReadsItAndBothStayInUse() {
		bothKnow(ETH);
		a.refusesBlocks = true;
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertEquals(1, o.value.received.size());
		assertEquals(1, asked(cfg.readBEndpoint().url, "eth_getBlockByNumber"));
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(cfg.readAEndpoint()));

		b.refusesBlocks = true;
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, moves().status);
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(cfg.readAEndpoint()));
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(cfg.readBEndpoint()));
	}

	@Test
	public void amountsBelowTheFloorAreNotLookedUp() {
		bothKnow(FLOOR.subtract(BigInteger.ONE));
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertTrue(o.value.received.isEmpty());
		assertEquals(0, asked(cfg.readAEndpoint().url,
				"eth_getTransactionByHash"));
		assertEquals(0, asked(cfg.readBEndpoint().url,
				"eth_getTransactionByHash"));
		assertEquals(0, asked(cfg.readBEndpoint().url,
				"eth_getTransactionReceipt"));

		bothKnow(FLOOR);
		assertEquals(1, moves().value.received.size());
	}

	@Test
	public void whatTheAddressSentInTheBlockIsListed() {
		byte[] out = filled(32, 0x51);
		byte[] made = filled(32, 0x52);
		a.block = block(NUMBER, BLOCK,
				tx(out, ME, STRANGER, ETH, NUMBER, BLOCK),
				tx(made, ME, null, BigInteger.ZERO, NUMBER, BLOCK),
				tx(NOISE, PAYER, STRANGER, ETH, NUMBER, BLOCK));
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertTrue(o.value.received.isEmpty());
		assertEquals(2, o.value.sent.size());
		assertArrayEquals(out, o.value.sent.get(0));
		assertArrayEquals(made, o.value.sent.get(1));
	}

	@Test
	public void whatTheAddressSentToItselfIsNotAReceipt() {
		byte[] own = filled(32, 0x53);
		a.block = block(NUMBER, BLOCK,
				tx(own, ME, ME, ETH, NUMBER, BLOCK),
				tx(NOISE, PAYER, STRANGER, ETH, NUMBER, BLOCK));
		b.block = a.block;
		a.knows(own, tx(own, ME, ME, ETH, NUMBER, BLOCK),
				receipt(own, BLOCK, NUMBER, 1, ME, ME));
		b.knows(own, tx(own, ME, ME, ETH, NUMBER, BLOCK),
				receipt(own, BLOCK, NUMBER, 1, ME, ME));
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> o = moves();
		assertTrue(o.agreed());
		assertTrue(o.value.received.isEmpty());
		assertEquals(1, o.value.sent.size());
		assertArrayEquals(own, o.value.sent.get(0));
		assertEquals(0, asked(cfg.readAEndpoint().url,
				"eth_getTransactionByHash"));
	}

	@Test
	public void aBlockWithTooManyCandidatesIsNotUsed() {
		String[] txs = new String[EthCrossCheck.MAX_BLOCK_CANDIDATES + 1];
		for (int i = 0; i < txs.length; i++) {
			txs[i] = tx(filled(32, 0x60 + i), PAYER, ME, ETH, NUMBER, BLOCK);
		}
		a.block = block(NUMBER, BLOCK, txs);
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, moves().status);
		assertEquals(0, asked(cfg.readBEndpoint().url,
				"eth_getTransactionByHash"));
	}

	@Test
	public void aBlockThatDoesNotHoldTogetherIsNotUsed() {
		a.block = block(NUMBER, BLOCK,
				tx(TX, PAYER, ME, ETH, NUMBER, filled(32, 0x34)));
		b.block = block(NUMBER + 1, BLOCK, incoming(ETH));
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, moves().status);

		a.block = "{\"number\":" + q(NUMBER) + ",\"hash\":" + hex(BLOCK)
				+ ",\"timestamp\":" + q(5) + ",\"transactions\":[" + hex(TX)
				+ "]}";
		b.block = block(NUMBER, BLOCK,
				tx(TX, PAYER, ME, ETH, NUMBER + 1, BLOCK));
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, moves().status);

		a.block = null;
		b.block = null;
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, moves().status);
	}

	@Test
	public void nothingIsReadBeforeTheChainIsChecked() {
		bothKnow(ETH);
		EthCrossCheck c = EthCrossCheck.forPlan(cfg.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		assertEquals(EthCrossCheck.Status.UNAVAILABLE,
				c.blockMoves(ME, NUMBER, FLOOR).status);
		assertTrue(net.calls.isEmpty());
	}

	@Test
	public void anOwnNodeAloneAnswersForItself() {
		EthEndpointConfig own = cfg.withOwnNode(OWN_NODE, false);
		Source o = new Source();
		o.block = block(NUMBER, BLOCK, incoming(ETH));
		o.knows(TX, incoming(ETH), mined(1));
		net.on(own.ownNodeEndpoint().url, o);
		EthCrossCheck c = EthCrossCheck.forPlan(own.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		assertEquals(EthCrossCheck.Status.AGREED, c.chainIds());
		assertTrue(c.trustedAlone());
		EthCrossCheck.Outcome<EthCrossCheck.BlockMoves> got =
				c.blockMoves(ME, NUMBER, FLOOR);
		assertTrue(got.agreed());
		assertEquals(1, got.value.received.size());
		assertTrue(net.callsTo(cfg.readAEndpoint().url).isEmpty());
	}

	@Test
	public void theNetworkSourceHandsOnWhatBothSourcesConfirmed()
			throws Exception {
		bothKnow(ETH);
		EthNetworkSource source = new EthNetworkSource(WALLET, () -> cfg,
				() -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory());
		EthChainSource.BlockMoves m = source.blockMoves(ME,
				BigInteger.valueOf(NUMBER), FLOOR);
		assertEquals(1, m.received.size());
		assertArrayEquals(TX, m.received.get(0).txHash());
		assertArrayEquals(BLOCK, m.received.get(0).blockHash());
		assertEquals(BigInteger.valueOf(NUMBER), m.received.get(0).block);
		assertEquals(PAYER, m.received.get(0).from);
		assertEquals(ETH, m.received.get(0).value);
		b.knows(TX, tx(TX, PAYER, ME, ETH.add(BigInteger.ONE), NUMBER, BLOCK),
				mined(1));
		try {
			source.blockMoves(ME, BigInteger.valueOf(NUMBER), FLOOR);
			org.junit.Assert.fail();
		} catch (EthSourceException e) {
			assertEquals(EthSourceException.Reason.DISAGREE, e.reason());
		}
	}
}
