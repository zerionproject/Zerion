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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
	public void droppedNeedsTheNonceConsumedAcrossTwoPollsTwelveBlocksApart()
			throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3);
		s.nonces = new EthChainSource.Nonces(BigInteger.valueOf(4),
				BigInteger.valueOf(3), BigInteger.valueOf(4));
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		assertNull(j.find(hash(1)).watchBlock);
		s.nonces = nonces(4);
		s.unknownReceipts.add(EthVectors.toHex(hash(1)));
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		assertNull(j.find(hash(1)).watchBlock);
		s.unknownReceipts.clear();
		j = EthPendingTracker.poll(j, s, OWN, 2002);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		assertEquals(BigInteger.valueOf(1000), j.find(hash(1)).watchBlock);
		s.head = BigInteger.valueOf(1011);
		j = EthPendingTracker.poll(j, s, OWN, 2003);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		s.head = BigInteger.valueOf(1012);
		j = EthPendingTracker.poll(j, s, OWN, 2004);
		assertEquals(EthJournal.State.DROPPED, j.find(hash(1)).state);
		assertTrue(j.find(hash(1)).watched());
		assertNotNull(j.find(hash(1)).raw());
		assertEquals(1, j.records().size());

		s.receipt(hash(1), 1, 1012, (byte) 5, Collections.emptyList());
		EthJournal mined = EthPendingTracker.poll(j, s, OWN, 2005);
		assertEquals(EthJournal.State.INCLUDED, mined.find(hash(1)).state);
		s.receipts.clear();

		s.finalized = BigInteger.valueOf(1011);
		j = EthPendingTracker.poll(j, s, OWN, 2006);
		assertTrue(j.find(hash(1)).watched());
		s.finalized = BigInteger.valueOf(1012);
		j = EthPendingTracker.poll(j, s, OWN, 2007);
		assertEquals(EthJournal.State.DROPPED, j.find(hash(1)).state);
		assertFalse(j.find(hash(1)).watched());
		assertNull(j.find(hash(1)).raw());
	}

	@Test
	public void aNonceThatComesBackClearsTheDropWatch() throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3);
		s.nonces = nonces(4);
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(BigInteger.valueOf(1000), j.find(hash(1)).watchBlock);
		s.nonces = nonces(3);
		s.head = BigInteger.valueOf(1020);
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertNull(j.find(hash(1)).watchBlock);
		s.nonces = nonces(4);
		j = EthPendingTracker.poll(j, s, OWN, 2002);
		assertEquals(EthJournal.State.SENT, j.find(hash(1)).state);
		assertEquals(BigInteger.valueOf(1020), j.find(hash(1)).watchBlock);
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
	public void replacementReorgedOutWhileTheOriginalIsMined()
			throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3).put(record(2, 3)
				.unmined(EthJournal.State.SENT, 1002));
		s.nonces = nonces(4);
		s.receipt(hash(2), 1, 995, (byte) 4, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		assertEquals(EthJournal.State.REPLACED, j.find(hash(1)).state);
		assertTrue(j.find(hash(1)).watched());
		assertNotNull(j.find(hash(1)).raw());

		s.receipts.clear();
		s.receipt(hash(1), 1, 995, (byte) 7, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		EthJournal.Record original = j.find(hash(1));
		assertEquals(EthJournal.State.INCLUDED, original.state);
		assertEquals(BigInteger.valueOf(995), original.block);
		EthJournal.Record replacement = j.find(hash(2));
		assertEquals(EthJournal.State.REPLACED, replacement.state);
		assertArrayEquals(hash(1), replacement.replacedBy);
		assertTrue(replacement.watched());

		s.finalized = BigInteger.valueOf(995);
		j = EthPendingTracker.poll(j, s, OWN, 2002);
		assertEquals(EthJournal.State.FINAL, j.find(hash(1)).state);
		assertEquals(EthJournal.State.REPLACED, j.find(hash(2)).state);
		assertFalse(j.find(hash(2)).watched());
		assertNull(j.find(hash(2)).raw());
		int calls = s.callCount;
		EthJournal settled = EthPendingTracker.poll(j, s, OWN, 2003);
		assertTrue(settled.sameAs(j));
		assertEquals(3, s.callCount - calls);
	}

	@Test
	public void replacedStaysWatchedUntilTheWinnerIsFinal() throws Exception {
		FakeChainSource s = new FakeChainSource();
		EthJournal j = sent(1, 3).put(record(2, 3)
				.unmined(EthJournal.State.SENT, 1002));
		s.nonces = nonces(4);
		s.receipt(hash(2), 1, 995, (byte) 4, Collections.emptyList());
		j = EthPendingTracker.poll(j, s, OWN, 2000);
		s.head = BigInteger.valueOf(1010);
		j = EthPendingTracker.poll(j, s, OWN, 2001);
		assertEquals(EthJournal.State.CONFIRMED, j.find(hash(2)).state);
		assertTrue(j.find(hash(1)).watched());
		s.finalized = BigInteger.valueOf(995);
		j = EthPendingTracker.poll(j, s, OWN, 2002);
		assertEquals(EthJournal.State.FINAL, j.find(hash(2)).state);
		assertEquals(EthJournal.State.REPLACED, j.find(hash(1)).state);
		assertFalse(j.find(hash(1)).watched());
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
