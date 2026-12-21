package com.professor.zerion.android.vault.wallet;

import org.junit.Test;

import java.math.BigDecimal;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FiatTextTest {

	private static BigDecimal d(String s) {
		return new BigDecimal(s);
	}

	@Test
	public void everyValueHasExactlyTwoDecimalsAndTheCurrencyCodeBehindIt() {
		assertEquals("1,538.17 USD",
				FiatText.amount(d("1538.17"), "USD", Locale.US));
		assertEquals("0.00 USD", FiatText.amount(d("0"), "USD", Locale.US));
		assertEquals("5.00 EUR", FiatText.amount(d("5"), "EUR", Locale.US));
		assertEquals("0.50 USD", FiatText.amount(d("0.5"), "USD", Locale.US));
		assertEquals("1,234,567.89 USD",
				FiatText.amount(d("1234567.891"), "USD", Locale.US));
	}

	@Test
	public void longFractionsAreCutAndNeverRoundedUp() {
		assertEquals("99.99 USD",
				FiatText.amount(d("99.999999999"), "USD", Locale.US));
		assertEquals("0.00 USD",
				FiatText.amount(d("0.009999"), "USD", Locale.US));
		assertEquals("12.34 USD",
				FiatText.amount(d("12.345678901234567890"), "USD", Locale.US));
		assertEquals(d("99.99"), FiatText.floor(d("99.999")));
		assertEquals(d("0.00"), FiatText.floor(d("-3")));
	}

	@Test
	public void theNumberFollowsTheLocaleAndTheCodeStaysTheSame() {
		assertEquals("1.538,17 USD",
				FiatText.amount(d("1538.17"), "USD", Locale.GERMANY));
		assertEquals("1.538,17 EUR",
				FiatText.amount(d("1538.17"), "EUR", new Locale("nl", "NL")));
		assertEquals("1,538.17 EUR",
				FiatText.amount(d("1538.17"), "EUR", Locale.UK));
	}

	@Test
	public void aConversionCarriesTheAboutSignAndNoCurrencySymbol() {
		String shown = FiatText.about(d("1538.17"), "USD", Locale.US);
		assertEquals("≈ 1,538.17 USD", shown);
		assertFalse(shown.contains("$"));
		assertEquals("≈ 1,400.00 EUR",
				FiatText.about(d("1400"), "EUR", Locale.US));
		assertFalse(FiatText.about(d("1400"), "EUR", Locale.US)
				.contains("€"));
		assertTrue(FiatText.unknown("USD").startsWith("≈ "));
		assertTrue(FiatText.unknown("USD").endsWith(" USD"));
		assertFalse(FiatText.unknown("USD").contains("0"));
	}

	@Test
	public void aValueThatIsNotANumberIsShownAsZero() {
		Locale before = Locale.getDefault();
		Locale.setDefault(Locale.US);
		try {
			assertEquals("0.00 USD", FiatText.amount(Double.NaN, "USD"));
			assertEquals("0.00 USD",
					FiatText.amount(Double.POSITIVE_INFINITY, "USD"));
			assertEquals("0.00 USD", FiatText.amount(-4.2, "USD"));
			assertEquals("1,538.17 USD", FiatText.amount(1538.17, "USD"));
			assertEquals("≈ 11.88 EUR", FiatText.about(11.88, "EUR"));
		} finally {
			Locale.setDefault(before);
		}
	}
}
