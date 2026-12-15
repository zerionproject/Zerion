package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthNonceTest {

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static EthNonce.Reading reading(long pa, long la, long pb, long lb) {
		return new EthNonce.Reading(Arrays.asList(n(pa), n(pb)),
				Arrays.asList(n(la), n(lb)));
	}

	@Test
	public void nextIsTheHighestOfBothPendingCountsAndTheFloor() {
		assertEquals(n(9), EthNonce.next(reading(9, 8, 7, 7), null));
		assertEquals(n(9), EthNonce.next(reading(7, 7, 9, 8), null));
		assertEquals(n(12), EthNonce.next(reading(9, 8, 7, 7), n(12)));
	}

	@Test
	public void lowerPendingCountsNeverLowerTheNonce() {
		BigInteger floor = EthNonce.localFloor(Arrays.asList(n(10), n(11)));
		assertEquals(n(12), floor);
		assertEquals(n(12), EthNonce.next(reading(5, 5, 5, 5), floor));
		assertEquals(n(12), EthNonce.next(reading(0, 0, 0, 0), floor));
	}

	@Test
	public void latestAbovePendingIsTakenIntoAccount() {
		assertEquals(n(6), EthNonce.next(reading(4, 6, 4, 4), null));
	}

	@Test
	public void floorIsAbsentWithoutUnfinishedTransactions() {
		assertNull(EthNonce.localFloor(Collections.emptyList()));
		assertEquals(n(1), EthNonce.localFloor(Collections.singletonList(n(0))));
	}

	@Test
	public void secondSendSeesThePreviousOneStillPending() {
		EthNonce.Reading r = reading(5, 5, 5, 5);
		BigInteger next = EthNonce.next(r, n(6));
		assertEquals(n(6), next);
		assertTrue(EthNonce.previousStillPending(next, r));
		assertFalse(EthNonce.previousStillPending(n(5), r));
	}

	@Test
	public void latestAboveAJournalNonceMeansMinedOrReplaced() {
		EthNonce.Reading r = reading(6, 6, 5, 5);
		assertTrue(EthNonce.minedOrReplaced(n(5), r));
		assertFalse(EthNonce.consumedOnAll(n(5), r));
		assertTrue(EthNonce.consumedOnAll(n(4), r));
		assertFalse(EthNonce.minedOrReplaced(n(6), r));
	}

	@Test
	public void droppedNeedsAllThreeKindsOfEvidence() {
		EthNonce.Reading consumed = reading(8, 8, 8, 8);
		assertTrue(EthNonce.dropped(n(5), consumed, false, false));
		assertFalse(EthNonce.dropped(n(5), consumed, true, false));
		assertFalse(EthNonce.dropped(n(5), consumed, false, true));
		assertFalse(EthNonce.dropped(n(5), reading(8, 8, 5, 5), false, false));
	}

	@Test
	public void stuckAfterThirtyMinutesWithoutReceipt() {
		long t = 1_000_000L;
		assertFalse(EthNonce.stuck(t, t + EthNonce.STUCK_AFTER_MS - 1, false));
		assertTrue(EthNonce.stuck(t, t + EthNonce.STUCK_AFTER_MS, false));
		assertFalse(EthNonce.stuck(t, t + EthNonce.STUCK_AFTER_MS, true));
	}

	@Test
	public void replacementOnlyWhileUnminedEverywhere() {
		EthNonce.Reading r = reading(6, 5, 6, 5);
		assertTrue(EthNonce.replaceable(true, false, n(5), r));
		assertFalse(EthNonce.replaceable(false, false, n(5), r));
		assertFalse(EthNonce.replaceable(true, true, n(5), r));
		assertFalse(EthNonce.replaceable(true, false, n(5),
				reading(6, 6, 6, 5)));
	}

	@Test
	public void malformedReadingsAreRefused() {
		try {
			new EthNonce.Reading(Collections.emptyList(),
					Collections.emptyList());
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			new EthNonce.Reading(Arrays.asList(n(1), n(2)),
					Collections.singletonList(n(1)));
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			EthNonce.localFloor(Collections.singletonList(n(-1)));
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
