package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthHistoryOrderTest {

	private static final EthAddress ROUTER =
			EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
	private static final String MEMO =
			"=:ETH.ETH:0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed:1e6/1/0"
					+ ":thor1d20kzrq530qd087ed9wugermq4y807sjd9y7qs:50";
	private static final byte[] FINGERPRINT = new byte[32];

	static {
		Arrays.fill(FINGERPRINT, (byte) 7);
	}

	private static List<String> shape(List<EthWallet.HistoryRow> rows) {
		List<String> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : rows) {
			out.add(r.direction + ":" + r.asset + ":" + r.amount + ":"
					+ r.block + ":" + r.logIndex + ":" + r.state);
		}
		return out;
	}

	@Test
	public void ownRowsCarryTheKindOfTheirJournalRecord() throws Exception {
		BigInteger amount = ETH.multiply(BigInteger.valueOf(25));
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, amount);
		f.source.answer(EthTokens.DAI.contract,
				Erc20Calls.allowance(OWN, ROUTER),
				FakeChainSource.word(BigInteger.ZERO));
		EthSendPlan plan = f.wallet.prepareRouterDeposit(
				new EthWallet.RouterDeposit(EthTokens.DAI, amount, ROUTER,
						OTHER, MEMO, BigInteger.valueOf(
						f.wall.get() / 1000L + 900), FINGERPRINT));
		f.wallet.send(f.gate, f.gate.authorize(plan, null), plan);
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(2, rows.size());
		List<EthJournal.Kind> kinds = new ArrayList<>();
		for (EthWallet.HistoryRow r : rows) {
			assertEquals(EthWallet.HistoryRow.Direction.OUT, r.direction);
			assertEquals(WalletBalanceCache.Asset.DAI, r.asset);
			assertEquals(amount, r.amount);
			kinds.add(r.kind);
		}
		assertTrue(kinds.contains(EthJournal.Kind.APPROVE));
		assertTrue(kinds.contains(EthJournal.Kind.ROUTER_DEPOSIT));

		EthFixture g = new EthFixture();
		g.sendEth();
		assertEquals(EthJournal.Kind.ETH_TRANSFER,
				g.wallet.history().get(0).kind);
		byte[] hash = Keccak.hash(g.source.broadcasts.get(0));
		EthSendPlan cancel = g.wallet.prepareCancel(hash);
		g.wallet.send(g.gate, g.gate.authorize(cancel, null), cancel);
		boolean cancelled = false;
		for (EthWallet.HistoryRow r : g.wallet.history()) {
			if (r.kind != EthJournal.Kind.CANCEL) continue;
			cancelled = true;
			assertEquals(BigInteger.ZERO, r.amount);
			assertEquals(WalletBalanceCache.Asset.ETH, r.asset);
		}
		assertTrue(cancelled);

		EthFixture h = new EthFixture();
		h.wallet.verifyTokens();
		h.wallet.poll();
		h.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(5_000_000), EthJournalTest.hash(11),
				0, 999));
		h.wallet.poll();
		assertNull(h.wallet.history().get(0).kind);
	}

	private static void cycle(EthFixture f, long head) throws Exception {
		f.source.head = BigInteger.valueOf(head);
		assertTrue(f.wallet.refreshBalances().allConfirmed());
		f.wallet.poll(f.wallet.takeFreshHead());
	}

	@Test
	public void aSendThatNeverLeftIsListedWhereItWasMade() throws Exception {
		EthFixture f = new EthFixture();
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, BigInteger.ZERO);
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
		cycle(f, 1000);
		assertTrue(f.wallet.history().isEmpty());
		byte[] early = EthJournalTest.hash(11);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(5_000_000), early, 0, 1005));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 1005,
				BigInteger.valueOf(5_000_000));
		f.wall.addAndGet(132_000L);
		cycle(f, 1011);
		f.wall.addAndGet(144_000L);
		cycle(f, 1023);
		assertEquals(1, f.wallet.history().size());
		assertFalse(f.wallet.history().get(0).confirming);

		f.wall.addAndGet(600_000L);
		f.source.head = BigInteger.valueOf(1073);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		assertEquals(Collections.singletonList(EthJournal.State.NOT_SENT),
				f.sendEth().states);
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(2, rows.size());
		assertEquals(EthJournal.State.NOT_SENT, rows.get(0).state);
		assertNull(rows.get(0).block);
		assertArrayEquals(early, rows.get(1).txHash());

		byte[] late = EthJournalTest.hash(12);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(6_000_000), late, 0, 1080));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 1080,
				BigInteger.valueOf(11_000_000));
		f.wall.addAndGet(240_000L);
		cycle(f, 1093);
		rows = f.wallet.history();
		assertEquals(3, rows.size());
		assertArrayEquals(late, rows.get(0).txHash());
		assertEquals(EthJournal.State.NOT_SENT, rows.get(1).state);
		assertArrayEquals(early, rows.get(2).txHash());

		EthWallet again = new EthWallet(f.walletId, OWN, f.source, f.journals,
				null, BigInteger.valueOf(500), f.wall::get);
		assertEquals(shape(rows), shape(again.history()));
	}

	@Test
	public void transfersOfOneBlockAreListedNewestFirstAcrossAssets()
			throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		byte[] one = EthJournalTest.hash(21);
		byte[] two = EthJournalTest.hash(22);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(1_000_000), one, 0, 999));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(2_000_000), one, 1, 999));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, ETH.multiply(BigInteger.valueOf(3)), two, 2, 999));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, ETH.multiply(BigInteger.valueOf(4)),
				EthJournalTest.hash(23), 0, 998));
		f.wallet.poll();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(4, rows.size());
		assertEquals(Arrays.asList(
				"IN:DAI:3000000000000000000:999:2:null",
				"IN:USDT:2000000:999:1:null",
				"IN:USDT:1000000:999:0:null",
				"IN:DAI:4000000000000000000:998:0:null"), shape(rows));
		for (EthWallet.HistoryRow r : rows) assertTrue(r.confirming);

		f.source.head = BigInteger.valueOf(1011);
		f.wallet.poll();
		List<EthWallet.HistoryRow> settled = f.wallet.history();
		assertEquals(shape(rows), shape(settled));
		for (EthWallet.HistoryRow r : settled) assertFalse(r.confirming);
	}
}
