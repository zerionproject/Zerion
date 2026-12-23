package com.professor.zerion.android.vault.wallet;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PriceGuardTest {

	private static final long T0 = 1_765_800_000_000L;
	private static final long MINUTE = 60_000L;
	private static final long HOUR = 60L * MINUTE;

	@Test
	public void theBoundsAreTheOnesTheDocsName() {
		assertEquals(24L * HOUR, PriceGuard.RECENT_MS);
		assertEquals(10L * MINUTE, PriceGuard.CONFIRM_AFTER_MS);
		assertEquals(0.30, PriceGuard.JUMP_SHARE, 0);
		assertEquals(0.05, PriceGuard.CONFIRM_SHARE, 0);
	}

	@Test
	public void theFirstReadingIsAccepted() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 60_000, T0));
	}

	@Test
	public void aMoveOfUpToThirtyPercentIsAccepted() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertTrue(g.offer("USD", 130, T0 + MINUTE));
		assertTrue(g.offer("USD", 91, T0 + 2 * MINUTE));
	}

	@Test
	public void aJumpIsHeldUntilALaterReadingConfirmsIt() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("USD", 1, T0 + MINUTE));
		assertFalse("too early to confirm",
				g.offer("USD", 1, T0 + 5 * MINUTE));
		assertFalse("still too early",
				g.offer("USD", 1, T0 + 11 * MINUTE - 1));
		assertTrue(g.offer("USD", 1.04, T0 + 11 * MINUTE));
		assertTrue("the confirmed price is the new reference",
				g.offer("USD", 1.2, T0 + 12 * MINUTE));
	}

	@Test
	public void aJumpUpwardsIsHeldToo() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("USD", 131, T0 + MINUTE));
		assertFalse(g.offer("USD", 10_000, T0 + 2 * MINUTE));
	}

	@Test
	public void aSecondReadingOutsideFivePercentStartsTheWaitAgain() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("USD", 50, T0 + MINUTE));
		assertFalse(g.offer("USD", 60, T0 + 12 * MINUTE));
		assertFalse(g.offer("USD", 60, T0 + 15 * MINUTE));
		assertTrue(g.offer("USD", 61, T0 + 22 * MINUTE));
	}

	@Test
	public void aReadingNearTheAcceptedPriceEndsTheHold() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("USD", 1, T0 + MINUTE));
		assertTrue(g.offer("USD", 101, T0 + 2 * MINUTE));
		assertFalse("the earlier outlier no longer counts",
				g.offer("USD", 1, T0 + 13 * MINUTE));
	}

	@Test
	public void anAcceptedPriceOlderThanADayDoesNotHoldANewOne() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("EUR", 0, T0));
		assertTrue(g.offer("USD", 1, T0 + 24 * HOUR));
		PriceGuard h = PriceGuard.parse("");
		assertTrue(h.offer("USD", 100, T0));
		assertFalse(h.offer("USD", 1, T0 + 24 * HOUR - 1));
	}

	@Test
	public void aClockSetBackKeepsTheHold() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("USD", 1, T0 - 5 * MINUTE));
		assertFalse(g.offer("USD", 1, T0 - 20 * MINUTE));
		assertTrue(g.offer("USD", 1, T0 - 10 * MINUTE));
	}

	@Test
	public void currenciesAreHeldApart() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertTrue(g.offer("EUR", 90, T0));
		assertFalse(g.offer("USD", 1, T0 + MINUTE));
		assertTrue(g.offer("EUR", 91, T0 + MINUTE));
	}

	@Test
	public void theStateSurvivesStorage() {
		PriceGuard g = PriceGuard.parse("");
		assertTrue(g.offer("USD", 100, T0));
		assertFalse(g.offer("USD", 1, T0 + MINUTE));
		PriceGuard again = PriceGuard.parse(g.serialize());
		assertFalse(again.offer("USD", 1, T0 + 2 * MINUTE));
		assertTrue(again.offer("USD", 1, T0 + 11 * MINUTE));
		PriceGuard later = PriceGuard.parse(again.serialize());
		assertFalse(later.offer("USD", 100, T0 + 12 * MINUTE));
	}

	@Test
	public void aCachedPriceSeedsTheLastAcceptedOne() {
		PriceGuard g = PriceGuard.parse("");
		g.seed("USD", 100, T0);
		assertFalse(g.offer("USD", 1, T0 + MINUTE));
		g.seed("USD", 1, T0);
		assertFalse("a seed never replaces what is known",
				g.offer("USD", 1, T0 + 2 * MINUTE));
		PriceGuard none = PriceGuard.parse("");
		none.seed("USD", 0, T0);
		none.seed("USD", 100, 0);
		assertTrue(none.offer("USD", 1, T0));
	}

	@Test
	public void storedJunkIsIgnoredAndBadReadingsAreRefused() {
		PriceGuard g = PriceGuard.parse("x;USD,abc,1,2,3;GBP,-1,5,0,0;;"
				+ "EUR,100.0," + T0 + ",0.0,0;usd,5,5,0,0");
		assertFalse(g.offer("EUR", 1, T0 + MINUTE));
		assertTrue(g.offer("USD", 1, T0 + MINUTE));
		assertTrue(g.offer("GBP", 1, T0 + MINUTE));
		assertFalse(g.offer("USD", Double.NaN, T0 + MINUTE));
		assertFalse(g.offer("USD", Double.POSITIVE_INFINITY, T0 + MINUTE));
		assertFalse(g.offer("USD", -4, T0 + MINUTE));
		assertFalse(g.offer("us,d", 4, T0 + MINUTE));
		assertFalse(g.offer("USD", 4, 0));
		assertEquals("", PriceGuard.parse(null).serialize());
	}
}
