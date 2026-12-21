package com.professor.zerion.android.vault.wallet.btc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;

@RunWith(Parameterized.class)
public class FiatDisplayTest {

	@Parameterized.Parameters(name = "{0}")
	public static Collection<Object[]> locales() {
		return Arrays.asList(new Object[][] {
				{Locale.US},
				{Locale.GERMANY},
				{new Locale("ar", "EG")}
		});
	}

	private final Locale locale;
	private Locale saved;

	public FiatDisplayTest(Locale locale) {
		this.locale = locale;
	}

	@Before
	public void useLocale() {
		saved = Locale.getDefault();
		Locale.setDefault(locale);
	}

	@After
	public void restoreLocale() {
		Locale.setDefault(saved);
	}

	private static BtcPrice.Rates rates(double eur) {
		return BtcPrice.Rates.fromJson("{\"EUR\":" + eur + ",\"USD\":" + (eur + 5)
				+ "}");
	}

	@Test
	public void freshPriceFormatsConversion() {
		String line = FiatDisplay.line(23763, "EUR", "€", rates(50000));
		assertEquals("≈ 11.88 EUR", line);
	}

	@Test
	public void missingRatesShowNothing() {
		assertEquals("", FiatDisplay.line(23763, "EUR", "€", null));
	}

	@Test
	public void aCurrencyWithoutAPriceShowsNothing() {
		assertEquals("", FiatDisplay.line(100000, "JPY", "¥", rates(50000)));
	}

	@Test
	public void anUnknownBalanceShowsNothing() {
		assertEquals("", FiatDisplay.line(-1, "EUR", "€", rates(50000)));
	}

	@Test
	public void largeValuesKeepTheOneFixedForm() {
		assertEquals("≈ 1,050,000.00 EUR",
				FiatDisplay.line(2_100_000_000L, "EUR", "€", rates(50000)));
	}

	@Test
	public void aLineWithoutAPriceIsEmptyAndNeverADash() {
		assertNotNull(FiatDisplay.line(-1, "USD", "$", null));
		for (String line : new String[] {
				FiatDisplay.line(-1, "USD", "$", null),
				FiatDisplay.line(0, "USD", "$", rates(0)),
				FiatDisplay.line(5, "USD", "$", rates(50000))}) {
			assertFalse(line.contains("\u2014"));
			assertFalse(line.contains("\u2013"));
		}
		assertTrue(FiatDisplay.line(-1, "USD", "$", null).isEmpty());
		assertTrue(FiatDisplay.line(0, "USD", "$", rates(0)).isEmpty());
	}

	@Test
	public void currencySwitchUsesSameCachedRates() {
		BtcPrice.Rates r = rates(50000);
		assertEquals("≈ 5.00 EUR",
				FiatDisplay.line(10000, "EUR", "€", r));
		assertEquals("≈ 5.00 USD",
				FiatDisplay.line(10000, "USD", "$", r));
	}

	@Test
	public void staleWhenOlderThanTtlOrNeverFetched() {
		assertTrue(FiatDisplay.isStale(0, 1_000_000, 1000));
		assertTrue(FiatDisplay.isStale(1000, 5000, 1000));
		assertFalse(FiatDisplay.isStale(4500, 5000, 1000));
	}
}
