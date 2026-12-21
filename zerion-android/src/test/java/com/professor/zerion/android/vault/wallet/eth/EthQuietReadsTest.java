package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.After;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthQuietReadsTest {

	private static final long WAIT_SECONDS = 10;

	private final EthFixture f = new EthFixture();
	private final EthGatedSource gated = new EthGatedSource(f.source);
	private final EthWallet wallet = new EthWallet(f.walletId, OWN, gated,
			f.journals, null, BigInteger.valueOf(500), f.wall::get,
			() -> true, EthTogether.threads());
	private final ExecutorService pool = Executors.newCachedThreadPool();

	public EthQuietReadsTest() {
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDC, OWN, BigInteger.ZERO);
	}

	@After
	public void stop() {
		pool.shutdownNow();
	}

	private <T> T soon(String what, Callable<T> read) throws Exception {
		Future<T> answer = pool.submit(read);
		try {
			return answer.get(WAIT_SECONDS, TimeUnit.SECONDS);
		} catch (TimeoutException e) {
			throw new AssertionError(what + " waited for the network");
		}
	}

	private <T> T done(Future<T> work) throws Exception {
		try {
			return work.get(WAIT_SECONDS, TimeUnit.SECONDS);
		} catch (TimeoutException e) {
			throw new AssertionError("the network operation did not end");
		}
	}

	private byte[] send() throws Exception {
		EthSendPlan plan = wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)),
				null, "USD");
		return wallet.send(f.gate, f.gate.authorize(plan, null), plan)
				.txHashes().get(0);
	}

	private static EthWallet.HistoryRow row(List<EthWallet.HistoryRow> rows,
			byte[] hash) {
		for (EthWallet.HistoryRow r : rows) {
			byte[] h = r.txHash();
			if (h != null && java.util.Arrays.equals(h, hash)) return r;
		}
		throw new AssertionError("row missing");
	}

	@Test
	public void everyReaderAnswersWhileABalanceReadWaitsForTheNetwork()
			throws Exception {
		EthBalances first = wallet.refreshBalances();
		assertEquals(ETH, first.get(WalletBalanceCache.Asset.ETH));
		long reads = wallet.readCount();
		f.source.balances.put(OWN, ETH.add(ETH));
		EthGatedSource.Hold hold = gated.hold("head");
		Future<EthBalances> read = pool.submit(wallet::refreshBalances);
		assertTrue(hold.awaitEntered());
		try {
			assertEquals(ETH, soon("balances", wallet::balances)
					.get(WalletBalanceCache.Asset.ETH));
			assertEquals(ETH, soon("lastKnownBalances",
					wallet::lastKnownBalances)
					.get(WalletBalanceCache.Asset.ETH));
			assertTrue(soon("balances", wallet::balances).allConfirmed());
			assertTrue(soon("history", wallet::history).isEmpty());
			assertTrue(soon("unavailableTokens", wallet::unavailableTokens)
					.isEmpty());
			assertTrue(soon("refreshedNow", wallet::refreshedNow));
			assertEquals(reads, (long) soon("readCount", wallet::readCount));
			assertTrue(soon("knownAddresses", wallet::knownAddresses)
					.isEmpty());
			assertEquals(f.source.head, soon("takeFreshHead",
					wallet::takeFreshHead));
			assertFalse(read.isDone());
		} finally {
			hold.release();
		}
		assertEquals(ETH.add(ETH), done(read)
				.get(WalletBalanceCache.Asset.ETH));
		assertEquals(ETH.add(ETH), wallet.balances()
				.get(WalletBalanceCache.Asset.ETH));
		assertEquals(reads + 1, wallet.readCount());
	}

	@Test
	public void historyAnswersWithTheStateBeforeASendWhileItIsBroadcast()
			throws Exception {
		wallet.refreshBalances();
		EthSendPlan plan = wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)),
				null, "USD");
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		EthGatedSource.Hold hold = gated.hold("broadcast");
		Future<EthWallet.SendResult> sent = pool.submit(
				() -> wallet.send(f.gate, auth, plan));
		assertTrue(hold.awaitEntered());
		try {
			assertEquals(1, f.journal().records().size());
			assertTrue(soon("history", wallet::history).isEmpty());
			assertTrue(soon("knownAddresses", wallet::knownAddresses)
					.isEmpty());
			assertEquals(ETH, soon("balances", wallet::balances)
					.get(WalletBalanceCache.Asset.ETH));
			assertFalse(sent.isDone());
		} finally {
			hold.release();
		}
		byte[] hash = done(sent).txHashes().get(0);
		assertEquals(EthJournal.State.SENT,
				row(wallet.history(), hash).state);
		assertEquals(Collections.singletonList(EthFixture.DEST),
				wallet.knownAddresses());
	}

	@Test
	public void aReaderDuringAPollSeesTheStateBeforeItAndNeverAMix()
			throws Exception {
		wallet.refreshBalances();
		byte[] hash = send();
		List<EthWallet.HistoryRow> before = wallet.history();
		assertEquals(EthJournal.State.SENT, row(before, hash).state);
		f.source.receipt(hash, 1, 995, (byte) 2, Collections.emptyList());
		EthGatedSource.Hold hold = gated.hold("logs");
		Future<EthJournal> poll = pool.submit(() -> wallet.poll());
		assertTrue(hold.awaitEntered());
		try {
			assertNotEquals(EthJournal.State.SENT,
					f.journal().find(hash).state);
			List<EthWallet.HistoryRow> during = soon("history",
					wallet::history);
			assertEquals(before.size(), during.size());
			assertEquals(EthJournal.State.SENT, row(during, hash).state);
			assertFalse(poll.isDone());
		} finally {
			hold.release();
		}
		done(poll);
		assertNotEquals(EthJournal.State.SENT,
				row(wallet.history(), hash).state);
	}

	@Test
	public void aReadThatEndsAfterTheMemoryWasForgottenLeavesNothingBehind()
			throws Exception {
		wallet.refreshBalances();
		long reads = wallet.readCount();
		EthGatedSource.Hold hold = gated.hold("head");
		Future<EthBalances> read = pool.submit(wallet::refreshBalances);
		assertTrue(hold.awaitEntered());
		try {
			soon("forgetMemory", () -> {
				wallet.forgetMemory();
				return true;
			});
			assertTrue(soon("balances", wallet::balances).isEmpty());
		} finally {
			hold.release();
		}
		assertTrue(done(read).isEmpty());
		assertTrue(wallet.balances().isEmpty());
		assertTrue(wallet.lastKnownBalances().isEmpty());
		assertFalse(wallet.refreshedNow());
		assertNull(wallet.takeFreshHead());
		assertEquals(reads, wallet.readCount());
	}

	@Test
	public void nothingKeptForReadersOutlivesForgettingDuringASend()
			throws Exception {
		wallet.refreshBalances();
		byte[] earlier = send();
		assertEquals(1, wallet.history().size());
		f.source.nonces = new EthChainSource.Nonces(BigInteger.ONE,
				BigInteger.ONE, BigInteger.ONE);
		EthSendPlan plan = wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)),
				null, "USD");
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		EthGatedSource.Hold hold = gated.hold("broadcast");
		Future<EthWallet.SendResult> sent = pool.submit(
				() -> wallet.send(f.gate, auth, plan));
		assertTrue(hold.awaitEntered());
		try {
			assertEquals(1, soon("history", wallet::history).size());
			wallet.forgetMemory();
			assertTrue(soon("history", wallet::history).isEmpty());
			assertTrue(soon("knownAddresses", wallet::knownAddresses)
					.isEmpty());
			assertTrue(soon("balances", wallet::balances).isEmpty());
		} finally {
			hold.release();
		}
		done(sent);
		assertEquals(2, wallet.history().size());
		assertNotEquals(0, earlier.length);
	}

	@Test
	public void aClosedWalletAnswersNothing() throws Exception {
		wallet.refreshBalances();
		byte[] hash = send();
		assertEquals(1, wallet.history().size());
		assertNotEquals(0, hash.length);
		wallet.close();
		assertTrue(wallet.history().isEmpty());
		assertTrue(wallet.balances().isEmpty());
		assertTrue(wallet.lastKnownBalances().isEmpty());
		assertTrue(wallet.knownAddresses().isEmpty());
		assertTrue(wallet.unavailableTokens().isEmpty());
	}
}
