package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.StrictJson;

import org.junit.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthSendFailoverTest {

	private static final String WALLET = "wallet-send-0123";
	private static final List<EthEndpoint> R =
			EthEndpointConfig.defaultReads();
	private static final List<EthEndpoint> S =
			EthEndpointConfig.defaultSends();
	private static final EthChainSource.Broadcast.Outcome ACCEPTED =
			EthChainSource.Broadcast.Outcome.ACCEPTED;
	private static final EthChainSource.Broadcast.Outcome UNCERTAIN =
			EthChainSource.Broadcast.Outcome.UNCERTAIN;
	private static final EthChainSource.Broadcast.Outcome NOT_SENT =
			EthChainSource.Broadcast.Outcome.NOT_SENT;

	private enum Does { ECHO, NOT_WRITTEN, SILENT, ERROR, ERROR_400, OTHER_HASH,
		GARBAGE, THROWS }

	private final class Sender implements EthRpc.SendTransport {

		final Map<String, Does> does = new HashMap<>();
		final List<String> urls = new ArrayList<>();
		final List<String> tags = new ArrayList<>();
		final List<byte[]> raws = new ArrayList<>();
		final List<Long> budgets = new ArrayList<>();
		Does otherwise = Does.ECHO;
		long stepMs;

		@Override
		public EthRpc.Posted post(String url, String body, String tag,
				int maxResponseBody) {
			throw new AssertionError("a broadcast without a budget");
		}

		@Override
		public EthRpc.Posted post(String url, String body, String tag,
				int maxResponseBody, long budgetMs) {
			urls.add(url);
			tags.add(tag);
			budgets.add(budgetMs);
			clock.addAndGet(stepMs);
			long id;
			byte[] raw;
			try {
				Map<String, Object> req = StrictJson.object(
						StrictJson.parse(body));
				assertEquals("eth_sendRawTransaction", req.get("method"));
				id = ((BigDecimal) req.get("id")).longValueExact();
				List<Object> params = StrictJson.array(req.get("params"));
				assertEquals(1, params.size());
				raw = EthNetFake.bytes(StrictJson.string(params.get(0)));
			} catch (Exception e) {
				throw new AssertionError(e);
			}
			raws.add(raw);
			Does d = does.containsKey(url) ? does.get(url) : otherwise;
			switch (d) {
				case NOT_WRITTEN:
					return new EthRpc.Posted(false, null);
				case SILENT:
					return new EthRpc.Posted(true, null);
				case ERROR:
					return new EthRpc.Posted(true, EthNetFake.error(id,
							-32000, "already known"));
				case ERROR_400:
					return new EthRpc.Posted(true, "{\"jsonrpc\": \"2.0\", "
							+ "\"error\": {\"code\": -32602, \"message\": "
							+ "\"no\"}, \"id\": " + id + "}", 400);
				case OTHER_HASH:
					return new EthRpc.Posted(true, EthNetFake.result(id,
							EthNetFake.hex(EthNetFake.filled(32, 9))));
				case GARBAGE:
					return new EthRpc.Posted(true, "{not json");
				case THROWS:
					throw new IllegalStateException("transport");
				default:
					return new EthRpc.Posted(true, EthNetFake.result(id,
							EthNetFake.hex(Keccak.hash(raw))));
			}
		}
	}

	private final AtomicLong clock = new AtomicLong(7_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);
	private EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthNetFake net = new EthNetFake();
	private final Map<String, EthNetFake.Node> nodes = new HashMap<>();
	private final Sender sender = new Sender();
	private List<EthEndpoint> apart = Collections.emptyList();
	private final EthNetworkSource source = new EthNetworkSource(WALLET,
			() -> cfg, () -> health, net, sender, EthFeeGuard.inMemory(),
			EthTogether.INLINE, EthTogether.NOT_LATER, () -> apart);

	public EthSendFailoverTest() {
		for (EthEndpoint e : R) node(e.url);
		for (EthEndpoint e : S) node(e.url);
	}

	private EthNetFake.Node node(String url) {
		EthNetFake.Node n = nodes.get(url);
		if (n == null) {
			n = new EthNetFake.Node();
			nodes.put(url, n);
			net.on(url, n);
		}
		return n;
	}

	private static byte[] signed() {
		return new byte[] {2, (byte) 0xf8, 0x01, 0x02, 0x03, 0x7f};
	}

	private static List<String> urls(EthEndpoint... list) {
		List<String> out = new ArrayList<>();
		for (EthEndpoint e : list) out.add(e.url);
		return out;
	}

	private void sameBytesEverywhere(byte[] signed) {
		assertFalse(sender.raws.isEmpty());
		for (byte[] raw : sender.raws) assertArrayEquals(signed, raw);
	}

	private int chainChecks(EthEndpoint e) {
		int c = 0;
		for (EthNetFake.Call call : net.callsTo(e.url)) {
			if (call.method.equals("eth_chainId")) c++;
		}
		return c;
	}

	@Test
	public void theFirstNodeIsEnoughWhenItEchoesTheHash() {
		byte[] signed = signed();
		EthChainSource.Broadcast b = source.broadcast(signed);
		assertEquals(ACCEPTED, b.outcome);
		assertArrayEquals(Keccak.hash(signed), b.echoedHash());
		assertEquals(urls(S.get(0)), sender.urls);
		sameBytesEverywhere(signed);
		assertEquals(EthTorIsolation.send(WALLET, S.get(0)),
				sender.tags.get(0));
		assertEquals(Long.valueOf(EthNetworkSource.SEND_BUDGET_MS),
				sender.budgets.get(0));
		assertArrayEquals(signed(), signed);
	}

	@Test
	public void aNodeThatWasNotWrittenToIsFollowedByTheNextWithTheSameBytes() {
		sender.does.put(S.get(0).url, Does.NOT_WRITTEN);
		byte[] signed = signed();
		EthChainSource.Broadcast b = source.broadcast(signed);
		assertEquals(ACCEPTED, b.outcome);
		assertArrayEquals(Keccak.hash(signed), b.echoedHash());
		assertEquals(urls(S.get(0), S.get(1)), sender.urls);
		sameBytesEverywhere(signed);
		assertNotEquals(sender.tags.get(0), sender.tags.get(1));
		assertEquals(EthTorIsolation.send(WALLET, S.get(1)),
				sender.tags.get(1));
		assertTrue(health.resting(S.get(0)));
		assertTrue(health.usable(S.get(1)));
	}

	@Test
	public void writtenWithoutAnEchoIsUncertainAndTheNextNodeStillGetsIt() {
		sender.does.put(S.get(0).url, Does.SILENT);
		byte[] signed = signed();
		EthChainSource.Broadcast b = source.broadcast(signed);
		assertEquals(ACCEPTED, b.outcome);
		assertEquals(urls(S.get(0), S.get(1)), sender.urls);
		sameBytesEverywhere(signed);
		sender.urls.clear();
		sender.otherwise = Does.SILENT;
		clock.addAndGet(3_600_000);
		b = source.broadcast(signed);
		assertEquals(UNCERTAIN, b.outcome);
		assertNull(b.echoedHash());
		assertEquals(urls(S.get(0), S.get(1), S.get(2)), sender.urls);
		sameBytesEverywhere(signed);
	}

	@Test
	public void nothingWrittenAnywhereIsNotSentAndStopsAfterThreeNodes() {
		sender.otherwise = Does.NOT_WRITTEN;
		byte[] signed = signed();
		EthChainSource.Broadcast b = source.broadcast(signed);
		assertEquals(NOT_SENT, b.outcome);
		assertNull(b.echoedHash());
		assertEquals(urls(S.get(0), S.get(1), S.get(2)), sender.urls);
		sameBytesEverywhere(signed);
		sender.urls.clear();
		b = source.broadcast(signed);
		assertEquals(NOT_SENT, b.outcome);
		assertEquals(3, sender.urls.size());
		assertEquals(3, new java.util.HashSet<>(sender.urls).size());
		assertEquals(3, S.size());
	}

	@Test
	public void everyMixOfAnswersGivesTheRightResult() {
		Does[][] rounds = {
				{Does.NOT_WRITTEN, Does.SILENT, Does.NOT_WRITTEN},
				{Does.SILENT, Does.NOT_WRITTEN, Does.NOT_WRITTEN},
				{Does.NOT_WRITTEN, Does.NOT_WRITTEN, Does.ERROR},
				{Does.OTHER_HASH, Does.GARBAGE, Does.ERROR_400},
				{Does.THROWS, Does.NOT_WRITTEN, Does.NOT_WRITTEN},
				{Does.NOT_WRITTEN, Does.NOT_WRITTEN, Does.NOT_WRITTEN},
				{Does.SILENT, Does.ERROR, Does.ECHO},
				{Does.NOT_WRITTEN, Does.THROWS, Does.ECHO},
				{Does.ERROR_400, Does.ECHO, Does.NOT_WRITTEN}};
		EthChainSource.Broadcast.Outcome[] want = {UNCERTAIN, UNCERTAIN,
				UNCERTAIN, UNCERTAIN, UNCERTAIN, NOT_SENT, ACCEPTED, ACCEPTED,
				ACCEPTED};
		int[] asked = {3, 3, 3, 3, 3, 3, 3, 3, 2};
		for (int i = 0; i < rounds.length; i++) {
			EthEndpointConfig.Health h =
					new EthEndpointConfig.Health(clock::get);
			Sender s = new Sender();
			for (int j = 0; j < 3; j++) s.does.put(S.get(j).url, rounds[i][j]);
			EthNetworkSource fresh = new EthNetworkSource(WALLET, () -> cfg,
					() -> h, net, s, EthFeeGuard.inMemory());
			byte[] signed = signed();
			EthChainSource.Broadcast b = fresh.broadcast(signed);
			assertEquals("round " + i, want[i], b.outcome);
			assertEquals("round " + i, asked[i], s.urls.size());
			for (byte[] raw : s.raws) assertArrayEquals(signed, raw);
			assertEquals(want[i] == ACCEPTED, b.echoedHash() != null);
		}
	}

	@Test
	public void anErrorAnswerUnderStatus400IsAnAnswerOfTheNode() {
		sender.does.put(S.get(0).url, Does.ERROR_400);
		sender.does.put(S.get(1).url, Does.NOT_WRITTEN);
		sender.does.put(S.get(2).url, Does.NOT_WRITTEN);
		assertEquals(UNCERTAIN, source.broadcast(signed()).outcome);
		assertTrue(health.usable(S.get(0)));
		assertTrue(health.resting(S.get(1)));
		assertEquals(S.get(0), source.sendEndpoint());
	}

	@Test
	public void aTypedSendNodeIsUsedAlone() {
		String typed = "https://send.example.org/";
		cfg = cfg.withSend(typed);
		node(typed);
		sender.otherwise = Does.NOT_WRITTEN;
		assertEquals(NOT_SENT, source.broadcast(signed()).outcome);
		assertEquals(Collections.singletonList(typed), sender.urls);
		sender.otherwise = Does.SILENT;
		clock.addAndGet(60_000);
		assertEquals(UNCERTAIN, source.broadcast(signed()).outcome);
		sender.otherwise = Does.ECHO;
		clock.addAndGet(120_000);
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(Arrays.asList(typed, typed, typed), sender.urls);
		for (EthEndpoint e : S) assertEquals(0, chainChecks(e));
	}

	@Test
	public void aNodeRunByAReadSourceInUseIsLeftOut() {
		cfg = cfg.withReadA("https://rpc2.mevblocker.io/");
		node("https://rpc2.mevblocker.io/");
		sender.otherwise = Does.NOT_WRITTEN;
		assertTrue(source.sendOperatorDistinct());
		assertEquals(NOT_SENT, source.broadcast(signed()).outcome);
		assertEquals(urls(S.get(0), S.get(2)), sender.urls);
		assertEquals(0, chainChecks(S.get(1)));
	}

	@Test
	public void aTypedNodeOfAReadOperatorIsRefusedAndNothingIsWritten() {
		cfg = cfg.withSend("https://rpc2.publicnode.com/");
		assertFalse(source.sendOperatorDistinct());
		assertNull(source.sendEndpoint());
		assertEquals(NOT_SENT, source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
		assertTrue(net.calls.isEmpty());
	}

	@Test
	public void builtInNodesOfAnOperatorThatMustStayApartAreLeftOut() {
		apart = Collections.singletonList(EthEndpoint.parse(
				"https://thor.flashbots.net/", EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN));
		assertEquals(S.get(1), source.sendEndpoint());
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(urls(S.get(1)), sender.urls);
		assertEquals(0, chainChecks(S.get(0)));
	}

	@Test
	public void theChainIsCheckedBeforeWritingAndNotAgainForTwoMinutes() {
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(1, chainChecks(S.get(0)));
		EthNetFake.Call check = net.calls.get(0);
		assertEquals(S.get(0).url, check.url);
		assertTrue(check.tag.startsWith(EthTorIsolation.EPHEMERAL_PREFIX));
		assertEquals(1, net.calls.size());
		clock.addAndGet(EthNetworkSource.SEND_CHECK_FRESH_MS);
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(1, chainChecks(S.get(0)));
		clock.addAndGet(EthNetworkSource.SEND_CHECK_FRESH_MS);
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(1, chainChecks(S.get(0)));
		clock.addAndGet(EthNetworkSource.SEND_CHECK_FRESH_MS + 1);
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(2, chainChecks(S.get(0)));
		for (EthNetFake.Call c : net.calls) {
			assertEquals("eth_chainId", c.method);
		}
	}

	@Test
	public void aNodeOnAnotherChainOrOutOfReachIsNeverWrittenTo() {
		node(S.get(0).url).chainId = 5;
		node(S.get(1).url).down = true;
		byte[] signed = signed();
		assertEquals(ACCEPTED, source.broadcast(signed).outcome);
		assertEquals(urls(S.get(2)), sender.urls);
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				health.state(S.get(0)));
		assertTrue(health.resting(S.get(1)));
		clock.addAndGet(3_600_000);
		node(S.get(1).url).down = false;
		sender.urls.clear();
		assertEquals(ACCEPTED, source.broadcast(signed).outcome);
		assertEquals(urls(S.get(1)), sender.urls);
		assertEquals(1, chainChecks(S.get(0)));
	}

	@Test
	public void aBuiltInSendNodeOnAnotherChainIsSkippedAndTheNextGetsTheSameBytes()
			throws Exception {
		node(S.get(0).url).chainId = 5;
		byte[] signed = signed();
		EthChainSource.Broadcast b = source.broadcast(signed);
		assertEquals(ACCEPTED, b.outcome);
		assertArrayEquals(Keccak.hash(signed), b.echoedHash());
		assertEquals(urls(S.get(1)), sender.urls);
		sameBytesEverywhere(signed);
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				health.state(S.get(0)));
		node(S.get(0).url).chainId = 1;
		clock.addAndGet(3_600_000);
		sender.urls.clear();
		assertEquals(S.get(1).url, source.sendEndpoint().url);
		assertEquals(ACCEPTED, source.broadcast(signed).outcome);
		assertEquals(urls(S.get(1)), sender.urls);
		sameBytesEverywhere(signed);
		assertEquals(1, chainChecks(S.get(0)));
		assertEquals(BigInteger.valueOf(1000), source.head());
	}

	@Test
	public void aBuiltInSendNodeIsLeftOutOnceItsOperatorServedAReadOfThisWallet()
			throws Exception {
		EthEndpointConfig builtIn = cfg;
		String typed = "https://rpc2.mevblocker.io/";
		assertTrue(EthEndpoint.parse(typed, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN)
				.sameOperator(S.get(1)));
		cfg = cfg.withReadA(typed);
		node(typed);
		assertEquals(BigInteger.valueOf(1000), source.head());
		cfg = builtIn;
		assertEquals(urls(R.get(0), R.get(1)),
				urls(cfg.readPlan(health).sources.toArray(
						new EthEndpoint[0])));
		sender.otherwise = Does.NOT_WRITTEN;
		byte[] signed = signed();
		assertEquals(NOT_SENT, source.broadcast(signed).outcome);
		assertEquals(urls(S.get(0), S.get(2)), sender.urls);
		sameBytesEverywhere(signed);
		assertEquals(0, chainChecks(S.get(1)));
	}

	@Test
	public void aSendNodeOnAnotherChainNeverStopsReads() throws Exception {
		for (EthEndpoint e : S) node(e.url).chainId = 5;
		assertEquals(NOT_SENT, source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
		for (EthEndpoint e : S) {
			assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
					health.state(e));
		}
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(R.get(0), R.get(1)),
				urls(cfg.readPlan(health).sources.toArray(
						new EthEndpoint[0])));
	}

	@Test
	public void theBudgetEndsTheRound() {
		sender.otherwise = Does.NOT_WRITTEN;
		sender.stepMs = 35_000;
		assertEquals(NOT_SENT, source.broadcast(signed()).outcome);
		assertEquals(urls(S.get(0), S.get(1)), sender.urls);
		assertEquals(Arrays.asList(60_000L, 25_000L), sender.budgets);
	}

	@Test
	public void aNodeThatFailedGetsANewCircuitAndComesBackAfterItsRest() {
		sender.does.put(S.get(0).url, Does.NOT_WRITTEN);
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		String first = sender.tags.get(0);
		assertEquals(S.get(1), source.sendEndpoint());
		sender.urls.clear();
		sender.tags.clear();
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(urls(S.get(1)), sender.urls);
		clock.addAndGet(30_000);
		assertEquals(S.get(0), source.sendEndpoint());
		sender.does.clear();
		sender.urls.clear();
		sender.tags.clear();
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(urls(S.get(0)), sender.urls);
		assertNotEquals(first, sender.tags.get(0));
		assertEquals(2, chainChecks(S.get(0)));
	}

	@Test
	public void whenEveryNodeRestsTheOneThatComesBackSoonestIsNamed() {
		for (int i = S.size() - 1; i >= 0; i--) {
			health.markUnreachable(S.get(i));
			clock.addAndGet(1_000);
		}
		assertTrue(source.sendOperatorDistinct());
		EthEndpoint named = source.sendEndpoint();
		assertNotNull(named);
		assertEquals(S.get(2).url, named.url);
		assertEquals(ACCEPTED, source.broadcast(signed()).outcome);
		assertEquals(urls(S.get(2)), sender.urls);
	}

	@Test
	public void noSettingsMeansNothingIsSent() {
		cfg = EthEndpointConfig.blockedUntilConfirmed();
		assertFalse(source.sendOperatorDistinct());
		assertNull(source.sendEndpoint());
		assertEquals(NOT_SENT, source.broadcast(signed()).outcome);
		assertTrue(sender.urls.isEmpty());
	}
}
