package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthHiddenTokensTest {

	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;

	private interface Call {
		void run() throws EthWalletException;
	}

	private static void refused(Call c) {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.TOKEN_UNAVAILABLE, e.reason());
		}
	}

	private static List<EthAddress> since(List<EthAddress> all, int from) {
		return all.subList(from, all.size());
	}

	private static EthWallet.HistoryRow row(List<EthWallet.HistoryRow> rows,
			WalletBalanceCache.Asset asset, EthWallet.HistoryRow.Direction d) {
		for (EthWallet.HistoryRow r : rows) {
			if (r.asset == asset && r.direction == d) return r;
		}
		return null;
	}

	@Test
	public void aHiddenTokenIsNeitherReadNorCountedNorSendable()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.TEN);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ONE);
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		EthBalances b = f.wallet.refreshBalances();
		assertNull(b.get(DAI));
		assertEquals(BigInteger.ONE, b.get(USDT));
		assertEquals(ETH, b.get(WalletBalanceCache.Asset.ETH));
		assertNull(f.wallet.balances().get(DAI));
		f.wallet.poll();
		assertFalse(f.source.logContracts.isEmpty());
		for (List<EthAddress> c : f.source.logContracts) {
			assertFalse(c.contains(EthTokens.DAI.contract));
			assertTrue(c.contains(EthTokens.USDT.contract));
		}
		refused(() -> f.wallet.prepare(f.token(DAI, BigInteger.ONE), null,
				"USD"));
		refused(() -> f.wallet.prepareRouterDeposit(new EthWallet.RouterDeposit(
				EthTokens.DAI, BigInteger.ONE,
				EthAddress.parse(EthAddressGuard.ROUTER_V4_1), OTHER, "=:x",
				BigInteger.valueOf(1_765_801_000L), new byte[32])));
		assertFalse(f.source.touched.contains(EthTokens.DAI.contract));
		assertTrue(f.source.touched.contains(EthTokens.USDT.contract));
		assertTrue(f.wallet.verifyTokens().contains(EthTokens.USDT));
		assertFalse(f.wallet.verifyTokens().contains(EthTokens.DAI));
	}

	@Test
	public void ethCanNeverBeHidden() throws Exception {
		assertFalse(EthTokens.hideable(WalletBalanceCache.Asset.ETH));
		assertTrue(EthTokens.hideable(WalletBalanceCache.Asset.USDC));
		assertTrue(EthTokens.hideable(DAI));
		assertTrue(EthTokens.hideable(USDT));
		EthFixture f = new EthFixture();
		f.wallet.setHiddenTokens(EnumSet.of(WalletBalanceCache.Asset.ETH, DAI,
				USDT, WalletBalanceCache.Asset.USDC));
		assertEquals(EnumSet.of(DAI, USDT, WalletBalanceCache.Asset.USDC),
				f.wallet.hiddenTokens());
		EthBalances b = f.wallet.refreshBalances();
		assertEquals(ETH, b.get(WalletBalanceCache.Asset.ETH));
		assertEquals(1, b.amounts().size());
		assertEquals(Collections.singletonList(EthTokens.USDC),
				EthTokens.shown(EnumSet.of(DAI, USDT)));
		assertTrue(EthTokens.shown(EnumSet.of(DAI, USDT,
				WalletBalanceCache.Asset.USDC)).isEmpty());
		assertEquals(Arrays.asList(EthTokens.DAI, EthTokens.USDT,
				EthTokens.USDC), EthTokens.shown(Collections.emptySet()));
		EthBalances none = b.without(EnumSet.allOf(
				WalletBalanceCache.Asset.class));
		assertEquals(ETH, none.get(WalletBalanceCache.Asset.ETH));
	}

	@Test
	public void theLastAmountOfAHiddenTokenIsKeptAndReadAfreshWhenShown()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.TEN);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ONE);
		assertEquals(BigInteger.TEN, f.wallet.refreshBalances().get(DAI));
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		assertNull(f.wallet.balances().get(DAI));
		int before = f.source.touched.size();
		EthBalances hidden = f.wallet.refreshBalances();
		assertNull(hidden.get(DAI));
		assertFalse(since(f.source.touched, before)
				.contains(EthTokens.DAI.contract));
		assertEquals(BigInteger.TEN, f.wallet.lastKnownBalances().get(DAI));
		assertFalse(f.wallet.lastKnownBalances().isConfirmed(DAI));
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(42));
		f.wallet.setHiddenTokens(Collections.emptySet());
		EthBalances shown = f.wallet.refreshBalances();
		assertEquals(BigInteger.valueOf(42), shown.get(DAI));
		assertTrue(shown.isConfirmed(DAI));
	}

	@Test
	public void historyAndUnminedPaymentsOfAHiddenTokenStayAndAreChecked()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.estimate = BigInteger.valueOf(50_000);
		BigInteger dai = ETH.multiply(BigInteger.valueOf(100));
		f.source.tokenBalance(EthTokens.DAI, OWN, dai);
		EthSendPlan plan = f.wallet.prepare(f.token(DAI, ETH), null, "USD");
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		byte[] sent = f.wallet.send(f.gate, auth, plan).txHashes().get(0);
		f.journals.writeHistory(f.walletId, EthHistory.empty()
				.withStart(BigInteger.valueOf(500)).advanced(
						BigInteger.valueOf(600),
						Collections.singletonList(new EthHistory.Entry(
								EthHistory.Kind.TOKEN_IN, DAI, ETH, OTHER,
								EthJournalTest.hash(31), 0,
								BigInteger.valueOf(550),
								BigInteger.valueOf(550))),
						Collections.emptyMap()));
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		EthWallet.HistoryRow out = row(rows, DAI,
				EthWallet.HistoryRow.Direction.OUT);
		assertNotNull(out);
		assertTrue(out.state.unmined());
		assertNotNull(row(rows, DAI, EthWallet.HistoryRow.Direction.IN));
		f.source.receipt(sent, 1, 995, (byte) 3, Collections.singletonList(
				FakeChainSource.transferLog(EthTokens.DAI, OWN, DEST, ETH, sent,
						0, 995)));
		f.wallet.poll();
		assertEquals(EthJournal.State.INCLUDED, f.journal().find(sent).state);
		rows = f.wallet.history();
		out = row(rows, DAI, EthWallet.HistoryRow.Direction.OUT);
		assertNotNull(out);
		assertEquals(EthJournal.State.INCLUDED, out.state);
		assertNotNull(row(rows, DAI, EthWallet.HistoryRow.Direction.IN));
	}

	@Test
	public void aTokenShownAgainFindsTheTransfersThatArrivedWhileHidden()
			throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		EthHistory first = f.journals.readHistory(f.walletId);
		assertNotNull(first);
		assertEquals(BigInteger.valueOf(988), first.scannedTo);
		assertTrue(first.behind().isEmpty());

		f.wallet.setHiddenTokens(EnumSet.of(USDT));
		f.source.head = BigInteger.valueOf(1500);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(7_000_000), EthJournalTest.hash(41), 0,
				1200));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, ETH, EthJournalTest.hash(42), 0, 1250));
		int requests = f.source.logContracts.size();
		f.wallet.poll();
		EthHistory hidden = f.journals.readHistory(f.walletId);
		assertNotNull(hidden);
		assertEquals(BigInteger.valueOf(1488), hidden.scannedTo);
		assertEquals(BigInteger.valueOf(989), hidden.behind().get(USDT));
		for (List<EthAddress> c : f.source.logContracts.subList(requests,
				f.source.logContracts.size())) {
			assertFalse(c.contains(EthTokens.USDT.contract));
		}
		assertNotNull(row(f.wallet.history(), DAI,
				EthWallet.HistoryRow.Direction.IN));
		assertNull(row(f.wallet.history(), USDT,
				EthWallet.HistoryRow.Direction.IN));
		EthHistory parsed = EthHistory.parse(hidden.serialize());
		assertEquals(hidden.behind(), parsed.behind());
		assertEquals(hidden.serialize(), parsed.serialize());

		f.wallet.setHiddenTokens(Collections.emptySet());
		int ranges = f.source.logRanges.size();
		f.wallet.poll();
		EthHistory caught = f.journals.readHistory(f.walletId);
		assertNotNull(caught);
		assertTrue(caught.behind().isEmpty());
		assertEquals(BigInteger.valueOf(1488), caught.scannedTo);
		EthWallet.HistoryRow found = row(f.wallet.history(), USDT,
				EthWallet.HistoryRow.Direction.IN);
		assertNotNull(found);
		assertEquals(BigInteger.valueOf(7_000_000), found.amount);
		assertEquals(BigInteger.valueOf(1200), found.block);
		BigInteger firstCatchUp = null;
		for (int i = ranges; i < f.source.logRanges.size(); i++) {
			List<EthAddress> c = f.source.logContracts.get(i);
			if (!c.equals(Collections.singletonList(EthTokens.USDT.contract))) {
				continue;
			}
			BigInteger[] r = f.source.logRanges.get(i);
			if (firstCatchUp == null) firstCatchUp = r[0];
			assertTrue(r[1].compareTo(BigInteger.valueOf(1488)) <= 0);
			assertTrue(r[1].subtract(r[0]).compareTo(BigInteger.valueOf(100))
					< 0);
		}
		assertEquals(BigInteger.valueOf(989), firstCatchUp);
	}

	@Test
	public void aCatchUpTakesAtMostHalfTheBudgetAndTheSharedScanKeepsGoing()
			throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.setHiddenTokens(EnumSet.of(USDT));
		f.source.head = BigInteger.valueOf(3000);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(9_000_000), EthJournalTest.hash(51), 0,
				1500));
		f.wallet.poll();
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(500 + 100
				* EthHistoryScanner.CHUNKS_PER_SCAN - 1), h.scannedTo);
		assertEquals(BigInteger.valueOf(500), h.behind().get(USDT));
		assertEquals(BigInteger.valueOf(2988), h.baselineBlock);
		assertEquals(EthHistoryScanner.CHUNKS_PER_SCAN / 2,
				EthHistoryScanner.CATCH_UP_CHUNKS);

		f.wallet.setHiddenTokens(Collections.emptySet());
		int ranges = f.source.logRanges.size();
		f.wallet.poll();
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(500 + 100
				* EthHistoryScanner.CATCH_UP_CHUNKS), h.behind().get(USDT));
		assertEquals(BigInteger.valueOf(2988), h.scannedTo);
		assertEquals(BigInteger.valueOf(2988), h.baselineBlock);
		int catchUp = 0;
		for (int i = ranges; i < f.source.logRanges.size(); i++) {
			if (f.source.logContracts.get(i).equals(
					Collections.singletonList(EthTokens.USDT.contract))) {
				catchUp++;
			}
		}
		assertEquals(2 * EthHistoryScanner.CATCH_UP_CHUNKS, catchUp);
		assertNull(row(f.wallet.history(), USDT,
				EthWallet.HistoryRow.Direction.IN));

		f.source.head = BigInteger.valueOf(3100);
		f.wallet.poll();
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(500 + 200
				* EthHistoryScanner.CATCH_UP_CHUNKS), h.behind().get(USDT));
		assertEquals(BigInteger.valueOf(3088), h.scannedTo);
		EthWallet.HistoryRow found = row(f.wallet.history(), USDT,
				EthWallet.HistoryRow.Direction.IN);
		assertNotNull(found);
		assertEquals(BigInteger.valueOf(1500), found.block);
		for (int i = 0; i < 3; i++) f.wallet.poll();
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
		assertEquals(BigInteger.valueOf(3088), h.scannedTo);
	}

	@Test
	public void aCatchUpBlockBelowTheStartIsRaisedToTheStart()
			throws Exception {
		EthFixture f = new EthFixture();
		f.journals.writeHistory(f.walletId, EthHistory.parse(
				"ZETHH1\nS,500,988,-,-,0\nB,USDT,100\n"));
		f.wallet.verifyTokens();
		int ranges = f.source.logRanges.size();
		f.wallet.poll();
		BigInteger first = null;
		for (int i = ranges; i < f.source.logRanges.size(); i++) {
			if (f.source.logContracts.get(i).equals(
					Collections.singletonList(EthTokens.USDT.contract))) {
				BigInteger[] r = f.source.logRanges.get(i);
				if (first == null) first = r[0];
				assertTrue(r[0].compareTo(BigInteger.valueOf(500)) >= 0);
			}
		}
		assertEquals(BigInteger.valueOf(500), first);
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
	}

	@Test
	public void aCatchUpLineOfEveryPinnedTokenIsReadAndWorkedOff()
			throws Exception {
		String head = "ZETHH1\nS,500,988,-,-,0\n";
		EthHistory h = EthHistory.parse(head + "B,USDT,800\nB,USDC,700\n");
		assertEquals(BigInteger.valueOf(700),
				h.behind().get(WalletBalanceCache.Asset.USDC));
		assertEquals(BigInteger.valueOf(800), h.behind().get(USDT));
		assertEquals(head + "B,USDT,800\nB,USDC,700\n", h.serialize());
		try {
			EthHistory.parse(head + "B,ETH,700\n");
			fail();
		} catch (EthDecodeException expected) {
		}
		EthFixture f = new EthFixture();
		f.journals.writeHistory(f.walletId, EthHistory.parse(
				head + "B,USDC,700\n"));
		assertNotNull(f.journals.readHistory(f.walletId));
		f.wallet.verifyTokens();
		f.wallet.poll();
		EthHistory after = f.journals.readHistory(f.walletId);
		assertNotNull(after);
		assertTrue(after.behind().isEmpty());
		BigInteger first = null;
		for (int i = 0; i < f.source.logContracts.size(); i++) {
			if (f.source.logContracts.get(i).equals(
					Collections.singletonList(EthTokens.USDC.contract))) {
				if (first == null) first = f.source.logRanges.get(i)[0];
			}
		}
		assertEquals(BigInteger.valueOf(700), first);
	}

	@Test
	public void theFullHistoryDropsTheRowWithTheLowestBlock() throws Exception {
		List<EthHistory.Entry> rows = new java.util.ArrayList<>();
		rows.add(in(1, 5000));
		for (int i = 0; i < EthHistory.MAX_ENTRIES - 1; i++) {
			rows.add(in(100 + i, 1000 + i));
		}
		EthHistory full = EthHistory.empty().withStart(BigInteger.ZERO)
				.advanced(BigInteger.valueOf(6000), rows,
						Collections.emptyMap());
		assertEquals(EthHistory.MAX_ENTRIES, full.entries().size());
		EthHistory next = full.advanced(BigInteger.valueOf(7000),
				Collections.singletonList(in(2, 6500)),
				Collections.emptyMap());
		assertEquals(EthHistory.MAX_ENTRIES, next.entries().size());
		BigInteger lowest = null;
		boolean kept = false;
		boolean added = false;
		for (EthHistory.Entry e : next.entries()) {
			if (lowest == null || e.toBlock.compareTo(lowest) < 0) {
				lowest = e.toBlock;
			}
			if (e.toBlock.equals(BigInteger.valueOf(5000))) kept = true;
			if (e.toBlock.equals(BigInteger.valueOf(6500))) added = true;
		}
		assertTrue(kept);
		assertTrue(added);
		assertEquals(BigInteger.valueOf(1001), lowest);
	}

	private static EthHistory.Entry in(int hash, long block) {
		return new EthHistory.Entry(EthHistory.Kind.TOKEN_IN, USDT,
				BigInteger.ONE, OTHER, EthJournalTest.hash(hash), 0,
				BigInteger.valueOf(block), BigInteger.valueOf(block));
	}

	@Test
	public void aShowOrHideDuringARunDoesNotSplitTheLists() throws Exception {
		EthFixture f = new EthFixture();
		f.source.onCode = () -> f.wallet.setHiddenTokens(EnumSet.of(DAI));
		int requests = f.source.logContracts.size();
		f.wallet.poll();
		assertEquals(EnumSet.of(DAI), f.wallet.hiddenTokens());
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
		boolean daiRead = false;
		for (List<EthAddress> c : f.source.logContracts.subList(requests,
				f.source.logContracts.size())) {
			if (c.contains(EthTokens.DAI.contract)) daiRead = true;
		}
		assertTrue(daiRead);
		f.source.head = BigInteger.valueOf(1100);
		f.wallet.poll();
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(989), h.behind().get(DAI));

		EthFixture g = new EthFixture();
		g.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.TEN);
		g.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ONE);
		g.source.onCode = () -> g.wallet.setHiddenTokens(EnumSet.of(DAI));
		g.wallet.refreshBalances();
		assertEquals(BigInteger.TEN, g.wallet.lastKnownBalances().get(DAI));
		assertTrue(g.wallet.lastKnownBalances().isConfirmed(DAI));
		assertNull(g.wallet.balances().get(DAI));
	}

	@Test
	public void aPlanMadeBeforeHidingIsRefusedBeforeSigning() throws Exception {
		EthFixture f = new EthFixture();
		f.source.estimate = BigInteger.valueOf(50_000);
		f.source.tokenBalance(EthTokens.DAI, OWN,
				ETH.multiply(BigInteger.valueOf(100)));
		EthSendPlan plan = f.wallet.prepare(f.token(DAI, ETH), null, "USD");
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		refused(() -> f.wallet.send(f.gate, auth, plan));
		assertTrue(auth.isInvalidated());
		assertTrue(f.source.broadcasts.isEmpty());
		assertTrue(f.journal().records().isEmpty());

		f.wallet.setHiddenTokens(Collections.emptySet());
		EthSendPlan again = f.wallet.prepare(f.token(DAI, ETH), null, "USD");
		byte[] sent = f.wallet.send(f.gate, f.gate.authorize(again, null),
				again).txHashes().get(0);
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		EthSendPlan speed = f.wallet.prepareSpeedUp(sent);
		f.wallet.send(f.gate, f.gate.authorize(speed, null), speed);
		assertEquals(2, f.source.broadcasts.size());
	}

	@Test
	public void aRefusedHiddenTokenMakesNoNetworkRequest() throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		int calls = f.source.callCount;
		refused(() -> f.wallet.prepare(f.token(DAI, BigInteger.ONE), null,
				"USD"));
		refused(() -> f.wallet.prepareRouterDeposit(new EthWallet.RouterDeposit(
				EthTokens.DAI, BigInteger.ONE,
				EthAddress.parse(EthAddressGuard.ROUTER_V4_1), OTHER, "=:x",
				BigInteger.valueOf(1_765_801_000L), new byte[32])));
		assertEquals(calls, f.source.callCount);
	}

	@Test
	public void hiddenBalancesAreReadFreshOnRequest() throws Exception {
		EthFixture f = new EthFixture();
		assertTrue(f.wallet.hiddenBalancesNow().isEmpty());
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(5000));
		f.wallet.setHiddenTokens(EnumSet.of(DAI));
		assertEquals(Collections.singletonMap(DAI, BigInteger.valueOf(5000)),
				f.wallet.hiddenBalancesNow());
		assertTrue(f.source.touched.contains(EthTokens.DAI.contract));
		f.source.failing.add("head");
		try {
			f.wallet.hiddenBalancesNow();
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SOURCES_DISAGREE, e.reason());
		}
		f.source.failing.clear();
		f.source.failing.add("call");
		refused(() -> f.wallet.hiddenBalancesNow());
		f.source.failing.clear();
		f.source.codes.remove(EthTokens.DAI.contract);
		refused(() -> f.wallet.hiddenBalancesNow());
	}

	@Test
	public void storedCatchUpPositionsAreChecked() throws Exception {
		String head = "ZETHH1\nS,500,988,-,-,0\n";
		assertEquals(BigInteger.valueOf(700), EthHistory.parse(
				head + "B,USDT,700\n").behind().get(USDT));
		for (String bad : new String[] {"B,ETH,700\n", "B,USDT,-1\n",
				"B,USDT,700\nB,USDT,701\n", "B,USDT\n", "B,NOPE,700\n"}) {
			try {
				EthHistory.parse(head + bad);
				fail(bad);
			} catch (EthDecodeException expected) {
			}
		}
		EthHistory.Entry e = new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
				USDT, BigInteger.ONE, OTHER, EthJournalTest.hash(61), 0,
				BigInteger.valueOf(600), BigInteger.valueOf(600));
		try {
			EthHistory.parse(head + e.serialize() + "\nB,USDT,700\n");
			fail();
		} catch (EthDecodeException expected) {
		}
	}
}
