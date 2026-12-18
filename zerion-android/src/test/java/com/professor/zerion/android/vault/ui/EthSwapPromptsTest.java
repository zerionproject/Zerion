package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.btc.BtcDepositPlans;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapPromptsTest {

	private static final String UI = "src/main/java/com/professor/zerion/"
			+ "android/vault/ui/";

	private static final class Recorder implements EthSwapScreens.ReviewHost {
		final List<String> credentials = new ArrayList<>();
		final List<String> passwords = new ArrayList<>();

		@Override
		public void confirm(char[] credential, char[] walletPassword) {
			credentials.add(new String(credential));
			passwords.add(walletPassword == null ? null
					: new String(walletPassword));
		}

		@Override
		public void cancelled() {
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

	private static String hint(View root, int id) {
		CharSequence h = ((TextInputLayout) root.findViewById(id)).getHint();
		return h == null ? "" : h.toString();
	}

	private static String error(View root, int id) {
		CharSequence e = ((TextInputLayout) root.findViewById(id)).getError();
		return e == null ? null : e.toString();
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static boolean shown(View root, int id) {
		return root.findViewById(id).getVisibility() == View.VISIBLE;
	}

	private static String allText(View v) {
		StringBuilder sb = new StringBuilder();
		collect(v, sb);
		return sb.toString();
	}

	private static void collect(View v, StringBuilder sb) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView) {
			sb.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				collect(g.getChildAt(i), sb);
			}
		}
	}

	private static View root(EthSwapScreens.Review screen) {
		return screen.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
	}

	private static void confirm(View root) {
		root.findViewById(R.id.vt_frame_primary).performClick();
		idle();
	}

	@Test
	public void theEthereumReviewNamesTheWalletsPinAndThePasswordOfTheWallet()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = kit.service.quote(kit.ethToUsdt());
		FragmentActivity a = host();
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r,
				"Holiday", true, true, rec);
		screen.dialog.show();
		idle();
		View root = root(screen);
		assertEquals("Ethereum wallets PIN",
				hint(root, R.id.eth_swap_til_credential));
		assertEquals("This unlocks all your Ethereum wallets. It is not the "
				+ "password of one wallet and not the vault password.",
				text(root, R.id.eth_swap_credential_helper));
		assertTrue(shown(root, R.id.eth_swap_til_wallet_password));
		assertEquals("Password of wallet Holiday",
				hint(root, R.id.eth_swap_til_wallet_password));
		assertTrue(shown(root, R.id.eth_swap_wallet_password_helper));
		assertEquals("The password you set for this wallet. It is not the "
				+ "Ethereum wallets PIN or password and not the vault "
				+ "password.",
				text(root, R.id.eth_swap_wallet_password_helper));
		confirm(root);
		assertEquals("Enter the Ethereum wallets PIN.",
				error(root, R.id.eth_swap_til_credential));
		assertNull(error(root, R.id.eth_swap_til_wallet_password));
		assertTrue(rec.credentials.isEmpty());
		((EditText) root.findViewById(R.id.eth_swap_credential))
				.setText("2468");
		confirm(root);
		assertNull(error(root, R.id.eth_swap_til_credential));
		assertEquals("Enter the password of wallet Holiday.",
				error(root, R.id.eth_swap_til_wallet_password));
		assertTrue(rec.credentials.isEmpty());
		assertTrue(screen.isOpen());
		((EditText) root.findViewById(R.id.eth_swap_wallet_password))
				.setText("wall");
		confirm(root);
		assertEquals(1, rec.credentials.size());
		assertEquals("2468", rec.credentials.get(0));
		assertEquals("wall", rec.passwords.get(0));
	}

	@Test
	public void theEthereumReviewNamesTheWalletsPasswordAndHidesAnAbsentOne()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = kit.service.quote(kit.ethToUsdt());
		FragmentActivity a = host();
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r,
				"Holiday", false, false, rec);
		screen.dialog.show();
		idle();
		View root = root(screen);
		assertEquals("Ethereum wallets password",
				hint(root, R.id.eth_swap_til_credential));
		assertFalse(shown(root, R.id.eth_swap_til_wallet_password));
		assertFalse(shown(root, R.id.eth_swap_wallet_password_helper));
		assertFalse(allText(root).contains("Holiday"));
		confirm(root);
		assertEquals("Enter the Ethereum wallets password.",
				error(root, R.id.eth_swap_til_credential));
		assertTrue(rec.credentials.isEmpty());
		screen.close();
	}

	@Test
	public void theBitcoinReviewNamesTheBitcoinWalletsSecret() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		ThorSwapService.BitcoinReview b = kit.service.quoteBitcoin(
				kit.bitcoinToOutside("DOGE.DOGE",
						SwapAddressKit.sample(SwapChain.DOGE)));
		FragmentActivity a = host();
		for (boolean pin : new boolean[] {true, false}) {
			VaultViewModel.BtcSwapReview r = new VaultViewModel.BtcSwapReview(b,
					BtcDepositPlans.plan(b.swap.vault, 1_000_000L, 2_000L,
							b.memoBytes(), b.swap.fingerprint()));
			Recorder rec = new Recorder();
			EthSwapScreens.Review screen = EthSwapScreens.openBitcoinReview(a,
					r, pin, rec);
			screen.dialog.show();
			idle();
			View root = root(screen);
			assertEquals(pin ? "Bitcoin wallets PIN"
					: "Bitcoin wallets password",
					hint(root, R.id.eth_swap_til_credential));
			assertEquals("This unlocks all your Bitcoin wallets. It is not "
					+ "the password of one wallet and not the vault password.",
					text(root, R.id.eth_swap_credential_helper));
			assertFalse(shown(root, R.id.eth_swap_til_wallet_password));
			assertFalse(shown(root, R.id.eth_swap_wallet_password_helper));
			confirm(root);
			assertEquals(pin ? "Enter the Bitcoin wallets PIN."
					: "Enter the Bitcoin wallets password.",
					error(root, R.id.eth_swap_til_credential));
			assertTrue(rec.credentials.isEmpty());
			screen.close();
		}
	}

	@Test
	public void theBitcoinDestinationPromptNamesTheWalletAndHandsOverItsPassword() {
		FragmentActivity a = host();
		List<String> handed = new ArrayList<>();
		VaultSecureScreen screen = EthSwapScreens.openWalletPassword(a,
				"Coins", R.string.wallet_asset_bitcoin, secret -> handed.add(new String(secret)));
		screen.dialog.show();
		idle();
		View root = screen.root;
		assertTrue(SecureDialogs.isProtected(screen.dialog.getWindow()));
		assertTrue(allText(root).contains(a.getString(
				R.string.eth_swap_bitcoin_password)));
		assertEquals("Password of wallet Coins",
				hint(root, R.id.eth_swap_til_destination_password));
		assertEquals("The password you set for this wallet. It is not the "
				+ "Bitcoin wallets PIN or password and not the vault "
				+ "password.", text(root, R.id.eth_swap_destination_helper));
		EditText field = root.findViewById(R.id.eth_swap_destination_password);
		assertFalse(field.isSaveEnabled());
		confirm(root);
		assertEquals("Enter the password of wallet Coins.",
				error(root, R.id.eth_swap_til_destination_password));
		assertTrue(handed.isEmpty());
		assertTrue(screen.dialog.isShowing());
		field.setText("open sesame");
		confirm(root);
		assertEquals(1, handed.size());
		assertEquals("open sesame", handed.get(0));
		assertEquals(0, field.getText().length());
		assertFalse(screen.dialog.isShowing());

		VaultSecureScreen second = EthSwapScreens.openWalletPassword(a,
				"Coins", R.string.wallet_asset_bitcoin, secret -> handed.add(new String(secret)));
		second.dialog.show();
		idle();
		EditText other = second.root.findViewById(
				R.id.eth_swap_destination_password);
		other.setText("left behind");
		second.root.findViewById(R.id.vt_frame_secondary).performClick();
		idle();
		assertFalse(second.dialog.isShowing());
		assertEquals(0, other.getText().length());
		assertEquals(1, handed.size());
	}

	@Test
	public void refusedSecretsAreNamed() {
		FragmentActivity a = host();
		assertEquals("Wrong Ethereum wallets PIN.", EthSwapScreens.wrongSecret(
				a, R.string.eth_asset_name, true, null));
		assertEquals("Wrong Ethereum wallets password.",
				EthSwapScreens.wrongSecret(a, R.string.eth_asset_name, false,
						null));
		assertEquals("Wrong Ethereum wallets PIN or wrong password of wallet "
				+ "Holiday.", EthSwapScreens.wrongSecret(a,
				R.string.eth_asset_name, true, "Holiday"));
		assertEquals("Wrong Ethereum wallets password or wrong password of "
				+ "wallet Holiday.", EthSwapScreens.wrongSecret(a,
				R.string.eth_asset_name, false, "Holiday"));
		assertEquals("The Bitcoin wallets PIN was not accepted. The payment "
				+ "was not sent.", EthSwapScreens.credentialRefused(a,
				R.string.wallet_asset_bitcoin, true));
		assertEquals("The Bitcoin wallets password was not accepted. The "
				+ "payment was not sent.", EthSwapScreens.credentialRefused(a,
				R.string.wallet_asset_bitcoin, false));
		assertEquals(a.getString(R.string.eth_swap_error_destination),
				EthSwapScreens.destinationError(a, null, "Coins"));
		assertEquals("Wrong password of wallet Coins.",
				EthSwapScreens.destinationError(a, a.getString(
						R.string.wallet_wrong_password), "Coins"));
		assertEquals(a.getString(R.string.wallet_open_failed),
				EthSwapScreens.destinationError(a, a.getString(
						R.string.wallet_open_failed), "Coins"));
		assertEquals(a.getString(R.string.wallet_wrong_password),
				EthSwapScreens.destinationError(a, a.getString(
						R.string.wallet_wrong_password), null));
	}

	@Test
	public void theWalletScreensShowTheNamedRefusals() throws Exception {
		String eth = new String(Files.readAllBytes(Paths.get(UI
				+ "EthWalletDetailFragment.java")), StandardCharsets.UTF_8);
		String btc = new String(Files.readAllBytes(Paths.get(UI
				+ "VaultWalletFragment.java")), StandardCharsets.UTF_8);
		assertTrue(eth.contains("res == R.string.eth_error_wrong_password"));
		assertTrue(eth.contains("EthSwapScreens.wrongSecret(requireContext(),"));
		assertTrue(eth.contains("EthSwapScreens.openWalletPassword("));
		assertTrue(eth.contains("EthSwapScreens.destinationError("));
		assertTrue(eth.contains("walletName, hasPassword, "
				+ "viewModel.credentialIsPin(),"));
		int denied = btc.indexOf("o.kind == VaultViewModel.BtcSendOutcome.DENIED",
				btc.indexOf("private void onSwapOutcome("));
		assertTrue(denied > 0);
		assertTrue(btc.substring(denied, denied + 200).contains(
				"EthSwapScreens.credentialRefused(requireContext(),"));
	}
}
