package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class EthIncomingExplainTest {

	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset ETHER =
			WalletBalanceCache.Asset.ETH;
	private static final Set<WalletBalanceCache.Asset> SHOWN = EnumSet.of(DAI);
	private static final String START = "S,500,1020,988,0,0";
	private static final String REF = "R,DAI,988,100";

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static EthHistory history(String... lines) throws Exception {
		StringBuilder sb = new StringBuilder("ZETHH1\n");
		for (String l : lines) sb.append(l).append('\n');
		return EthHistory.parse(sb.toString());
	}

	private static String row(long from, long to, long amount, long seen) {
		return "P,DAI," + from + "," + to + "," + amount + "," + seen;
	}

	private static String in(int tag, long amount, long block) {
		return "E,TOKEN_IN,DAI," + amount + ","
				+ Hex.toHexString(OTHER.bytes()) + ","
				+ Hex.toHexString(EthJournalTest.hash(tag)) + ",0," + block + ","
				+ block;
	}

	private static List<EthHistory.Pending> stored(EthHistory h) {
		return EthIncoming.reconcile(h, null, SHOWN).pending(DAI);
	}

	private static void same(EthHistory.Pending p, long from, long to,
			long amount, long seen) {
		assertEquals(n(from), p.from);
		assertEquals(n(to), p.to);
		assertEquals(n(amount), p.amount);
		assertEquals(n(seen), p.seen);
	}

	@Test
	public void aTransferJustAboveARowExplainsItAndIsUsedOnce()
			throws Exception {
		EthHistory h = history(START, REF, "F,DAI,30,0",
				row(989, 1003, 30, 0), in(5, 30, 1004));
		assertTrue(stored(h).isEmpty());
		assertTrue(EthIncoming.visible(h, null, DAI,
				Collections.emptyList()).isEmpty());

		h = history(START, REF, "F,DAI,30,0", row(989, 1003, 50, 0),
				in(5, 30, 1004));
		EthHistory once = EthIncoming.reconcile(h, null, SHOWN);
		assertEquals(1, once.pending(DAI).size());
		same(once.pending(DAI).get(0), 989, 1004, 20, 30);
		assertSame(once, EthIncoming.reconcile(once, null, SHOWN));
		assertSame(once, EthIncoming.withoutExplained(once));

		h = history(START, REF, "F,DAI,30,0", row(989, 1003, 30, 0),
				in(5, 30, 1015));
		assertTrue(stored(h).isEmpty());
		h = history(START, REF, "F,DAI,30,0", row(989, 1003, 30, 0),
				in(5, 30, 1016));
		assertEquals(1, stored(h).size());
		same(stored(h).get(0), 989, 1003, 30, 0);
	}

	@Test
	public void aTransferNotYetStoredJustAboveARowHidesItInTheList()
			throws Exception {
		EthHistory h = history(START, "L,DAI,1003,130,5", REF, "F,DAI,0,0",
				row(989, 1003, 30, 0));
		EthHistory.Entry moved = new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
				DAI, n(30), OTHER, EthJournalTest.hash(5), 0, n(1004), n(1004));
		assertTrue(EthIncoming.visible(h, null, DAI,
				Collections.singletonList(moved)).isEmpty());
		assertEquals(1, h.pending(DAI).size());
		EthHistory.Entry far = new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
				DAI, n(30), OTHER, EthJournalTest.hash(5), 0, n(1016), n(1016));
		assertEquals(1, EthIncoming.visible(h, null, DAI,
				Collections.singletonList(far)).size());
	}

	@Test
	public void whatARowDoesNotNeedGoesToTheRowsNextToIt() throws Exception {
		EthHistory h = history(START, REF, "F,DAI,50,0",
				row(989, 1003, 30, 0), row(1004, 1006, 20, 0), in(5, 30, 1004),
				in(6, 20, 1006));
		assertTrue(stored(h).isEmpty());

		h = history(START, REF, "F,DAI,50,0", row(989, 1003, 50, 0),
				row(1004, 1006, 20, 0), in(5, 30, 1004), in(6, 20, 1006));
		EthHistory once = EthIncoming.reconcile(h, null, SHOWN);
		assertEquals(1, once.pending(DAI).size());
		same(once.pending(DAI).get(0), 989, 1006, 20, 50);
		assertSame(once, EthIncoming.reconcile(once, null, SHOWN));

		h = history(START, REF, "F,DAI,50,0", row(1004, 1006, 20, 0),
				row(1007, 1007, 30, 0), in(5, 50, 1005));
		assertTrue(stored(h).isEmpty());

		h = history(START, REF, "F,DAI,50,0", row(989, 1006, 20, 0),
				row(1019, 1019, 30, 0), in(5, 50, 1005));
		once = EthIncoming.reconcile(h, null, SHOWN);
		assertEquals(1, once.pending(DAI).size());
		same(once.pending(DAI).get(0), 989, 1019, 30, 50);
	}

	@Test
	public void aRowWithItsOwnTransferLeavesALaterEqualPaymentAlone()
			throws Exception {
		EthHistory h = history(START, REF, "F,DAI,60,0",
				row(989, 1003, 30, 0), in(5, 30, 1003), in(6, 30, 1008));
		assertTrue(stored(h).isEmpty());
		assertEquals(2, h.entries().size());

		h = history(START, REF, "F,DAI,30,0", row(989, 1003, 30, 0),
				row(1004, 1008, 30, 0), in(6, 30, 1008));
		EthHistory once = EthIncoming.reconcile(h, null, SHOWN);
		assertEquals(1, once.pending(DAI).size());
		same(once.pending(DAI).get(0), 989, 1008, 30, 30);
		assertSame(once, EthIncoming.reconcile(once, null, SHOWN));
	}

	@Test
	public void aSettledTokenBlockLeavesNoBlocksBetweenItAndTheNextRow()
			throws Exception {
		EthHistory h = history("S,500,1005,988,0,0", REF, "F,DAI,0,0",
				row(989, 1010, 30, 0), row(1011, 1011, 20, 0));
		EthHistory settled = h.settledRef(DAI, n(1005), n(130));
		assertEquals(1, settled.pending(DAI).size());
		same(settled.pending(DAI).get(0), 1006, 1011, 20, 0);
		assertEquals(1, settled.entries().size());
		assertEquals(EthHistory.Kind.PLAIN_IN, settled.entries().get(0).kind);
		assertEquals(n(30), settled.entries().get(0).amount);
		EthHistory.Entry late = new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
				DAI, n(20), OTHER, EthJournalTest.hash(5), 0, n(1008), n(1008));
		EthHistory scanned = settled.advanced(n(1008),
				Collections.singletonList(late), Collections.singletonMap(DAI,
						new EthHistory.Flow(n(20), BigInteger.ZERO)));
		assertTrue(stored(scanned).isEmpty());
	}

	@Test
	public void whatASettleListsBeyondItsRowsComesOffTheRowsJustAbove()
			throws Exception {
		String base = "S,500,1003,988," + ETH.multiply(n(5)) + ",0";
		EthHistory h = history(base, "P,ETH,989,1003," + ETH + ",0",
				"P,ETH,1004,1004," + ETH.multiply(n(2)) + ",0");
		EthHistory settled = h.settledEth(n(1003), ETH.multiply(n(8)),
				ETH.multiply(n(3)));
		assertTrue(settled.pending().isEmpty());
		assertEquals(1, settled.entries().size());
		assertEquals(ETH.multiply(n(3)), settled.entries().get(0).amount);
		assertEquals(n(1003), settled.entries().get(0).toBlock);

		h = history(base, "P,ETH,989,1003," + ETH + ",0",
				"P,ETH,1004,1004," + ETH.multiply(n(5)) + ",0");
		settled = h.settledEth(n(1003), ETH.multiply(n(8)), ETH.multiply(n(3)));
		assertEquals(1, settled.pending(ETHER).size());
		assertEquals(ETH.multiply(n(3)), settled.pending(ETHER).get(0).amount);
		assertEquals(n(1004), settled.pending(ETHER).get(0).from);

		h = history(base, "P,ETH,989,1003," + ETH + ",0",
				"P,ETH,1016,1016," + ETH.multiply(n(2)) + ",0");
		settled = h.settledEth(n(1003), ETH.multiply(n(8)), ETH.multiply(n(3)));
		assertEquals(1, settled.pending(ETHER).size());
		assertEquals(ETH.multiply(n(2)), settled.pending(ETHER).get(0).amount);

		h = history(base, "P,ETH,989,1003," + ETH.multiply(n(3)) + ",0",
				"P,ETH,1004,1004," + ETH.multiply(n(2)) + ",0");
		settled = h.settledEth(n(1003), ETH.multiply(n(8)), ETH.multiply(n(3)));
		assertEquals(1, settled.pending(ETHER).size());
		assertEquals(ETH.multiply(n(2)), settled.pending(ETHER).get(0).amount);
	}

	@Test
	public void aRowCutByTheFitLeavesItsBlocksToTheRowBelow() throws Exception {
		EthHistory h = history("S,500,1006,988,0,0", "L,DAI,1010,160,5", REF,
				"F,DAI,30,0", row(989, 1003, 30, 0), row(1004, 1010, 30, 30),
				in(5, 30, 1006));
		EthHistory fitted = EthIncoming.reconcile(h, EthJournal.empty(), SHOWN);
		assertEquals(1, fitted.pending(DAI).size());
		same(fitted.pending(DAI).get(0), 989, 1010, 30, 30);
		assertSame(fitted, EthIncoming.reconcile(fitted, null, SHOWN));
		assertSame(fitted, EthIncoming.reconcile(fitted, EthJournal.empty(),
				SHOWN));
	}

	@Test
	public void aTokenLeftOutKeepsItsCountUntilARangeIsLost() throws Exception {
		EthHistory h = history("S,500,1008,988,0,0", REF, "F,DAI,7,2");
		EthHistory left = h.waiting(DAI, n(1001));
		assertEquals(n(1001), left.behind().get(DAI));
		assertEquals(n(7), left.flow(DAI).in);
		assertSame(left, left.waiting(DAI, n(1005)));
		EthHistory filled = left.backfilled(DAI, n(1004),
				Collections.emptyList(), new EthHistory.Flow(n(5), n(10)));
		assertEquals(n(1005), filled.behind().get(DAI));
		assertEquals(n(12), filled.flow(DAI).in);
		assertEquals(n(12), filled.flow(DAI).out);
		assertNull(EthIncoming.token(filled.withReadings(
				Collections.singletonMap(DAI, new EthHistory.Reading(n(1020),
						n(130), 5))), EthJournal.empty(), DAI));
		EthHistory done = filled.backfilled(DAI, n(1008),
				Collections.emptyList(), null);
		assertTrue(done.behind().isEmpty());
		assertEquals(n(12), done.flow(DAI).in);
		assertEquals(n(30), EthIncoming.token(done.withReadings(
				Collections.singletonMap(DAI, new EthHistory.Reading(n(1020),
						n(130), 5))), EthJournal.empty(), DAI));
		EthHistory lost = left.backfillGap(DAI, n(1001), n(1004));
		assertNull(lost.flow(DAI));
		assertNull(h.markedBehind(DAI, n(1001)).flow(DAI));
		assertEquals(n(7), h.gap(n(600), n(988),
				Collections.singletonList(DAI)).flow(DAI).in);
		assertNull(h.gap(n(985), n(989),
				Collections.singletonList(DAI)).flow(DAI));
	}
}
