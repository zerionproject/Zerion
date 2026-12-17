package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.ThorAffiliate;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapScreensTest {

	private static final class Recorder implements EthSwapScreens.ReviewHost {
		final List<String> credentials = new ArrayList<>();
		int cancelled;

		@Override
		public void confirm(char[] credential, char[] walletPassword) {
			credentials.add(new String(credential));
		}

		@Override
		public void cancelled() {
			cancelled++;
		}
	}

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static String allText(View v) {
		StringBuilder sb = new StringBuilder();
		collect(v, sb);
		return sb.toString();
	}

	private static void collect(View v, StringBuilder sb) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView && !(v instanceof EditText)) {
			sb.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), sb);
		}
	}

	private static ThorSwapService.Review review(ThorSwapTestKit kit)
			throws Exception {
		return kit.service.quote(kit.ethToUsdt());
	}

	@Test
	public void reviewShowsAmountsFeesAndTheInboundAddress() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = review(kit);
		FragmentActivity a = host();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		View root = screen.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
		String text = allText(root);
		assertTrue(text.contains("298 USDT"));
		assertTrue(text, text.contains("293.5399 USDT"));
		java.util.Calendar cal = java.util.Calendar.getInstance();
		cal.setTimeInMillis(r.swap.expiry * 1000L);
		assertTrue(text, text.contains(String.valueOf(
				cal.get(java.util.Calendar.YEAR))));
		assertFalse(text.contains(a.getString(R.string.eth_warning_fee_disagree)));
		assertTrue(text.contains("1.5 USDT (0.5%)"));
		assertTrue(text.contains("0.5 USDT"));
		assertTrue(text.contains(r.swap.vault));
		assertTrue(text.contains(r.swap.destination));
		assertTrue(text.contains(a.getString(R.string.eth_swap_review_minimum)));
		assertTrue(text.contains(a.getString(
				R.string.eth_swap_review_fee_outbound)));
		assertTrue(text.contains(a.getString(R.string.eth_swap_review_fee_zerion)));
		assertTrue(text.contains(a.getString(
				R.string.eth_swap_review_network_total)));
		assertTrue(text.contains("0.1 ETH"));
		assertEquals(View.GONE, screen.dialog.findViewById(
				R.id.eth_swap_til_wallet_password).getVisibility());
		assertEquals(ThorAffiliate.BPS, r.swap.affiliate.bps);
		screen.close();
	}

	@Test
	public void confirmHandsOverTheCredentialAndClearsTheField()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = review(kit);
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(host(), r, true,
				true, rec);
		screen.dialog.show();
		idle();
		EditText cred = screen.dialog.findViewById(R.id.eth_swap_credential);
		EditText pw = screen.dialog.findViewById(R.id.eth_swap_wallet_password);
		assertFalse(cred.isSaveEnabled());
		assertFalse(pw.isSaveEnabled());
		cred.setText("2468");
		screen.dialog.findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertTrue(rec.credentials.isEmpty());
		pw.setText("wall");
		screen.dialog.findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertEquals(1, rec.credentials.size());
		assertEquals("2468", rec.credentials.get(0));
		assertEquals(0, cred.getText().length());
		assertFalse(screen.dialog.isShowing());
		assertFalse(screen.isOpen());
		assertEquals(0, rec.cancelled);
	}

	@Test
	public void dismissingTheReviewCancelsIt() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(host(),
				review(kit), false, false, rec);
		screen.dialog.show();
		idle();
		screen.dialog.dismiss();
		idle();
		assertEquals(1, rec.cancelled);
		assertFalse(screen.isOpen());
	}

	@Test
	public void reviewShowsThePlanWarnings() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		kit.rig.feesDisagree();
		ThorSwapService.Review r = review(kit);
		FragmentActivity a = host();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		String text = allText(screen.dialog.findViewById(
				R.id.eth_swap_review_warnings));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_warning_fee_disagree)));
		screen.close();
	}

	@Test
	public void theReceiveButtonsFollowTheReceivingWalletsShownTokens() {
		FragmentActivity a = host();
		com.professor.zerion.android.vault.wallet.WalletBalanceCache.Asset eth =
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.ETH;
		com.professor.zerion.android.vault.wallet.WalletBalanceCache.Asset dai =
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.DAI;
		com.professor.zerion.android.vault.wallet.WalletBalanceCache.Asset usdt =
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.USDT;
		List<EthViewModel.WalletItem> wallets = java.util.Arrays.asList(
				new EthViewModel.WalletItem("w1", "Own", false,
						java.util.Arrays.asList(eth, dai)),
				new EthViewModel.WalletItem("w2", "Other", false,
						java.util.Arrays.asList(eth, usdt)));
		assertEquals(java.util.Arrays.asList(eth, usdt),
				EthSwapScreens.shownIn("w1", java.util.Arrays.asList(eth, dai),
						wallets, "w2"));
		assertEquals(java.util.Arrays.asList(eth, dai),
				EthSwapScreens.shownIn("w1", java.util.Arrays.asList(eth, dai),
						wallets, "w1"));
		assertEquals(java.util.Collections.singletonList(eth),
				EthSwapScreens.shownIn("w1", java.util.Arrays.asList(eth, dai),
						wallets, "gone"));
		VaultSecureScreen screen = EthSwapScreens.openForm(a, "w1",
				() -> wallets, ArrayList::new, () -> {
				}, java.util.Arrays.asList(eth, dai), null, r -> {
				});
		screen.dialog.show();
		idle();
		View root = screen.root;
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_from_dai).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_from_usdt).getVisibility());
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_to_dai).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_to_usdt).getVisibility());
		com.google.android.material.button.MaterialButtonToggleGroup to =
				root.findViewById(R.id.eth_swap_to_group);
		assertEquals(R.id.eth_swap_to_dai, to.getCheckedButtonId());
		EthSwapScreens.showReceivable(root, to, java.util.Arrays.asList(eth,
				usdt));
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_to_dai).getVisibility());
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_to_usdt).getVisibility());
		assertEquals(R.id.eth_swap_to_eth, to.getCheckedButtonId());
		screen.dialog.dismiss();

		VaultSecureScreen fromBitcoin = EthSwapScreens.openBitcoinForm(a,
				java.util.Collections.singletonList(new VaultViewModel.SwapTarget(
						"w2", "Other", false, java.util.Arrays.asList(eth,
						usdt))), 50_000L, (w, asset, sat, tolerance) -> {
				});
		fromBitcoin.dialog.show();
		idle();
		assertEquals(View.GONE, fromBitcoin.root.findViewById(
				R.id.eth_swap_to_dai).getVisibility());
		assertEquals(View.VISIBLE, fromBitcoin.root.findViewById(
				R.id.eth_swap_to_usdt).getVisibility());
		fromBitcoin.dialog.dismiss();
	}
}
