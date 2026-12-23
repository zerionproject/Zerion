package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.junit.After;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EthRebroadcastGivesWayTest {

	private static final long WAIT_SECONDS = 10;
	private static final long UNENDABLE_MS = 1_500;

	private final EthFixture f = new EthFixture();
	private final ExecutorService pool = Executors.newCachedThreadPool();
	private final AtomicInteger nonceReads = new AtomicInteger();
	private final List<Boolean> nonceReadEndable = new CopyOnWriteArrayList<>();
	private final List<Boolean> broadcastEndable = new CopyOnWriteArrayList<>();
	private final CountDownLatch entered = new CountDownLatch(1);
	private volatile int stickAt = -1;

	private final EthChainSource watched = (EthChainSource) Proxy.newProxyInstance(
			EthChainSource.class.getClassLoader(),
			new Class<?>[]{EthChainSource.class}, (proxy, method, args) -> {
				TorJsonClient.Stop scope = EthStop.current();
				if ("broadcast".equals(method.getName())) {
					broadcastEndable.add(scope != null);
				}
				if ("nonces".equals(method.getName())
						&& nonceReads.incrementAndGet() == stickAt) {
					nonceReadEndable.add(scope != null);
					entered.countDown();
					long until = System.nanoTime() + (scope == null
							? TimeUnit.MILLISECONDS.toNanos(UNENDABLE_MS)
							: TimeUnit.SECONDS.toNanos(WAIT_SECONDS));
					while (System.nanoTime() < until
							&& (scope == null || !scope.stopped())) {
						Thread.sleep(2);
					}
					if (scope != null && scope.stopped()) {
						throw new EthSourceException(
								EthSourceException.Reason.UNREACHABLE);
					}
				}
				try {
					synchronized (f.source) {
						return method.invoke(f.source, args);
					}
				} catch (InvocationTargetException e) {
					throw e.getCause();
				}
			});

	public EthRebroadcastGivesWayTest() {
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDC, OWN, BigInteger.ZERO);
	}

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

	private EthWallet wallet() {
		return new EthWallet(f.walletId, OWN, watched, f.journals, null,
				BigInteger.valueOf(500), f.wall::get, () -> true,
				EthTogether.INLINE);
	}

	private byte[] signedButNotSent(EthWallet wallet) throws Exception {
		EthSendPlan plan = wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)),
				null, "USD");
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		f.store.failAfter = f.store.writes + 1;
		byte[] hash = wallet.send(f.gate, auth, plan).txHashes().get(0);
		f.store.failAfter = -1;
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);
		assertEquals(1, f.source.broadcasts.size());
		return hash;
	}

	@Test
	public void theNonceReadBeforeASendAgainIsEndedForAUserAction()
			throws Exception {
		EthWallet wallet = wallet();
		byte[] hash = signedButNotSent(wallet);
		broadcastEndable.clear();
		nonceReads.set(0);
		stickAt = 2;
		Future<EthWallet.Pass<EthJournal>> track = pool.submit(
				() -> wallet.backgroundTrack());
		assertTrue("the send again reads the nonces itself",
				entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
		Thread user = new Thread(() -> {
			try {
				wallet.maxEth(null, false, false);
			} catch (EthWalletException ignored) {
			}
		});
		user.setDaemon(true);
		user.start();
		EthWallet.Pass<EthJournal> pass = done(track);
		user.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
		assertFalse(user.isAlive());
		stickAt = -1;
		assertEquals(1, nonceReadEndable.size());
		assertTrue("the nonce read can be ended for a user action",
				nonceReadEndable.get(0));
		assertTrue(pass.gaveWay);
		assertEquals("nothing was sent in the step that gave way", 1,
				f.source.broadcasts.size());
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);

		assertFalse(wallet.backgroundTrack().gaveWay);
		assertEquals(2, f.source.broadcasts.size());
		assertArrayEquals("the same signed bytes are sent",
				f.source.broadcasts.get(0), f.source.broadcasts.get(1));
		assertArrayEquals(hash, Keccak.hash(f.source.broadcasts.get(1)));
		assertEquals(EthJournal.State.SENT, f.journal().find(hash).state);
		assertEquals(1, broadcastEndable.size());
		assertFalse("the broadcast itself can never be ended",
				broadcastEndable.get(0));
		wallet.backgroundTrack();
		assertEquals(2, f.source.broadcasts.size());
	}

	@Test
	public void aSendAgainByTheUsersOwnRefreshReadsAndSendsAsBefore()
			throws Exception {
		EthWallet wallet = wallet();
		byte[] hash = signedButNotSent(wallet);
		broadcastEndable.clear();
		wallet.poll();
		assertEquals(2, f.source.broadcasts.size());
		assertArrayEquals(f.source.broadcasts.get(0),
				f.source.broadcasts.get(1));
		assertEquals(EthJournal.State.SENT, f.journal().find(hash).state);
		assertEquals(1, broadcastEndable.size());
		assertFalse(broadcastEndable.get(0));
	}
}
