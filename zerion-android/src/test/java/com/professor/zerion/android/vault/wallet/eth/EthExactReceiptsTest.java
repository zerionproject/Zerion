package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthExactReceiptsTest {

	private static final WalletBalanceCache.Asset ETHER =
			WalletBalanceCache.Asset.ETH;
	private static final BigInteger FEE = BigInteger.valueOf(21_000)
			.multiply(FakeChainSource.GWEI.multiply(BigInteger.TEN));
	private static final byte[] FIRST = EthJournalTest.hash(21);
	private static final byte[] SECOND = EthJournalTest.hash(22);

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static BigInteger eth(long v) {
		return ETH.multiply(BigInteger.valueOf(v));
	}

	private static EthFixture started() throws Exception {
		EthFixture f = new EthFixture("pw");
		f.source.balanceFrom(OWN, 0, eth(5));
		f.source.tokenBalanceFrom(EthTokens.DAI, OWN, 0, n(100));
		f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
		cycle(f, 1000);
		assertTrue(f.wallet.history().isEmpty());
		assertTrue(stored(f).windows().isEmpty());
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

	private static void cycle(EthFixture f, long head) throws Exception {
		cycle(f, f.wallet, head);
	}

	private static void cycle(EthFixture f, EthWallet w, long head)
			throws Exception {
		f.source.head = n(head);
		assertTrue(w.refreshBalances().allConfirmed());
		w.poll(w.takeFreshHead());
	}

	private static List<EthWallet.HistoryRow> incoming(EthWallet w) {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : w.history()) {
			if (r.direction == EthWallet.HistoryRow.Direction.IN
					&& r.asset == ETHER) {
				out.add(r);
			}
		}
		return out;
	}

	private static List<EthWallet.HistoryRow> exact(EthWallet w) {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : incoming(w)) {
			if (r.txHash() != null) out.add(r);
		}
		return out;
	}

	private static List<EthWallet.HistoryRow> unexplained(EthWallet w) {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : incoming(w)) {
			if (r.txHash() == null) out.add(r);
		}
		return out;
	}

	private static BigInteger sum(List<EthWallet.HistoryRow> rows) {
		BigInteger total = BigInteger.ZERO;
		for (EthWallet.HistoryRow r : rows) total = total.add(r.amount);
		return total;
	}

	private static List<BigInteger> blocks(long from, long to) {
		List<BigInteger> out = new ArrayList<>();
		for (long b = from; b <= to; b++) out.add(n(b));
		return out;
	}

	private static int exactStored(EthFixture f) {
		int count = 0;
		for (EthHistory.Entry e : stored(f).entries()) {
			if (e.kind == EthHistory.Kind.NATIVE_IN) count++;
		}
		return count;
	}

	private static EthJournal.Record sent(int tag, EthJournal.Kind kind,
			EthAddress to, BigInteger value) {
		EthTx tx = EthTx.mainnet(BigInteger.ZERO, BigInteger.ONE,
				BigInteger.TEN, n(21_000), to, value, new byte[0]);
		return EthJournal.Record.signed(EthJournalTest.hash(tag), tx,
				kind, ETHER, to, value,
				new byte[] {2, 3, 4}, null, "0011223344556677", null, 1000)
				.unmined(EthJournal.State.SENT, 1001);
	}

	@Test
	public void aPlainReceiptBecomesOneRowWithSenderAndIdAndSurvivesSignIn()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		List<EthWallet.HistoryRow> in = incoming(f.wallet);
		assertEquals(1, in.size());
		assertNull(in.get(0).txHash());
		assertNull(in.get(0).counterparty);
		assertEquals(eth(2), in.get(0).amount);
		assertEquals(1, stored(f).windows().size());
		assertEquals(n(1000), stored(f).windows().get(0).from);
		assertEquals(n(1003), stored(f).windows().get(0).to);
		assertTrue(f.source.moveReads.isEmpty());

		assertTrue(f.wallet.resolveReceipts());
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		in = incoming(f.wallet);
		assertEquals(1, in.size());
		EthWallet.HistoryRow row = in.get(0);
		assertArrayEquals(FIRST, row.txHash());
		assertEquals(OTHER, row.counterparty);
		assertEquals(eth(2), row.amount);
		assertEquals(n(1002), row.block);
		assertTrue(row.singleBlock());
		assertTrue(row.confirming);
		assertFalse(row.provisional);
		assertEquals(eth(7), f.wallet.balances().get(ETHER));
		assertEquals(0, exactStored(f));
		assertFalse(f.wallet.resolveReceipts());

		cycle(f, 1013);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(0, exactStored(f));
		assertTrue(incoming(f.wallet).get(0).confirming);

		cycle(f, 1014);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exactStored(f));
		assertTrue(stored(f).windows().isEmpty());
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			in = incoming(w);
			assertEquals(1, in.size());
			assertArrayEquals(FIRST, in.get(0).txHash());
			assertEquals(OTHER, in.get(0).counterparty);
			assertEquals(eth(2), in.get(0).amount);
			assertEquals(n(1002), in.get(0).block);
			assertFalse(in.get(0).confirming);
			assertFalse(in.get(0).provisional);
			assertEquals(eth(7), w.balances().get(ETHER));
		}
		cycle(f, 1100);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(1, incoming(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void whatTheTransfersDoNotExplainStaysABalanceChange()
			throws Exception {
		EthFixture f = started();
		BigInteger part = ETH.multiply(n(5)).divide(n(4));
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, part, (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exact(f.wallet).size());
		assertEquals(part, exact(f.wallet).get(0).amount);
		assertEquals(1, unexplained(f.wallet).size());
		assertEquals(eth(2).subtract(part),
				unexplained(f.wallet).get(0).amount);
		assertEquals(eth(2), sum(incoming(f.wallet)));

		cycle(f, 1014);
		assertTrue(f.wallet.resolveReceipts());
		cycle(f, 1040);
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			assertEquals(1, exact(w).size());
			assertEquals(part, exact(w).get(0).amount);
			assertEquals(1, unexplained(w).size());
			assertEquals(eth(2).subtract(part), unexplained(w).get(0).amount);
			assertFalse(unexplained(w).get(0).provisional);
			assertEquals(eth(2), sum(incoming(w)));
		}
	}

	@Test
	public void transfersWorthMoreThanTheIncreaseAreNotShown()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(3), (byte) 9);
		cycle(f, 1003);
		f.wallet.resolveReceipts();
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(1, unexplained(f.wallet).size());
		assertEquals(eth(2), unexplained(f.wallet).get(0).amount);
		assertTrue(stored(f).windows().isEmpty());
		cycle(f, 1014);
		assertFalse(f.wallet.resolveReceipts());
		cycle(f, 1040);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		assertEquals(0, exactStored(f));
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void anOwnSendInTheWindowIsExplainedByTheJournal()
			throws Exception {
		EthFixture f = started();
		f.journals.writeDurably(f.walletId,
				EthJournal.empty().put(sent(1,
						EthJournal.Kind.ETH_TRANSFER, DEST, ETH)));
		f.source.receipt(EthJournalTest.hash(1), 1, 1002, (byte) 9,
				Collections.emptyList());
		f.source.nonces = new EthChainSource.Nonces(n(1), n(1), n(1));
		f.source.balanceFrom(OWN, 1002, eth(6).subtract(FEE));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		f.source.ownSent(1002, EthJournalTest.hash(1));
		cycle(f, 1003);
		assertEquals(EthJournal.State.INCLUDED,
				f.journal().find(EthJournalTest.hash(1)).state);
		assertFalse(f.wallet.resolveReceipts());
		assertTrue(f.source.moveReads.isEmpty());
		assertEquals(1, stored(f).windows().size());

		long head = 1004;
		while (f.journal().find(EthJournalTest.hash(1)).state
				== EthJournal.State.INCLUDED) {
			cycle(f, head++);
			assertTrue(head < 1030);
		}
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		assertEquals(1, exact(f.wallet).size());
		assertArrayEquals(FIRST, exact(f.wallet).get(0).txHash());
		assertEquals(eth(2), exact(f.wallet).get(0).amount);
		assertTrue(unexplained(f.wallet).isEmpty());
		cycle(f, 1040);
		f.wallet.resolveReceipts();
		assertEquals(1, exactStored(f));
		assertEquals(1, incoming(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void spendingTheJournalDoesNotKnowIsNeverGuessed()
			throws Exception {
		EthFixture f = started();
		BigInteger after = eth(7);
		f.source.balanceFrom(OWN, 1002, after);
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		f.source.ownSent(1002, EthJournalTest.hash(77));
		cycle(f, 1003);
		f.wallet.resolveReceipts();
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		assertTrue(stored(f).windows().isEmpty());
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(after.subtract(eth(5)), sum(incoming(f.wallet)));
		cycle(f, 1040);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(0, exactStored(f));
		assertTrue(exact(f.wallet).isEmpty());
	}

	@Test
	public void aSendToTheOwnAddressFromElsewhereIsNotShownAsAReceipt()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(5).subtract(FEE));
		f.source.balanceFrom(OWN, 1003, eth(7));
		f.source.received(1002, FIRST, OWN, eth(1), (byte) 9);
		f.source.ownSent(1002, FIRST);
		f.source.received(1003, SECOND, OTHER, eth(1), (byte) 9);
		cycle(f, 1003);
		f.wallet.resolveReceipts();
		assertTrue(exact(f.wallet).isEmpty());
		assertTrue(stored(f).windows().isEmpty());
		for (EthWallet.HistoryRow r : f.wallet.history()) {
			assertNull(r.counterparty);
		}
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void anOwnCancellationInTheWindowDoesNotHideTheReceipt()
			throws Exception {
		EthFixture f = started();
		f.journals.writeDurably(f.walletId,
				EthJournal.empty().put(sent(1, EthJournal.Kind.CANCEL,
						OWN, BigInteger.ZERO)));
		f.source.receipt(EthJournalTest.hash(1), 1, 1002, (byte) 9,
				Collections.emptyList());
		f.source.nonces = new EthChainSource.Nonces(n(1), n(1), n(1));
		f.source.balanceFrom(OWN, 1002, eth(7).subtract(FEE));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		f.source.ownSent(1002, EthJournalTest.hash(1));
		long head = 1003;
		do {
			cycle(f, head++);
			assertTrue(head < 1030);
		} while (f.journal().find(EthJournalTest.hash(1)).state
				!= EthJournal.State.CONFIRMED);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exact(f.wallet).size());
		assertEquals(OTHER, exact(f.wallet).get(0).counterparty);
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void aBlockTheSourcesDisagreeOnLeavesTheBalanceChangeRow()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		f.source.disputed.add(n(1002));
		cycle(f, 1003);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(Arrays.asList(n(1001), n(1002)), f.source.moveReads);
		assertEquals(1, stored(f).windows().get(0).tries);
		for (int i = 2; i < EthHistory.MAX_WINDOW_TRIES; i++) {
			assertFalse(f.wallet.resolveReceipts());
			assertEquals(i, stored(f).windows().get(0).tries);
			assertTrue(exact(f.wallet).isEmpty());
			assertEquals(eth(2), sum(incoming(f.wallet)));
		}
		f.wallet.resolveReceipts();
		assertTrue(stored(f).windows().isEmpty());
		int reads = f.source.moveReads.size();
		assertEquals(1 + EthHistory.MAX_WINDOW_TRIES, reads);
		f.source.disputed.clear();
		cycle(f, 1014);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(reads, f.source.moveReads.size());
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(1, unexplained(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void aDisagreementThatClearsLetsALaterCycleNameTheReceipt()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		f.source.failing.add("moves");
		f.source.failure = EthSourceException.Reason.UNREACHABLE;
		cycle(f, 1003);
		assertFalse(f.wallet.resolveReceipts());
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(2, stored(f).windows().get(0).tries);
		assertTrue(exact(f.wallet).isEmpty());
		f.source.failing.clear();
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exact(f.wallet).size());
		assertTrue(unexplained(f.wallet).isEmpty());
	}

	@Test
	public void sourcesOutOfReachWhileARowSettlesNeverTakeTheRowBack()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		cycle(f, 1014);
		f.source.failing.add("receipt");
		f.source.failure = EthSourceException.Reason.UNREACHABLE;
		for (int i = 0; i < EthHistory.MAX_WINDOW_TRIES + 2; i++) {
			assertFalse(f.wallet.resolveReceipts());
			assertEquals(1, exact(f.wallet).size());
			assertTrue(unexplained(f.wallet).isEmpty());
			assertEquals(1, stored(f).windows().size());
			assertEquals(0, stored(f).windows().get(0).tries);
			assertEquals(0, exactStored(f));
		}
		f.source.failing.clear();
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exactStored(f));
		assertTrue(stored(f).windows().isEmpty());
		assertEquals(1, exact(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void sourcesThatDisagreeOnASettlingRowCostATryAndTakeTheNameBack()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exact(f.wallet).size());
		cycle(f, 1014);
		f.source.failing.add("receipt");
		f.source.failure = EthSourceException.Reason.DISAGREE;
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, stored(f).windows().size());
		assertEquals(1, stored(f).windows().get(0).tries);
		assertEquals(0, exactStored(f));
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(1, unexplained(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
		assertEquals(blocks(1001, 1003), f.source.moveReads);

		f.source.failing.clear();
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(6, f.source.moveReads.size());
		assertEquals(1, exactStored(f));
		assertTrue(stored(f).windows().isEmpty());
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			assertEquals(1, incoming(w).size());
			assertArrayEquals(FIRST, incoming(w).get(0).txHash());
			assertFalse(incoming(w).get(0).confirming);
			assertEquals(eth(2), sum(incoming(w)));
		}
	}

	@Test
	public void sourcesThatNeverAgreeOnASettlingRowLeaveABalanceChange()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		cycle(f, 1014);
		f.source.failing.add("receipt");
		f.source.failure = EthSourceException.Reason.DISAGREE;
		for (int i = 1; i < EthHistory.MAX_WINDOW_TRIES; i++) {
			f.wallet.resolveReceipts();
			assertEquals(1, stored(f).windows().size());
			assertEquals(i, stored(f).windows().get(0).tries);
			assertEquals(0, exactStored(f));
			assertTrue(exact(f.wallet).isEmpty());
			assertEquals(eth(2), sum(incoming(f.wallet)));
		}
		f.wallet.resolveReceipts();
		assertTrue(stored(f).windows().isEmpty());
		assertEquals(0, exactStored(f));
		int reads = f.source.moveReads.size();
		f.source.failing.clear();
		cycle(f, 1040);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(reads, f.source.moveReads.size());
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			assertTrue(exact(w).isEmpty());
			assertEquals(1, unexplained(w).size());
			assertNull(unexplained(w).get(0).counterparty);
			assertFalse(unexplained(w).get(0).confirming);
			assertEquals(eth(2), sum(incoming(w)));
		}
	}

	@Test
	public void aSecondWindowIsStoredWhileTheFirstOneIsDisputed()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		f.source.balanceFrom(OWN, 1005, eth(8));
		f.source.received(1005, SECOND, DEST, eth(1), (byte) 8);
		cycle(f, 1006);
		assertEquals(2, stored(f).windows().size());
		assertTrue(f.wallet.resolveReceipts());
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(blocks(1001, 1006), f.source.moveReads);
		assertEquals(2, exact(f.wallet).size());

		cycle(f, 1020);
		f.source.unknownReceipts.add(
				org.bouncycastle.util.encoders.Hex.toHexString(FIRST));
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exactStored(f));
		assertEquals(1, stored(f).windows().size());
		assertEquals(n(1003), stored(f).windows().get(0).to);
		assertEquals(1, stored(f).windows().get(0).tries);
		assertEquals(1, exact(f.wallet).size());
		assertArrayEquals(SECOND, exact(f.wallet).get(0).txHash());
		assertFalse(exact(f.wallet).get(0).confirming);
		assertEquals(1, unexplained(f.wallet).size());
		assertEquals(eth(2), unexplained(f.wallet).get(0).amount);
		assertEquals(eth(3), sum(incoming(f.wallet)));
	}

	@Test
	public void aSecondWindowIsReadWhileABlockOfTheFirstOneIsDisputed()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		f.source.disputed.add(n(1002));
		cycle(f, 1003);
		f.source.balanceFrom(OWN, 1005, eth(8));
		f.source.received(1005, SECOND, DEST, eth(1), (byte) 8);
		cycle(f, 1006);
		assertEquals(2, stored(f).windows().size());
		f.wallet.resolveReceipts();
		assertEquals(Arrays.asList(n(1001), n(1002), n(1004), n(1005)),
				f.source.moveReads);
		assertEquals(1, stored(f).windows().get(0).tries);
		assertEquals(0, stored(f).windows().get(1).tries);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(Arrays.asList(n(1001), n(1002), n(1004), n(1005),
				n(1002), n(1006)), f.source.moveReads);
		assertEquals(2, stored(f).windows().get(0).tries);
		assertEquals(1, exact(f.wallet).size());
		assertArrayEquals(SECOND, exact(f.wallet).get(0).txHash());
		assertEquals(eth(2), sum(unexplained(f.wallet)));
		assertEquals(eth(3), sum(incoming(f.wallet)));
	}

	@Test
	public void theWindowStartsAtTheLastReadingEvenWhenItWasNotStoredAgain()
			throws Exception {
		EthFixture f = started();
		for (long head = 1010; head <= 1030; head += 10) {
			f.source.head = n(head);
			assertTrue(f.wallet.refreshBalances().allConfirmed());
		}
		assertEquals(n(1000), stored(f).last().get(ETHER).block);
		f.source.balanceFrom(OWN, 1032, eth(7));
		f.source.received(1032, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1033);
		assertEquals(1, stored(f).windows().size());
		assertEquals(n(1030), stored(f).windows().get(0).from);
		assertEquals(n(1033), stored(f).windows().get(0).to);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(blocks(1031, 1033), f.source.moveReads);
		assertEquals(1, exact(f.wallet).size());
		assertEquals(OTHER, exact(f.wallet).get(0).counterparty);
		assertTrue(unexplained(f.wallet).isEmpty());
	}

	@Test
	public void aBlockReadThatOutlivesALockIsThrownAway() throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		f.source.during.put("moves", f.wallet::forgetMemory);
		assertFalse(f.wallet.resolveReceipts());
		assertEquals(blocks(1001, 1001), f.source.moveReads);
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(0, stored(f).windows().get(0).tries);

		assertFalse(f.wallet.resolveReceipts());
		cycle(f, 1004);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(Arrays.asList(n(1001), n(1001), n(1002), n(1003)),
				f.source.moveReads);
		assertEquals(1, exact(f.wallet).size());
	}

	@Test
	public void aReceiptReadThatOutlivesALockStoresNothing()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		cycle(f, 1014);
		f.source.during.put("receipt", f.wallet::forgetMemory);
		f.wallet.resolveReceipts();
		assertEquals(0, exactStored(f));
		assertEquals(1, stored(f).windows().size());
		assertEquals(0, stored(f).windows().get(0).tries);
	}

	@Test
	public void aReadingBelowAnOpenWindowAddsNoWindowOverIt() {
		EthHistory open = EthHistory.empty().withWindows(
				Collections.singletonList(new EthHistory.Window(n(1000),
						n(1005), eth(5), eth(7), 0)));
		EthHistory next = EthReceipts.noted(open,
				new EthHistory.Reading(n(1003), eth(5), 0),
				new EthHistory.Reading(n(1006), eth(7), 0));
		assertEquals(1, next.windows().size());
		assertEquals(n(1005), next.windows().get(0).to);
		next = EthReceipts.noted(open,
				new EthHistory.Reading(n(1005), eth(7), 0),
				new EthHistory.Reading(n(1008), eth(8), 0));
		assertEquals(2, next.windows().size());
		assertEquals(n(1008), next.windows().get(1).to);
	}

	@Test
	public void aCycleWhoseBalanceReadFailedLooksNothingUp() throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		f.source.failing.add("*");
		f.source.failure = EthSourceException.Reason.UNREACHABLE;
		for (int i = 0; i < EthHistory.MAX_WINDOW_TRIES + 2; i++) {
			f.source.head = n(1004 + i);
			assertFalse(f.wallet.refreshBalances().allConfirmed());
			assertFalse(f.wallet.resolveReceipts());
		}
		assertTrue(f.source.moveReads.isEmpty());
		assertEquals(1, stored(f).windows().size());
		assertEquals(0, stored(f).windows().get(0).tries);
		f.source.failing.clear();
		cycle(f, 1012);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(blocks(1001, 1003), f.source.moveReads);
		assertEquals(1, exact(f.wallet).size());
		assertTrue(unexplained(f.wallet).isEmpty());
	}

	@Test
	public void aWindowWiderThanTheCapIsNeverRead() throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1010, eth(7));
		f.source.received(1010, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1001 + EthReceipts.MAX_WINDOW_BLOCKS);
		assertTrue(stored(f).windows().isEmpty());
		assertFalse(f.wallet.resolveReceipts());
		cycle(f, 1040);
		assertFalse(f.wallet.resolveReceipts());
		assertTrue(f.source.moveReads.isEmpty());
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(1, unexplained(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
	}

	@Test
	public void aWindowAtTheCapIsReadOverSeveralCyclesEachBlockOnce()
			throws Exception {
		EthFixture f = started();
		long top = 1000 + EthReceipts.MAX_WINDOW_BLOCKS;
		f.source.balanceFrom(OWN, 1010, eth(7));
		f.source.received(1010, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, top);
		assertEquals(1, stored(f).windows().size());
		int calls = 0;
		while (exact(f.wallet).isEmpty()) {
			int before = f.source.moveReads.size();
			f.wallet.resolveReceipts();
			calls++;
			assertTrue(f.source.moveReads.size() - before
					<= EthReceipts.BLOCKS_PER_CYCLE);
			if (exact(f.wallet).isEmpty()) {
				assertEquals(1, unexplained(f.wallet).size());
				assertEquals(eth(2), sum(incoming(f.wallet)));
			}
			assertTrue(calls < 20);
		}
		assertEquals(EthReceipts.MAX_WINDOW_BLOCKS
				/ EthReceipts.BLOCKS_PER_CYCLE, calls);
		assertEquals(blocks(1001, top), f.source.moveReads);
		assertEquals(1, incoming(f.wallet).size());
		assertArrayEquals(FIRST, incoming(f.wallet).get(0).txHash());
	}

	@Test
	public void aRowSeenBeforeItSettledIsFoundAgainAfterSignIn()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exact(f.wallet).size());

		f.wallet.forgetMemory();
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(eth(2), sum(incoming(f.wallet)));
		assertEquals(1, stored(f).windows().size());

		EthWallet again = new EthWallet(f.walletId, OWN, f.source,
				f.journals, null, BigInteger.valueOf(500), f.wall::get);
		assertEquals(eth(2), sum(unexplained(again)));
		assertFalse(again.resolveReceipts());
		assertTrue(exact(again).isEmpty());
		cycle(f, again, 1004);
		assertTrue(again.resolveReceipts());
		assertEquals(1, exact(again).size());
		assertTrue(unexplained(again).isEmpty());
		cycle(f, again, 1014);
		assertTrue(again.resolveReceipts());
		assertEquals(1, exactStored(f));
		assertEquals(1, incoming(again).size());
		assertFalse(incoming(again).get(0).confirming);
		assertEquals(1, incoming(reopened(f)).size());
	}

	@Test
	public void readingABlockTwiceNeverDoublesARow() throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1001, eth(6));
		f.source.balanceFrom(OWN, 1003, eth(7));
		f.source.received(1001, FIRST, OTHER, eth(1), (byte) 9);
		f.source.received(1003, SECOND, DEST, eth(1), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(2, exact(f.wallet).size());
		assertTrue(unexplained(f.wallet).isEmpty());

		cycle(f, 1013);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exactStored(f));
		assertEquals(1, stored(f).windows().size());
		assertEquals(2, exact(f.wallet).size());

		f.wallet.forgetMemory();
		assertEquals(1, exact(f.wallet).size());
		assertEquals(eth(2), sum(incoming(f.wallet)));
		cycle(f, 1013);
		f.wallet.resolveReceipts();
		assertEquals(6, f.source.moveReads.size());
		assertEquals(2, exact(f.wallet).size());
		assertEquals(2, incoming(f.wallet).size());
		assertEquals(1, exactStored(f));

		cycle(f, 1015);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(2, exactStored(f));
		assertTrue(stored(f).windows().isEmpty());
		cycle(f, 1040);
		for (EthWallet w : new EthWallet[] {f.wallet, reopened(f)}) {
			assertEquals(2, incoming(w).size());
			assertEquals(2, exact(w).size());
			assertEquals(eth(2), sum(incoming(w)));
		}
	}

	@Test
	public void aReceiptThatLeftItsBlockIsReadAgainBeforeItIsKept()
			throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(n(1002), exact(f.wallet).get(0).block);

		f.source.received.clear();
		f.source.balanceSteps.get(OWN).remove(n(1002));
		f.source.balanceFrom(OWN, 1003, eth(7));
		f.source.received(1003, FIRST, OTHER, eth(2), (byte) 4);
		cycle(f, 1014);
		f.wallet.resolveReceipts();
		assertEquals(0, exactStored(f));
		assertEquals(1, stored(f).windows().get(0).tries);
		assertEquals(eth(2), sum(incoming(f.wallet)));

		f.wallet.resolveReceipts();
		assertEquals(6, f.source.moveReads.size());
		assertEquals(1, exact(f.wallet).size());
		assertEquals(n(1003), exact(f.wallet).get(0).block);
		assertEquals(0, exactStored(f));
		cycle(f, 1015);
		assertTrue(f.wallet.resolveReceipts());
		assertEquals(1, exactStored(f));
		assertEquals(1, incoming(f.wallet).size());
		assertEquals(n(1003), incoming(f.wallet).get(0).block);
	}

	@Test
	public void anAmountBelowTheFloorNeverGetsASender() throws Exception {
		EthFixture f = started();
		BigInteger dust = EthReceipts.FLOOR.subtract(BigInteger.ONE);
		f.source.balanceFrom(OWN, 1002, eth(5).add(dust));
		f.source.received(1002, FIRST, OTHER, dust, (byte) 9);
		cycle(f, 1003);
		f.wallet.resolveReceipts();
		assertTrue(exact(f.wallet).isEmpty());
		assertEquals(dust, sum(incoming(f.wallet)));
		for (EthWallet.HistoryRow r : f.wallet.history()) {
			assertNull(r.counterparty);
		}
		assertFalse(f.wallet.knownAddresses().contains(OTHER));
	}

	@Test
	public void nothingIsReadOrKeptOnceTheWalletIsClosed() throws Exception {
		EthFixture f = started();
		f.source.balanceFrom(OWN, 1002, eth(7));
		f.source.received(1002, FIRST, OTHER, eth(2), (byte) 9);
		cycle(f, 1003);
		f.wallet.close();
		assertFalse(f.wallet.resolveReceipts());
		assertTrue(f.source.moveReads.isEmpty());
		assertEquals(0, exactStored(f));
	}

	@Test
	public void storedHistoryKeepsWindowsAndExactRowsAndStillReadsOldData()
			throws Exception {
		String old = "ZETHH1\n"
				+ "S,500,990,988,5,0\n"
				+ "L,ETH,1003,7,1700\n"
				+ "P,ETH,989,1003,2,0\n"
				+ "E,ETH_IN,ETH,3,-,-,-1,950,960\n";
		EthHistory before = EthHistory.parse(old);
		assertTrue(before.windows().isEmpty());
		assertEquals(old, before.serialize());

		EthHistory next = before.withWindows(Collections.singletonList(
				new EthHistory.Window(n(1000), n(1003), n(5), n(7), 2)))
				.withExact(new EthHistory.Entry(EthHistory.Kind.NATIVE_IN,
						ETHER, n(2), OTHER, FIRST, -1, n(1002), n(1002)));
		EthHistory back = EthHistory.parse(next.serialize());
		assertEquals(1, back.windows().size());
		EthHistory.Window w = back.windows().get(0);
		assertEquals(n(1000), w.from);
		assertEquals(n(1003), w.to);
		assertEquals(n(5), w.before);
		assertEquals(n(7), w.after);
		assertEquals(2, w.tries);
		assertEquals(2, back.entries().size());
		EthHistory.Entry e = back.entries().get(1);
		assertEquals(EthHistory.Kind.NATIVE_IN, e.kind);
		assertEquals(OTHER, e.counterparty);
		assertArrayEquals(FIRST, e.txHash());
		assertEquals(n(1002), e.toBlock);
		assertEquals(next.serialize(), back.serialize());
		assertEquals(2, next.withExact(new EthHistory.Entry(
				EthHistory.Kind.NATIVE_IN, ETHER, n(2), OTHER, FIRST, -1,
				n(1002), n(1002))).entries().size());
	}

	@Test
	public void aStoredWindowWiderThanTheCapIsRefusedWhenRead()
			throws Exception {
		String head = "ZETHH1\n"
				+ "S,500,990,988,5,0\n";
		String tail = "L,ETH,1003,7,1700\n";
		long cap = EthReceipts.MAX_WINDOW_BLOCKS;
		EthHistory atCap = EthHistory.parse(head + "W,1000," + (1000 + cap)
				+ ",5,7,0\n" + tail);
		assertEquals(1, atCap.windows().size());
		assertEquals(n(1000 + cap), atCap.windows().get(0).to);
		String[] wide = {
				"W,1000," + (1001 + cap) + ",5,7,0\n",
				"W,1000,900000000,5,7,0\n",
				"W,0,99999999999999999999999999999999999999,5,7,0\n"
		};
		for (String line : wide) {
			try {
				EthHistory.parse(head + line + tail);
				fail();
			} catch (EthDecodeException expected) {
				assertNotNull(expected);
			}
		}
	}

	@Test
	public void malformedExactRowsAndWindowsAreRefused() {
		Runnable[] bad = {
				() -> new EthHistory.Entry(EthHistory.Kind.NATIVE_IN, ETHER,
						n(2), OTHER, null, -1, n(5), n(5)),
				() -> new EthHistory.Entry(EthHistory.Kind.NATIVE_IN, ETHER,
						n(2), null, FIRST, -1, n(5), n(5)),
				() -> new EthHistory.Entry(EthHistory.Kind.NATIVE_IN, ETHER,
						n(2), OTHER, FIRST, -1, n(4), n(5)),
				() -> new EthHistory.Entry(EthHistory.Kind.NATIVE_IN, ETHER,
						BigInteger.ZERO, OTHER, FIRST, -1, n(5), n(5)),
				() -> new EthHistory.Entry(EthHistory.Kind.NATIVE_IN,
						WalletBalanceCache.Asset.DAI, n(2), OTHER, FIRST, -1,
						n(5), n(5)),
				() -> new EthHistory.Entry(EthHistory.Kind.ETH_IN, ETHER,
						n(2), OTHER, FIRST, -1, n(5), n(5)),
				() -> new EthHistory.Window(n(5), n(5), n(1), n(2), 0),
				() -> new EthHistory.Window(n(5), n(6), n(1), n(2),
						EthHistory.MAX_WINDOW_TRIES + 1),
				() -> new EthHistory.Window(n(5),
						n(6 + EthReceipts.MAX_WINDOW_BLOCKS), n(1), n(2), 0),
				() -> EthHistory.empty().withWindows(Arrays.asList(
						new EthHistory.Window(n(5), n(9), n(1), n(2), 0),
						new EthHistory.Window(n(8), n(12), n(2), n(3), 0)))
		};
		for (Runnable r : bad) {
			try {
				r.run();
				fail();
			} catch (IllegalArgumentException expected) {
				assertNotNull(expected);
			}
		}
	}
}
