package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthLastKnownTest {

	private static final BigInteger DAI_HELD = BigInteger.valueOf(4_200);
	private static final BigInteger USDT_HELD = BigInteger.valueOf(77);

	private static EthFixture read() {
		EthFixture f = new EthFixture("pw");
		f.source.tokenBalance(EthTokens.DAI, OWN, DAI_HELD);
		f.source.tokenBalance(EthTokens.USDT, OWN, USDT_HELD);
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(5)));
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		return f;
	}

	private static FakeChainSource dead() {
		FakeChainSource s = new FakeChainSource();
		s.failing.add("*");
		s.failure = EthSourceException.Reason.UNREACHABLE;
		return s;
	}

	private static EthWallet reopened(EthFixture f, EthChainSource source) {
		return new EthWallet(f.walletId, OWN, source, f.journals, null,
				BigInteger.valueOf(500), f.wall::get);
	}

	@Test
	public void aWalletNeverReadShowsNothingInsteadOfZero() {
		EthFixture f = new EthFixture("pw");
		assertTrue(f.wallet.balances().isEmpty());
		assertNull(f.wallet.balances().get(WalletBalanceCache.Asset.ETH));
		EthWallet w = reopened(f, dead());
		assertTrue(w.refreshBalances().isEmpty());
	}

	@Test
	public void theLastReadIsShownBeforeAnyAnswerAndReplacedByTheNextOne() {
		EthFixture f = read();
		long readAt = f.wall.get();
		f.wall.addAndGet(3_600_000L);
		FakeChainSource later = new FakeChainSource();
		later.tokensOk();
		later.failing.add("*");
		later.failure = EthSourceException.Reason.UNREACHABLE;
		EthWallet w = reopened(f, later);
		EthBalances shown = w.balances();
		assertEquals(0, later.callCount);
		assertEquals(ETH.multiply(BigInteger.valueOf(5)),
				shown.get(WalletBalanceCache.Asset.ETH));
		assertEquals(DAI_HELD, shown.get(WalletBalanceCache.Asset.DAI));
		assertEquals(USDT_HELD, shown.get(WalletBalanceCache.Asset.USDT));
		assertFalse(shown.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertFalse(shown.isConfirmed(WalletBalanceCache.Asset.DAI));
		assertFalse(shown.isConfirmed(WalletBalanceCache.Asset.USDT));
		assertEquals(readAt, shown.at);
		EthBalances failed = w.refreshBalances();
		assertEquals(ETH.multiply(BigInteger.valueOf(5)),
				failed.get(WalletBalanceCache.Asset.ETH));
		assertFalse(failed.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertEquals(readAt, failed.at);
		assertTrue(w.unavailableTokens().isEmpty());
		later.failing.clear();
		later.balances.put(OWN, ETH.multiply(BigInteger.valueOf(2)));
		later.tokenBalance(EthTokens.DAI, OWN, BigInteger.ONE);
		later.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		EthBalances fresh = w.refreshBalances();
		assertTrue(fresh.allConfirmed());
		assertEquals(ETH.multiply(BigInteger.valueOf(2)),
				fresh.get(WalletBalanceCache.Asset.ETH));
		assertEquals(BigInteger.ONE, fresh.get(WalletBalanceCache.Asset.DAI));
		assertEquals(BigInteger.ZERO,
				fresh.get(WalletBalanceCache.Asset.USDT));
		assertEquals(f.wall.get(), fresh.at);
		EthBalances next = reopened(f, dead()).balances();
		assertEquals(ETH.multiply(BigInteger.valueOf(2)),
				next.get(WalletBalanceCache.Asset.ETH));
		assertEquals(BigInteger.ZERO, next.get(WalletBalanceCache.Asset.USDT));
	}

	@Test
	public void aLastKnownBalanceNeverRaisesWhatCanBeSent() throws Exception {
		EthFixture f = read();
		FakeChainSource now = new FakeChainSource();
		now.tokensOk();
		now.balances.put(OWN, ETH);
		now.tokenBalance(EthTokens.DAI, OWN, BigInteger.ONE);
		now.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		EthWallet w = reopened(f, now);
		assertEquals(ETH.multiply(BigInteger.valueOf(5)),
				w.balances().get(WalletBalanceCache.Asset.ETH));
		try {
			w.prepare(f.eth(ETH.multiply(BigInteger.valueOf(2))), null, "USD");
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INSUFFICIENT_FUNDS,
					e.reason());
		}
		try {
			w.prepare(f.token(WalletBalanceCache.Asset.DAI, DAI_HELD), null,
					"USD");
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INSUFFICIENT_FUNDS,
					e.reason());
		}
		assertNotNull(w.prepare(f.eth(ETH.divide(BigInteger.TEN)), null,
				"USD"));
		EthWallet offline = reopened(f, dead());
		try {
			offline.prepare(f.eth(ETH), null, "USD");
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SOURCES_UNAVAILABLE,
					e.reason());
		}
	}

	@Test
	public void aHiddenTokenStaysHiddenInTheLastKnownView() {
		EthFixture f = read();
		EthWallet w = reopened(f, dead());
		w.setHiddenTokens(EnumSet.of(WalletBalanceCache.Asset.DAI));
		EthBalances shown = w.balances();
		assertNull(shown.get(WalletBalanceCache.Asset.DAI));
		assertEquals(USDT_HELD, shown.get(WalletBalanceCache.Asset.USDT));
		assertNull(w.refreshBalances().get(WalletBalanceCache.Asset.DAI));
		for (EthWallet.HistoryRow r : w.history()) {
			assertFalse(r.asset == WalletBalanceCache.Asset.DAI);
		}
	}

	@Test
	public void sourcesOutOfReachDoNotSwitchATokenOffForTheSession() {
		EthFixture f = new EthFixture("pw");
		f.source.tokenBalance(EthTokens.DAI, OWN, DAI_HELD);
		f.source.tokenBalance(EthTokens.USDT, OWN, USDT_HELD);
		f.source.failing.add("*");
		f.source.failure = EthSourceException.Reason.UNREACHABLE;
		assertTrue(f.wallet.refreshBalances().isEmpty());
		assertTrue(f.wallet.verifyTokens().isEmpty());
		assertTrue(f.wallet.unavailableTokens().isEmpty());
		f.source.failing.clear();
		EthBalances fresh = f.wallet.refreshBalances();
		assertTrue(fresh.allConfirmed());
		assertEquals(DAI_HELD, fresh.get(WalletBalanceCache.Asset.DAI));
	}

	@Test
	public void aTokenThatDoesNotMatchItsPinnedContractStaysOff() {
		EthFixture f = new EthFixture("pw");
		f.source.token(EthTokens.DAI, 6, "DAI");
		f.source.tokenBalance(EthTokens.DAI, OWN, DAI_HELD);
		f.source.tokenBalance(EthTokens.USDT, OWN, USDT_HELD);
		EthBalances fresh = f.wallet.refreshBalances();
		assertNull(fresh.get(WalletBalanceCache.Asset.DAI));
		assertEquals(USDT_HELD, fresh.get(WalletBalanceCache.Asset.USDT));
		assertTrue(f.wallet.unavailableTokens().contains(EthTokens.DAI));
		f.source.token(EthTokens.DAI, 18, "DAI");
		assertNull(f.wallet.refreshBalances().get(
				WalletBalanceCache.Asset.DAI));
	}

	@Test
	public void theHistoryStoreKeepsTheNewLinesAndStillReadsOlderData()
			throws Exception {
		String older = "ZETHH1\nS,500,988,988,1000000000000000000,0\n"
				+ "B,DAI,700\n"
				+ "E,ETH_IN,ETH,5,-,-,-1,900,950\n";
		EthHistory old = EthHistory.parse(older);
		assertTrue(old.last().isEmpty());
		assertTrue(old.refs().isEmpty());
		assertTrue(old.pending().isEmpty());
		assertNull(old.flow(WalletBalanceCache.Asset.DAI));
		assertEquals(older, old.serialize());
		String full = "ZETHH1\nS,500,988,988,1000000000000000000,0\n"
				+ "B,DAI,700\n"
				+ "L,ETH,1000,1000000000000000000,1765800000000\n"
				+ "L,DAI,1000,4200,1765800000000\n"
				+ "R,DAI,980,4100\n"
				+ "R,USDT,988,77\n"
				+ "F,USDT,5,2\n"
				+ "P,ETH,989,1000,7,0\n"
				+ "P,DAI,981,1000,100,3\n"
				+ "E,ETH_IN,ETH,5,-,-,-1,900,950\n"
				+ "E,PLAIN_IN,DAI,10,-,-,-1,951,980\n";
		EthHistory next = EthHistory.parse(full);
		assertEquals(full, next.serialize());
		EthHistory back = EthHistory.fromBytes(next.toBytes());
		assertEquals(full, back.serialize());
		assertEquals(ETH, back.last().get(WalletBalanceCache.Asset.ETH).amount);
		assertEquals(1_765_800_000_000L,
				back.last().get(WalletBalanceCache.Asset.DAI).at);
		assertEquals(BigInteger.valueOf(980),
				back.refs().get(WalletBalanceCache.Asset.DAI).block);
		assertNull(back.flow(WalletBalanceCache.Asset.DAI));
		assertEquals(BigInteger.valueOf(5),
				back.flow(WalletBalanceCache.Asset.USDT).in);
		assertEquals(BigInteger.valueOf(2),
				back.flow(WalletBalanceCache.Asset.USDT).out);
		assertEquals(2, back.pending().size());
		assertEquals(BigInteger.valueOf(7),
				back.pending(WalletBalanceCache.Asset.ETH).get(0).amount);
		assertEquals(BigInteger.valueOf(3),
				back.pending(WalletBalanceCache.Asset.DAI).get(0).seen);
		assertEquals(2, back.entries().size());
		assertEquals(BigInteger.valueOf(700),
				back.behind().get(WalletBalanceCache.Asset.DAI));
		StringBuilder many = new StringBuilder("ZETHH1\nS,-,-,-,-,0\n");
		for (int i = 0; i <= EthHistory.MAX_PENDING_PER_ASSET; i++) {
			many.append("P,DAI,").append(i).append(',').append(i)
					.append(",1,0\n");
		}
		for (String bad : new String[] {
				"ZETHH1\nS,-,-,-,-,0\nL,ETH,5,7\n",
				"ZETHH1\nS,-,-,-,-,0\nR,ETH,5,7\n",
				"ZETHH1\nS,-,-,-,-,0\nF,ETH,5,7\n",
				"ZETHH1\nS,-,-,-,-,0\nL,ETH,5,7,1\nL,ETH,6,7,1\n",
				"ZETHH1\nS,-,-,-,-,0\nR,DAI,5,7\nR,DAI,6,7\n",
				"ZETHH1\nS,-,-,-,-,0\nF,DAI,5,7\nF,DAI,6,7\n",
				"ZETHH1\nS,-,-,-,-,0\nP,DAI,5,4,1,0\n",
				"ZETHH1\nS,-,-,-,-,0\nP,DAI,4,5,0,0\n",
				"ZETHH1\nS,-,-,-,-,0\nP,DAI,4,5,1\n",
				many.toString(),
				"ZETHH1\nS,-,-,-,-,0\nE,ETH_IN,ETH,5,-,-,-1,900,950\n"
						+ "L,ETH,5,7,1\n",
				"ZETHH1\nS,-,-,-,-,0\nE,ETH_IN,ETH,5,-,-,-1,900,950\n"
						+ "P,ETH,5,7,1,0\n",
				"ZETHH1\nS,-,-,-,-,0\nE,PLAIN_IN,ETH,5,-,-,-1,900,950\n",
				"ZETHH1\nS,-,-,-,-,0\nE,PLAIN_IN,DAI,0,-,-,-1,900,950\n"}) {
			try {
				EthHistory.parse(bad);
				fail(bad);
			} catch (EthDecodeException expected) {
				assertNotNull(expected);
			}
		}
		assertTrue(EthHistory.fresh(BigInteger.ZERO).refs().keySet()
				.containsAll(Collections.singleton(
						WalletBalanceCache.Asset.DAI)));
		assertNotNull(EthHistory.fresh(BigInteger.ZERO).flow(
				WalletBalanceCache.Asset.DAI));
	}

	@Test
	public void linesOfAnAssetThisVersionDoesNotKnowAreSkipped()
			throws Exception {
		String kept = "ZETHH1\nS,500,988,988,5,0\n"
				+ "L,ETH,1000,5,1765800000000\n"
				+ "R,DAI,980,4100\n";
		String stored = "ZETHH1\nS,500,988,988,5,0\n"
				+ "L,ETH,1000,5,1765800000000\n"
				+ "L,WBTC,1000,9,1765800000000\n"
				+ "R,DAI,980,4100\n"
				+ "R,WBTC,980,9\n"
				+ "F,WBTC,1,2\n"
				+ "P,WBTC,981,1000,3,0\n";
		EthHistory h = EthHistory.parse(stored);
		assertEquals(kept, h.serialize());
		assertEquals(1, h.last().size());
		assertEquals(1, h.refs().size());
		assertTrue(h.pending().isEmpty());
		assertTrue(h.behind().isEmpty());
		for (String bad : new String[] {
				"ZETHH1\nS,-,-,-,-,0\nL,WBTC,5,x,1\n",
				"ZETHH1\nS,-,-,-,-,0\nR,WBTC,5\n",
				"ZETHH1\nS,-,-,-,-,0\nF,WBTC,1\n",
				"ZETHH1\nS,-,-,-,-,0\nP,WBTC,5,4,1,0\n"}) {
			try {
				EthHistory.parse(bad);
				fail(bad);
			} catch (EthDecodeException expected) {
				assertNotNull(expected);
			}
		}
	}

	@Test
	public void theStoredTimeIsRenewedOnlyWhenItIsTenMinutesOld() {
		EthFixture f = read();
		long first = f.wall.get();
		int writes = f.store.writes;
		f.wall.addAndGet(EthWallet.RENEW_AFTER_MS - 1);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		assertEquals(writes, f.store.writes);
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		for (EthHistory.Reading r : h.last().values()) {
			assertEquals(first, r.at);
		}
		assertEquals(first, reopened(f, dead()).balances().at);
		f.wall.addAndGet(1);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		assertEquals(writes + 1, f.store.writes);
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(3, h.last().size());
		for (EthHistory.Reading r : h.last().values()) {
			assertEquals(first + EthWallet.RENEW_AFTER_MS, r.at);
		}
		EthBalances shown = reopened(f, dead()).balances();
		assertEquals(first + EthWallet.RENEW_AFTER_MS, shown.at);
		assertEquals(first + EthWallet.RENEW_AFTER_MS, shown.oldestAt());
	}

	@Test
	public void nothingIsWrittenOnceTheSectionHasClosed() throws Exception {
		EthFixture f = new EthFixture("pw");
		f.source.tokenBalance(EthTokens.DAI, OWN, DAI_HELD);
		f.source.tokenBalance(EthTokens.USDT, OWN, USDT_HELD);
		java.util.concurrent.atomic.AtomicBoolean live =
				new java.util.concurrent.atomic.AtomicBoolean(true);
		EthWallet w = new EthWallet(f.walletId, OWN, f.source, f.journals,
				null, BigInteger.valueOf(500), f.wall::get, live::get);
		assertTrue(w.refreshBalances().allConfirmed());
		w.poll(w.takeFreshHead());
		EthHistory before = f.journals.readHistory(f.walletId);
		assertNotNull(before);
		assertEquals(BigInteger.valueOf(988), before.scannedTo);
		int writes = f.store.writes;
		live.set(false);
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(9)));
		f.source.head = BigInteger.valueOf(1040);
		f.wall.addAndGet(EthWallet.RENEW_AFTER_MS * 2);
		w.refreshBalances();
		w.poll(w.takeFreshHead());
		assertEquals(writes, f.store.writes);
		EthHistory after = f.journals.readHistory(f.walletId);
		assertNotNull(after);
		assertEquals(before.serialize(), after.serialize());
		live.set(true);
		w.refreshBalances();
		assertTrue(f.store.writes > writes);
	}

	@Test
	public void theOldestStoredTimeAmongTheShownAssetsIsTheOneToTell() {
		Map<WalletBalanceCache.Asset, BigInteger> amounts =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		amounts.put(WalletBalanceCache.Asset.ETH, ETH);
		amounts.put(WalletBalanceCache.Asset.DAI, DAI_HELD);
		amounts.put(WalletBalanceCache.Asset.USDT, USDT_HELD);
		Map<WalletBalanceCache.Asset, Long> times =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		times.put(WalletBalanceCache.Asset.ETH, 9_000L);
		times.put(WalletBalanceCache.Asset.DAI, 4_000L);
		times.put(WalletBalanceCache.Asset.USDT, 7_000L);
		EthBalances b = new EthBalances(amounts, amounts.keySet(),
				BigInteger.TEN, 9_000L, times);
		assertEquals(4_000L, b.oldestAt());
		assertEquals(4_000L, b.seenAt(WalletBalanceCache.Asset.DAI));
		assertEquals(7_000L, b.without(EnumSet.of(
				WalletBalanceCache.Asset.DAI)).oldestAt());
		assertEquals(4_000L, b.asUnconfirmed().oldestAt());
		assertEquals(9_000L, new EthBalances(amounts, amounts.keySet(),
				BigInteger.TEN, 9_000L).oldestAt());

		EthFixture f = read();
		long first = f.wall.get();
		f.source.token(EthTokens.DAI, 18, "DAI");
		f.wall.addAndGet(60_000L);
		f.source.failing.add("call");
		f.source.failure = EthSourceException.Reason.UNREACHABLE;
		EthWallet w = reopened(f, f.source);
		EthBalances partly = w.refreshBalances();
		assertTrue(partly.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertFalse(partly.isConfirmed(WalletBalanceCache.Asset.DAI));
		assertEquals(first, partly.oldestAt());
		assertEquals(first + 60_000L,
				partly.seenAt(WalletBalanceCache.Asset.ETH));
		assertEquals(first, partly.seenAt(WalletBalanceCache.Asset.DAI));
	}
}
