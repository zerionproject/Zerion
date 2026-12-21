package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.junit.After;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nullable;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthGiveWayNowTest {

	private static final long WAIT_SECONDS = 10;
	private static final long SMALL_BOUND_MS = 2_000;
	private static final List<EthEndpoint> R =
			EthEndpointConfig.defaultReads();
	private static final List<EthEndpoint> S =
			EthEndpointConfig.defaultSends();

	private static final class Gate implements EthRpc.Transport {

		final EthNetFake net = new EthNetFake();
		final List<EthRpc.Ask> asks = new CopyOnWriteArrayList<>();
		final List<String> dropped = new CopyOnWriteArrayList<>();
		final AtomicInteger ended = new AtomicInteger();
		final AtomicInteger left = new AtomicInteger();
		final CountDownLatch open = new CountDownLatch(1);
		volatile String stuck = "";
		volatile CountDownLatch entered = new CountDownLatch(0);

		String methods() {
			Set<String> out = new java.util.TreeSet<>();
			for (EthRpc.Ask a : asks) {
				int at = a.body.indexOf("\"method\":\"") + 10;
				out.add(a.body.substring(at, a.body.indexOf('"', at)));
			}
			return out.toString();
		}

		void stick(String method, int requests) {
			entered = new CountDownLatch(requests);
			left.set(requests);
			stuck = method;
		}

		@Nullable
		@Override
		public String post(String url, String body, String isolationTag,
				int maxResponseBody) {
			throw new AssertionError("old path");
		}

		@Override
		public EthRpc.Reply ask(EthRpc.Ask ask) {
			asks.add(ask);
			String method = stuck;
			if (!method.isEmpty() && ask.body.contains("\"" + method + "\"")
					&& left.getAndDecrement() > 0) {
				CountDownLatch end = new CountDownLatch(1);
				TorJsonClient.Stop stop = ask.stop;
				if (stop != null && !stop.add(end::countDown)) {
					end.countDown();
				}
				entered.countDown();
				long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
				try {
					while (end.getCount() > 0 && open.getCount() > 0
							&& System.nanoTime() < until) {
						end.await(5, TimeUnit.MILLISECONDS);
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				if (stop != null && stop.stopped()) {
					ended.incrementAndGet();
					return EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
				}
				if (open.getCount() > 0) {
					return EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
				}
			}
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

	private static final class Sender implements EthRpc.SendTransport {

		final List<String> urls = new CopyOnWriteArrayList<>();
		final List<TorJsonClient.Stop> scopes = new CopyOnWriteArrayList<>();
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch go = new CountDownLatch(1);

		@Override
		public EthRpc.Posted post(String url, String body, String tag,
				int maxResponseBody) {
			urls.add(url);
			TorJsonClient.Stop scope = EthStop.current();
			if (scope != null) scopes.add(scope);
			entered.countDown();
			try {
				if (!go.await(20, TimeUnit.SECONDS)) {
					return new EthRpc.Posted(false, null);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return new EthRpc.Posted(false, null);
			}
			int at = body.indexOf("\"id\":") + 5;
			long id = Long.parseLong(body.substring(at, body.indexOf(',', at)));
			int from = body.indexOf("[\"") + 2;
			String raw = body.substring(from, body.indexOf('"', from));
			return new EthRpc.Posted(true, EthNetFake.result(id,
					EthNetFake.hex(Keccak.hash(EthNetFake.bytes(raw)))));
		}
	}

	private static final class Rig {

		final EthFixture f = new EthFixture();
		final Gate gate = new Gate();
		final Sender sender = new Sender();
		final AtomicLong clock = new AtomicLong(5_000_000);
		final EthEndpointConfig.Health health =
				new EthEndpointConfig.Health(clock::get);
		final EthEndpointConfig cfg = EthEndpointConfig.defaults();
		final EthNetworkSource source;
		final EthWallet wallet;

		Rig(EthTogether.Runner runner) {
			for (EthEndpoint e : R) {
				EthBlockNode node = new EthBlockNode();
				node.weiFrom(0, ETH);
				node.heldFrom(EthTokens.DAI, OWN, 0, BigInteger.valueOf(100));
				node.heldFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
				node.heldFrom(EthTokens.USDC, OWN, 0, BigInteger.ZERO);
				gate.net.on(e.url, node);
			}
			for (EthEndpoint e : S) gate.net.on(e.url, new EthNetFake.Node());
			source = new EthNetworkSource(f.walletId, () -> cfg, () -> health,
					gate, sender, EthFeeGuard.inMemory(), runner);
			wallet = new EthWallet(f.walletId, OWN, source, f.journals, null,
					BigInteger.valueOf(500), f.wall::get, () -> true, runner);
		}

		String stored() {
			EthHistory h = f.journals.readHistory(f.walletId);
			return h == null ? "" : h.serialize();
		}

		Set<String> tags(int from) {
			Set<String> out = new HashSet<>();
			for (EthRpc.Ask a : gate.asks.subList(from, gate.asks.size())) {
				out.add(a.url + " " + a.isolationTag);
			}
			return out;
		}

		void nothingIsHeldAgainstAnySource() {
			assertEquals(0, health.failureCount());
			for (EthEndpoint e : R) assertFalse(health.resting(e));
			assertTrue(gate.dropped.isEmpty());
			assertEquals(EthEndpointConfig.Health.State.OK,
					health.state(R.get(0)));
			assertEquals(EthEndpointConfig.Health.State.OK,
					health.state(R.get(1)));
		}
	}

	private final ExecutorService pool = Executors.newCachedThreadPool();

	@After
	public void stop() {
		pool.shutdownNow();
	}

	private static <T> T done(Future<T> work) throws Exception {
		try {
			return work.get(WAIT_SECONDS, TimeUnit.SECONDS);
		} catch (TimeoutException e) {
			throw new AssertionError("the operation did not end in time");
		}
	}

	private static long since(long startNanos) {
		return (System.nanoTime() - startNanos) / 1_000_000L;
	}

	private static EthTogether.Runner[] runners() {
		return new EthTogether.Runner[] {EthTogether.INLINE,
				EthTogether.threads()};
	}

	@Test
	public void aUserActionStartsAtOnceWhileABackgroundQuestionNeverAnswers()
			throws Exception {
		for (EthTogether.Runner runner : runners()) {
			int pair = runner == EthTogether.INLINE ? 1 : 2;
			Rig r = new Rig(runner);
			assertEquals(ETH, r.wallet.refreshBalances().get(
					WalletBalanceCache.Asset.ETH));
			long reads = r.wallet.readCount();
			Set<String> lanes = r.tags(0);
			r.gate.stick("eth_blockNumber", pair);
			Future<EthWallet.Pass<EthBalances>> read = pool.submit(
					() -> r.wallet.backgroundBalances(-1));
			assertTrue(r.gate.entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
			int before = r.gate.asks.size();
			long start = System.nanoTime();
			byte[] code = r.wallet.code(DEST);
			long took = since(start);
			assertTrue("the user action took " + took + " ms",
					took < SMALL_BOUND_MS);
			assertEquals(2, code.length);
			EthWallet.Pass<EthBalances> pass = done(read);
			assertTrue(pass.gaveWay);
			assertNotNull(pass.value);
			assertTrue(pass.value.allConfirmed());
			assertEquals(ETH, pass.value.get(WalletBalanceCache.Asset.ETH));
			assertTrue(r.wallet.balances().allConfirmed());
			assertEquals(reads, r.wallet.readCount());
			assertEquals(pair, r.gate.ended.get());
			r.nothingIsHeldAgainstAnySource();
			assertTrue(r.gate.asks.size() > before);
			for (EthRpc.Ask a : r.gate.asks.subList(before,
					r.gate.asks.size())) {
				assertNull(a.stop);
			}
			assertTrue(lanes.containsAll(r.tags(before)));
			EthWallet.Pass<EthBalances> later = r.wallet.backgroundBalances(-1);
			assertFalse(later.gaveWay);
			assertEquals(reads + 1, r.wallet.readCount());
			assertTrue(lanes.containsAll(r.tags(before)));
		}
	}

	@Test
	public void aBackgroundScanThatIsEndedForAUserStoresNothingAndRunsLater()
			throws Exception {
		for (EthTogether.Runner runner : runners()) {
			Rig r = new Rig(runner);
			r.wallet.refreshBalances();
			String before = r.stored();
			r.gate.stick("eth_getLogs", 1);
			Future<EthWallet.Pass<EthJournal>> scan = pool.submit(
					() -> r.wallet.backgroundScan(null));
			assertTrue(r.gate.methods(), r.gate.entered.await(WAIT_SECONDS,
					TimeUnit.SECONDS));
			long start = System.nanoTime();
			byte[] code = r.wallet.code(DEST);
			long took = since(start);
			assertTrue("the user action took " + took + " ms",
					took < SMALL_BOUND_MS);
			assertEquals(2, code.length);
			assertTrue(done(scan).gaveWay);
			assertTrue(r.gate.ended.get() >= 1);
			assertEquals(before, r.stored());
			r.nothingIsHeldAgainstAnySource();
			int asked = r.gate.asks.size();
			assertFalse(r.wallet.backgroundScan(null).gaveWay);
			assertTrue(r.gate.asks.size() > asked);
			r.nothingIsHeldAgainstAnySource();
		}
	}

	private static final class Step {

		final AtomicReference<EthGiveWay> way = new AtomicReference<>();
		Future<Object> work;
	}

	private interface Asked {
		Object ask(EthGiveWay way) throws EthSourceException;
	}

	private Step step(Rig r, EthTurn turn, boolean firm, long graceMs,
			Asked asked) {
		Step s = new Step();
		s.work = pool.submit(() -> {
			turn.enterBackground();
			try {
				EthGiveWay way = new EthGiveWay(r.source, turn, firm, true,
						graceMs);
				turn.hold(way);
				s.way.set(way);
				try {
					return asked.ask(way);
				} catch (EthSourceException e) {
					return e.reason();
				}
			} finally {
				turn.exit();
			}
		});
		return s;
	}

	@Test
	public void aFirmStepIsEndedAfterAShortGraceAndNotBefore()
			throws Exception {
		assertEquals(3_000, EthGiveWay.FIRM_GRACE_MS);
		Rig r = new Rig(EthTogether.INLINE);
		r.source.chainId();
		EthTurn turn = new EthTurn();
		r.gate.stick("eth_blockNumber", 1);
		Step s = step(r, turn, true, 400, EthGiveWay::head);
		assertTrue(r.gate.entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
		long start = System.nanoTime();
		turn.enterUser();
		long took = since(start);
		turn.exit();
		assertTrue("ended after " + took + " ms", took >= 350);
		assertTrue("ended after " + took + " ms", took < SMALL_BOUND_MS);
		assertEquals(EthSourceException.Reason.UNREACHABLE, done(s.work));
		assertTrue(s.way.get().gaveWay());
		assertEquals(1, r.gate.ended.get());
		r.nothingIsHeldAgainstAnySource();
	}

	@Test
	public void aFirmStepThatFinishesInsideTheGraceIsNotEnded()
			throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		r.source.chainId();
		EthTurn turn = new EthTurn();
		r.gate.stick("eth_blockNumber", 1);
		Step s = step(r, turn, true, 300, way -> {
			BigInteger head = way.head();
			return head.add(way.finalizedBlock());
		});
		assertTrue(r.gate.entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
		Future<?> user = pool.submit(() -> {
			turn.enterUser();
			turn.exit();
		});
		Thread.sleep(50);
		assertFalse(user.isDone());
		r.gate.open.countDown();
		assertEquals(BigInteger.valueOf(1900), done(s.work));
		done(user);
		Thread.sleep(400);
		assertFalse(s.way.get().gaveWay());
		assertEquals(0, r.gate.ended.get());
	}

	@Test
	public void aStepThatIsNotFirmIsEndedForACallerOnlyWhenItGivesWayToCallers()
			throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		r.source.chainId();
		EthTurn turn = new EthTurn();
		r.gate.stick("eth_blockNumber", 1);
		AtomicReference<EthGiveWay> held = new AtomicReference<>();
		Future<Object> work = pool.submit(() -> {
			turn.enterBackground();
			try {
				EthGiveWay way = new EthGiveWay(r.source, turn, false, false);
				turn.hold(way);
				held.set(way);
				return way.head();
			} finally {
				turn.exit();
			}
		});
		assertTrue(r.gate.entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
		Future<?> caller = pool.submit(() -> {
			turn.enterCaller();
			turn.exit();
		});
		Thread.sleep(150);
		assertFalse(caller.isDone());
		assertFalse(held.get().gaveWay());
		r.gate.open.countDown();
		assertEquals(BigInteger.valueOf(1000), done(work));
		done(caller);
		assertEquals(0, r.gate.ended.get());

		Rig q = new Rig(EthTogether.INLINE);
		q.source.chainId();
		EthTurn other = new EthTurn();
		q.gate.stick("eth_blockNumber", 1);
		Step s = step(q, other, false, EthGiveWay.FIRM_GRACE_MS,
				EthGiveWay::head);
		assertTrue(q.gate.entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
		long start = System.nanoTime();
		other.enterCaller();
		long took = since(start);
		other.exit();
		assertTrue("the caller waited " + took + " ms",
				took < SMALL_BOUND_MS);
		assertEquals(EthSourceException.Reason.UNREACHABLE, done(s.work));
		assertTrue(s.way.get().gaveWay());
		q.nothingIsHeldAgainstAnySource();
	}

	@Test
	public void aBroadcastIsNeverEndedForAWaitingUser() throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		r.source.chainId();
		EthTurn turn = new EthTurn();
		byte[] signed = {2, (byte) 0xf8, 0x01, 0x02, 0x03, 0x7f};
		Step s = step(r, turn, false, EthGiveWay.FIRM_GRACE_MS,
				way -> way.broadcast(signed));
		assertTrue(r.sender.entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
		int checks = r.gate.asks.size();
		Future<?> user = pool.submit(() -> {
			turn.enterUser();
			turn.exit();
		});
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
		while (!s.way.get().gaveWay() && System.nanoTime() < end) {
			Thread.sleep(2);
		}
		assertTrue(s.way.get().gaveWay());
		Thread.sleep(100);
		assertFalse(s.work.isDone());
		assertFalse(user.isDone());
		r.sender.go.countDown();
		Object result = done(s.work);
		assertTrue(result instanceof EthChainSource.Broadcast);
		assertEquals(EthChainSource.Broadcast.Outcome.ACCEPTED,
				((EthChainSource.Broadcast) result).outcome);
		done(user);
		assertEquals(1, r.sender.urls.size());
		assertTrue(r.sender.scopes.isEmpty());
		List<EthRpc.Ask> probes = new ArrayList<>(r.gate.asks);
		assertTrue(checks > 0);
		for (EthRpc.Ask a : probes) {
			if (a.url.equals(S.get(0).url)) assertNull(a.stop);
		}
		assertEquals(0, r.gate.ended.get());
	}

	@Test
	public void theHolderOfTheTurnIsToldOnceByEachWaitingUserOrCaller()
			throws Exception {
		EthTurn turn = new EthTurn();
		List<Boolean> told = new CopyOnWriteArrayList<>();
		CountDownLatch holding = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> holder = pool.submit(() -> {
			turn.enterBackground();
			try {
				EthTurn.Holder h = told::add;
				turn.hold(h);
				assertTrue(turn.heldBy(h));
				holding.countDown();
				release.await(WAIT_SECONDS, TimeUnit.SECONDS);
			} finally {
				turn.exit();
			}
			return null;
		});
		assertTrue(holding.await(WAIT_SECONDS, TimeUnit.SECONDS));
		Future<?> background = pool.submit(() -> {
			turn.enterBackground();
			turn.exit();
		});
		Thread.sleep(100);
		assertTrue(told.isEmpty());
		Future<?> caller = pool.submit(() -> {
			turn.enterCaller();
			turn.exit();
		});
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
		while (told.size() < 1 && System.nanoTime() < end) Thread.sleep(2);
		Future<?> user = pool.submit(() -> {
			turn.enterUser();
			turn.exit();
		});
		while (told.size() < 2 && System.nanoTime() < end) Thread.sleep(2);
		Thread.sleep(100);
		assertEquals(2, told.size());
		assertFalse(told.get(0));
		assertTrue(told.get(1));
		assertFalse(user.isDone());
		release.countDown();
		done(holder);
		done(user);
		done(caller);
		done(background);
		turn.enterUser();
		turn.exit();
		assertEquals(2, told.size());
		assertFalse(turn.heldBy(told::add));
	}
}
