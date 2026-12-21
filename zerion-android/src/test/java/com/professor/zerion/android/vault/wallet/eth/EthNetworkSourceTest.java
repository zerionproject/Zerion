package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.StrictJson;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.filled;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.q;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthNetworkSourceTest {

	private static final String WALLET = "wallet-net-0123";
	private static final EthAddress ME = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
	private static final EthAddress DAI = EthAddress.parse(
			"0x6B175474E89094C44Da98b954EedeAC495271d0F");
	private static final String OWN =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545";

	private EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final AtomicLong clock = new AtomicLong(1_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);
	private final EthNetFake.Node a = new EthNetFake.Node();
	private final EthNetFake.Node b = new EthNetFake.Node();
	private final EthNetFake.Node f = new EthNetFake.Node();
	private final EthNetFake.Node own = new EthNetFake.Node();
	private final EthNetFake.Node send = new EthNetFake.Node();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b)
			.on(EthEndpointConfig.defaultReads().get(2).url, f)
			.on(OWN, own)
			.on(EthEndpointConfig.defaultSends().get(0).url, send)
			.on(EthEndpointConfig.defaultSends().get(1).url, send);
	private final Sender sender = new Sender();
	private final EthNetworkSource source = new EthNetworkSource(WALLET,
			() -> cfg, () -> health, net, sender, EthFeeGuard.inMemory());

	private static final class Sender implements EthRpc.SendTransport {

		boolean written = true;
		@Nullable
		String reply;
		boolean echo = true;
		boolean explode;
		final List<String> urls = new ArrayList<>();
		final List<String> tags = new ArrayList<>();
		final List<String> bodies = new ArrayList<>();

		@Override
		public EthRpc.Posted post(String url, String body, String tag,
				int maxResponseBody) {
			urls.add(url);
			tags.add(tag);
			bodies.add(body);
			if (explode) throw new IllegalStateException("transport");
			if (!written) return new EthRpc.Posted(false, null);
			if (reply != null) return new EthRpc.Posted(true, reply);
			if (!echo) return new EthRpc.Posted(true, null);
			try {
				Map<String, Object> req = StrictJson.object(
						StrictJson.parse(body));
				long id = ((java.math.BigDecimal) req.get("id"))
						.longValueExact();
				String raw = StrictJson.string(StrictJson.array(
						req.get("params")).get(0));
				byte[] hash = Keccak.hash(EthNetFake.bytes(raw));
				return new EthRpc.Posted(true, EthNetFake.result(id,
						hex(hash)));
			} catch (Exception e) {
				throw new AssertionError(e);
			}
		}
	}

	private static void reason(EthSourceException.Reason r, Call c) {
		try {
			c.run();
			fail();
		} catch (EthSourceException e) {
			assertEquals(r, e.reason());
		}
	}

	private interface Call {
		void run() throws EthSourceException;
	}

	private List<EthNetFake.Call> calls(String url, String method) {
		List<EthNetFake.Call> out = new ArrayList<>();
		for (EthNetFake.Call c : net.callsTo(url)) {
			if (c.method.equals(method)) out.add(c);
		}
		return out;
	}

	private String urlA() {
		return cfg.readAEndpoint().url;
	}

	private String urlB() {
		return cfg.readBEndpoint().url;
	}

	@Test
	public void theChainIdIsVerifiedOnBothSourcesBeforeAnyRead()
			throws Exception {
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals("eth_chainId", net.callsTo(urlA()).get(0).method);
		assertEquals("eth_chainId", net.callsTo(urlB()).get(0).method);
		assertEquals(BigInteger.ONE, source.chainId());
		assertEquals(1, calls(urlA(), "eth_chainId").size());
		assertEquals(EthTorIsolation.read(WALLET, cfg.readAEndpoint()),
				net.callsTo(urlA()).get(0).tag);
		assertEquals(2000, source.maxLogRange());
	}

	@Test
	public void aSourceOnAnotherChainStopsEveryReadAndStaysStopped() {
		String typed = "https://rpc.example.org/";
		EthNetFake.Node other = new EthNetFake.Node();
		other.chainId = 5;
		net.on(typed, other);
		cfg = cfg.withReadB(typed);
		reason(EthSourceException.Reason.WRONG_CHAIN, source::head);
		reason(EthSourceException.Reason.WRONG_CHAIN,
				() -> source.balance(ME, BigInteger.TEN));
		reason(EthSourceException.Reason.WRONG_CHAIN, source::chainId);
		assertEquals(1, calls(typed, "eth_chainId").size());
		assertTrue(calls(EthEndpointConfig.defaultReads().get(1).url,
				"eth_chainId").isEmpty());
		assertTrue(calls(EthEndpointConfig.defaultReads().get(2).url,
				"eth_chainId").isEmpty());
	}

	@Test
	public void aBuiltInSourceOnAnotherChainIsLeftOutAndReadsGoOn()
			throws Exception {
		b.chainId = 5;
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(BigInteger.ONE, source.chainId());
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				health.state(cfg.readBEndpoint()));
		assertTrue(calls(urlB(), "eth_blockNumber").isEmpty());
		assertEquals(1, calls(EthEndpointConfig.defaultReads().get(2).url,
				"eth_blockNumber").size());
	}

	@Test
	public void anUnreachableSourceIsReplacedByTheFallbackAndAllDownIsUnreachable()
			throws Exception {
		a.down = true;
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertFalse(calls(EthEndpointConfig.defaultReads().get(2).url, "eth_blockNumber")
				.isEmpty());
		b.down = true;
		f.down = true;
		reason(EthSourceException.Reason.UNREACHABLE, source::head);
		clock.addAndGet(11 * 60_000);
		a.down = false;
		b.down = false;
		assertEquals(BigInteger.valueOf(1000), source.head());
	}

	@Test
	public void theHeadIsTheAgreedLowHead() throws Exception {
		a.head = 1002;
		b.head = 1000;
		assertEquals(BigInteger.valueOf(1000), source.head());
		b.head = 990;
		reason(EthSourceException.Reason.DISAGREE, source::head);
	}

	@Test
	public void theFinalizedBlockIsTheLowerOfBoth() throws Exception {
		a.finalized = 905;
		b.finalized = 900;
		assertEquals(BigInteger.valueOf(900), source.finalizedBlock());
	}

	@Test
	public void balancesAreReadAtTheExplicitBlockAndMustAgree()
			throws Exception {
		assertEquals(BigInteger.valueOf(5), source.balance(ME,
				BigInteger.valueOf(990)));
		for (String url : new String[] {urlA(), urlB()}) {
			EthNetFake.Call c = calls(url, "eth_getBalance").get(0);
			assertEquals("0x3de", c.params.get(1));
		}
		b.balance = BigInteger.valueOf(6);
		reason(EthSourceException.Reason.DISAGREE,
				() -> source.balance(ME, BigInteger.valueOf(990)));
		reason(EthSourceException.Reason.MALFORMED,
				() -> source.balance(ME, BigInteger.ONE.negate()));
		reason(EthSourceException.Reason.MALFORMED,
				() -> source.balance(ME, BigInteger.ONE.shiftLeft(70)));
	}

	@Test
	public void callsWithoutABlockUseTheAgreedLowHead() throws Exception {
		a.head = 1001;
		byte[] r = source.call(DAI, Erc20Calls.balanceOf(ME), null);
		assertEquals(BigInteger.valueOf(7), Abi.decodeUint256(r));
		for (String url : new String[] {urlA(), urlB()}) {
			EthNetFake.Call c = calls(url, "eth_call").get(0);
			assertEquals("0x3e8", c.params.get(1));
		}
		source.call(DAI, Erc20Calls.balanceOf(ME), BigInteger.valueOf(950));
		assertEquals("0x3b6", calls(urlB(), "eth_call").get(1).params.get(1));
		b.tokenBalance = BigInteger.valueOf(8);
		reason(EthSourceException.Reason.DISAGREE,
				() -> source.call(DAI, Erc20Calls.balanceOf(ME), null));
		b.code = "0x6000";
		reason(EthSourceException.Reason.DISAGREE, () -> source.code(DAI));
		a.code = "0x6000";
		assertArrayEquals(new byte[] {0x60, 0x00}, source.code(DAI));
		assertEquals("0x3e8", calls(urlA(), "eth_getCode").get(0).params
				.get(1));
	}

	@Test
	public void noncesAreCheckedAgainstTheEngineUnconsumedCount()
			throws Exception {
		a.pending = 9;
		b.pending = 4;
		a.latest = 4;
		b.latest = 4;
		reason(EthSourceException.Reason.DISAGREE,
				() -> source.nonces(ME, 2));
		EthChainSource.Nonces n = source.nonces(ME, 3);
		assertEquals(BigInteger.valueOf(9), n.pending);
		assertEquals(BigInteger.valueOf(4), n.latestLow);
		assertEquals(BigInteger.valueOf(4), n.latestHigh);
		a.pending = 5;
		a.latest = 5;
		n = source.nonces(ME, 0);
		assertEquals(BigInteger.valueOf(5), n.pending);
		assertEquals(BigInteger.valueOf(4), n.latestLow);
		assertEquals(BigInteger.valueOf(5), n.latestHigh);
		reason(EthSourceException.Reason.MALFORMED,
				() -> source.nonces(ME, -1));
	}

	@Test
	public void feesAreReadAtTheAgreedLowHeadAndRefusedWithoutAgreement()
			throws Exception {
		a.head = 1002;
		EthChainSource.Fees fees = source.fees();
		assertFalse(fees.disagree);
		assertEquals(EthFeeGuard.GWEI.multiply(BigInteger.TEN), fees.baseFee);
		for (String url : new String[] {urlA(), urlB()}) {
			assertEquals("0x3e8", calls(url, "eth_feeHistory").get(0).params
					.get(1));
		}
		EthNetworkSource fresh = new EthNetworkSource(WALLET, () -> cfg,
				() -> health, net, sender, EthFeeGuard.inMemory());
		b.feeHistory = EthNetFake.feeHistoryJson(new long[] {10, 10, 10, 10,
						10, 10, 10, 10, 10, 10, 11},
				new long[] {2, 2, 2, 2, 2, 2, 2, 2, 2, 2},
				new long[] {3, 3, 3, 3, 3, 3, 3, 3, 3, 3});
		reason(EthSourceException.Reason.DISAGREE, fresh::fees);
		assertTrue("a known baseline lets a mismatch through, marked",
				source.fees().disagree);
		a.down = true;
		b.down = true;
		f.down = true;
		reason(EthSourceException.Reason.UNREACHABLE, source::fees);
	}

	@Test
	public void simulationMapsRevertsDisagreementAndOutages()
			throws Exception {
		a.estimate = BigInteger.valueOf(50_000);
		b.estimate = BigInteger.valueOf(60_000);
		assertEquals(BigInteger.valueOf(60_000), source.simulate(ME, DAI,
				BigInteger.ZERO, new byte[] {1}));
		b.callResult = "0x01";
		reason(EthSourceException.Reason.DISAGREE,
				() -> source.simulate(ME, DAI, BigInteger.ZERO, new byte[0]));
		b.callResult = null;
		a.callError = EthCrossCheck.REVERT_CODE;
		a.errorData = "0x08c379a0";
		reason(EthSourceException.Reason.REVERTED,
				() -> source.simulate(ME, DAI, BigInteger.ZERO, new byte[0]));
		a.callError = 0;
		a.errorData = null;
		a.estimateError = -32000;
		b.estimateError = -32000;
		reason(EthSourceException.Reason.UNREACHABLE,
				() -> source.simulate(ME, DAI, BigInteger.ZERO, new byte[0]));
	}

	private static String receipt(byte[] tx, byte[] block, long number) {
		return "{\"transactionHash\":" + hex(tx) + ",\"blockHash\":"
				+ hex(block) + ",\"blockNumber\":" + q(number)
				+ ",\"status\":\"0x0\",\"gasUsed\":" + q(21000)
				+ ",\"effectiveGasPrice\":" + q(3) + ",\"from\":\""
				+ ME.toLowerHex() + "\",\"to\":null,\"logs\":[]}";
	}

	@Test
	public void aReceiptIsAbsentOnlyWhenBothAgreeThereIsNone()
			throws Exception {
		byte[] tx = filled(32, 0x22);
		assertNull(source.receipt(tx));
		a.receipt = receipt(tx, filled(32, 1), 990);
		reason(EthSourceException.Reason.DISAGREE, () -> source.receipt(tx));
		b.receipt = receipt(tx, filled(32, 2), 990);
		reason(EthSourceException.Reason.DISAGREE, () -> source.receipt(tx));
		b.receipt = a.receipt;
		EthChainSource.Receipt r = source.receipt(tx);
		assertEquals(0, r.status);
		assertEquals(BigInteger.valueOf(990), r.blockNumber);
		assertEquals(BigInteger.valueOf(63_000), r.feePaid());
		assertArrayEquals(tx, r.txHash);
		b.down = true;
		f.down = true;
		reason(EthSourceException.Reason.UNREACHABLE, () -> source.receipt(tx));
	}

	private static String log(long block, boolean removed) {
		return "{\"address\":\"" + DAI.toLowerHex() + "\",\"topics\":["
				+ hex(EthTokens.transferTopic()) + ","
				+ hex(Abi.addressWord(DAI)) + "," + hex(Abi.addressWord(ME))
				+ "],\"data\":" + hex(Abi.uint256Word(BigInteger.TEN))
				+ ",\"blockNumber\":" + q(block) + ",\"blockHash\":"
				+ hex(filled(32, 3)) + ",\"transactionHash\":"
				+ hex(filled(32, 4)) + ",\"logIndex\":\"0x0\",\"removed\":"
				+ removed + "}";
	}

	@Test
	public void transferLogsAreSplitByTheSmallerRangeAndCrossChecked()
			throws Exception {
		String typed = "https://rpc.example.org/";
		String builtIn = urlA();
		cfg = cfg.withReadA(typed);
		net.on(typed, b);
		assertEquals(EthEndpoint.LOGS_RANGE_UNKNOWN, source.maxLogRange());
		List<EthAddress> tokens = new ArrayList<>();
		tokens.add(DAI);
		assertTrue(source.transferLogs(tokens, null, ME,
				BigInteger.valueOf(1000), BigInteger.valueOf(1249)).isEmpty());
		for (String url : new String[] {typed, builtIn}) {
			List<EthNetFake.Call> logs = calls(url, "eth_getLogs");
			assertEquals(3, logs.size());
			String[][] want = {{"0x3e8", "0x44b"}, {"0x44c", "0x4af"},
					{"0x4b0", "0x4e1"}};
			for (int i = 0; i < 3; i++) {
				@SuppressWarnings("unchecked")
				Map<String, Object> filter =
						(Map<String, Object>) logs.get(i).params.get(0);
				assertEquals(want[i][0], filter.get("fromBlock"));
				assertEquals(want[i][1], filter.get("toBlock"));
				List<Object> topics = StrictJson.array(filter.get("topics"));
				assertEquals(EthRpc.hex(EthTokens.transferTopic()),
						topics.get(0));
				assertTrue(topics.get(1) == StrictJson.NULL);
				assertEquals(EthRpc.hex(Abi.addressWord(ME)), topics.get(2));
			}
		}
		a.logs = "[" + log(1050, false) + "]";
		reason(EthSourceException.Reason.DISAGREE, () -> source.transferLogs(
				tokens, null, ME, BigInteger.valueOf(1000),
				BigInteger.valueOf(1099)));
		b.logs = a.logs;
		List<EthChainSource.Log> got = source.transferLogs(tokens, null, ME,
				BigInteger.valueOf(1000), BigInteger.valueOf(1099));
		assertEquals(1, got.size());
		assertEquals(BigInteger.valueOf(1050), got.get(0).blockNumber);
		assertEquals(DAI, got.get(0).address);
		a.logs = "[" + log(1050, true) + "]";
		b.logs = a.logs;
		reason(EthSourceException.Reason.MALFORMED, () -> source.transferLogs(
				tokens, null, ME, BigInteger.valueOf(1000),
				BigInteger.valueOf(1099)));
		reason(EthSourceException.Reason.MALFORMED, () -> source.transferLogs(
				tokens, null, ME, BigInteger.valueOf(1100),
				BigInteger.valueOf(1099)));
	}

	@Test
	public void anOwnNodeIsTrustedAloneWithItsOwnRange() throws Exception {
		cfg = EthEndpointConfig.defaults().withOwnNode(OWN, false);
		net.on(cfg.ownNodeEndpoint().url, own);
		own.head = 2000;
		assertEquals(BigInteger.valueOf(2000), source.head());
		assertEquals(EthEndpoint.LOGS_RANGE_OWN_NODE, source.maxLogRange());
		assertTrue(net.callsTo(urlA()).isEmpty());
		assertTrue(net.callsTo(urlB()).isEmpty());
	}

	private static byte[] signed() {
		return new byte[] {2, (byte) 0xf8, 0x01, 0x02, 0x03};
	}

	@Test
	public void anEchoedHashIsAcceptedOverTheSendEndpointWithItsOwnTag() {
		EthChainSource.Broadcast r = source.broadcast(signed());
		assertEquals(EthChainSource.Broadcast.Outcome.ACCEPTED, r.outcome);
		assertArrayEquals(Keccak.hash(signed()), r.echoedHash());
		assertEquals(cfg.sendEndpoint().url, sender.urls.get(0));
		assertTrue(sender.urls.get(0).startsWith(
				EthEndpointConfig.DEFAULT_SEND));
		assertEquals(EthTorIsolation.send(WALLET, cfg.sendEndpoint()),
				sender.tags.get(0));
		assertFalse(sender.tags.get(0).equals(
				EthTorIsolation.read(WALLET, cfg.readAEndpoint())));
		assertTrue(sender.bodies.get(0).contains("eth_sendRawTransaction"));
		assertEquals(1, net.calls.size());
		EthNetFake.Call check = net.calls.get(0);
		assertEquals(cfg.sendEndpoint().url, check.url);
		assertEquals("eth_chainId", check.method);
		assertTrue(check.tag.startsWith(EthTorIsolation.EPHEMERAL_PREFIX));
		assertEquals(EthChainSource.Broadcast.Outcome.ACCEPTED,
				source.broadcast(signed()).outcome);
		assertEquals(1, net.calls.size());
	}

	@Test
	public void aSendEndpointOnAnotherChainIsNeverWrittenTo() {
		send.chainId = 5;
		assertEquals(EthChainSource.Broadcast.Outcome.NOT_SENT,
				source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				health.state(cfg.sendEndpoint()));
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				health.state(EthEndpointConfig.defaultSends().get(1)));
		assertTrue(health.resting(EthEndpointConfig.defaultSends().get(2)));
		net.on(EthEndpointConfig.defaultSends().get(2).url,
				new EthNetFake.Node());
		clock.addAndGet(3_600_000);
		assertEquals(EthChainSource.Broadcast.Outcome.ACCEPTED,
				source.broadcast(signed()).outcome);
		assertEquals(Collections.singletonList(
				EthEndpointConfig.defaultSends().get(2).url), sender.urls);
	}

	@Test
	public void anUnreachableSendEndpointIsCheckedAgainBeforeTheNextSend() {
		send.down = true;
		assertEquals(EthChainSource.Broadcast.Outcome.NOT_SENT,
				source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
		send.down = false;
		assertEquals(EthChainSource.Broadcast.Outcome.ACCEPTED,
				source.broadcast(signed()).outcome);
		assertEquals(1, sender.urls.size());
	}

	@Test
	public void aSendEndpointRunByAReadOperatorIsRefused() {
		assertTrue(source.sendOperatorDistinct());
		cfg = cfg.withSend("https://rpc2.publicnode.com");
		assertFalse(source.sendOperatorDistinct());
		assertEquals(EthChainSource.Broadcast.Outcome.NOT_SENT,
				source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
	}

	@Test
	public void nothingWrittenIsNotSentAndEverythingElseIsUncertain() {
		sender.written = false;
		EthChainSource.Broadcast r = source.broadcast(signed());
		assertEquals(EthChainSource.Broadcast.Outcome.NOT_SENT, r.outcome);
		assertNull(r.echoedHash());
		sender.written = true;
		sender.echo = false;
		assertEquals(EthChainSource.Broadcast.Outcome.UNCERTAIN,
				source.broadcast(signed()).outcome);
		sender.reply = EthNetFake.error(1, -32000, "already known");
		assertEquals(EthChainSource.Broadcast.Outcome.UNCERTAIN,
				source.broadcast(signed()).outcome);
		sender.reply = EthNetFake.error(1, -32000, "nonce too low");
		assertEquals(EthChainSource.Broadcast.Outcome.UNCERTAIN,
				source.broadcast(signed()).outcome);
		sender.reply = EthNetFake.result(1, hex(filled(32, 9)));
		assertEquals(EthChainSource.Broadcast.Outcome.UNCERTAIN,
				source.broadcast(signed()).outcome);
		sender.reply = "{not json";
		assertEquals(EthChainSource.Broadcast.Outcome.UNCERTAIN,
				source.broadcast(signed()).outcome);
		sender.reply = null;
		sender.explode = true;
		assertEquals(EthChainSource.Broadcast.Outcome.UNCERTAIN,
				source.broadcast(signed()).outcome);
	}

	@Test
	public void noSendEndpointMeansNothingIsSent() {
		cfg = EthEndpointConfig.blockedUntilConfirmed();
		assertEquals(EthChainSource.Broadcast.Outcome.NOT_SENT,
				source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
		reason(EthSourceException.Reason.UNREACHABLE, source::head);
		assertEquals(0, source.maxLogRange());
	}

	@Test
	public void pricesUseTheirOwnTagAndOnlyTheTickerUrl() {
		List<String> tags = new ArrayList<>();
		List<String> urls = new ArrayList<>();
		EthPrice.Fetcher fetcher = EthNetworkSource.priceFetcher(WALLET,
				(url, tag) -> {
					urls.add(url);
					tags.add(tag);
					return "{}";
				});
		assertEquals("{}", fetcher.get(EthPrice.BASE_URL + "ETHUSD"));
		assertNull(fetcher.get("https://example.org/"));
		assertEquals(1, urls.size());
		assertEquals(EthTorIsolation.price(WALLET), tags.get(0));
	}
}
