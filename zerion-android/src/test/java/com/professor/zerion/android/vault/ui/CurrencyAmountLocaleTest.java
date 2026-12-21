package com.professor.zerion.android.vault.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.btc.FiatDisplay;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.xmr.XmrPrice;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 29)
public class CurrencyAmountLocaleTest {

	@ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
	public static Collection<Object[]> locales() {
		return Arrays.asList(new Object[][] {
				{Locale.US},
				{Locale.GERMANY},
				{new Locale("ar", "EG")},
				{new Locale("fa", "IR")}
		});
	}

	private final Locale locale;
	private Locale saved;

	public CurrencyAmountLocaleTest(Locale locale) {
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

	private static View form(int layout) {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return LayoutInflater.from(a).inflate(layout, null, false);
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static void type(View root, int id, String text) {
		((EditText) root.findViewById(id)).setText(text);
	}

	private static void latinOnly(String shown) {
		for (int i = 0; i < shown.length(); i++) {
			char c = shown.charAt(i);
			assertTrue(shown, c < 128 || c == '\u2248');
		}
	}

	@Test
	public void theCoinAndItsValueUseTheSameNumberForm() {
		EthPrice.Rates rates = EthPrice.Rates.parse("ETH:USD:3000");
		String value = EthText.fiatLine(rates, WalletBalanceCache.Asset.ETH,
				new BigInteger("1538000000000000000"), "USD");
		assertEquals("≈ 4,614.00 USD", value);
		String line = EthText.amount(WalletBalanceCache.Asset.ETH,
				new BigInteger("1538000000000000000")) + " " + value;
		assertEquals("1.538 ETH ≈ 4,614.00 USD", line);
		latinOnly(line);
		assertEquals("≈ 600,000.00 USD", FiatDisplay.line(1_000_000_000L,
				"USD", "$", BtcPrice.Rates.fromJson(
						"{\"EUR\":50000,\"USD\":60000}")));
		assertEquals("≈ 3,750.00 USD", XmrWalletDetailFragment.fiatAbout(true,
				25_000_000_000_000L, "USD", new XmrPrice.Rates(150.0, 140.0)));
	}

	@Test
	public void theEthereumFormReadsACommaAsTheDecimalMarkOfACurrencyAmount() {
		View form = form(R.layout.eth_send_form);
		EthSendAmount eth = new EthSendAmount(form, (to, fast) -> 1L,
				() -> "", () -> false);
		eth.fiat(new EthViewModel.Fiat(true, "USD",
				EthPrice.Rates.parse("ETH:USD:2000")));
		form.findViewById(R.id.amt_switch).performClick();
		assertTrue(eth.fiatTyped());
		type(form, R.id.eth_send_amount, "10.5");
		BigInteger dotted = eth.amount();
		assertEquals(new BigInteger("5250000000000000"), dotted);
		type(form, R.id.eth_send_amount, "10,5");
		assertEquals(dotted, eth.amount());
		assertEquals("≈ 10.50 USD", eth.fiatLine());
		assertEquals("≈ 0.00525 ETH", text(form, R.id.amt_other));
		latinOnly(text(form, R.id.amt_other));
		type(form, R.id.eth_send_amount, "4614,00");
		assertEquals("≈ 4,614.00 USD", eth.fiatLine());

		for (String typed : new String[] {"1,234", "1.234", "1,234.56",
				"1.234,56", "1 234", ",5", "5,", "\u0661\u0660",
				"10\u066b5"}) {
			type(form, R.id.eth_send_amount, typed);
			assertNull(typed, eth.amount());
			assertNull(typed, eth.fiatLine());
		}

		form.findViewById(R.id.amt_switch).performClick();
		type(form, R.id.eth_send_amount, "1,5");
		assertNull(eth.amount());
		type(form, R.id.eth_send_amount, "1.5");
		assertEquals(new BigInteger("1500000000000000000"), eth.amount());
		assertEquals("≈ 3,000.00 USD", text(form, R.id.amt_other));
	}

	@Test
	public void theBitcoinFormReadsACommaAsTheDecimalMarkOfACurrencyAmount() {
		View form = form(R.layout.uw_btc_send_form);
		BtcPrice.Rates rates = BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}");
		BtcSendAmount btc = new BtcSendAmount(form,
				new BtcSendAmount.Source() {
					@Override
					public BtcPrice.Rates rates() {
						return rates;
					}

					@Override
					public String currency() {
						return "EUR";
					}

					@Override
					public Long balance() {
						return 500_000_000L;
					}
				});
		btc.refresh();
		form.findViewById(R.id.amt_switch).performClick();
		assertEquals(BtcAmountText.UNIT_EUR, btc.unit());
		type(form, R.id.uw_btc_amount, "100.5");
		assertEquals(201_000L, btc.sats());
		type(form, R.id.uw_btc_amount, "100,5");
		assertEquals(201_000L, btc.sats());
		assertEquals("≈ 0.00201 BTC", text(form, R.id.amt_other));
		for (String typed : new String[] {"1,234", "1.234", "1.234,56",
				"1,234.56"}) {
			type(form, R.id.uw_btc_amount, typed);
			assertEquals(typed, -1L, btc.sats());
			assertNull(VaultWalletFragment.request("bc1q", btc.text(), btc, 1,
					2.0, null));
		}
		form.findViewById(R.id.amt_switch).performClick();
		form.findViewById(R.id.amt_switch).performClick();
		assertEquals(BtcAmountText.UNIT_BTC, btc.unit());
		type(form, R.id.uw_btc_amount, "2");
		assertEquals("≈ 100,000.00 EUR", text(form, R.id.amt_other));
		latinOnly(text(form, R.id.amt_other));
	}

	@Test
	public void theMoneroFormReadsACommaAsTheDecimalMarkOfACurrencyAmount() {
		View form = form(R.layout.dialog_xmr_send);
		XmrPrice.Rates rates = new XmrPrice.Rates(150.0, 140.0);
		XmrSendAmount xmr = new XmrSendAmount(form,
				new XmrSendAmount.Source() {
					@Override
					public XmrPrice.Rates rates() {
						return rates;
					}

					@Override
					public String currency() {
						return "USD";
					}

					@Override
					public long unlocked() {
						return 90_000_000_000_000L;
					}

					@Override
					public boolean synced() {
						return true;
					}

					@Override
					public void notSynced() {
					}
				});
		xmr.start(null, false);
		form.findViewById(R.id.amt_switch).performClick();
		assertTrue(xmr.fiat());
		long dotted = xmr.atomic("37.5");
		assertEquals(250_000_000_000L, dotted);
		assertEquals(dotted, xmr.atomic("37,5"));
		assertEquals(dotted, xmr.atomic("37,50"));
		for (String typed : new String[] {"1,234", "1.234", "1.234,56",
				"1,234.56", "\u0663\u0667"}) {
			assertEquals(typed, -1L, xmr.atomic(typed));
		}
		form.findViewById(R.id.amt_switch).performClick();
		type(form, R.id.xmr_send_amount, "30");
		assertEquals("≈ 4,500.00 USD", text(form, R.id.amt_other));
		latinOnly(text(form, R.id.amt_other));
	}

	@Test
	public void aTypedCurrencyAmountIsParsedTheSameInEveryLanguage() {
		assertEquals(new BigDecimal("10.50"), AmountRow.parseFiat("10,5"));
		assertEquals(new BigDecimal("10.50"), AmountRow.parseFiat("10.5"));
		assertEquals(new BigDecimal("1234.56"),
				AmountRow.parseFiat("1234,56"));
		assertEquals(new BigDecimal("0.05"), AmountRow.parseFiat("0,05"));
		for (String typed : new String[] {"1,234", "1.234", "1,234.56",
				"1.234,56", ",5", "5,", "05,5", "0", "0,00", "1 234,5",
				"1\u00a0234,5", "\u0661\u0662\u066b\u0665"}) {
			assertNull(typed, AmountRow.parseFiat(typed));
		}
		AmountRow.Units units = new AmountRow.Units(18, 8);
		units.price(new BigDecimal("3000"), "EUR");
		units.switchText("");
		assertTrue(units.fiat());
		assertEquals(new BigInteger("500000000000000000"),
				units.atomic("1500,00"));
		assertEquals("1500.00", units.typedFiat("1500,0"));
		assertEquals("≈ 1,500.00 EUR", units.fiatLine("1500,00"));
	}
}
