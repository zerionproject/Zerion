package com.professor.zerion.android.vault.wallet;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PriceAgeTest {

	private static final long MINUTE = 60_000L;
	private static final long NOW = 1_800_000_000_000L;

	@Test
	public void aPriceCountsForTwentyMinutesAndNotOneMomentLonger() {
		assertEquals(20 * MINUTE, PriceAge.SEND_MAX_AGE_MS);
		assertTrue(PriceAge.fresh(NOW, NOW));
		assertTrue(PriceAge.fresh(NOW - 20 * MINUTE, NOW));
		assertFalse(PriceAge.fresh(NOW - 20 * MINUTE - 1, NOW));
		assertFalse(PriceAge.fresh(NOW - 7 * 24 * 60 * MINUTE, NOW));
	}

	@Test
	public void aPriceWithoutATimeOrFromTheFutureDoesNotCount() {
		assertFalse(PriceAge.fresh(0, NOW));
		assertFalse(PriceAge.fresh(-1, NOW));
		assertFalse(PriceAge.fresh(NOW + 1, NOW));
	}

	@Test
	public void theTimeBelongsToOnePriceOnly() {
		Object price = new Object();
		PriceAge age = PriceAge.of(price, NOW);
		assertEquals(NOW, age.at(price));
		assertEquals(0, age.at(new Object()));
		assertEquals(0, age.at(null));
		assertEquals(0, PriceAge.none().at(price));
		assertEquals(0, PriceAge.none().at(null));
	}

	@Test
	public void theSendScreensGetAPriceOnlyWhileItIsShownAndFresh() {
		Object price = new Object();
		assertSame(price, PriceAge.forSend(true, price, NOW - MINUTE, NOW));
		assertNull(PriceAge.forSend(false, price, NOW - MINUTE, NOW));
		assertNull(PriceAge.forSend(true, null, NOW - MINUTE, NOW));
		assertNull(PriceAge.forSend(true, price, NOW - 21 * MINUTE, NOW));
		assertNull(PriceAge.forSend(true, price, 0, NOW));
	}
}
