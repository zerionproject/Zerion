package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthReadFailoverTest {

	private static final String WALLET = "wallet-failover-1";
	private static final EthAddress ME = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
	private static final EthAddress DAI = EthAddress.parse(
			"0x6B175474E89094C44Da98b954EedeAC495271d0F");
	private static final List<EthEndpoint> R =
			EthEndpointConfig.defaultReads();
	private static final String TYPED_A = "https://rpc.example.org/";
	private static final String TYPED_B = "https://rpc.example.net/";
	private static final String OWN =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545/";
	private static final EthEndpointConfig.Health.State WRONG_CHAIN =
			EthEndpointConfig.Health.State.WRONG_CHAIN;

	private interface Read {
		void run(EthNetworkSource s) throws Exception;
	}

	private final class Wire implements EthRpc.Transport {

		final List<EthRpc.Ask> asks = new ArrayList<>();
		final List<String> dropped = new ArrayList<>();
		final Map<String, EthRpc.Detail> failing = new HashMap<>();
		final Set<String> stalling = new HashSet<>();
		final Map<String, Long> slow = new HashMap<>();
		long stepMs;

		@Nullable
		@Override
		public String post(String url, String body, String isolationTag,
				int maxResponseBody) {
			return net.post(url, body, isolationTag, maxResponseBody);
		}

		@Override
		public EthRpc.Reply ask(EthRpc.Ask ask) {
			asks.add(ask);
			clock.addAndGet(stepMs);
			if (stalling.contains(ask.url)) {
				long own = EthRpc.limits(ask.mode, ask.url, ask.budgetMs)
						.connectMs;
				clock.addAndGet(ask.budgetMs > 0
						? Math.min(own, ask.budgetMs) : own);
				return EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
			}
			Long wait = slow.get(ask.url);
			if (wait != null) clock.addAndGet(wait);
			EthRpc.Detail d = failing.get(ask.url);
			if (d != null) return EthRpc.Reply.failed(d);
			String r = net.post(ask.url, ask.body, ask.isolationTag,
					ask.maxResponseBody);
			return r == null ? EthRpc.Reply.failed(EthRpc.Detail.CONNECT)
					: EthRpc.Reply.answered(r, EthRpc.HTTP_OK);
		}

		@Override
		public void drop(String url, String isolationTag) {
			dropped.add(url);
		}
	}

	private final AtomicLong clock = new AtomicLong(3_000_000);
	private EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);
	private EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthNetFake.Node[] n = new EthNetFake.Node[R.size()];
	private final EthNetFake net = new EthNetFake();
	private final Wire wire = new Wire();
	private final List<Runnable> queued = new ArrayList<>();
	private EthNetworkSource source;

	public EthReadFailoverTest() {
		for (int i = 0; i < n.length; i++) {
			n[i] = new EthNetFake.Node();
			net.on(R.get(i).url, n[i]);
		}
		fresh();
	}

	private void fresh() {
		health = new EthEndpointConfig.Health(clock::get);
		source = new EthNetworkSource(WALLET, () -> cfg, () -> health, wire,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory(), EthTogether.INLINE, queued::add,
				Collections::emptyList);
	}

	private EthNetFake.Node other(String url, long chainId) {
		EthNetFake.Node node = new EthNetFake.Node();
		node.chainId = chainId;
		net.on(url, node);
		return node;
	}

	private int asked(String method) {
		int c = 0;
		for (EthNetFake.Call call : net.calls) {
			if (call.method.equals(method)) c++;
		}
		return c;
	}

	private int count(int source, String method) {
		int c = 0;
		for (EthNetFake.Call call : net.callsTo(R.get(source).url)) {
			if (call.method.equals(method)) c++;
		}
		return c;
	}

	private List<String> pair() {
		List<String> out = new ArrayList<>();
		for (EthEndpoint e : cfg.readPlan(health).sources) out.add(e.url);
		return out;
	}

	private static List<String> urls(int... sources) {
		List<String> out = new ArrayList<>();
		for (int i : sources) out.add(R.get(i).url);
		return out;
	}

	private void reason(EthSourceException.Reason want, Read read) {
		try {
			read.run(source);
			fail();
		} catch (EthSourceException e) {
			assertEquals(want, e.reason());
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private static List<Read> everyRead() {
		List<Read> all = new ArrayList<>();
		all.add(s -> assertEquals(BigInteger.valueOf(1000), s.head()));
		all.add(s -> assertEquals(BigInteger.valueOf(900),
				s.finalizedBlock()));
		all.add(s -> assertEquals(BigInteger.valueOf(5),
				s.balance(ME, BigInteger.valueOf(990))));
		all.add(s -> assertEquals(BigInteger.valueOf(7), Abi.decodeUint256(
				s.call(DAI, Erc20Calls.balanceOf(ME), null))));
		all.add(s -> assertEquals(0, s.code(DAI).length));
		all.add(s -> assertEquals(BigInteger.valueOf(4),
				s.nonces(ME, 0).pending));
		all.add(s -> assertFalse(s.fees().disagree));
		all.add(s -> assertNull(s.receipt(EthNetFake.filled(32, 0x22))));
		all.add(s -> assertEquals(1_700_000_000L,
				s.blockTime(BigInteger.valueOf(990))));
		all.add(s -> assertEquals(BigInteger.valueOf(50_000), s.simulate(ME,
				DAI, BigInteger.ZERO, new byte[] {1})));
		all.add(s -> assertTrue(s.transferLogs(
				Collections.singletonList(DAI), null, ME,
				BigInteger.valueOf(1000), BigInteger.valueOf(1099))
				.isEmpty()));
		return all;
	}

	@Test
	public void aFailedSourceIsReplacedInsideTheSameRead() throws Exception {
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(0, 1), pair());
		n[0].down = true;
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertTrue(health.resting(R.get(0)));
		assertTrue(health.usable(R.get(1)));
		assertEquals(urls(1, 2), pair());
		assertEquals(1, count(2, "eth_chainId"));
		assertEquals(1, count(2, "eth_blockNumber"));
		assertEquals(2, count(0, "eth_blockNumber"));
		assertEquals(3, count(1, "eth_blockNumber"));
		assertEquals(0, net.callsTo(R.get(3).url).size());
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(2, count(0, "eth_blockNumber"));
	}

	@Test
	public void everyReadIsAnsweredWhenASourceIsDownFromTheStart()
			throws Exception {
		n[0].down = true;
		for (Read read : everyRead()) {
			fresh();
			read.run(source);
			assertTrue(health.resting(R.get(0)));
			assertEquals(urls(1, 2), pair());
		}
	}

	@Test
	public void everyReadIsAnsweredWhenASourceStopsAfterTheChainCheck()
			throws Exception {
		for (EthRpc.Detail d : new EthRpc.Detail[] {EthRpc.Detail.CONNECT,
				EthRpc.Detail.TIMEOUT, EthRpc.Detail.LIMITED,
				EthRpc.Detail.TROUBLE, EthRpc.Detail.BAD_ANSWER}) {
			for (Read read : everyRead()) {
				fresh();
				wire.failing.clear();
				source.chainId();
				assertEquals(urls(0, 1), pair());
				wire.failing.put(R.get(1).url, d);
				read.run(source);
				assertTrue(health.resting(R.get(1)));
				assertEquals(urls(0, 2), pair());
				clock.addAndGet(3_600_000);
			}
		}
	}

	@Test
	public void aDisagreementIsReportedAndNeverAskedElsewhere() {
		n[1].balance = BigInteger.valueOf(6);
		n[1].code = "0x6000";
		reason(EthSourceException.Reason.DISAGREE,
				s -> s.balance(ME, BigInteger.valueOf(990)));
		reason(EthSourceException.Reason.DISAGREE, s -> s.code(DAI));
		n[1].head = 900;
		reason(EthSourceException.Reason.DISAGREE, EthNetworkSource::head);
		assertEquals(0, health.failureCount());
		assertEquals(urls(0, 1), pair());
		assertEquals(1, count(0, "eth_getBalance"));
		assertEquals(1, count(1, "eth_getBalance"));
		for (int i = 2; i < R.size(); i++) {
			assertTrue(net.callsTo(R.get(i).url).isEmpty());
		}
	}

	@Test
	public void aRevertIsReportedAndNeverAskedElsewhere() {
		n[0].callError = EthCrossCheck.REVERT_CODE;
		n[0].errorData = "0x08c379a0";
		reason(EthSourceException.Reason.REVERTED, s -> s.simulate(ME, DAI,
				BigInteger.ZERO, new byte[0]));
		assertEquals(0, health.failureCount());
		assertTrue(net.callsTo(R.get(2).url).isEmpty());
	}

	@Test
	public void anErrorAnswerFromBothIsNotHeldAgainstEitherSource() {
		n[0].estimateError = -32000;
		n[1].estimateError = -32000;
		reason(EthSourceException.Reason.UNREACHABLE, s -> s.simulate(ME,
				DAI, BigInteger.ZERO, new byte[0]));
		assertEquals(0, health.failureCount());
		assertEquals(urls(0, 1), pair());
		assertTrue(net.callsTo(R.get(2).url).isEmpty());
	}

	private void refuses(int source, String method, long code,
			String message) {
		EthNetFake.Node node = n[source];
		net.on(R.get(source).url, (m, params, id) -> m.equals(method)
				? EthNetFake.error(id, code, message)
				: node.reply(m, params, id));
	}

	@Test
	public void aSourceThatRefusesWhatTheOtherAnswersIsRestedAndReplacedInTheSameRead()
			throws Exception {
		source.chainId();
		refuses(1, "eth_feeHistory", -32601,
				"the method eth_feeHistory does not exist/is not available");
		assertFalse(source.fees().disagree);
		assertTrue(health.resting(R.get(1)));
		assertEquals(EthEndpointConfig.Health.REST_MS[0],
				health.restEndsAt(R.get(1)) - clock.get());
		assertEquals(1, health.failureCount());
		assertEquals(urls(0, 2), pair());
		assertEquals(1, count(1, "eth_feeHistory"));
		assertEquals(1, count(2, "eth_feeHistory"));
		assertTrue(wire.dropped.isEmpty());
	}

	@Test
	public void aLimitSentAsAnErrorAnswerRestsTheSourceAMinuteAndMovesItToANewCircuit()
			throws Exception {
		String[] texts = {"Rate limit exceeded", "Too Many Requests",
				"daily request limit reached", "over quota",
				"you are being throttled", "exceeded capacity", "nope"};
		long[] codes = {-32005, -32000, -32000, -32000, -32000, -32000, 429};
		for (int i = 0; i < texts.length; i++) {
			fresh();
			wire.dropped.clear();
			source.chainId();
			refuses(0, "eth_getBalance", codes[i], texts[i]);
			assertEquals(BigInteger.valueOf(5),
					source.balance(ME, BigInteger.valueOf(990)));
			assertTrue(texts[i], health.restEndsAt(R.get(0)) - clock.get()
					>= EthEndpointConfig.Health.LIMITED_REST_MS);
			assertEquals(urls(1, 2), pair());
			assertEquals(Collections.singletonList(R.get(0).url),
					wire.dropped);
			assertEquals(1, health.failureCount());
			clock.addAndGet(3_600_000);
		}
	}

	@Test
	public void aRefusalInsideSeveralQuestionsAtOnceIsPlannedAroundToo()
			throws Exception {
		List<EthChainSource.Query> questions = Arrays.asList(
				EthChainSource.Query.balance(ME, BigInteger.valueOf(990)),
				EthChainSource.Query.code(DAI, BigInteger.valueOf(990)));
		source.chainId();
		refuses(0, "eth_getCode", -32601, "method not available");
		List<EthChainSource.Answer> got = source.readAll(questions);
		assertEquals(BigInteger.valueOf(5), got.get(0).number());
		assertEquals(0, got.get(1).bytes().length);
		assertTrue(health.resting(R.get(0)));
		assertEquals(urls(1, 2), pair());
		assertEquals(1, health.failureCount());
	}

	@Test
	public void whatBothSourcesRefuseIsAnAnswerAboutTheQuestion()
			throws Exception {
		source.chainId();
		refuses(0, "eth_getBalance", -32000, "header not found");
		refuses(1, "eth_getBalance", -32005, "rate limit exceeded");
		reason(EthSourceException.Reason.UNREACHABLE,
				s -> s.balance(ME, BigInteger.valueOf(990)));
		assertEquals(0, health.failureCount());
		assertEquals(urls(0, 1), pair());
		assertTrue(net.callsTo(R.get(2).url).isEmpty());
		assertTrue(wire.dropped.isEmpty());
		assertEquals(1, count(0, "eth_getBalance"));
		assertEquals(1, count(1, "eth_getBalance"));
	}

	@Test
	public void aRevertFromOneSourceAloneIsNotHeldAgainstIt() throws Exception {
		source.chainId();
		n[0].callError = EthCrossCheck.REVERT_CODE;
		n[0].errorData = "0x08c379a0";
		try {
			source.call(DAI, Erc20Calls.balanceOf(ME), null);
			fail();
		} catch (EthSourceException e) {
			assertNotEquals(EthSourceException.Reason.WRONG_CHAIN, e.reason());
		}
		assertEquals(0, health.failureCount());
		assertEquals(urls(0, 1), pair());
		assertTrue(net.callsTo(R.get(2).url).isEmpty());
		assertEquals(1, count(0, "eth_call"));
		assertEquals(1, count(1, "eth_call"));
	}

	private long theOnionIsInUse() throws Exception {
		for (int i : new int[] {0, 2, 3, 4}) health.markUnreachable(R.get(i));
		assertTrue(R.get(5).onion);
		assertEquals(urls(1, 5), pair());
		assertEquals(BigInteger.valueOf(1000), source.head());
		clock.addAndGet(3_600_000);
		assertEquals(urls(1, 5), pair());
		return health.failureCount();
	}

	@Test
	public void aDeadOnionIsRestedAndAnotherSourceAnswersInsideTheSameRead()
			throws Exception {
		long failures = theOnionIsInUse();
		wire.stalling.add(R.get(5).url);
		long start = clock.get();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(EthRpc.CONNECT_ONION_MS, clock.get() - start);
		assertTrue(EthNetworkSource.SMALL_BUDGET_MS - EthRpc.CONNECT_ONION_MS
				>= EthRpc.SMALL_ANSWER_MS);
		assertTrue(health.resting(R.get(5)));
		assertTrue(health.usable(R.get(1)));
		assertEquals(failures + 1, health.failureCount());
		assertFalse(pair().contains(R.get(5).url));
		assertEquals(Collections.singletonList(R.get(5).url), wire.dropped);
	}

	@Test
	public void aSourceWaitedOnForMostOfTheBudgetIsRestedWhenTheBudgetEnds()
			throws Exception {
		long failures = theOnionIsInUse();
		wire.slow.put(R.get(1).url, 12_000L);
		wire.stalling.add(R.get(5).url);
		long start = clock.get();
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		assertEquals(EthNetworkSource.SMALL_BUDGET_MS, clock.get() - start);
		assertTrue(health.resting(R.get(5)));
		assertTrue(health.usable(R.get(1)));
		assertEquals(failures + 1, health.failureCount());
		assertEquals(Collections.singletonList(R.get(5).url), wire.dropped);
		wire.slow.clear();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertFalse(pair().contains(R.get(5).url));
	}

	@Test
	public void aSourceThatHadLittleTimeWhenTheBudgetEndedIsNotBlamed()
			throws Exception {
		long failures = theOnionIsInUse();
		wire.slow.put(R.get(1).url, EthNetworkSource.SMALL_BUDGET_MS
				- EthRpc.BLAME_AFTER_MS + 1);
		wire.stalling.add(R.get(5).url);
		long start = clock.get();
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		assertEquals(EthNetworkSource.SMALL_BUDGET_MS, clock.get() - start);
		assertTrue(health.usable(R.get(5)));
		assertTrue(health.usable(R.get(1)));
		assertEquals(failures, health.failureCount());
		assertTrue(wire.dropped.isEmpty());
		assertEquals(urls(1, 5), pair());
	}

	@Test
	public void anOwnNodeThatStallsIsMarkedAndTheNextReadDoesNotWaitForIt()
			throws Exception {
		cfg = cfg.withOwnNode(OWN, false);
		EthEndpoint own = cfg.ownNodeEndpoint();
		other(own.url, 1);
		assertEquals(BigInteger.valueOf(1000), source.head());
		wire.stalling.add(own.url);
		long start = clock.get();
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		assertEquals(EthRpc.CONNECT_ONION_MS, clock.get() - start);
		assertTrue(health.resting(own));
		assertEquals(1, health.failureCount());
		int asked = wire.asks.size();
		start = clock.get();
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		reason(EthSourceException.Reason.UNREACHABLE,
				s -> s.balance(ME, BigInteger.valueOf(990)));
		for (EthChainSource.Answer a : source.readAll(Collections.singletonList(
				EthChainSource.Query.balance(ME, BigInteger.valueOf(990))))) {
			assertEquals(EthSourceException.Reason.UNREACHABLE,
					a.failure().reason());
		}
		assertEquals(asked, wire.asks.size());
		assertEquals(start, clock.get());
		for (EthEndpoint e : R) assertTrue(net.callsTo(e.url).isEmpty());
		clock.addAndGet(EthEndpointConfig.Health.REST_MS[0]);
		wire.stalling.clear();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertTrue(wire.asks.size() > asked);
		for (EthEndpoint e : R) assertTrue(net.callsTo(e.url).isEmpty());
	}

	@Test
	public void aFailureRecordedByAnotherQuestionWhileThisOneGotReadyIsPlannedAround()
			throws Exception {
		AtomicBoolean once = new AtomicBoolean();
		source = new EthNetworkSource(WALLET, () -> cfg, () -> health, wire,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory(), EthTogether.INLINE, task -> {
					if (once.compareAndSet(false, true)) {
						health.markUnreachable(R.get(1));
					}
				}, Collections::emptyList);
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertTrue(once.get());
		assertEquals(urls(0, 2), pair());
		assertEquals(0, count(1, "eth_blockNumber"));
		assertEquals(1, count(0, "eth_blockNumber"));
		assertEquals(1, count(2, "eth_blockNumber"));
		assertEquals(1, health.failureCount());

		once.set(false);
		health = new EthEndpointConfig.Health(clock::get);
		List<EthChainSource.Answer> got = source.readAll(
				Collections.singletonList(EthChainSource.Query.balance(ME,
						BigInteger.valueOf(990))));
		assertTrue(once.get());
		assertEquals(BigInteger.valueOf(5), got.get(0).number());
		assertEquals(urls(0, 2), pair());
	}

	@Test
	public void troubleOnThePhoneIsNotHeldAgainstAnySource() throws Exception {
		source.chainId();
		wire.failing.put(R.get(0).url, EthRpc.Detail.LOCAL);
		wire.failing.put(R.get(1).url, EthRpc.Detail.LOCAL);
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		assertEquals(0, health.failureCount());
		assertEquals(urls(0, 1), pair());
		assertTrue(net.callsTo(R.get(2).url).isEmpty());
		assertEquals(4, wire.asks.size());
	}

	@Test
	public void oneReadPlansAtMostTwoMoreTimes() {
		EthNetFake.Handler half = (method, params, id) ->
				method.equals("eth_chainId") ? EthNetFake.result(id,
						EthNetFake.q(1)) : null;
		int[] halves = {0, 1, 2, 4};
		for (int i : halves) net.on(R.get(i).url, half);
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		for (int i : halves) {
			assertEquals(1, count(i, "eth_chainId"));
			assertEquals(1, count(i, "eth_blockNumber"));
			assertTrue(health.resting(R.get(i)));
		}
		assertEquals(2, count(3, "eth_blockNumber"));
		assertTrue(health.usable(R.get(3)));
		assertTrue(net.callsTo(R.get(5).url).isEmpty());
		assertEquals(4, health.failureCount());
		assertEquals(urls(3, 5), pair());
	}

	@Test
	public void theBudgetOfOneReadIsRespected() throws Exception {
		source.chainId();
		int verified = wire.asks.size();
		wire.stepMs = 15_000;
		wire.failing.put(R.get(0).url, EthRpc.Detail.TIMEOUT);
		long start = clock.get();
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		assertEquals(30_000, clock.get() - start);
		assertEquals(verified + 2, wire.asks.size());
		assertEquals(EthNetworkSource.SMALL_BUDGET_MS,
				wire.asks.get(verified).budgetMs);
		assertEquals(EthNetworkSource.SMALL_BUDGET_MS - 15_000,
				wire.asks.get(verified + 1).budgetMs);
		assertTrue(net.callsTo(R.get(2).url).isEmpty());
		assertTrue(health.resting(R.get(0)));
		assertTrue(health.usable(R.get(1)));
	}

	@Test
	public void aSpentBudgetAsksNothingMoreAndBlamesNoOne() throws Exception {
		source.chainId();
		wire.stepMs = 11_000;
		wire.failing.put(R.get(0).url, EthRpc.Detail.TIMEOUT);
		long start = clock.get();
		reason(EthSourceException.Reason.UNREACHABLE, EthNetworkSource::head);
		assertTrue(clock.get() - start <= 33_000);
		for (EthRpc.Ask a : wire.asks) {
			assertTrue(a.budgetMs <= EthNetworkSource.SMALL_BUDGET_MS);
		}
		assertTrue(health.resting(R.get(0)));
		for (int i = 1; i < R.size(); i++) {
			assertTrue(health.usable(R.get(i)));
		}
		assertEquals(1, health.failureCount());
	}

	@Test
	public void aLimitedSourceRestsAtLeastAMinuteAndTheReadGoesOn()
			throws Exception {
		source.chainId();
		wire.failing.put(R.get(0).url, EthRpc.Detail.LIMITED);
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertTrue(health.restEndsAt(R.get(0)) - clock.get() >= 60_000);
		assertEquals(Collections.singletonList(R.get(0).url), wire.dropped);
	}

	@Test
	public void aTimeoutMovesOnlyThatSourceToANewCircuit() throws Exception {
		source.chainId();
		String before0 = wire.asks.get(0).isolationTag;
		String before1 = wire.asks.get(1).isolationTag;
		assertEquals(EthTorIsolation.read(WALLET, R.get(0)), before0);
		assertEquals(EthTorIsolation.read(WALLET, R.get(1)), before1);
		wire.failing.put(R.get(0).url, EthRpc.Detail.TIMEOUT);
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(Collections.singletonList(R.get(0).url), wire.dropped);
		wire.failing.clear();
		clock.addAndGet(3_600_000);
		health.markUnreachable(R.get(2));
		assertEquals(BigInteger.valueOf(1000), source.head());
		String after0 = null;
		String after1 = null;
		for (EthRpc.Ask a : wire.asks) {
			if (a.url.equals(R.get(0).url)) after0 = a.isolationTag;
			if (a.url.equals(R.get(1).url)) after1 = a.isolationTag;
		}
		assertNotEquals(before0, after0);
		assertEquals(before1, after1);
	}

	@Test
	public void readAllAnswersEachQuestionOnItsOwn() throws Exception {
		List<EthChainSource.Query> questions = Arrays.asList(
				EthChainSource.Query.balance(ME, BigInteger.valueOf(990)),
				EthChainSource.Query.call(DAI, Erc20Calls.balanceOf(ME),
						BigInteger.valueOf(990)),
				EthChainSource.Query.code(DAI, BigInteger.valueOf(990)));
		source.chainId();
		wire.failing.put(R.get(0).url, EthRpc.Detail.CONNECT);
		List<EthChainSource.Answer> got = source.readAll(questions);
		assertEquals(BigInteger.valueOf(5), got.get(0).number());
		assertEquals(BigInteger.valueOf(7),
				Abi.decodeUint256(got.get(1).bytes()));
		assertEquals(0, got.get(2).bytes().length);
		assertEquals(urls(1, 2), pair());
		n[2].balance = BigInteger.valueOf(6);
		got = source.readAll(questions);
		assertEquals(EthSourceException.Reason.DISAGREE,
				got.get(0).failure().reason());
		assertEquals(BigInteger.valueOf(7),
				Abi.decodeUint256(got.get(1).bytes()));
		assertEquals(0, got.get(2).bytes().length);
		assertTrue(net.callsTo(R.get(3).url).isEmpty());
		n[2].balance = BigInteger.valueOf(5);
		wire.failing.put(R.get(1).url, EthRpc.Detail.LOCAL);
		got = source.readAll(questions);
		for (EthChainSource.Answer a : got) {
			assertEquals(EthSourceException.Reason.UNREACHABLE,
					a.failure().reason());
		}
		assertEquals(urls(1, 2), pair());
	}

	@Test
	public void standbysAreCheckedInTheBackgroundAndNotTooOften()
			throws Exception {
		source.head();
		assertEquals(1, queued.size());
		int before = net.calls.size();
		int asked = wire.asks.size();
		queued.remove(0).run();
		List<EthNetFake.Call> checks = net.calls.subList(before,
				net.calls.size());
		assertEquals(2, checks.size());
		assertEquals(R.get(2).url, checks.get(0).url);
		assertEquals(R.get(3).url, checks.get(1).url);
		for (EthNetFake.Call c : checks) {
			assertEquals("eth_chainId", c.method);
			assertTrue(c.params.isEmpty());
			assertTrue(c.tag.startsWith(EthTorIsolation.EPHEMERAL_PREFIX));
			assertFalse(c.body.toLowerCase(java.util.Locale.ROOT).contains(
					ME.toLowerHex().substring(2)));
		}
		assertNotEquals(checks.get(0).tag, checks.get(1).tag);
		assertEquals(EthRpc.Mode.PROBE, wire.asks.get(asked).mode);
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(R.get(2)));
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.state(R.get(3)));
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				health.state(R.get(4)));
		source.head();
		clock.addAndGet(EthNetworkSource.STANDBY_LOOK_MS);
		source.head();
		clock.addAndGet(EthEndpointConfig.Health.STANDBY_EVERY_MS
				- EthNetworkSource.STANDBY_LOOK_MS - 1);
		source.head();
		assertTrue(queued.isEmpty());
		clock.addAndGet(EthNetworkSource.STANDBY_LOOK_MS);
		source.head();
		assertEquals(1, queued.size());
		health.retire();
		before = net.calls.size();
		queued.remove(0).run();
		assertEquals(before, net.calls.size());
	}

	@Test
	public void aFailoverLandsOnAStandbyThatWasSeenWorking() throws Exception {
		source.head();
		n[2].down = true;
		queued.remove(0).run();
		assertTrue(health.resting(R.get(2)));
		n[2].down = false;
		n[0].down = true;
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(1, 3), pair());
		assertEquals(0, count(2, "eth_blockNumber"));
	}

	@Test
	public void theLogRangeFollowsThePairInUse() throws Exception {
		assertEquals(2000, source.maxLogRange());
		health.markUnreachable(R.get(0));
		assertEquals(2000, source.maxLogRange());
		health.markUnreachable(R.get(2));
		assertEquals(urls(1, 3), pair());
		assertEquals(1000, source.maxLogRange());
		health.markUnreachable(R.get(3));
		assertEquals(25, source.maxLogRange());
		health.markUnreachable(R.get(4));
		assertEquals(urls(1, 5), pair());
		assertEquals(100, source.maxLogRange());
		assertTrue(source.transferLogs(Collections.singletonList(DAI), null,
				ME, BigInteger.valueOf(1000), BigInteger.valueOf(1099))
				.isEmpty());
		assertEquals(1, count(1, "eth_getLogs"));
		assertEquals(1, count(5, "eth_getLogs"));
		assertEquals(BigInteger.valueOf(1000), source.head());
	}

	@Test
	public void aBuiltInSourceOnAnotherChainIsSetAsideAndTheNextPairAnswers()
			throws Exception {
		n[1].chainId = 5;
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(WRONG_CHAIN, health.state(R.get(1)));
		assertEquals(urls(0, 2), pair());
		assertEquals(1, count(0, "eth_blockNumber"));
		assertEquals(1, count(2, "eth_blockNumber"));
		n[1].chainId = 1;
		clock.addAndGet(3_600_000);
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(BigInteger.valueOf(5),
				source.balance(ME, BigInteger.valueOf(990)));
		assertEquals(urls(0, 2), pair());
		assertEquals(WRONG_CHAIN, health.state(R.get(1)));
		assertEquals(1, net.callsTo(R.get(1).url).size());
		assertEquals("eth_chainId",
				net.callsTo(R.get(1).url).get(0).method);
		EthNodeStatus status = EthSourcePool.status(cfg, health,
				Collections.emptyList());
		assertEquals(2, status.answering);
		for (EthNodeStatus.Line line : status.reads) {
			assertNotEquals(R.get(1).url, line.endpoint.url);
		}
	}

	@Test
	public void aBuiltInStandbyOnAnotherChainIsNeverPickedAndReadsGoOn()
			throws Exception {
		source.head();
		n[2].chainId = 5;
		queued.remove(0).run();
		assertEquals(WRONG_CHAIN, health.state(R.get(2)));
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(0, 1), pair());
		wire.failing.put(R.get(1).url, EthRpc.Detail.CONNECT);
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(0, 3), pair());
		n[2].chainId = 1;
		clock.addAndGet(3_600_000);
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertFalse(pair().contains(R.get(2).url));
		assertEquals(0, count(2, "eth_blockNumber"));
		assertEquals(1, count(2, "eth_chainId"));
		health = health.successor();
		wire.failing.clear();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(0, 1), pair());
	}

	@Test
	public void twoBuiltInSourcesOnAnotherChainAreBothSetAsideInOneRead()
			throws Exception {
		n[0].chainId = 5;
		n[1].chainId = 5;
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(urls(2, 3), pair());
		assertEquals(WRONG_CHAIN, health.state(R.get(0)));
		assertEquals(WRONG_CHAIN, health.state(R.get(1)));
		assertEquals(0, count(0, "eth_blockNumber"));
		assertEquals(0, count(1, "eth_blockNumber"));
	}

	@Test
	public void aTypedSourceOnAnotherChainStillStopsEveryRead()
			throws Exception {
		EthNetFake.Node typed = other(TYPED_A, 5);
		cfg = EthEndpointConfig.defaults().withReadA(TYPED_A);
		fresh();
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		assertEquals(WRONG_CHAIN, health.state(cfg.readAEndpoint()));
		reason(EthSourceException.Reason.WRONG_CHAIN,
				s -> s.balance(ME, BigInteger.valueOf(990)));
		typed.chainId = 1;
		clock.addAndGet(3_600_000);
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		assertEquals(0, asked("eth_blockNumber"));
		assertEquals(0, asked("eth_getBalance"));
		health = health.successor();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(Arrays.asList(TYPED_A, R.get(0).url), pair());
	}

	@Test
	public void aTypedStandbyOnAnotherChainStillStopsEveryRead()
			throws Exception {
		other(TYPED_A, 1);
		other(TYPED_B, 5);
		cfg = EthEndpointConfig.defaults().withReadA(TYPED_A)
				.withReadB(TYPED_B);
		fresh();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(Arrays.asList(TYPED_A, R.get(0).url), pair());
		queued.remove(0).run();
		assertEquals(WRONG_CHAIN, health.state(cfg.readBEndpoint()));
		int before = asked("eth_blockNumber");
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		clock.addAndGet(3_600_000);
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		assertEquals(before, asked("eth_blockNumber"));
	}

	@Test
	public void theOwnNodeOnAnotherChainStillStopsEveryRead()
			throws Exception {
		EthNetFake.Node own = other(OWN, 5);
		cfg = EthEndpointConfig.defaults().withOwnNode(OWN, false);
		fresh();
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		assertEquals(WRONG_CHAIN, health.state(cfg.ownNodeEndpoint()));
		own.chainId = 1;
		clock.addAndGet(3_600_000);
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		own.chainId = 5;
		cfg = EthEndpointConfig.defaults().withOwnNode(OWN, true);
		fresh();
		reason(EthSourceException.Reason.WRONG_CHAIN, EthNetworkSource::head);
		reason(EthSourceException.Reason.WRONG_CHAIN,
				s -> s.balance(ME, BigInteger.valueOf(990)));
		assertEquals(0, asked("eth_blockNumber"));
		assertEquals(0, asked("eth_getBalance"));
		own.chainId = 1;
		health = health.successor();
		assertEquals(BigInteger.valueOf(1000), source.head());
	}

	@Test
	public void aBuiltInPartnerOfTheOwnNodeOnAnotherChainIsReplaced()
			throws Exception {
		other(OWN, 1);
		n[0].chainId = 5;
		cfg = EthEndpointConfig.defaults().withOwnNode(OWN, true);
		fresh();
		assertEquals(BigInteger.valueOf(1000), source.head());
		assertEquals(Arrays.asList(OWN, R.get(1).url), pair());
		assertEquals(WRONG_CHAIN, health.state(R.get(0)));
		assertEquals(0, count(0, "eth_blockNumber"));
	}
}
