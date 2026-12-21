package com.professor.zerion.android.vault.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.PriceAge;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.xmr.XmrPrice;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SendPriceAgeTest {

	private static final String UI =
			"src/main/java/com/professor/zerion/android/vault/ui/";
	private static final long MINUTE = 60_000L;
	private static final long NOW = 1_800_000_000_000L;
	private static final long WEEK = 7L * 24L * 60L * MINUTE;

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static String read(String name) throws Exception {
		return new String(Files.readAllBytes(new File(UI + name).toPath()),
				StandardCharsets.UTF_8);
	}

	private static String body(String text, String signature) {
		int start = text.indexOf(signature);
		assertTrue(signature, start >= 0);
		int open = text.indexOf('{', start);
		int depth = 0;
		for (int i = open; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '{') depth++;
			if (c == '}' && --depth == 0) return text.substring(start, i + 1);
		}
		throw new AssertionError(signature);
	}

	private static String flat(String text) {
		return text.replaceAll("\\s+", " ");
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static void type(View root, int id, String text) {
		((EditText) root.findViewById(id)).setText(text);
	}

	private static BtcSendAmount.Source bitcoin(BtcPrice.Rates[] rates) {
		return new BtcSendAmount.Source() {
			@Override
			public BtcPrice.Rates rates() {
				return rates[0];
			}

			@Override
			public String currency() {
				return "USD";
			}

			@Override
			public Long balance() {
				return 5_000_000L;
			}
		};
	}

	@Test
	public void aWeekOldBitcoinPriceGivesNoValueLineOnTheReview() {
		BtcPrice.Rates rates = BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}");
		BtcPrice.Rates fresh = PriceAge.forSend(true, rates, NOW - MINUTE,
				NOW);
		BtcPrice.Rates old = PriceAge.forSend(true, rates, NOW - WEEK, NOW);
		assertEquals("≈ 600.00 USD", VaultWalletFragment.fiatAbout(true,
				1_000_000L, "USD", fresh));
		assertNull(VaultWalletFragment.fiatAbout(true, 1_000_000L, "USD",
				old));
	}

	@Test
	public void aWeekOldMoneroPriceGivesNoValueLineOnTheReview() {
		XmrPrice.Rates rates = new XmrPrice.Rates(150.0, 140.0);
		XmrPrice.Rates fresh = PriceAge.forSend(true, rates, NOW - MINUTE,
				NOW);
		XmrPrice.Rates old = PriceAge.forSend(true, rates, NOW - WEEK, NOW);
		assertEquals("≈ 375.00 USD", XmrWalletDetailFragment.fiatAbout(true,
				2_500_000_000_000L, "USD", fresh));
		assertNull(XmrWalletDetailFragment.fiatAbout(true,
				2_500_000_000_000L, "USD", old));
	}

	@Test
	public void theBitcoinFormLeavesCurrencyModeWhenThePriceIsGone() {
		FragmentActivity a = host();
		View form = LayoutInflater.from(a).inflate(R.layout.uw_btc_send_form,
				null, false);
		BtcPrice.Rates[] rates = {BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}")};
		BtcSendAmount btc = new BtcSendAmount(form, bitcoin(rates));
		btc.refresh();
		form.findViewById(R.id.amt_switch).performClick();
		assertEquals(BtcAmountText.UNIT_USD, btc.unit());
		type(form, R.id.uw_btc_amount, "600");
		assertEquals(1_000_000L, btc.sats());

		rates[0] = null;
		btc.refresh();
		assertEquals(BtcAmountText.UNIT_BTC, btc.unit());
		assertEquals("", text(form, R.id.uw_btc_amount));
		assertFalse(form.findViewById(R.id.amt_switch).getVisibility()
				== View.VISIBLE);
		assertEquals("", text(form, R.id.amt_other));
		assertNull(VaultWalletFragment.request("bc1q", btc.text(), btc, 1,
				2.0, null));
	}

	@Test
	public void aRestoredCurrencyAmountIsDroppedWhenThePriceIsGone() {
		FragmentActivity a = host();
		View form = LayoutInflater.from(a).inflate(R.layout.uw_btc_send_form,
				null, false);
		BtcPrice.Rates[] rates = {null};
		BtcSendAmount btc = new BtcSendAmount(form, bitcoin(rates));
		btc.restore(BtcAmountText.UNIT_USD, "600", false);
		btc.refresh();
		assertEquals(BtcAmountText.UNIT_BTC, btc.unit());
		assertEquals("", text(form, R.id.uw_btc_amount));
		assertFalse(btc.sweep());
		assertNull(VaultWalletFragment.request("bc1q", btc.text(), btc, 1,
				2.0, null));
	}

	@Test
	public void aCoinAmountStaysWhenThePriceIsGone() {
		FragmentActivity a = host();
		View form = LayoutInflater.from(a).inflate(R.layout.uw_btc_send_form,
				null, false);
		BtcPrice.Rates[] rates = {BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}")};
		BtcSendAmount btc = new BtcSendAmount(form, bitcoin(rates));
		btc.refresh();
		type(form, R.id.uw_btc_amount, "0.01");
		rates[0] = null;
		btc.refresh();
		assertEquals("0.01", text(form, R.id.uw_btc_amount));
		assertEquals(1_000_000L, btc.sats());
	}

	@Test
	public void theBitcoinSendScreensAskForTheFreshPriceOnly()
			throws Exception {
		String screen = read("VaultWalletFragment.java");
		String fresh = flat(body(screen, "sendRates() {"));
		assertTrue(fresh.contains("PriceAge.forSend( fiatShown, rates,"
				+ " viewModel.priceAt(rates), System.currentTimeMillis());"));
		String about = body(screen, "private String fiatAbout(long sat)");
		assertTrue(about.contains(
				"return fiatAbout(fiatShown, sat, fiatCurrency, sendRates());"));
		String form = body(screen, "private void showSendDialog(");
		assertTrue(flat(form).contains(".Rates rates() { return sendRates(); }"));
		assertTrue(form.contains("sendAmount = amountRow;"));
		assertTrue(form.contains(
				"if (fiatShown && sendRates() == null) viewModel.loadPrice();"));
		int refreshed = form.lastIndexOf("amountRow.refresh();");
		int asked = form.indexOf("SendRequest req = request(");
		assertTrue(refreshed > 0 && asked > refreshed);
		assertTrue(form.indexOf("? feeOptions[feeChoice] : feeRate;")
				< refreshed);
		assertTrue(screen.contains(
				"if (sendAmount != null) sendAmount.refresh();"));
		assertTrue(body(screen, "private void finishSend(").contains(
				"sendAmount = null;"));
	}

	@Test
	public void theMoneroSendScreensAskForTheFreshPriceOnly()
			throws Exception {
		String screen = read("XmrWalletDetailFragment.java");
		String fresh = flat(body(screen,
				"private XmrPrice.Rates freshSendRates()"));
		assertTrue(fresh.contains("PriceAge.forSend( fiatShown, sendRates,"
				+ " viewModel.priceAt(sendRates),"
				+ " System.currentTimeMillis());"));
		String about = body(screen, "private String fiatAbout(long atomic)");
		assertTrue(about.contains("return fiatAbout(fiatShown, atomic,"
				+ " xmrCurrency, freshSendRates());"));
		assertTrue(flat(screen).contains(
				"public XmrPrice.Rates rates() { return freshSendRates(); }"));
		assertTrue(screen.contains("if (fiatShown && freshSendRates() == null)"
				+ " viewModel.loadPrice();"));
		assertTrue(flat(screen).contains("frame.primary.setOnClickListener(x"
				+ " -> { amountRow.refresh(); String typed ="
				+ " amountRow.text();"));
	}
}
