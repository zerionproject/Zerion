package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthUsdcTest {

	private static final WalletBalanceCache.Asset USDC =
			WalletBalanceCache.Asset.USDC;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final BigInteger HELD = BigInteger.valueOf(40_000_000);
	private static final BigInteger AMOUNT = BigInteger.valueOf(12_500_000);
	private static final String OLD_HISTORY =
			"ZETHH1\nS,500,988,-,-,0\nR,DAI,988,0\nR,USDT,988,0\n";

	private interface Call {
		void run() throws EthWalletException;
	}

	private static void refused(EthWalletException.Reason why, Call c) {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(why, e.reason());
		}
	}

	private static EthFixture holding() {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.USDC, OWN, HELD);
		f.source.tokenBalance(EthTokens.USDT, OWN, HELD);
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		f.source.estimate = BigInteger.valueOf(60_000);
		return f;
	}

	private static EthSendPlan plan(EthFixture f) throws EthWalletException {
		return f.wallet.prepare(f.token(USDC, AMOUNT), null, "USD");
	}

	private static int alone(EthFixture f, EthTokens.Token t) {
		int n = 0;
		for (List<EthAddress> asked : f.source.logContracts) {
			if (asked.equals(Collections.singletonList(t.contract))) n++;
		}
		return n;
	}

	@Test
	public void theBalanceIsReadWithTheOtherTokens() {
		EthFixture f = holding();
		EthBalances b = f.wallet.refreshBalances();
		assertTrue(b.allConfirmed());
		assertEquals(HELD, b.get(USDC));
		assertTrue(b.isConfirmed(USDC));
		assertTrue(f.wallet.verifyTokens().contains(EthTokens.USDC));
		assertEquals("40", EthTokens.USDC.format(b.get(USDC)));
	}

	@Test
	public void theSendPlanIsOneTransferCallToThePinnedContract()
			throws Exception {
		EthFixture f = holding();
		EthSendPlan plan = plan(f);
		assertEquals(EthSendPlan.Purpose.TOKEN_TRANSFER, plan.purpose());
		assertEquals(1, plan.steps().size());
		EthSendPlan.Step s = plan.steps().get(0);
		assertEquals(EthJournal.Kind.TOKEN_TRANSFER, s.kind);
		assertSame(EthTokens.USDC, s.token);
		assertEquals(EthTokens.USDC.contract, s.tx.to());
		assertEquals(BigInteger.ZERO, s.tx.value());
		assertArrayEquals(Erc20Calls.transfer(DEST, AMOUNT), s.tx.data());
		assertEquals(DEST, s.counterparty);
		assertEquals(AMOUNT, s.amount);
		assertNull(plan.approvalServes());
		assertTrue(s.tx.gasLimit().compareTo(EthSendPlan.GAS_TOKEN_CAP) <= 0);
	}

	@Test
	public void theFingerprintOfAUsdcSendIsNotThatOfTheSameUsdtSend()
			throws Exception {
		EthFixture a = holding();
		EthFixture b = holding();
		EthFixture c = holding();
		EthSendGate.Authorization usdc = a.gate.authorize(plan(a), null);
		EthSendGate.Authorization again = b.gate.authorize(plan(b), null);
		EthSendGate.Authorization usdt = c.gate.authorize(c.wallet.prepare(
				c.token(USDT, AMOUNT), null, "USD"), null);
		assertArrayEquals(usdc.fingerprint(), again.fingerprint());
		assertFalse(Arrays.equals(usdc.fingerprint(), usdt.fingerprint()));
	}

	@Test
	public void aUsdcSendIsJournaledSentAndSettledByItsTransferLog()
			throws Exception {
		EthFixture f = holding();
		EthSendPlan plan = plan(f);
		byte[] hash = f.wallet.send(f.gate, f.gate.authorize(plan, null),
				plan).txHashes().get(0);
		assertEquals(1, f.source.broadcasts.size());
		EthJournal.Record r = f.journal().find(hash);
		assertNotNull(r);
		assertEquals(EthJournal.Kind.TOKEN_TRANSFER, r.kind);
		assertEquals(AMOUNT, r.amount);
		assertEquals(DEST, r.counterparty);
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(USDC, rows.get(0).asset);
		assertEquals(AMOUNT, rows.get(0).amount);
		assertEquals(EthWallet.HistoryRow.Direction.OUT,
				rows.get(0).direction);
		assertEquals("12.5", EthTokens.USDC.format(rows.get(0).amount));

		f.source.receipt(hash, 1, 995, (byte) 2, Collections.singletonList(
				FakeChainSource.transferLog(EthTokens.USDT, OWN, DEST, AMOUNT,
						hash, 0, 995)));
		f.wallet.poll();
		assertEquals(EthJournal.Outcome.UNCLEAR,
				f.journal().find(hash).outcome);
		f.source.receipt(hash, 1, 995, (byte) 2, Collections.singletonList(
				FakeChainSource.transferLog(EthTokens.USDC, OWN, DEST, AMOUNT,
						hash, 0, 995)));
		f.wallet.poll();
		assertEquals(EthJournal.Outcome.SUCCEEDED,
				f.journal().find(hash).outcome);
	}

	@Test
	public void aPausedUsdcCannotBeSent() {
		EthFixture f = holding();
		f.source.usdc(true);
		refused(EthWalletException.Reason.USDC_PAUSED, () -> plan(f));
		assertTrue(f.store.handedOut.isEmpty());
	}

	@Test
	public void usdcCannotBeSentFromOrToABlacklistedAddress() {
		EthFixture own = holding();
		own.source.answer(EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(OWN), FakeChainSource.word(1));
		refused(EthWalletException.Reason.USDC_FROZEN, () -> plan(own));
		EthFixture other = holding();
		other.source.answer(EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(DEST), FakeChainSource.word(1));
		refused(EthWalletException.Reason.USDC_FROZEN, () -> plan(other));
		assertTrue(other.store.handedOut.isEmpty());
	}

	@Test
	public void usdcCannotBeSentWhenTheIssuerStateCannotBeRead() {
		EthFixture strange = holding();
		strange.source.answer(EthTokens.USDC.contract, Erc20Calls.paused(),
				FakeChainSource.word(2));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> plan(strange));
		EthFixture silent = holding();
		silent.source.calls.remove(FakeChainSource.selectorKey(
				EthTokens.USDC.contract, Erc20Calls.isBlacklisted(OWN)) + "*");
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> plan(silent));
	}

	@Test
	public void theIssuerStateIsAskedBeforeEveryPlan() throws Exception {
		EthFixture f = holding();
		plan(f);
		EthAddress c = EthTokens.USDC.contract;
		assertTrue(f.source.asked.contains(FakeChainSource.key(c,
				Erc20Calls.paused())));
		assertTrue(f.source.asked.contains(FakeChainSource.key(c,
				Erc20Calls.isBlacklisted(OWN))));
		assertTrue(f.source.asked.contains(FakeChainSource.key(c,
				Erc20Calls.isBlacklisted(DEST))));
		f.source.usdc(true);
		refused(EthWalletException.Reason.USDC_PAUSED, () -> plan(f));
	}

	@Test
	public void aSpeedUpOfAUsdcSendAsksTheIssuerStateAgain()
			throws Exception {
		EthFixture f = holding();
		EthSendPlan plan = plan(f);
		byte[] hash = f.wallet.send(f.gate, f.gate.authorize(plan, null),
				plan).txHashes().get(0);
		assertNotNull(f.wallet.prepareSpeedUp(hash));
		f.source.answer(EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(DEST), FakeChainSource.word(1));
		refused(EthWalletException.Reason.USDC_FROZEN,
				() -> f.wallet.prepareSpeedUp(hash));
		f.source.answer(EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(DEST), FakeChainSource.word(0));
		f.source.usdc(true);
		refused(EthWalletException.Reason.USDC_PAUSED,
				() -> f.wallet.prepareSpeedUp(hash));
		assertNotNull(f.wallet.prepareCancel(hash));
	}

	@Test
	public void aHiddenUsdcIsNotReadAndCannotBeSent() {
		EthFixture f = holding();
		f.wallet.setHiddenTokens(EnumSet.of(USDC));
		assertEquals(EnumSet.of(USDC), f.wallet.hiddenTokens());
		EthBalances b = f.wallet.refreshBalances();
		assertNull(b.get(USDC));
		assertEquals(HELD, b.get(USDT));
		assertFalse(f.source.touched.contains(EthTokens.USDC.contract));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE, () -> plan(f));
		assertFalse(f.source.touched.contains(EthTokens.USDC.contract));
	}

	@Test
	public void moreThanTheBalanceCannotBeSent() {
		EthFixture f = holding();
		refused(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.token(USDC,
						HELD.add(BigInteger.ONE)), null, "USD"));
	}

	@Test
	public void anIncomingUsdcTransferIsARowWithSixDecimals()
			throws Exception {
		EthFixture f = new EthFixture();
		byte[] hash = EthJournalTest.hash(31);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDC, OTHER,
				OWN, AMOUNT, hash, 0, 600));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDC, OTHER,
				OWN, BigInteger.valueOf(99_999), EthJournalTest.hash(32), 1,
				601));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDC, OTHER,
				OWN, BigInteger.ZERO, EthJournalTest.hash(33), 2, 602));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDC, OWN,
				OTHER, BigInteger.valueOf(100_000), EthJournalTest.hash(34),
				3, 603));
		f.wallet.verifyTokens();
		f.wallet.poll();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(3, rows.size());
		EthWallet.HistoryRow in = null;
		EthWallet.HistoryRow small = null;
		EthWallet.HistoryRow out = null;
		for (EthWallet.HistoryRow r : rows) {
			assertEquals(USDC, r.asset);
			if (r.direction == EthWallet.HistoryRow.Direction.OUT_OTHER) {
				out = r;
			} else if (r.visibility == EthPoisonGuard.Row.SMALL_INCOMING) {
				small = r;
			} else {
				in = r;
			}
		}
		assertNotNull(in);
		assertNotNull(small);
		assertNotNull(out);
		assertEquals(EthWallet.HistoryRow.Direction.IN, in.direction);
		assertEquals(AMOUNT, in.amount);
		assertEquals("12.5", EthTokens.USDC.format(in.amount));
		assertEquals(OTHER, in.counterparty);
		assertArrayEquals(hash, in.txHash());
		assertEquals(BigInteger.valueOf(600), in.block);
		assertEquals(EthPoisonGuard.Row.SHOWN, in.visibility);
		assertEquals("0.099999", EthTokens.USDC.format(small.amount));
		assertEquals(EthPoisonGuard.Row.SMALL_INCOMING, EthPoisonGuard.rowFor(
				true, EthTokens.USDC, BigInteger.valueOf(99_999)));
		assertEquals(EthPoisonGuard.Row.SHOWN, EthPoisonGuard.rowFor(true,
				EthTokens.USDC, BigInteger.valueOf(100_000)));
		assertEquals(EthPoisonGuard.Row.HIDDEN, EthPoisonGuard.rowFor(true,
				EthTokens.USDC, BigInteger.ZERO));
		EthHistory stored = f.journals.readHistory(f.walletId);
		assertNotNull(stored);
		assertTrue(stored.serialize().contains("E,TOKEN_IN,USDC,12500000,"));
		assertEquals(stored.serialize(),
				EthHistory.parse(stored.serialize()).serialize());
	}

	@Test
	public void aNewWalletReadsUsdcInTheSharedScanFromTheStart()
			throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		f.wallet.poll();
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
		assertNotNull(h.refs().get(USDC));
		assertEquals(0, alone(f, EthTokens.USDC));
		assertFalse(f.source.logContracts.isEmpty());
		for (List<EthAddress> asked : f.source.logContracts) {
			assertEquals(Arrays.asList(EthTokens.DAI.contract,
					EthTokens.USDT.contract, EthTokens.USDC.contract), asked);
		}
	}

	@Test
	public void aWalletFromBeforeUsdcReadsItsUsdcTransfersFromTheStartOnce()
			throws Exception {
		EthFixture f = new EthFixture();
		f.journals.writeHistory(f.walletId, EthHistory.parse(OLD_HISTORY));
		byte[] hash = EthJournalTest.hash(41);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDC, OTHER,
				OWN, AMOUNT, hash, 0, 600));
		f.wallet.verifyTokens();
		f.wallet.poll();
		BigInteger first = null;
		BigInteger last = null;
		for (int i = 0; i < f.source.logContracts.size(); i++) {
			if (!f.source.logContracts.get(i).equals(
					Collections.singletonList(EthTokens.USDC.contract))) {
				continue;
			}
			BigInteger[] r = f.source.logRanges.get(i);
			if (first == null) first = r[0];
			last = r[1];
		}
		assertEquals(BigInteger.valueOf(500), first);
		assertEquals(BigInteger.valueOf(988), last);
		assertEquals(0, alone(f, EthTokens.DAI));
		assertEquals(0, alone(f, EthTokens.USDT));
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
		assertNotNull(h.refs().get(USDC));
		int found = 0;
		for (EthHistory.Entry e : h.entries()) {
			if (e.asset != USDC) continue;
			found++;
			assertEquals(AMOUNT, e.amount);
			assertArrayEquals(hash, e.txHash());
		}
		assertEquals(1, found);
		int asked = alone(f, EthTokens.USDC);
		assertTrue(asked > 0);
		f.wallet.poll();
		f.wallet.poll();
		assertEquals(asked, alone(f, EthTokens.USDC));
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		found = 0;
		for (EthHistory.Entry e : h.entries()) if (e.asset == USDC) found++;
		assertEquals(1, found);
	}

	@Test
	public void aLongPastIsReadInBoundedStepsAndTheSharedScanKeepsGoing()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.head = BigInteger.valueOf(5_000);
		f.source.finalized = BigInteger.valueOf(4_900);
		f.journals.writeHistory(f.walletId, EthHistory.parse(
				"ZETHH1\nS,500,4900,-,-,0\nR,DAI,4900,0\nR,USDT,4900,0\n"));
		f.wallet.verifyTokens();
		f.wallet.poll();
		assertEquals(EthHistoryScanner.CATCH_UP_CHUNKS,
				alone(f, EthTokens.USDC) / 2);
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(500 + 100
				* EthHistoryScanner.CATCH_UP_CHUNKS), h.behind().get(USDC));
		assertEquals(BigInteger.valueOf(4_988), h.scannedTo);
		for (int i = 0; i < 6; i++) f.wallet.poll();
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
	}

	@Test
	public void aUsdcHiddenInAWalletFromBeforeIsStillReadFromTheStartLater()
			throws Exception {
		EthFixture f = new EthFixture();
		f.journals.writeHistory(f.walletId, EthHistory.parse(OLD_HISTORY));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDC, OTHER,
				OWN, AMOUNT, EthJournalTest.hash(42), 0, 600));
		f.wallet.setHiddenTokens(EnumSet.of(USDC));
		f.wallet.verifyTokens();
		f.wallet.poll();
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(500), h.behind().get(USDC));
		assertEquals(0, alone(f, EthTokens.USDC));
		assertTrue(f.wallet.history().isEmpty());
		f.wallet.setHiddenTokens(EnumSet.noneOf(
				WalletBalanceCache.Asset.class));
		f.wallet.verifyTokens();
		f.wallet.poll();
		h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertTrue(h.behind().isEmpty());
		assertEquals(1, f.wallet.history().size());
		assertEquals(USDC, f.wallet.history().get(0).asset);
	}

	@Test
	public void theMarkForAnUnreadPastIsSetOnlyWhereNothingOfTheTokenIsKnown()
			throws Exception {
		BigInteger start = BigInteger.valueOf(500);
		EthHistory old = EthHistory.parse(OLD_HISTORY);
		EthHistory marked = old.unreadFrom(USDC, start);
		assertEquals(start, marked.behind().get(USDC));
		assertEquals("ZETHH1\nS,500,988,-,-,0\nB,USDC,500\nR,DAI,988,0\n"
				+ "R,USDT,988,0\n", marked.serialize());
		assertSame(marked, marked.unreadFrom(USDC, start));
		assertSame(old, old.unreadFrom(DAI, start));
		assertSame(old, old.unreadFrom(USDT, start));

		EthHistory never = EthHistory.parse("ZETHH1\nS,500,-,-,-,0\n");
		assertSame(never, never.unreadFrom(USDC, start));
		EthHistory behind = EthHistory.parse(
				"ZETHH1\nS,500,988,-,-,0\nB,USDC,700\n");
		assertSame(behind, behind.unreadFrom(USDC, start));
		EthHistory known = EthHistory.parse(
				"ZETHH1\nS,500,988,-,-,0\nR,USDC,988,0\n");
		assertSame(known, known.unreadFrom(USDC, start));
		EthHistory row = old.advanced(BigInteger.valueOf(989),
				Collections.singletonList(new EthHistory.Entry(
						EthHistory.Kind.TOKEN_IN, USDC, AMOUNT, OTHER,
						EthJournalTest.hash(43), 0, BigInteger.valueOf(989),
						BigInteger.valueOf(989))), Collections.emptyMap());
		assertSame(row, row.unreadFrom(USDC, start));
	}
}
