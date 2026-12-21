package com.professor.zerion.android.vault.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SendCurrencyLineTest {

	private static final String UI =
			"src/main/java/com/professor/zerion/android/vault/ui/";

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

	private static void directlyUnder(View root, int amount, int about) {
		View top = root.findViewById(amount);
		TextView line = root.findViewById(about);
		ViewGroup parent = (ViewGroup) top.getParent();
		assertEquals(parent, line.getParent());
		assertEquals(parent.indexOfChild(top) + 1, parent.indexOfChild(line));
		assertEquals(View.GONE, line.getVisibility());
		assertEquals("", line.getText().toString());
	}

	@Test
	public void theBitcoinLineNeedsAKnownPriceAndTheCurrencyDisplay() {
		BtcPrice.Rates rates = BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}");
		assertEquals("≈ 75.00 EUR", VaultWalletFragment.fiatAbout(true,
				150_000L, "EUR", rates));
		assertEquals("≈ 90.00 USD", VaultWalletFragment.fiatAbout(true,
				150_000L, "USD", rates));
		assertEquals("≈ 0.00 USD", VaultWalletFragment.fiatAbout(true, 1L,
				"USD", rates));
		assertNull(VaultWalletFragment.fiatAbout(false, 150_000L, "EUR",
				rates));
		assertNull(VaultWalletFragment.fiatAbout(true, 150_000L, "EUR",
				null));
		assertNull(VaultWalletFragment.fiatAbout(true, 150_000L, "USD",
				BtcPrice.Rates.fromJson("{\"EUR\":50000}")));
		assertNull(VaultWalletFragment.fiatAbout(true, -1L, "EUR", rates));
	}

	@Test
	public void theBitcoinReviewShowsTheLineDirectlyUnderTheAmount() {
		View review = LayoutInflater.from(host()).inflate(
				R.layout.uw_btc_send_review, null, false);
		directlyUnder(review, R.id.uw_btc_review_amount,
				R.id.uw_btc_review_amount_about);
		TextView line = review.findViewById(R.id.uw_btc_review_amount_about);
		VaultWalletFragment.showAbout(review, null);
		assertEquals(View.GONE, line.getVisibility());
		VaultWalletFragment.showAbout(review, "");
		assertEquals(View.GONE, line.getVisibility());
		VaultWalletFragment.showAbout(review, "≈ 75.00 EUR");
		assertEquals(View.VISIBLE, line.getVisibility());
		assertEquals("≈ 75.00 EUR", line.getText().toString());
	}

	@Test
	public void theMoneroLineNeedsAKnownPriceAndTheCurrencyDisplay() {
		XmrPrice.Rates rates = new XmrPrice.Rates(150.0, 140.0);
		assertEquals("≈ 375.00 USD", XmrWalletDetailFragment.fiatAbout(true,
				2_500_000_000_000L, "USD", rates));
		assertEquals("≈ 350.00 EUR", XmrWalletDetailFragment.fiatAbout(true,
				2_500_000_000_000L, "EUR", rates));
		assertNull(XmrWalletDetailFragment.fiatAbout(false,
				2_500_000_000_000L, "USD", rates));
		assertNull(XmrWalletDetailFragment.fiatAbout(true,
				2_500_000_000_000L, "USD", null));
		assertNull(XmrWalletDetailFragment.fiatAbout(true,
				2_500_000_000_000L, "USD", new XmrPrice.Rates(0, 140.0)));
		assertNull(XmrWalletDetailFragment.fiatAbout(true, -1L, "USD",
				rates));
	}

	@Test
	public void theMoneroReviewShowsTheLineDirectlyUnderTheAmount() {
		View review = LayoutInflater.from(host()).inflate(
				R.layout.dialog_xmr_send_review, null, false);
		directlyUnder(review, R.id.review_amount,
				R.id.xr_review_amount_about);
		TextView line = review.findViewById(R.id.xr_review_amount_about);
		XmrWalletDetailFragment.showAbout(review, null);
		assertEquals(View.GONE, line.getVisibility());
		XmrWalletDetailFragment.showAbout(review, "≈ 375.00 USD");
		assertEquals(View.VISIBLE, line.getVisibility());
		assertEquals("≈ 375.00 USD", line.getText().toString());
	}

	@Test
	public void theBitcoinSendKeepsOneLineFromReviewToSentAndThenForgetsIt()
			throws Exception {
		String screen = read("VaultWalletFragment.java");
		String ask = body(screen, "private void showAuthSendDialog(");
		assertTrue(ask.contains("if (reviewAboutFor != review) {"));
		assertTrue(ask.contains(
				"reviewAbout = fiatAbout(review.amountSat);"));
		assertTrue(ask.contains("reviewAboutFor = review;"));
		assertTrue(ask.contains(
				"formatBtc(review.amountSat), reviewAbout, review.sweep,"));
		String review = body(screen, "private BtcReview btcReview(");
		assertTrue(review.contains("showAbout(v, about);"));
		String sent = body(screen, "private void showSendResult(");
		assertTrue(sent.contains(
				"m.about = reviewAboutFor == r ? reviewAbout : null;"));
		String done = body(screen, "private void finishSend(");
		assertTrue(done.contains("reviewAbout = null;"));
		assertTrue(done.contains("reviewAboutFor = null;"));
	}

	@Test
	public void theMoneroSendForgetsItsLineWithItsReview() throws Exception {
		String screen = read("XmrWalletDetailFragment.java");
		String forget = body(screen, "private void forgetReviewAbout(");
		assertTrue(forget.contains("reviewAbout = null;"));
		assertTrue(forget.contains("reviewAboutFor = null;"));
		int cleared = 0;
		for (int at = screen.indexOf("lastReview = null;"); at >= 0;
				at = screen.indexOf("lastReview = null;", at + 1)) {
			cleared++;
			int next = screen.indexOf(';', at + "lastReview = null;".length());
			assertEquals("forgetReviewAbout()", screen.substring(
					at + "lastReview = null;".length(), next).trim());
		}
		assertEquals(3, cleared);
	}
}
