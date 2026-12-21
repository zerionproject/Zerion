package com.professor.zerion.android.vault.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSendAssetChangeTest {

	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;

	private static View form() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return LayoutInflater.from(a).inflate(R.layout.eth_send_form, null,
				false);
	}

	private static EthSendAmount amount(View form, String rates) {
		EthSendAmount eth = new EthSendAmount(form, (to, fast) -> 1L,
				() -> "", () -> false);
		eth.fiat(new EthViewModel.Fiat(true, "USD",
				EthPrice.Rates.parse(rates)));
		return eth;
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static void type(View root, String text) {
		((EditText) root.findViewById(R.id.eth_send_amount)).setText(text);
	}

	@Test
	public void aCurrencyAmountIsNeverReadAsCoinsOfTheNextAsset() {
		View form = form();
		EthSendAmount eth = amount(form, "ETH:USD:2000;USDT:USD:1");
		eth.asset(USDT);
		form.findViewById(R.id.amt_switch).performClick();
		assertTrue(eth.fiatTyped());
		type(form, "2");
		assertEquals(BigInteger.valueOf(2_000_000), eth.amount());

		eth.asset(ETH);
		assertEquals("", text(form, R.id.eth_send_amount));
		assertNull(eth.amount());
		assertNull(eth.fiatLine());
		assertTrue(eth.fiatTyped());
		type(form, "2");
		assertEquals(new BigInteger("1000000000000000"), eth.amount());
		assertEquals("≈ 2.00 USD", eth.fiatLine());
	}

	@Test
	public void currencyModeIsLeftWhenTheNextAssetHasNoPrice() {
		View form = form();
		EthSendAmount eth = amount(form, "USDT:USD:1");
		eth.asset(USDT);
		form.findViewById(R.id.amt_switch).performClick();
		type(form, "2");
		assertTrue(eth.fiatTyped());

		eth.asset(ETH);
		assertFalse(eth.fiatTyped());
		assertEquals("", text(form, R.id.eth_send_amount));
		assertNull(eth.amount());
		assertFalse(form.findViewById(R.id.amt_switch).getVisibility()
				== View.VISIBLE);
		type(form, "2");
		assertEquals(new BigInteger("2000000000000000000"), eth.amount());
		assertNull(eth.fiatLine());
	}

	@Test
	public void aCoinAmountIsNotCarriedToTheNextAssetEither() {
		View form = form();
		EthSendAmount eth = amount(form, "ETH:USD:2000;DAI:USD:1");
		eth.asset(DAI);
		type(form, "2");
		assertEquals(new BigInteger("2000000000000000000"), eth.amount());

		eth.asset(ETH);
		assertFalse(eth.fiatTyped());
		assertEquals("", text(form, R.id.eth_send_amount));
		assertNull(eth.amount());
	}

	@Test
	public void choosingTheSameAssetAgainKeepsWhatWasTyped() {
		View form = form();
		EthSendAmount eth = amount(form, "ETH:USD:2000;USDT:USD:1");
		eth.asset(USDT);
		form.findViewById(R.id.amt_switch).performClick();
		type(form, "2");
		eth.asset(USDT);
		assertTrue(eth.fiatTyped());
		assertEquals("2", text(form, R.id.eth_send_amount));
		assertEquals(BigInteger.valueOf(2_000_000), eth.amount());
	}
}
