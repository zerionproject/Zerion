package com.professor.zerion.android.vault.wallet;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

@RunWith(Parameterized.class)
public class FiatTextTest {

	@Parameterized.Parameters(name = "{0}")
	public static Collection<Object[]> locales() {
		return Arrays.asList(new Object[][] {
				{Locale.US},
				{Locale.GERMANY},
				{new Locale("ar", "EG")},
				{new Locale("fa", "IR")},
				{new Locale("fr", "CH")},
				{new Locale("hi", "IN")}
		});
	}

	private final Locale locale;
	private Locale saved;

	public FiatTextTest(Locale locale) {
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

	private static BigDecimal d(String s) {
		return new BigDecimal(s);
	}

	@Test
	public void everyValueHasExactlyTwoDecimalsAndTheCurrencyCodeBehindIt() {
		assertEquals("1,538.17 USD", FiatText.amount(d("1538.17"), "USD"));
		assertEquals("4,614.00 USD", FiatText.amount(d("4614"), "USD"));
		assertEquals("0.00 USD", FiatText.amount(d("0"), "USD"));
		assertEquals("5.00 EUR", FiatText.amount(d("5"), "EUR"));
		assertEquals("0.50 USD", FiatText.amount(d("0.5"), "USD"));
		assertEquals("999.99 USD", FiatText.amount(d("999.99"), "USD"));
		assertEquals("1,000.00 USD", FiatText.amount(d("1000"), "USD"));
		assertEquals("12,345.60 EUR", FiatText.amount(d("12345.6"), "EUR"));
		assertEquals("123,456.00 EUR", FiatText.amount(d("123456"), "EUR"));
		assertEquals("1,234,567.89 USD",
				FiatText.amount(d("1234567.891"), "USD"));
		assertEquals("1,000,000,000,000.00 USD",
				FiatText.amount(d("1e12"), "USD"));
		assertEquals("1,538.17", FiatText.number(d("1538.17")));
	}

	@Test
	public void theFormNeverFollowsTheLanguageOfTheDevice() {
		String shown = FiatText.amount(d("1234567.89"), "USD");
		assertEquals("1,234,567.89 USD", shown);
		for (int i = 0; i < shown.length(); i++) {
			assertEquals(shown, true, shown.charAt(i) < 128);
		}
		NumberFormat own = NumberFormat.getNumberInstance(locale);
		own.setMinimumFractionDigits(2);
		own.setMaximumFractionDigits(2);
		String local = own.format(d("1234567.89"));
		if (locale.equals(Locale.GERMANY)
				|| locale.equals(new Locale("ar", "EG"))) {
			assertNotEquals("1,234,567.89", local);
		}
	}

	@Test
	public void longFractionsAreCutAndNeverRoundedUp() {
		assertEquals("99.99 USD", FiatText.amount(d("99.999999999"), "USD"));
		assertEquals("0.00 USD", FiatText.amount(d("0.009999"), "USD"));
		assertEquals("12.34 USD",
				FiatText.amount(d("12.345678901234567890"), "USD"));
		assertEquals("999.99 USD", FiatText.amount(d("999.999"), "USD"));
		assertEquals(d("99.99"), FiatText.floor(d("99.999")));
		assertEquals(d("0.00"), FiatText.floor(d("-3")));
		assertEquals("0.00 USD", FiatText.amount(d("-3"), "USD"));
	}

	@Test
	public void aConversionCarriesTheAboutSignAndNoCurrencySymbol() {
		String shown = FiatText.about(d("1538.17"), "USD");
		assertEquals("≈ 1,538.17 USD", shown);
		assertFalse(shown.contains("$"));
		assertEquals("≈ 1,400.00 EUR", FiatText.about(d("1400"), "EUR"));
		assertFalse(FiatText.about(d("1400"), "EUR").contains("€"));
	}

	@Test
	public void aValueThatIsNotANumberIsShownAsZero() {
		assertEquals("0.00 USD", FiatText.amount(Double.NaN, "USD"));
		assertEquals("0.00 USD",
				FiatText.amount(Double.POSITIVE_INFINITY, "USD"));
		assertEquals("0.00 USD", FiatText.amount(-4.2, "USD"));
		assertEquals("1,538.17 USD", FiatText.amount(1538.17, "USD"));
		assertEquals("≈ 11.88 EUR", FiatText.about(11.88, "EUR"));
	}

	@Test
	public void aTypedAmountMayUseADotOrACommaAsItsOneDecimalMark() {
		assertEquals("5", FiatText.typed("5"));
		assertEquals("5.5", FiatText.typed("5.5"));
		assertEquals("5.5", FiatText.typed("5,5"));
		assertEquals("0.05", FiatText.typed("0,05"));
		assertEquals("12.34", FiatText.typed(" 12,34 "));
		assertEquals("1234.5", FiatText.typed("1234,5"));
		assertEquals("1234.56", FiatText.typed("1234.56"));
		assertEquals("1000000", FiatText.typed("1000000"));
	}

	@Test
	public void aTypedAmountThatCouldBeReadTwoWaysIsRefused() {
		String[] refused = {
				"1,234", "1.234", "1,234.56", "1.234,56", "1,2,3", "1..2",
				"1,,2", "12,345.6", "1 234", "1\u00a0234,5", "1'234",
				"1\u202f234", "\u0661\u0662", "\u0661\u0662\u066b\u0665",
				"12\u066b5", "1\u066c234", "\u06f1\u06f2", "1e3", "-5", "+5",
				"", "   ", "5 USD", "$5", "0x10", "5f", "NaN", "1_000"
		};
		for (String typed : refused) {
			assertNull(typed, FiatText.typed(typed));
		}
		StringBuilder longer = new StringBuilder();
		for (int i = 0; i < 65; i++) longer.append('1');
		assertNull(FiatText.typed(longer.toString()));
	}
}
