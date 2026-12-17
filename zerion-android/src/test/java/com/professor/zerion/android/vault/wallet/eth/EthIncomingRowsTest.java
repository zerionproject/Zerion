package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthIncomingRowsTest {

	private static final BigInteger FEE = BigInteger.valueOf(21_000)
			.multiply(FakeChainSource.GWEI.multiply(BigInteger.TEN));
	private static final BigInteger HALF = ETH.divide(BigInteger.valueOf(2));
	private static final BigInteger QUARTER = ETH.divide(BigInteger.valueOf(4));
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;

	private static BigInteger eth(long n) {
		return ETH.multiply(BigInteger.valueOf(n));
	}

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static EthFixture started() throws Exception {
		EthFixture f = new EthFixture("pw");
		f.source.balanceFrom(OWN, 0, eth(5));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, n(100));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
		cycle(f, 1000);
		assertTrue(f.wallet.history().isEmpty());
		EthHistory h = stored(f);
		assertEquals(n(988), h.baselineBlock);
		assertEquals(n(988), h.refs().get(DAI).block);
		return f;
	}

	private static EthHistory stored(EthFixture f) {
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		return h;
	}

	private static EthWallet reopened(EthFixture f) {
		FakeChainSource dead = new FakeChainSource();
		dead.failing.add("*");
		dead.failure = EthSourceException.Reason.UNREACHABLE;
		return new EthWallet(f.walletId, OWN, dead, f.journals, null,
				BigInteger.valueOf(500), f.wall::get);
	}

	private static void read(EthFixture f, long head) {
		f.source.head = n(head);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
	}

	private static void cycle(EthFixture f, long head) throws Exception {
		read(f, head);
		f.wallet.poll(f.wallet.takeFreshHead());
	}

	private static List<EthWallet.HistoryRow> incoming(EthWallet w) {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : w.history()) {
			if (r.direction == EthWallet.HistoryRow.Direction.IN) out.add(r);
		}
		return out;
	}

	private static List<EthWallet.HistoryRow> incoming(EthWallet w,
			WalletBalanceCache.Asset asset) {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : incoming(w)) {
			if (r.asset == asset) out.add(r);
		}
		return out;
	}

	private static BigInteger sum(List<EthWallet.HistoryRow> rows) {
		BigInteger total = BigInteger.ZERO;
		for (EthWallet.HistoryRow r : rows) total = total.add(r.amount);
		return total;
	}

	private static EthJournal.Record sent(int tag, long nonce,
			EthJournal.Kind kind, @Nullable WalletBalanceCache.Asset asset,
			EthAddress to, BigInteger value, BigInteger amount) {
		EthTx tx = EthTx.mainnet(n(nonce), BigInteger.ONE, BigInteger.TEN,
				n(21_000), to, value, new byte[0]);
		return EthJournal.Record.signed(EthJournalTest.hash(tag), tx, kind,
				asset, DEST, amount, new byte[] {2, 3, 4}, null,
				"0011223344556677", null, 1000).unmined(
				EthJournal.State.SENT, 1001);
	}

	private static void mined(EthFixture f, int tag, int status, long block,
			List<EthChainSource.Log> logs) {
		f.source.receipt(EthJournalTest.hash(tag), status, block, (byte) 7,
				logs);
	}

	private static void nonces(EthFixture f, long used) {
		f.source.nonces = new EthChainSource.Nonces(n(used), n(used), n(used));
	}

	private static EthJournal.Record record(EthFixture f, int tag) {
		EthJournal.Record r = f.journal().find(EthJournalTest.hash(tag));
		assertNotNull(r);
		return r;
	}

	@Test
	public void anEthIncreaseIsListedWithTheBalanceSurvivesAReloadAndSettlesOnce()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		read(f, 1003);
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		EthWallet.HistoryRow r = rows.get(0);
		assertEquals(EthWallet.HistoryRow.Direction.IN, r.direction);
		assertEquals(WalletBalanceCache.Asset.ETH, r.asset);
		assertEquals(eth(2), r.amount);
		assertTrue(r.provisional);
		assertNull(r.txHash());
		assertEquals(n(989), r.fromBlock);
		assertEquals(n(1003), r.block);
		assertEquals(n(988), stored(f).baselineBlock);
		assertTrue(stored(f).entries().isEmpty());

		EthWallet again = reopened(f);
		assertEquals(eth(7),
				again.balances().get(WalletBalanceCache.Asset.ETH));
		rows = again.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertEquals(eth(2), rows.get(0).amount);

		f.wallet.poll(f.wallet.takeFreshHead());
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(eth(2), rows.get(0).amount);

		cycle(f, 1013);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertEquals(eth(2), rows.get(0).amount);
		assertEquals(n(1001), stored(f).baselineBlock);

		cycle(f, 1014);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertEquals(EthWallet.HistoryRow.Direction.IN, rows.get(0).direction);
		assertEquals(eth(2), rows.get(0).amount);
		assertTrue(stored(f).pending().isEmpty());
		cycle(f, 1040);
		cycle(f, 1100);
		assertEquals(1, f.wallet.history().size());
		rows = reopened(f).history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertEquals(eth(2), rows.get(0).amount);
	}

	@Test
	public void nothingIsStoredAsSettledFromAReadingAtTheHead()
			throws Exception {
		EthFixture fresh = new EthFixture("pw");
		fresh.source.balanceFrom(OWN, 0, eth(5));
		fresh.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, n(100));
		fresh.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0,
				BigInteger.ZERO);
		read(fresh, 1000);
		EthHistory h = stored(fresh);
		assertNull(h.baselineBlock);
		assertTrue(h.refs().isEmpty());
		assertTrue(h.entries().isEmpty());
		assertEquals(n(1000),
				h.last().get(WalletBalanceCache.Asset.ETH).block);

		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1002, n(130));
		read(f, 1003);
		h = stored(f);
		assertEquals(n(988), h.baselineBlock);
		assertEquals(eth(5), h.baselineWei);
		assertEquals(n(988), h.refs().get(DAI).block);
		assertEquals(n(100), h.refs().get(DAI).amount);
		assertTrue(h.entries().isEmpty());
		assertEquals(2, h.pending().size());
		f.wallet.poll(f.wallet.takeFreshHead());
		h = stored(f);
		assertEquals(n(991), h.scannedTo);
		assertEquals(n(991), h.baselineBlock);
		assertEquals(n(988), h.refs().get(DAI).block);
		assertTrue(h.entries().isEmpty());
		for (BigInteger asked : f.source.callBlocks) {
			assertTrue(asked.equals(n(1000)) || asked.equals(n(1003))
					|| asked.compareTo(n(991)) <= 0);
		}
	}

	@Test
	public void ownSendsFeesAndSwapDepositsNeverBecomeIncomingRowsAndLaterReceiptsStillGetTheirRow()
			throws Exception {
		EthFixture f = started();
		EthJournal journal = EthJournal.empty()
				.put(sent(1, 0, EthJournal.Kind.ETH_TRANSFER,
						WalletBalanceCache.Asset.ETH, DEST, ETH, ETH))
				.put(sent(2, 1, EthJournal.Kind.APPROVE, DAI,
						EthTokens.DAI.contract, BigInteger.ZERO, n(40)))
				.put(sent(3, 2, EthJournal.Kind.ROUTER_DEPOSIT, DAI, DEST,
						BigInteger.ZERO, n(40)))
				.put(sent(4, 3, EthJournal.Kind.ROUTER_DEPOSIT,
						WalletBalanceCache.Asset.ETH, DEST, HALF, HALF))
				.put(sent(5, 4, EthJournal.Kind.ETH_TRANSFER,
						WalletBalanceCache.Asset.ETH, DEST, ETH, ETH));
		f.journals.writeDurably(f.walletId, journal);
		EthChainSource.Log deposit = FakeChainSource.transferLog(
				EthTokens.DAI, OWN, DEST, n(40), EthJournalTest.hash(3), 0,
				1004);
		mined(f, 1, 1, 1003, Collections.emptyList());
		mined(f, 2, 1, 1003, Collections.singletonList(
				FakeChainSource.approvalLog(EthTokens.DAI, OWN, DEST, n(40),
						EthJournalTest.hash(2), 1003)));
		mined(f, 3, 1, 1004, Collections.singletonList(deposit));
		mined(f, 4, 1, 1005, Collections.emptyList());
		mined(f, 5, 0, 1006, Collections.emptyList());
		f.source.logs.add(deposit);
		nonces(f, 5);
		BigInteger at = eth(5).subtract(ETH).subtract(FEE).subtract(FEE);
		f.source.balanceFrom(OWN, 1003, at);
		at = at.subtract(FEE);
		f.source.balanceFrom(OWN, 1004, at);
		at = at.subtract(HALF).subtract(FEE);
		f.source.balanceFrom(OWN, 1005, at);
		BigInteger left = at.subtract(FEE);
		f.source.balanceFrom(OWN, 1006, left);
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1004, n(60));

		cycle(f, 1007);
		assertEquals(EthJournal.State.INCLUDED, record(f, 3).state);
		assertEquals(EthJournal.Outcome.UNCLEAR, record(f, 3).outcome);
		assertEquals(EthJournal.Outcome.UNCLEAR, record(f, 4).outcome);
		assertEquals(EthJournal.Outcome.SUCCEEDED, record(f, 2).outcome);
		assertEquals(EthJournal.Outcome.FAILED, record(f, 5).outcome);
		assertTrue(incoming(f.wallet).isEmpty());
		assertEquals(5, f.wallet.history().size());

		cycle(f, 1017);
		assertEquals(EthJournal.State.CONFIRMED, record(f, 3).state);
		assertEquals(EthJournal.Outcome.UNCLEAR, record(f, 3).outcome);
		assertTrue(incoming(f.wallet).isEmpty());
		cycle(f, 1030);
		assertTrue(incoming(f.wallet).isEmpty());
		assertTrue(incoming(reopened(f)).isEmpty());
		EthHistory h = stored(f);
		assertEquals(n(1018), h.baselineBlock);
		assertEquals(left, h.baselineWei);
		assertEquals(n(40), h.flow(DAI).out);
		assertEquals(BigInteger.ZERO, h.flow(DAI).in);
		assertEquals(5, f.wallet.history().size());

		f.source.balanceFrom(OWN, 1031, left.add(QUARTER));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1031, n(75));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, n(15), EthJournalTest.hash(9), 0, 1031));
		read(f, 1032);
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(2, in.size());
		for (EthWallet.HistoryRow r : in) {
			assertTrue(r.provisional);
			assertEquals(r.asset == WalletBalanceCache.Asset.ETH ? QUARTER
					: n(15), r.amount);
		}
		assertEquals(2, incoming(reopened(f)).size());
		f.wallet.poll(f.wallet.takeFreshHead());
		in = incoming(f.wallet, DAI);
		assertEquals(1, in.size());
		assertFalse(in.get(0).provisional);
		assertTrue(in.get(0).confirming);
		assertEquals(n(15), in.get(0).amount);
		assertEquals(1, incoming(f.wallet,
				WalletBalanceCache.Asset.ETH).size());

		cycle(f, 1050);
		cycle(f, 1100);
		in = incoming(f.wallet);
		assertEquals(2, in.size());
		for (EthWallet.HistoryRow r : in) {
			assertFalse(r.provisional);
			assertFalse(r.confirming);
			assertEquals(r.asset == WalletBalanceCache.Asset.ETH ? QUARTER
					: n(15), r.amount);
		}
		assertEquals(2, incoming(reopened(f)).size());
	}

	@Test
	public void aRowAlreadyShownStaysWhileAnOwnSendSettlesAndALaterReceiptWaitsForIt()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(6));
		cycle(f, 1003);
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(ETH, in.get(0).amount);
		assertTrue(in.get(0).provisional);

		f.journals.writeDurably(f.walletId, EthJournal.empty().put(sent(1, 0,
				EthJournal.Kind.ETH_TRANSFER, WalletBalanceCache.Asset.ETH,
				DEST, eth(2), eth(2))));
		cycle(f, 1004);
		assertEquals(EthJournal.State.SENT, record(f, 1).state);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(ETH, in.get(0).amount);
		assertEquals(ETH, sum(incoming(reopened(f))));

		mined(f, 1, 1, 1006, Collections.emptyList());
		nonces(f, 1);
		BigInteger after = eth(4).subtract(FEE);
		f.source.balanceFrom(OWN, 1006, after);
		cycle(f, 1007);
		assertEquals(EthJournal.State.INCLUDED, record(f, 1).state);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(ETH, in.get(0).amount);

		f.source.balanceFrom(OWN, 1008, after.add(HALF));
		cycle(f, 1009);
		cycle(f, 1016);
		assertEquals(EthJournal.State.INCLUDED, record(f, 1).state);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(ETH, in.get(0).amount);
		assertEquals(1, incoming(reopened(f)).size());

		cycle(f, 1017);
		assertEquals(EthJournal.State.CONFIRMED, record(f, 1).state);
		in = incoming(f.wallet);
		assertEquals(2, in.size());
		assertEquals(ETH.add(HALF), sum(in));
		for (EthWallet.HistoryRow r : in) {
			assertTrue(r.amount.equals(ETH) || r.amount.equals(HALF));
			assertEquals(r.amount.equals(HALF), r.provisional);
		}

		cycle(f, 1030);
		cycle(f, 1060);
		cycle(f, 1100);
		in = incoming(f.wallet);
		assertEquals(2, in.size());
		assertEquals(ETH.add(HALF), sum(in));
		for (EthWallet.HistoryRow r : in) {
			assertFalse(r.provisional);
			assertTrue(r.amount.equals(ETH) || r.amount.equals(HALF));
		}
		assertEquals(ETH.add(HALF), sum(incoming(reopened(f))));
		assertTrue(stored(f).pending().isEmpty());
	}

	@Test
	public void aTokenRowAlreadyShownStaysWhileAnOwnTokenSendSettles()
			throws Exception {
		EthFixture f = started();
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1002, n(130));
		cycle(f, 1003);
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(30), in.get(0).amount);
		assertTrue(in.get(0).provisional);

		f.journals.writeDurably(f.walletId, EthJournal.empty().put(sent(1, 0,
				EthJournal.Kind.TOKEN_TRANSFER, DAI, EthTokens.DAI.contract,
				BigInteger.ZERO, n(10))));
		cycle(f, 1004);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(30), in.get(0).amount);

		EthChainSource.Log out = FakeChainSource.transferLog(EthTokens.DAI,
				OWN, DEST, n(10), EthJournalTest.hash(1), 0, 1006);
		mined(f, 1, 1, 1006, Collections.singletonList(out));
		f.source.logs.add(out);
		nonces(f, 1);
		f.source.balanceFrom(OWN, 1006, eth(5).subtract(FEE));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1006, n(120));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1008, n(125));
		cycle(f, 1009);
		assertEquals(EthJournal.State.INCLUDED, record(f, 1).state);
		assertEquals(EthJournal.Outcome.SUCCEEDED, record(f, 1).outcome);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(30), in.get(0).amount);

		cycle(f, 1017);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(30), in.get(0).amount);

		cycle(f, 1018);
		in = incoming(f.wallet);
		assertEquals(2, in.size());
		assertEquals(n(35), sum(in));
		cycle(f, 1040);
		cycle(f, 1100);
		in = incoming(f.wallet);
		assertEquals(2, in.size());
		for (EthWallet.HistoryRow r : in) {
			assertFalse(r.provisional);
			assertEquals(DAI, r.asset);
			assertTrue(r.amount.equals(n(30)) || r.amount.equals(n(5)));
		}
		assertEquals(n(35), sum(in));
		assertTrue(incoming(f.wallet, WalletBalanceCache.Asset.ETH).isEmpty());
	}

	@Test
	public void aTokenIncreaseIsListedAtOnceThenReplacedByItsTransfer()
			throws Exception {
		EthFixture f = started();
		byte[] hash = EthJournalTest.hash(5);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, n(30), hash, 0, 1002));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1002, n(130));
		f.source.head = n(1003);
		EthBalances seen = f.wallet.refreshBalances();
		assertEquals(n(130), seen.get(DAI));
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertNull(rows.get(0).txHash());
		assertEquals(DAI, rows.get(0).asset);
		assertEquals(n(30), rows.get(0).amount);
		assertEquals(1, reopened(f).history().size());

		f.wallet.poll(f.wallet.takeFreshHead());
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertTrue(rows.get(0).confirming);
		assertNotNull(rows.get(0).txHash());
		assertEquals(n(30), rows.get(0).amount);

		List<EthWallet.HistoryRow> closed = reopened(f).history();
		assertEquals(1, closed.size());
		assertEquals(n(30), closed.get(0).amount);

		cycle(f, 1030);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertFalse(rows.get(0).confirming);
		assertNotNull(rows.get(0).txHash());
		assertTrue(stored(f).pending().isEmpty());
		cycle(f, 1070);
		cycle(f, 1100);
		assertEquals(1, f.wallet.history().size());
		assertEquals(1, reopened(f).history().size());
	}

	@Test
	public void aTokenIncreaseWithoutATransferStaysAsOnePlainRow()
			throws Exception {
		EthFixture f = started();
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1002, n(130));
		cycle(f, 1003);
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		cycle(f, 1010);
		cycle(f, 1014);
		assertEquals(1, f.wallet.history().size());
		assertTrue(f.wallet.history().get(0).provisional);
		assertEquals(n(988), stored(f).refs().get(DAI).block);
		cycle(f, 1015);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertNull(rows.get(0).txHash());
		assertEquals(DAI, rows.get(0).asset);
		assertEquals(n(30), rows.get(0).amount);
		assertEquals(n(1003), stored(f).refs().get(DAI).block);
		cycle(f, 1100);
		cycle(f, 1130);
		assertEquals(1, f.wallet.history().size());
		rows = reopened(f).history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertEquals(n(30), rows.get(0).amount);
	}

	@Test
	public void aTokenPaymentMovedByAOneBlockReorgIsListedOnce()
			throws Exception {
		EthFixture f = started();
		byte[] hash = EthJournalTest.hash(5);
		EthChainSource.Log first = FakeChainSource.transferLog(EthTokens.DAI,
				OTHER, OWN, n(30), hash, 0, 1003);
		f.source.logs.add(first);
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1003, n(130));
		cycle(f, 1003);
		assertEquals(1, incoming(f.wallet).size());
		EthHistory h = stored(f);
		assertEquals(n(988), h.refs().get(DAI).block);
		assertTrue(h.entries().isEmpty());

		f.source.logs.remove(first);
		f.source.callSteps.clear();
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, n(100));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1004, n(130));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, n(30), hash, 0, 1004));
		cycle(f, 1004);
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(30), in.get(0).amount);
		for (long head : new long[] {1010, 1015, 1016, 1030, 1070, 1100}) {
			cycle(f, head);
			in = incoming(f.wallet);
			assertEquals(1, in.size());
			assertEquals(n(30), in.get(0).amount);
		}
		assertFalse(in.get(0).provisional);
		assertFalse(in.get(0).confirming);
		assertNotNull(in.get(0).txHash());
		assertEquals(n(1004), in.get(0).block);
		in = incoming(reopened(f));
		assertEquals(1, in.size());
		assertEquals(n(30), in.get(0).amount);
	}

	@Test
	public void aRangeThatCouldNotBeReadMovesTheTokenReferenceWithoutAPlainRow()
			throws Exception {
		EthFixture f = started();
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1002, n(130));
		f.source.failing.add("logs");
		f.source.failure = EthSourceException.Reason.MALFORMED;
		for (int i = 0; i < EthHistoryScanner.MAX_RANGE_FAILURES; i++) {
			cycle(f, 1020);
		}
		f.source.failing.clear();
		EthHistory h = stored(f);
		assertEquals(n(1008), h.scannedTo);
		assertEquals(n(1008), h.refs().get(DAI).block);
		assertEquals(n(130), h.refs().get(DAI).amount);
		for (EthHistory.Entry e : h.entries()) {
			assertEquals(EthHistory.Kind.GAP, e.kind);
		}
		cycle(f, 1021);
		assertTrue(incoming(f.wallet).isEmpty());
		assertTrue(stored(f).pending().isEmpty());

		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1030, n(145));
		read(f, 1031);
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(15), in.get(0).amount);
		assertTrue(in.get(0).provisional);
		for (long head : new long[] {1043, 1060, 1100}) cycle(f, head);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(n(15), in.get(0).amount);
		assertFalse(in.get(0).provisional);
	}

	@Test
	public void aHiddenTokenGetsNoIncomingRow() throws Exception {
		EthFixture f = started();
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1002, n(130));
		read(f, 1003);
		assertEquals(1, f.wallet.history().size());
		f.wallet.setHiddenTokens(java.util.EnumSet.of(DAI));
		assertTrue(f.wallet.history().isEmpty());
		read(f, 1004);
		assertTrue(f.wallet.history().isEmpty());
		assertTrue(stored(f).pending().isEmpty());
	}

	@Test
	public void aTokenThatFailedItsCheckOnlyStopsItsOwnWork() throws Exception {
		EthFixture f = new EthFixture("pw");
		f.source.token(EthTokens.DAI, 8, "DAI");
		f.source.balanceFrom(OWN, 0, eth(5));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, n(100));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
		f.source.head = n(1000);
		EthBalances seen = f.wallet.refreshBalances();
		assertNull(seen.get(DAI));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.USDT));
		f.wallet.poll(f.wallet.takeFreshHead());
		assertTrue(f.wallet.unavailableTokens().contains(EthTokens.DAI));
		EthHistory h = stored(f);
		assertEquals(n(988), h.scannedTo);
		assertEquals(n(988), h.baselineBlock);
		assertEquals(n(988),
				h.refs().get(WalletBalanceCache.Asset.USDT).block);
		assertNull(h.refs().get(DAI));

		f.source.balanceFrom(OWN, 1002, eth(6));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 1002, n(7));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, n(7), EthJournalTest.hash(8), 0, 1002));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, n(3), EthJournalTest.hash(9), 0, 1002));
		f.source.head = n(1003);
		seen = f.wallet.refreshBalances();
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(2, in.size());
		for (EthWallet.HistoryRow r : in) {
			assertTrue(r.provisional);
			assertTrue(r.asset != DAI);
		}
		for (long head : new long[] {1003, 1014, 1040}) {
			f.source.head = n(head);
			f.wallet.refreshBalances();
			f.wallet.poll(f.wallet.takeFreshHead());
		}
		in = incoming(f.wallet);
		assertEquals(2, in.size());
		for (EthWallet.HistoryRow r : in) {
			assertFalse(r.provisional);
			assertFalse(r.confirming);
			assertEquals(r.asset == WalletBalanceCache.Asset.ETH ? ETH : n(7),
					r.amount);
			assertTrue(r.asset != DAI);
		}
		h = stored(f);
		assertEquals(n(1028), h.scannedTo);
		assertEquals(n(1028), h.baselineBlock);
		assertFalse(f.source.logContracts.isEmpty());
		for (List<EthAddress> asked : f.source.logContracts) {
			assertFalse(asked.contains(EthTokens.DAI.contract));
		}
		long seenAt = h.last().get(WalletBalanceCache.Asset.ETH).at;
		f.wall.addAndGet(EthWallet.RENEW_AFTER_MS);
		f.wallet.refreshBalances();
		assertEquals(seenAt + EthWallet.RENEW_AFTER_MS, stored(f).last().get(
				WalletBalanceCache.Asset.ETH).at);
	}

	@Test
	public void entriesDroppedForSpaceNeverCreateAPlainRow() throws Exception {
		assertEquals(BigInteger.ZERO, plainAfterMoreTransfersThanFit(0));
		assertEquals(n(7), plainAfterMoreTransfersThanFit(7));
	}

	private static BigInteger plainAfterMoreTransfersThanFit(int unexplained)
			throws Exception {
		EthFixture f = started();
		int count = EthHistory.MAX_ENTRIES + 25;
		for (int i = 0; i < count; i++) {
			f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI,
					OTHER, OWN, BigInteger.ONE, EthJournalTest.hash(i + 1),
					i, 1001 + (i % 8)));
		}
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1008,
				n(100 + count + unexplained));
		for (long head : new long[] {1009, 1021, 1024, 1040, 1100}) {
			cycle(f, head);
		}
		EthHistory h = stored(f);
		assertEquals(EthHistory.MAX_ENTRIES, h.entries().size());
		assertTrue(h.pending().isEmpty());
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(EthHistory.MAX_ENTRIES, in.size());
		BigInteger plain = BigInteger.ZERO;
		for (EthWallet.HistoryRow r : in) {
			assertFalse(r.provisional);
			if (r.txHash() == null) plain = plain.add(r.amount);
			else assertEquals(BigInteger.ONE, r.amount);
		}
		assertEquals(n(100 + count + unexplained), h.refs().get(DAI).amount
				.add(h.flow(DAI).in).subtract(h.flow(DAI).out));
		return plain;
	}

	@Test
	public void aSettledReferenceSplitsWhatWasShownAndKeepsTheAmounts()
			throws Exception {
		EthHistory h = EthHistory.parse("ZETHH1\nS,500,1000,900,50,0\n"
				+ "L,ETH,1020,80,1\n"
				+ "L,DAI,1020,160,1\n"
				+ "R,DAI,900,100\n"
				+ "F,DAI,20,0\n"
				+ "P,ETH,901,950,10,0\n"
				+ "P,ETH,951,1020,20,0\n"
				+ "P,DAI,901,960,30,0\n"
				+ "P,DAI,961,1020,10,0\n");
		EthHistory eth = h.settledEth(n(1000), n(60), n(10));
		assertEquals(1, eth.entries().size());
		assertEquals(EthHistory.Kind.ETH_IN, eth.entries().get(0).kind);
		assertEquals(n(10), eth.entries().get(0).amount);
		assertEquals(n(950), eth.entries().get(0).toBlock);
		assertEquals(1, eth.pending(WalletBalanceCache.Asset.ETH).size());
		assertEquals(n(20), eth.pending(
				WalletBalanceCache.Asset.ETH).get(0).amount);
		assertEquals(n(1001), eth.pending(
				WalletBalanceCache.Asset.ETH).get(0).from);
		assertEquals(2, eth.pending(DAI).size());

		EthHistory dai = h.settledRef(DAI, n(1000), n(155));
		assertEquals(n(1000), dai.refs().get(DAI).block);
		assertEquals(n(155), dai.refs().get(DAI).amount);
		assertEquals(BigInteger.ZERO, dai.flow(DAI).in);
		BigInteger plain = BigInteger.ZERO;
		for (EthHistory.Entry e : dai.entries()) {
			assertEquals(EthHistory.Kind.PLAIN_IN, e.kind);
			plain = plain.add(e.amount);
		}
		assertEquals(n(35), plain);
		assertEquals(2, dai.entries().size());
		assertEquals(1, dai.pending(DAI).size());
		assertEquals(n(5), dai.pending(DAI).get(0).amount);
		assertEquals(n(1001), dai.pending(DAI).get(0).from);

		EthHistory unknown = EthHistory.parse(h.serialize().replace(
				"F,DAI,20,0\n", "")).settledRef(DAI, n(1000), n(155));
		assertTrue(unknown.entries().isEmpty());
		assertEquals(n(155), unknown.refs().get(DAI).amount);
		assertEquals(BigInteger.ZERO, unknown.flow(DAI).in);
		assertEquals(1, unknown.pending(DAI).size());
		assertEquals(n(1001), unknown.pending(DAI).get(0).from);
	}

	private static EthHistory.Entry transfer(long amount, int tag,
			long block) {
		return new EthHistory.Entry(EthHistory.Kind.TOKEN_IN, DAI, n(amount),
				OTHER, EthJournalTest.hash(tag), 0, n(block), n(block));
	}

	@Test
	public void aRowCutToAShorterRangeIsStillReplacedByItsTransfer()
			throws Exception {
		EthHistory h = EthHistory.parse("ZETHH1\nS,500,1004,900,50,0\n"
				+ "L,DAI,1016,160,1\n"
				+ "R,DAI,900,100\n"
				+ "F,DAI,0,0\n"
				+ "P,DAI,901,1003,10,0\n"
				+ "P,DAI,1004,1016,50,0\n");
		h = h.advanced(n(1006), Collections.singletonList(
				transfer(30, 1, 1005)), Collections.singletonMap(DAI,
				new EthHistory.Flow(n(30), BigInteger.ZERO)));
		h = EthIncoming.withoutExplained(h);
		assertEquals(2, h.pending(DAI).size());
		assertEquals(n(20), h.pending(DAI).get(1).amount);
		assertEquals(n(30), h.pending(DAI).get(1).seen);
		h = h.settledRef(DAI, n(1006), n(140));
		assertEquals(1, h.pending(DAI).size());
		EthHistory.Pending cut = h.pending(DAI).get(0);
		assertEquals(n(1007), cut.from);
		assertEquals(n(1016), cut.to);
		assertEquals(n(20), cut.amount);
		assertEquals(BigInteger.ZERO, cut.seen);
		h = h.advanced(n(1016), Collections.singletonList(
				transfer(20, 2, 1015)), Collections.singletonMap(DAI,
				new EthHistory.Flow(n(20), BigInteger.ZERO)));
		h = EthIncoming.reconcile(h, null, Collections.singleton(DAI));
		assertTrue(h.pending(DAI).isEmpty());
		BigInteger plain = BigInteger.ZERO;
		BigInteger logged = BigInteger.ZERO;
		for (EthHistory.Entry e : h.entries()) {
			if (e.kind == EthHistory.Kind.PLAIN_IN) plain = plain.add(e.amount);
			else logged = logged.add(e.amount);
		}
		assertEquals(n(10), plain);
		assertEquals(n(50), logged);
	}

	@Test
	public void aLoggedTransferAndAPlainIncreaseSettledTogetherKeepTheirAmounts()
			throws Exception {
		EthFixture f = started();
		byte[] hash = EthJournalTest.hash(5);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, n(30), hash, 0, 1003));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1003, n(130));
		cycle(f, 1003);
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 1005, n(180));
		cycle(f, 1006);
		List<EthWallet.HistoryRow> rows = incoming(f.wallet, DAI);
		assertEquals(2, rows.size());
		assertNull(rows.get(0).txHash());
		assertTrue(rows.get(0).provisional);
		assertEquals(n(50), rows.get(0).amount);
		assertNotNull(rows.get(1).txHash());
		assertEquals(n(30), rows.get(1).amount);
		cycle(f, 1018);
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			rows = incoming(w, DAI);
			assertEquals(2, rows.size());
			assertNull(rows.get(0).txHash());
			assertFalse(rows.get(0).provisional);
			assertEquals(n(50), rows.get(0).amount);
			assertEquals(n(1006), rows.get(0).block);
			assertNotNull(rows.get(1).txHash());
			assertEquals(n(30), rows.get(1).amount);
		}
		assertTrue(stored(f).pending().isEmpty());
		cycle(f, 1100);
		assertEquals(2, incoming(f.wallet, DAI).size());
		assertEquals(n(80), sum(incoming(f.wallet, DAI)));
	}

	@Test
	public void ethReceivedWhileALongPastIsStillBeingScannedIsListedOnce()
			throws Exception {
		EthFixture f = new EthFixture("pw");
		f.source.logRange = 5;
		f.source.balanceFrom(OWN, 0, eth(5));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, n(100));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
		cycle(f, 1000);
		EthHistory h = stored(f);
		assertEquals(n(599), h.scannedTo);
		assertEquals(n(988), h.baselineBlock);
		assertEquals(eth(5), h.baselineWei);
		assertTrue(f.wallet.history().isEmpty());
		f.source.balanceFrom(OWN, 1002, eth(7));
		read(f, 1003);
		assertEquals(eth(7), f.wallet.balances().get(
				WalletBalanceCache.Asset.ETH));
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			List<EthWallet.HistoryRow> rows = incoming(w);
			assertEquals(1, rows.size());
			assertEquals(WalletBalanceCache.Asset.ETH, rows.get(0).asset);
			assertEquals(eth(2), rows.get(0).amount);
			assertTrue(rows.get(0).provisional);
		}
		f.wallet.poll(f.wallet.takeFreshHead());
		assertEquals(n(699), stored(f).scannedTo);
		assertEquals(n(991), stored(f).baselineBlock);
		assertEquals(1, incoming(f.wallet).size());
		assertEquals(eth(2), incoming(f.wallet).get(0).amount);
		cycle(f, 1010);
		assertEquals(n(799), stored(f).scannedTo);
		assertEquals(1, incoming(f.wallet).size());
		assertTrue(incoming(f.wallet).get(0).provisional);
		assertEquals(eth(2), incoming(f.wallet).get(0).amount);
		cycle(f, 1020);
		assertEquals(n(899), stored(f).scannedTo);
		assertEquals(n(1008), stored(f).baselineBlock);
		assertTrue(stored(f).pending().isEmpty());
		assertEquals(1, incoming(f.wallet).size());
		assertFalse(incoming(f.wallet).get(0).provisional);
		assertEquals(eth(2), incoming(f.wallet).get(0).amount);
		cycle(f, 1030);
		assertEquals(n(999), stored(f).scannedTo);
		assertEquals(n(1008), stored(f).baselineBlock);
		assertEquals(1, incoming(f.wallet).size());
		cycle(f, 1040);
		assertEquals(n(1028), stored(f).scannedTo);
		assertEquals(n(1028), stored(f).baselineBlock);
		assertEquals(eth(7), stored(f).baselineWei);
		cycle(f, 1100);
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			List<EthWallet.HistoryRow> rows = incoming(w);
			assertEquals(1, rows.size());
			assertEquals(WalletBalanceCache.Asset.ETH, rows.get(0).asset);
			assertEquals(eth(2), rows.get(0).amount);
			assertFalse(rows.get(0).provisional);
		}
	}
}
