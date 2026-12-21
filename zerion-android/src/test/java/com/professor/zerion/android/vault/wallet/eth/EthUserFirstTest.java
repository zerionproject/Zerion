package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.After;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class EthUserFirstTest {

	private static final long WAIT_SECONDS = 10;

	private static final class Rig {

		final EthFixture f = new EthFixture();
		final EthGatedSource gated = new EthGatedSource(f.source);
		final EthWallet wallet;

		Rig(EthTogether.Runner runner) {
			wallet = new EthWallet(f.walletId, OWN, gated, f.journals, null,
					BigInteger.valueOf(500), f.wall::get, () -> true, runner);
			f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
					OWN, BigInteger.valueOf(700), EthNetFake.filled(32, 7), 3,
					640));
			f.source.tokenBalance(EthTokens.DAI, OWN,
					BigInteger.valueOf(700));
			f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
			f.source.tokenBalance(EthTokens.USDC, OWN, BigInteger.ZERO);
		}

		String stored() {
			EthHistory h = f.journals.readHistory(f.walletId);
			return h == null ? "" : h.serialize();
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

	private static final class User<T> {

		final Thread thread;
		final AtomicReference<T> value = new AtomicReference<>();
		final AtomicReference<Throwable> failure = new AtomicReference<>();

		User(Callable<T> action) {
			thread = new Thread(() -> {
				try {
					value.set(action.call());
				} catch (Throwable t) {
					failure.set(t);
				}
			});
			thread.setDaemon(true);
			thread.start();
		}

		void awaitWaiting() throws InterruptedException {
			long end = System.nanoTime()
					+ TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
			while (thread.getState() != Thread.State.WAITING) {
				if (System.nanoTime() > end || !thread.isAlive()) {
					throw new AssertionError(
							"the user action never had to wait");
				}
				Thread.sleep(2);
			}
		}

		T result() throws Exception {
			thread.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
			if (thread.isAlive()) {
				throw new AssertionError(
						"the user action waited for the background work");
			}
			Throwable t = failure.get();
			if (t != null) throw new AssertionError(t);
			return value.get();
		}
	}

	private static EthWallet.SendRequest request(Rig r) {
		return r.f.eth(ETH.divide(BigInteger.TEN));
	}

	@Test
	public void aReviewDuringABackgroundScanGoesFirstAndTheScanRunsLater()
			throws Exception {
		Rig r = new Rig(EthTogether.threads());
		Rig calm = new Rig(EthTogether.threads());
		r.wallet.refreshBalances();
		calm.wallet.refreshBalances();
		String before = r.stored();
		EthGatedSource.Hold hold = r.gated.hold("logs");
		Future<EthWallet.Pass<EthJournal>> scan = pool.submit(
				() -> r.wallet.backgroundScan(null));
		assertTrue(hold.awaitEntered());
		User<EthSendPlan> user = new User<>(
				() -> r.wallet.prepare(request(r), null, "USD"));
		user.awaitWaiting();
		hold.release();
		EthSendPlan plan = user.result();
		assertNotNull(plan);
		assertTrue(done(scan).gaveWay);
		int asked = r.gated.count("logs");
		assertTrue(asked <= 2);
		assertEquals(before, r.stored());
		assertTrue(r.wallet.balances().allConfirmed());

		assertFalse(done(pool.submit(
				() -> r.wallet.backgroundScan(null))).gaveWay);
		assertTrue(r.gated.count("logs") > asked + 2);
		assertFalse(calm.wallet.backgroundScan(null).gaveWay);
		assertNotEquals(before, r.stored());
		assertEquals(calm.stored(), r.stored());
		assertEquals(calm.wallet.history().size(), r.wallet.history().size());
	}

	@Test
	public void aBalanceReadThatGivesWayLeavesTheBalancesConfirmed()
			throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		r.wallet.refreshBalances();
		long reads = r.wallet.readCount();
		assertNotNull(r.wallet.takeFreshHead());
		EthGatedSource.Hold hold = r.gated.hold("chainId");
		Future<EthWallet.Pass<EthBalances>> read = pool.submit(
				() -> r.wallet.backgroundBalances(-1));
		assertTrue(hold.awaitEntered());
		User<BigInteger> user = new User<>(
				() -> r.wallet.maxEth(null, false, false));
		user.awaitWaiting();
		hold.release();
		assertTrue(user.result().signum() > 0);
		EthWallet.Pass<EthBalances> pass = done(read);
		assertTrue(pass.gaveWay);
		assertNotNull(pass.value);
		assertTrue(pass.value.allConfirmed());
		assertEquals(ETH, pass.value.get(WalletBalanceCache.Asset.ETH));
		assertTrue(r.wallet.balances().allConfirmed());
		assertEquals(reads, r.wallet.readCount());
		assertEquals(2, r.gated.count("balance"));
	}

	@Test
	public void aFailedBalanceReadStillMarksTheBalancesUnconfirmed() {
		Rig r = new Rig(EthTogether.INLINE);
		r.wallet.refreshBalances();
		r.gated.fail.put("head", EthSourceException.Reason.UNREACHABLE);
		EthWallet.Pass<EthBalances> pass = r.wallet.backgroundBalances(-1);
		assertFalse(pass.gaveWay);
		assertNotNull(pass.value);
		assertFalse(pass.value.allConfirmed());
		assertFalse(r.wallet.refreshedNow());
	}

	@Test
	public void afterThreeGiveWaysInARowABackgroundStepFinishes()
			throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		r.wallet.refreshBalances();
		String before = r.stored();
		for (int i = 0; i < EthWallet.YIELDS_BEFORE_FIRM; i++) {
			EthGatedSource.Hold hold = r.gated.hold("logs");
			Future<EthWallet.Pass<EthJournal>> scan = pool.submit(
					() -> r.wallet.backgroundScan(null));
			assertTrue(hold.awaitEntered());
			User<BigInteger> user = new User<>(
					() -> r.wallet.maxEth(null, false, false));
			user.awaitWaiting();
			hold.release();
			assertTrue(done(scan).gaveWay);
			user.result();
			assertEquals(before, r.stored());
		}
		EthGatedSource.Hold hold = r.gated.hold("logs");
		Future<EthWallet.Pass<EthJournal>> scan = pool.submit(
				() -> r.wallet.backgroundScan(null));
		assertTrue(hold.awaitEntered());
		User<BigInteger> user = new User<>(
				() -> r.wallet.maxEth(null, false, false));
		user.awaitWaiting();
		hold.release();
		assertFalse(done(scan).gaveWay);
		user.result();
		assertNotEquals(before, r.stored());
	}

	@Test
	public void aTrackingStepThatGivesWayWritesNothingAndIsDoneLater()
			throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		r.wallet.refreshBalances();
		EthSendPlan plan = r.wallet.prepare(request(r), null, "USD");
		byte[] hash = r.wallet.send(r.f.gate, r.f.gate.authorize(plan, null),
				plan).txHashes().get(0);
		r.f.source.receipt(hash, 1, 995, (byte) 2, Collections.emptyList());
		String journal = r.f.journal().serialize();
		int receipts = r.gated.count("receipt");
		EthGatedSource.Hold hold = r.gated.hold("head");
		Future<EthWallet.Pass<EthJournal>> track = pool.submit(
				() -> r.wallet.backgroundTrack());
		assertTrue(hold.awaitEntered());
		User<BigInteger> user = new User<>(
				() -> r.wallet.maxEth(null, false, false));
		user.awaitWaiting();
		hold.release();
		user.result();
		assertTrue(done(track).gaveWay);
		assertEquals(receipts, r.gated.count("receipt"));
		assertEquals(journal, r.f.journal().serialize());
		assertEquals(EthJournal.State.SENT, r.f.journal().find(hash).state);
		assertEquals(1, r.f.source.broadcasts.size());

		assertFalse(r.wallet.backgroundTrack().gaveWay);
		assertNotEquals(EthJournal.State.SENT,
				r.f.journal().find(hash).state);
		assertEquals(1, r.f.source.broadcasts.size());
	}

	@Test
	public void aRefreshAskedWhileAReadRunsJoinsItAndReadsOnlyOnce()
			throws Exception {
		Rig r = new Rig(EthTogether.INLINE);
		EthGatedSource.Hold hold = r.gated.hold("head");
		Future<EthWallet.Pass<EthBalances>> first = pool.submit(
				() -> r.wallet.backgroundBalances(-1));
		assertTrue(hold.awaitEntered());
		User<EthBalances> second = new User<>(r.wallet::refreshBalances);
		second.awaitWaiting();
		hold.release();
		assertFalse(done(first).gaveWay);
		assertEquals(ETH, second.result().get(WalletBalanceCache.Asset.ETH));
		assertEquals(1, r.wallet.readCount());
		assertEquals(1, r.gated.count("head"));
	}
}
