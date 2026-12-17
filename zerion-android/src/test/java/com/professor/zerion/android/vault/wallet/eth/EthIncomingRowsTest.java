package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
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

	private static EthFixture read() {
		EthFixture f = new EthFixture("pw");
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(5)));
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(100));
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		return f;
	}

	private static EthWallet reopened(EthFixture f) {
		FakeChainSource dead = new FakeChainSource();
		dead.failing.add("*");
		dead.failure = EthSourceException.Reason.UNREACHABLE;
		return new EthWallet(f.walletId, OWN, dead, f.journals, null,
				BigInteger.valueOf(500), f.wall::get);
	}

	private static void cycle(EthFixture f, long head) throws Exception {
		f.source.head = BigInteger.valueOf(head);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		f.wallet.poll(f.wallet.takeFreshHead());
	}

	private static List<EthWallet.HistoryRow> incoming(EthWallet w) {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : w.history()) {
			if (r.direction == EthWallet.HistoryRow.Direction.IN) out.add(r);
		}
		return out;
	}

	private static EthJournal.Record own(int tag, long nonce,
			EthJournal.Kind kind, @Nullable WalletBalanceCache.Asset asset,
			BigInteger value, BigInteger amount) {
		EthTx tx = EthTx.mainnet(BigInteger.valueOf(nonce), BigInteger.ONE,
				BigInteger.TEN, BigInteger.valueOf(21_000), DEST, value,
				new byte[0]);
		return EthJournal.Record.signed(EthJournalTest.hash(tag), tx, kind,
				asset, DEST, amount, new byte[] {2, 3, 4}, null,
				"0011223344556677", null, 1000);
	}

	private static EthJournal.Record settled(EthJournal.Record r, long block,
			EthJournal.State state, EthJournal.Outcome outcome) {
		return r.included(state, BigInteger.valueOf(block),
				EthJournalTest.hash(200), FEE, outcome, 1002);
	}

	@Test
	public void anEthIncreaseIsListedWithTheBalanceSurvivesAReloadAndIsReplacedOnce()
			throws Exception {
		EthFixture f = read();
		f.wallet.poll(f.wallet.takeFreshHead());
		assertTrue(f.wallet.history().isEmpty());
		f.source.head = BigInteger.valueOf(1003);
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(7)));
		EthBalances seen = f.wallet.refreshBalances();
		assertEquals(ETH.multiply(BigInteger.valueOf(7)),
				seen.get(WalletBalanceCache.Asset.ETH));
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		EthWallet.HistoryRow r = rows.get(0);
		assertEquals(EthWallet.HistoryRow.Direction.IN, r.direction);
		assertEquals(WalletBalanceCache.Asset.ETH, r.asset);
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), r.amount);
		assertTrue(r.provisional);
		assertNull(r.txHash());
		assertEquals(BigInteger.valueOf(989), r.fromBlock);
		assertEquals(BigInteger.valueOf(1003), r.block);

		EthWallet again = reopened(f);
		assertEquals(ETH.multiply(BigInteger.valueOf(7)),
				again.balances().get(WalletBalanceCache.Asset.ETH));
		rows = again.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), rows.get(0).amount);

		f.wallet.poll(f.wallet.takeFreshHead());
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), rows.get(0).amount);

		cycle(f, 1040);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertEquals(EthWallet.HistoryRow.Direction.IN, rows.get(0).direction);
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), rows.get(0).amount);
		cycle(f, 1100);
		assertEquals(1, f.wallet.history().size());
		rows = reopened(f).history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
	}

	@Test
	public void ownSendsFeesAndSwapDepositsNeverBecomeIncomingRows()
			throws Exception {
		EthFixture f = read();
		EthJournal journal = EthJournal.empty()
				.put(settled(own(1, 0, EthJournal.Kind.ETH_TRANSFER,
						WalletBalanceCache.Asset.ETH, ETH, ETH), 1002,
						EthJournal.State.FINAL, EthJournal.Outcome.SUCCEEDED))
				.put(settled(own(2, 1, EthJournal.Kind.APPROVE,
						WalletBalanceCache.Asset.DAI, BigInteger.ZERO,
						BigInteger.valueOf(40)), 1003, EthJournal.State.FINAL,
						EthJournal.Outcome.SUCCEEDED))
				.put(settled(own(3, 2, EthJournal.Kind.ROUTER_DEPOSIT,
						WalletBalanceCache.Asset.DAI, BigInteger.ZERO,
						BigInteger.valueOf(40)), 1004, EthJournal.State.FINAL,
						EthJournal.Outcome.SUCCEEDED))
				.put(settled(own(4, 3, EthJournal.Kind.ROUTER_DEPOSIT,
						WalletBalanceCache.Asset.ETH, HALF, HALF), 1005,
						EthJournal.State.FINAL, EthJournal.Outcome.SUCCEEDED))
				.put(settled(own(5, 4, EthJournal.Kind.ETH_TRANSFER,
						WalletBalanceCache.Asset.ETH, ETH, ETH), 1006,
						EthJournal.State.FAILED_ONCHAIN,
						EthJournal.Outcome.FAILED));
		f.journals.writeDurably(f.walletId, journal);
		BigInteger left = ETH.multiply(BigInteger.valueOf(5)).subtract(ETH)
				.subtract(HALF).subtract(FEE.multiply(BigInteger.valueOf(5)));
		f.source.balances.put(OWN, left);
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(60));
		f.source.head = BigInteger.valueOf(1010);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		assertTrue(incoming(f.wallet).isEmpty());
		assertEquals(5, f.wallet.history().size());
		assertTrue(incoming(reopened(f)).isEmpty());

		f.source.balances.put(OWN, left.add(QUARTER));
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(75));
		f.source.head = BigInteger.valueOf(1012);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(2, in.size());
		for (EthWallet.HistoryRow r : in) {
			assertTrue(r.provisional);
			assertEquals(r.asset == WalletBalanceCache.Asset.ETH ? QUARTER
					: BigInteger.valueOf(15), r.amount);
		}
		cycle(f, 1060);
		in = incoming(f.wallet);
		BigInteger eth = BigInteger.ZERO;
		for (EthWallet.HistoryRow r : in) {
			if (r.asset == WalletBalanceCache.Asset.ETH) eth = eth.add(r.amount);
		}
		assertEquals(QUARTER, eth);
	}

	@Test
	public void anOwnSendThatIsNotSettledHoldsTheIncomingRowBack()
			throws Exception {
		EthFixture f = read();
		EthJournal.Record sent = own(1, 0, EthJournal.Kind.ETH_TRANSFER,
				WalletBalanceCache.Asset.ETH, ETH, ETH);
		f.journals.writeDurably(f.walletId, EthJournal.empty().put(
				sent.unmined(EthJournal.State.SENT, 1001)));
		f.source.head = BigInteger.valueOf(1004);
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(6)));
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		assertTrue(incoming(f.wallet).isEmpty());

		f.journals.writeDurably(f.walletId, EthJournal.empty().put(settled(
				sent, 1003, EthJournal.State.INCLUDED,
				EthJournal.Outcome.SUCCEEDED)));
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(5))
				.subtract(FEE));
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		assertTrue(incoming(f.wallet).isEmpty());

		f.journals.writeDurably(f.walletId, EthJournal.empty().put(settled(
				sent, 1003, EthJournal.State.FINAL,
				EthJournal.Outcome.SUCCEEDED)));
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertEquals(ETH, in.get(0).amount);
		assertTrue(in.get(0).provisional);
	}

	@Test
	public void aTokenIncreaseIsListedAtOnceThenReplacedByItsTransfer()
			throws Exception {
		EthFixture f = read();
		byte[] hash = EthJournalTest.hash(5);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, BigInteger.valueOf(30), hash, 0, 1002));
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(130));
		f.source.head = BigInteger.valueOf(1003);
		EthBalances seen = f.wallet.refreshBalances();
		assertEquals(BigInteger.valueOf(130),
				seen.get(WalletBalanceCache.Asset.DAI));
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertNull(rows.get(0).txHash());
		assertEquals(WalletBalanceCache.Asset.DAI, rows.get(0).asset);
		assertEquals(BigInteger.valueOf(30), rows.get(0).amount);
		assertEquals(1, reopened(f).history().size());

		f.wallet.poll(f.wallet.takeFreshHead());
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertTrue(rows.get(0).confirming);
		assertNotNull(rows.get(0).txHash());
		assertEquals(BigInteger.valueOf(30), rows.get(0).amount);

		List<EthWallet.HistoryRow> closed = reopened(f).history();
		assertEquals(1, closed.size());
		assertEquals(BigInteger.valueOf(30), closed.get(0).amount);

		cycle(f, 1030);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertFalse(rows.get(0).confirming);
		assertNotNull(rows.get(0).txHash());
		cycle(f, 1070);
		cycle(f, 1100);
		assertEquals(1, f.wallet.history().size());
		assertEquals(1, reopened(f).history().size());
	}

	@Test
	public void aTokenIncreaseWithoutATransferStaysAsOnePlainRow()
			throws Exception {
		EthFixture f = read();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(130));
		cycle(f, 1003);
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		cycle(f, 1030);
		cycle(f, 1040);
		assertEquals(1, f.wallet.history().size());
		assertTrue(f.wallet.history().get(0).provisional);
		cycle(f, 1060);
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertNull(rows.get(0).txHash());
		assertEquals(WalletBalanceCache.Asset.DAI, rows.get(0).asset);
		assertEquals(BigInteger.valueOf(30), rows.get(0).amount);
		cycle(f, 1100);
		cycle(f, 1130);
		assertEquals(1, f.wallet.history().size());
		rows = reopened(f).history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertEquals(BigInteger.valueOf(30), rows.get(0).amount);
	}

	@Test
	public void aHiddenTokenGetsNoIncomingRow() {
		EthFixture f = read();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.valueOf(130));
		f.source.head = BigInteger.valueOf(1003);
		f.wallet.refreshBalances();
		assertEquals(1, f.wallet.history().size());
		f.wallet.setHiddenTokens(java.util.EnumSet.of(
				WalletBalanceCache.Asset.DAI));
		assertTrue(f.wallet.history().isEmpty());
	}
}
