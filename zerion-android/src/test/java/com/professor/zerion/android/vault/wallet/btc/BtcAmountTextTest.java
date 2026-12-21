package com.professor.zerion.android.vault.wallet.btc;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;

import static com.professor.zerion.android.vault.wallet.btc.BtcAmountText.UNIT_BTC;
import static com.professor.zerion.android.vault.wallet.btc.BtcAmountText.UNIT_EUR;
import static com.professor.zerion.android.vault.wallet.btc.BtcAmountText.UNIT_USD;
import static org.junit.Assert.assertEquals;

@RunWith(Parameterized.class)
public class BtcAmountTextTest {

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

	public BtcAmountTextTest(Locale locale) {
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

	private static final BtcPrice.Rates RATES = BtcPrice.Rates.fromJson(
			"{\"EUR\":50000.0,\"USD\":40000.0,\"JPY\":7000000.0}");

	@Test
	public void bitcoinInputUsesTheExactParser() {
		assertEquals(BtcAmounts.parseBtc("0.1"),
				BtcAmountText.toSats(UNIT_BTC, "0.1", null));
		assertEquals(-1L, BtcAmountText.toSats(UNIT_BTC, "21000001", RATES));
	}

	@Test
	public void fiatInputNeedsARateAndNeverExceedsTheMoneySupply() {
		assertEquals(-1L, BtcAmountText.toSats(UNIT_EUR, "1", null));
		assertEquals(200_000L, BtcAmountText.toSats(UNIT_EUR, "100", RATES));
		assertEquals(250_000L, BtcAmountText.toSats(UNIT_USD, "100", RATES));
		assertEquals(-1L, BtcAmountText.toSats(UNIT_EUR, "1e30", RATES));
		assertEquals(0L, BtcAmountText.toSats(UNIT_EUR, "0", RATES));
	}

	@Test
	public void aCurrencyAmountMayUseACommaAsItsOneDecimalMark() {
		assertEquals(201_000L, BtcAmountText.toSats(UNIT_EUR, "100.5", RATES));
		assertEquals(201_000L, BtcAmountText.toSats(UNIT_EUR, "100,5", RATES));
		assertEquals(201_000L, BtcAmountText.toSats(UNIT_EUR, "100,50",
				RATES));
		assertEquals("≈ 0.00201 BTC",
				BtcAmountText.equivalent(UNIT_EUR, "100,5", RATES, "EUR"));
		assertEquals("≈ 0.00201 BTC",
				BtcAmountText.equivalent(UNIT_EUR, "100.5", RATES, "EUR"));
	}

	@Test
	public void aCurrencyAmountThatCouldBeReadTwoWaysIsRefused() {
		for (String typed : new String[] {"1,234", "1.234", "1,234.56",
				"1.234,56", "1 234", "1e2", "-5", "+5", "5f", "0x10", "NaN",
				"\u0661\u0662", ".", ","}) {
			assertEquals(typed, -1L,
					BtcAmountText.toSats(UNIT_EUR, typed, RATES));
			assertEquals(typed, "",
					BtcAmountText.equivalent(UNIT_EUR, typed, RATES, "EUR"));
		}
		assertEquals(-1L, BtcAmountText.toSats(UNIT_BTC, "0,1", RATES));
	}

	@Test
	public void theEquivalentLineFollowsTheDisplayCurrency() {
		assertEquals("≈ 700,000.00 JPY",
				BtcAmountText.equivalent(UNIT_BTC, "0.1", RATES, "JPY"));
		assertEquals("", BtcAmountText.equivalent(UNIT_BTC, "0.1", RATES,
				"GBP"));
		assertEquals("", BtcAmountText.equivalent(UNIT_EUR, null, RATES,
				"EUR"));
	}

	@Test
	public void formattingIsLocaleIndependent() {
		java.util.Locale saved = java.util.Locale.getDefault();
		try {
			java.util.Locale.setDefault(java.util.Locale.GERMANY);
			assertEquals("≈ 0.0002 BTC",
					BtcAmountText.equivalent(UNIT_EUR, "10", RATES, "EUR"));
			assertEquals("1.5 BTC", BtcAmountText.formatBtc(150_000_000L));
		} finally {
			java.util.Locale.setDefault(saved);
		}
	}
}
