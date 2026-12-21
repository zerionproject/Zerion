package com.professor.zerion.android.vault.wallet.eth;

import org.junit.After;
import org.junit.Test;

import java.math.BigInteger;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthNoDoublePayTest {

	private static final long WAIT_SECONDS = 10;

	private final EthFixture f = new EthFixture();
	private final EthGatedSource gated = new EthGatedSource(f.source);
	private final EthWallet wallet = new EthWallet(f.walletId, OWN, gated,
			f.journals, null, BigInteger.valueOf(500), f.wall::get,
			() -> true, EthTogether.threads());
	private final ExecutorService pool = Executors.newCachedThreadPool();

	public EthNoDoublePayTest() {
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDC, OWN, BigInteger.ZERO);
	}

	@After
	public void stop() {
		pool.shutdownNow();
	}

	private interface Call {
		void run() throws Exception;
	}

	private static void refused(EthWalletException.Reason r, Call c)
			throws Exception {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private static <T> T done(Future<T> work) throws Exception {
		try {
			return work.get(WAIT_SECONDS, TimeUnit.SECONDS);
		} catch (TimeoutException e) {
			throw new AssertionError("the operation did not end in time");
		}
	}

	private EthSendPlan review() throws EthWalletException {
		return wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)), null, "USD");
	}

	private EthWallet.SendResult send(EthSendPlan plan)
			throws EthWalletException {
		return wallet.send(f.gate, f.gate.authorize(plan, null), plan);
	}

	@Test
	public void aReviewAskedAgainSignsNothingAndOnlyOneOfThePlansIsPaid()
			throws Exception {
		EthSendPlan first = review();
		EthSendPlan second = review();
		assertEquals(first.firstNonce(), second.firstNonce());
		assertArrayEquals(first.steps().get(0).tx.unsignedPayload(),
				second.steps().get(0).tx.unsignedPayload());
		assertTrue(f.journal().records().isEmpty());
		assertTrue(f.source.broadcasts.isEmpty());
		send(first);
		refused(EthWalletException.Reason.REVIEW_AGAIN, () -> send(second));
		assertEquals(1, f.source.broadcasts.size());
		assertEquals(1, f.journal().withNonce(first.firstNonce()).size());
		EthSendPlan third = review();
		assertNotEquals(first.firstNonce(), third.firstNonce());
	}

	@Test
	public void oneConfirmationSignsAtMostOneTransactionForItsNonce()
			throws Exception {
		EthSendPlan plan = review();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		wallet.send(f.gate, auth, plan);
		try {
			wallet.send(f.gate, auth, plan);
			fail();
		} catch (EthWalletException expected) {
			assertNotEquals(EthWalletException.Reason.SOURCES_UNAVAILABLE,
					expected.reason());
		}
		assertEquals(1, f.source.broadcasts.size());
		assertEquals(1, f.journal().records().size());
		assertEquals(1, f.journal().withNonce(plan.firstNonce()).size());
	}

	@Test
	public void twoSendsOfTheSameNonceAtOnceEndInOnePayment()
			throws Exception {
		EthSendPlan first = review();
		EthSendPlan second = review();
		EthSendGate.Authorization one = f.gate.authorize(first, null);
		EthGatedSource.Hold hold = gated.hold("broadcast");
		Future<EthWallet.SendResult> sending = pool.submit(
				() -> wallet.send(f.gate, one, first));
		assertTrue(hold.awaitEntered());
		assertEquals(1, f.journal().records().size());
		assertEquals(EthJournal.State.SIGNED,
				f.journal().records().get(0).state);
		Future<EthWallet.SendResult> other = pool.submit(() -> send(second));
		Future<EthBalances> refresh = pool.submit(wallet::refreshBalances);
		Future<EthJournal> poll = pool.submit(() -> wallet.poll());
		Thread.sleep(50);
		assertFalse(other.isDone());
		assertFalse(poll.isDone());
		assertEquals(0, f.source.broadcasts.size());
		hold.release();
		assertEquals(EthJournal.State.SENT, done(sending).states.get(0));
		try {
			done(other);
			fail();
		} catch (java.util.concurrent.ExecutionException e) {
			assertTrue(e.getCause() instanceof EthWalletException);
			assertEquals(EthWalletException.Reason.REVIEW_AGAIN,
					((EthWalletException) e.getCause()).reason());
		}
		done(refresh);
		done(poll);
		assertEquals(1, f.source.broadcasts.size());
		assertEquals(1, f.journal().records().size());
		assertEquals(EthJournal.State.SENT,
				f.journal().records().get(0).state);
	}

	@Test
	public void anUncertainBroadcastIsNeverSentASecondTime() throws Exception {
		f.source.outcome = EthChainSource.Broadcast.Outcome.UNCERTAIN;
		EthSendPlan plan = review();
		EthWallet.SendResult result = send(plan);
		assertEquals(EthJournal.State.POSSIBLY_SENT, result.states.get(0));
		assertEquals(1, f.source.broadcasts.size());
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		refused(EthWalletException.Reason.REVIEW_AGAIN, () -> send(plan));
		wallet.poll();
		wallet.backgroundTrack();
		wallet.backgroundScan(null);
		assertEquals(1, f.source.broadcasts.size());
		EthSendPlan next = review();
		assertEquals(plan.firstNonce().add(BigInteger.ONE), next.firstNonce());
		assertEquals(1, f.journal().withNonce(plan.firstNonce()).size());
	}

	@Test
	public void aStoredTransactionIsSentAgainWithTheSameBytesAndNoNewSignature()
			throws Exception {
		EthSendPlan plan = review();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		f.store.failAfter = f.store.writes + 1;
		EthWallet.SendResult result = wallet.send(f.gate, auth, plan);
		f.store.failAfter = -1;
		byte[] hash = result.txHashes().get(0);
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);
		assertEquals(1, f.source.broadcasts.size());
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		f.vault.unlocked = false;
		f.guard.valid = false;
		assertFalse(wallet.backgroundTrack().gaveWay);
		assertEquals(2, f.source.broadcasts.size());
		assertArrayEquals(f.source.broadcasts.get(0),
				f.source.broadcasts.get(1));
		assertArrayEquals(hash, Keccak.hash(f.source.broadcasts.get(1)));
		assertEquals(EthJournal.State.SENT, f.journal().find(hash).state);
		assertEquals(1, f.journal().records().size());
		wallet.backgroundTrack();
		wallet.poll();
		assertEquals(2, f.source.broadcasts.size());
	}

	@Test
	public void aTrackingStepThatGivesWaySendsNothingAndLosesNoBroadcast()
			throws Exception {
		EthWallet calm = new EthWallet(f.walletId, OWN, gated, f.journals,
				null, BigInteger.valueOf(500), f.wall::get, () -> true,
				EthTogether.INLINE);
		EthSendPlan plan = calm.prepare(f.eth(ETH.divide(BigInteger.TEN)),
				null, "USD");
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		f.store.failAfter = f.store.writes + 1;
		byte[] hash = calm.send(f.gate, auth, plan).txHashes().get(0);
		f.store.failAfter = -1;
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);
		EthGatedSource.Hold hold = gated.hold("nonces");
		Future<EthWallet.Pass<EthJournal>> track = pool.submit(
				() -> calm.backgroundTrack());
		assertTrue(hold.awaitEntered());
		Thread user = new Thread(() -> {
			try {
				calm.maxEth(null, false, false);
			} catch (EthWalletException ignored) {
			}
		});
		user.setDaemon(true);
		user.start();
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
		while (user.getState() != Thread.State.WAITING) {
			assertTrue(System.nanoTime() < end && user.isAlive());
			Thread.sleep(2);
		}
		hold.release();
		assertTrue(done(track).gaveWay);
		user.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
		assertFalse(user.isAlive());
		assertEquals(1, f.source.broadcasts.size());
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);
		assertFalse(calm.backgroundTrack().gaveWay);
		assertEquals(2, f.source.broadcasts.size());
		assertArrayEquals(f.source.broadcasts.get(0),
				f.source.broadcasts.get(1));
		assertEquals(EthJournal.State.SENT, f.journal().find(hash).state);
		calm.backgroundTrack();
		assertEquals(2, f.source.broadcasts.size());
	}

	@Test
	public void theSignedBytesAreStoredBeforeTheFirstBroadcast()
			throws Exception {
		EthSendPlan plan = review();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		byte[][] stored = new byte[1][];
		f.source.onBroadcast = () -> {
			EthJournal journal = f.journal();
			assertEquals(1, journal.records().size());
			stored[0] = journal.records().get(0).raw();
		};
		wallet.send(f.gate, auth, plan);
		assertArrayEquals(f.source.broadcasts.get(0), stored[0]);
	}
}
