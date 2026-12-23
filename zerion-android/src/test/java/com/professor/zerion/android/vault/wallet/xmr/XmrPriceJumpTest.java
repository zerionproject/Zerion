package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class XmrPriceJumpTest {

	private static final long T0 = 1_765_800_000_000L;
	private static final long MINUTE = 60_000L;
	private static final XmrPrice.Rates NONE = new XmrPrice.Rates(0, 0);

	@Test
	public void aPriceFarFromTheLastOneIsHeld() {
		XmrPrice.Guarded first = XmrPrice.guarded(
				new XmrPrice.Rates(350, 320), "", NONE, 0, T0);
		assertEquals(350, first.rates.usd, 0);
		assertEquals(320, first.rates.eur, 0);
		XmrPrice.Guarded low = XmrPrice.guarded(new XmrPrice.Rates(3.5, 322),
				first.guard, first.rates, T0, T0 + MINUTE);
		assertFalse(low.rates.has("USD"));
		assertEquals(0, low.rates.usd, 0);
		assertTrue(low.rates.has("EUR"));
		XmrPrice.Guarded both = XmrPrice.guarded(new XmrPrice.Rates(3.5, 3.2),
				low.guard, low.rates, T0 + MINUTE, T0 + 2 * MINUTE);
		assertTrue(both.rates.isEmpty());
	}

	@Test
	public void theHeldPriceIsUsedOnceALaterReadingConfirmsIt() {
		XmrPrice.Guarded first = XmrPrice.guarded(
				new XmrPrice.Rates(350, 320), "", NONE, 0, T0);
		XmrPrice.Guarded low = XmrPrice.guarded(new XmrPrice.Rates(200, 320),
				first.guard, first.rates, T0, T0 + MINUTE);
		assertFalse(low.rates.has("USD"));
		XmrPrice.Guarded early = XmrPrice.guarded(
				new XmrPrice.Rates(201, 320), low.guard, low.rates,
				T0 + MINUTE, T0 + 10 * MINUTE);
		assertFalse(early.rates.has("USD"));
		XmrPrice.Guarded confirmed = XmrPrice.guarded(
				new XmrPrice.Rates(205, 320), early.guard, early.rates,
				T0 + 10 * MINUTE, T0 + 11 * MINUTE);
		assertEquals(205, confirmed.rates.usd, 0);
	}

	@Test
	public void aPriceStoredByAnOlderVersionCountsAsTheLastAcceptedOne() {
		XmrPrice.Rates stored = new XmrPrice.Rates(350, 320);
		assertFalse(XmrPrice.guarded(new XmrPrice.Rates(3.5, 320), "",
				stored, T0, T0 + MINUTE).rates.has("USD"));
		assertTrue(XmrPrice.guarded(new XmrPrice.Rates(3.5, 320), "",
				stored, T0, T0 + 25L * 60L * MINUTE).rates.has("USD"));
		assertTrue(XmrPrice.guarded(new XmrPrice.Rates(400, 320), "",
				stored, T0, T0 + MINUTE).rates.has("USD"));
	}
}
