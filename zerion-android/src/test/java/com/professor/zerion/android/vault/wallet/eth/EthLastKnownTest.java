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
		assertEquals(older, old.serialize());
		Map<WalletBalanceCache.Asset, EthHistory.Reading> read =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		read.put(WalletBalanceCache.Asset.ETH, new EthHistory.Reading(
				BigInteger.valueOf(1000), ETH, 1_765_800_000_000L));
		read.put(WalletBalanceCache.Asset.DAI, new EthHistory.Reading(
				BigInteger.valueOf(1000), DAI_HELD, 1_765_800_000_000L));
		EthHistory next = old.withReadings(read).advancedRef(
				WalletBalanceCache.Asset.DAI, new EthHistory.Reading(
						BigInteger.valueOf(1010), DAI_HELD, 0),
				new EthHistory.Entry(EthHistory.Kind.PLAIN_IN,
						WalletBalanceCache.Asset.DAI, BigInteger.TEN, null,
						null, -1, BigInteger.valueOf(1001),
						BigInteger.valueOf(1010)));
		EthHistory back = EthHistory.fromBytes(next.toBytes());
		assertEquals(next.serialize(), back.serialize());
		assertEquals(ETH, back.last().get(WalletBalanceCache.Asset.ETH).amount);
		assertEquals(1_765_800_000_000L,
				back.last().get(WalletBalanceCache.Asset.DAI).at);
		assertEquals(BigInteger.valueOf(1010),
				back.refs().get(WalletBalanceCache.Asset.DAI).block);
		assertEquals(2, back.entries().size());
		assertEquals(BigInteger.valueOf(700),
				back.behind().get(WalletBalanceCache.Asset.DAI));
		for (String bad : new String[] {
				"ZETHH1\nS,-,-,-,-,0\nL,ETH,5,7\n",
				"ZETHH1\nS,-,-,-,-,0\nR,ETH,5,7\n",
				"ZETHH1\nS,-,-,-,-,0\nL,ETH,5,7,1\nL,ETH,6,7,1\n",
				"ZETHH1\nS,-,-,-,-,0\nE,ETH_IN,ETH,5,-,-,-1,900,950\n"
						+ "L,ETH,5,7,1\n",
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
	}
}
