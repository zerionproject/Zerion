package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static com.professor.zerion.android.vault.wallet.eth.EthJournalTest.hash;
import static com.professor.zerion.android.vault.wallet.eth.EthJournalTest.record;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EthPendingTrackerTest {

	private static EthJournal sent(int tag, long nonce) {
		return EthJournal.empty().put(record(tag, nonce)
				.unmined(EthJournal.State.SENT, 1001));
	}

	private static EthChainSource.Nonces nonces(long latest) {
		BigInteger n = BigInteger.valueOf(latest);
		return new EthChainSource.Nonces(n, n, n);
	}

	@Test
	public void statesFollowConfirmationsAndFinality() throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3);
		s.receipt(hash(1), 1, 990, (byte) 1, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(EthJournal.State.INCLUDED, j.find(hash(1)).state);
		s.head = BigInteger.valueOf(1001);
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertEquals(EthJournal.State.CONFIRMED, j.find(hash(1)).state);
		assertEquals(BigInteger.valueOf(21_000).multiply(
				FakeChainSource.GWEI.multiply(BigInteger.TEN)),
				j.find(hash(1)).feePaid);
		s.finalized = BigInteger.valueOf(990);
		j = EthPendingTracker.poll(j, s, OWN, 2002);
		assertEquals(EthJournal.State.FINAL, j.find(hash(1)).state);
		assertEquals(EthJournal.Outcome.SUCCEEDED, j.find(hash(1)).outcome);
	}

	@Test
	public void failedReceiptBecomesFailedOnChainOnlyWhenFinal()
			throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3);
		s.receipt(hash(1), 0, 995, (byte) 1, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(EthJournal.State.INCLUDED, j.find(hash(1)).state);
		assertEquals(EthJournal.Outcome.FAILED, j.find(hash(1)).outcome);
		s.finalized = BigInteger.valueOf(995);
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertEquals(EthJournal.State.FAILED_ONCHAIN, j.find(hash(1)).state);
	}

	@Test
	public void droppedNeedsConsumedNonceAndNoReceiptAnywhere()
			throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3);
		s.nonces = new EthChainSource.Nonces(BigInteger.valueOf(4),
				BigInteger.valueOf(3), BigInteger.valueOf(4));
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		s.nonces = nonces(4);
		s.unknownReceipts.add(EthVectors.toHex(hash(1)));
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		s.unknownReceipts.clear();
		j = EthPendingTracker.poll(j, s, OWN, 2002);
		assertEquals(EthJournal.State.DROPPED, j.find(hash(1)).state);
		assertEquals(1, j.records().size());
	}

	@Test
	public void sameNonceWinnerReplacesTheOthersAndReorgRestoresThem()
			throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3).put(record(2, 3)
				.unmined(EthJournal.State.SENT, 1002));
		s.nonces = nonces(4);
		s.receipt(hash(2), 1, 995, (byte) 4, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(EthJournal.State.INCLUDED, j.find(hash(2)).state);
		assertEquals(EthJournal.State.REPLACED, j.find(hash(1)).state);
		assertArrayEquals(hash(2), j.find(hash(1)).replacedBy);
		assertFalse(EthPendingTracker.offersReplacement(j, j.find(hash(2))));
		s.receipts.clear();
		s.nonces = nonces(3);
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertEquals(EthJournal.State.SENT, j.find(hash(2)).state);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
	}

	@Test
	public void unknownReadingsChangeNothing() throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3);
		s.receipt(hash(1), 1, 995, (byte) 1, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		s.unknownReceipts.add(EthVectors.toHex(hash(1)));
		EthJournal after = EthPendingTracker.poll(j, s, OWN, 2001);
		assertTrue(after.sameAs(j));
		s.failing.add("head");
		try {
			EthPendingTracker.poll(j, s, OWN, 2002);
			org.junit.Assert.fail();
		} catch (EthSourceException expected) {
		}
	}

	@Test
	public void stuckAfterThirtyMinutesAndBumpRoundsUp() {
		EthJournal.Record r = record(1, 1).unmined(EthJournal.State.SENT, 1000);
		assertFalse(EthPendingTracker.isStuck(r, 1000 + 29 * 60_000L));
		assertTrue(EthPendingTracker.isStuck(r, 1000 + 30 * 60_000L));
		assertEquals(BigInteger.valueOf(1125), EthPendingTracker.bump(
				BigInteger.valueOf(1000)));
		assertEquals(BigInteger.valueOf(2), EthPendingTracker.bump(
				BigInteger.ONE));
		assertEquals(BigInteger.valueOf(12), EthPendingTracker.bump(
				BigInteger.TEN));
	}
}
