package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BtcPriceJumpTest {

	private static final long T0 = 1_765_800_000_000L;
	private static final long MINUTE = 60_000L;
	private static final BtcPrice.Rates NONE = BtcPrice.Rates.fromJson("");

	private static BtcPrice.Rates rates(double eur, double usd) {
		return BtcPrice.Rates.fromJson("{\"EUR\":" + eur + ",\"USD\":" + usd
				+ "}");
	}

	@Test
	public void aPriceFarBelowTheLastOneIsNotUsedForTypingAnAmount() {
		BtcPrice.Guarded first = BtcPrice.guarded(rates(61_000, 66_000), "",
				NONE, 0, T0);
		assertEquals(66_000, first.rates.usd, 0);
		BtcPrice.Guarded low = BtcPrice.guarded(rates(61_500, 660),
				first.guard, first.rates, T0, T0 + MINUTE);
		assertFalse(low.rates.has("USD"));
		assertEquals(0, low.rates.get("USD"), 0);
		assertEquals(0, low.rates.usd, 0);
		assertTrue(low.rates.has("EUR"));
		assertFalse("a held price still replaces what was shown",
				low.rates.isEmpty());
		assertEquals(-1, BtcAmountText.toSats(BtcAmountText.UNIT_USD, "50",
				low.rates));
		assertEquals("", BtcAmountText.equivalent(BtcAmountText.UNIT_USD,
				"50", low.rates, "USD"));
		assertEquals("", BtcAmountText.equivalent(BtcAmountText.UNIT_BTC,
				"0.01", low.rates, "USD"));
		assertTrue(BtcAmountText.toSats(BtcAmountText.UNIT_EUR, "50",
				low.rates) > 0);
		assertEquals(1_000_000L, BtcAmountText.toSats(BtcAmountText.UNIT_BTC,
				"0.01", low.rates));
	}

	@Test
	public void theHeldPriceIsUsedOnceALaterReadingConfirmsIt() {
		BtcPrice.Guarded first = BtcPrice.guarded(rates(61_000, 66_000), "",
				NONE, 0, T0);
		BtcPrice.Guarded low = BtcPrice.guarded(rates(61_000, 40_000),
				first.guard, first.rates, T0, T0 + MINUTE);
		assertFalse(low.rates.has("USD"));
		BtcPrice.Guarded early = BtcPrice.guarded(rates(61_000, 40_100),
				low.guard, low.rates, T0 + MINUTE, T0 + 6 * MINUTE);
		assertFalse(early.rates.has("USD"));
		BtcPrice.Guarded confirmed = BtcPrice.guarded(rates(61_000, 40_500),
				early.guard, early.rates, T0 + 6 * MINUTE, T0 + 11 * MINUTE);
		assertEquals(40_500, confirmed.rates.usd, 0);
	}

	@Test
	public void aPriceStoredByAnOlderVersionCountsAsTheLastAcceptedOne() {
		BtcPrice.Guarded low = BtcPrice.guarded(rates(61_000, 660), "",
				rates(61_000, 66_000), T0, T0 + MINUTE);
		assertFalse(low.rates.has("USD"));
		assertTrue(low.rates.has("EUR"));
		BtcPrice.Guarded old = BtcPrice.guarded(rates(61_000, 660), "",
				rates(61_000, 66_000), T0, T0 + 25L * 60L * MINUTE);
		assertTrue(old.rates.has("USD"));
	}

	@Test
	public void theSettingsKeepTheGuardAndShowNoHeldPriceAfterARestart()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		BtcWalletSettings settings =
				new BtcWalletSettings(new WalletStore(vault.manager));
		assertNull(settings.accepted(null, T0));
		BtcPrice.Rates first = settings.accepted(rates(61_000, 66_000), T0);
		assertNotNull(first);
		assertEquals(66_000, first.usd, 0);
		settings.saveRates(first);
		BtcPrice.Rates low = settings.accepted(rates(61_000, 660),
				T0 + MINUTE);
		assertNotNull(low);
		assertFalse(low.has("USD"));
		settings.saveRates(low);
		JSONObject stored = settings.read();
		assertFalse(stored.optString(BtcWalletSettings.PRICE_GUARD, "")
				.isEmpty());
		BtcPrice.Rates afterRestart = BtcPrice.Rates.fromJson(
				settings.cachedPrice().ratesJson);
		assertFalse(afterRestart.has("USD"));
		assertTrue(afterRestart.has("EUR"));
		BtcPrice.Rates confirmed = settings.accepted(rates(61_000, 661),
				T0 + 12 * MINUTE);
		assertNotNull(confirmed);
		assertEquals(661, confirmed.usd, 0);
	}
}
