package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;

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
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletPromptWordingTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String SPACED = "My daily wallet";
	private static final String HEBREW =
			"\u05DB\u05E1\u05E3 \u05E9\u05DC\u05D9";
	private static final String[] NAMES = {SPACED, HEBREW};
	private static final boolean[] KINDS = {true, false};
	private static final String DIR = "src/main/java/com/professor/zerion/"
			+ "android/vault/ui/";

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static String plain(CharSequence text) {
		return WalletSecretTextTest.plain(text);
	}

	private static String text(View root, int id) {
		return plain(((TextView) root.findViewById(id)).getText());
	}

	private static String text(Dialog d, int id) {
		return plain(((TextView) d.findViewById(id)).getText());
	}

	private static String hint(View root, int id) {
		return plain(((TextInputLayout) root.findViewById(id)).getHint());
	}

	private static String hint(Dialog d, int id) {
		return plain(((TextInputLayout) d.findViewById(id)).getHint());
	}

	private static String error(Dialog d, int id) {
		return plain(((TextInputLayout) d.findViewById(id)).getError());
	}

	private static View inflate(FragmentActivity a, int layout) {
		return LayoutInflater.from(a).inflate(layout, new FrameLayout(a),
				false);
	}

	private static String kind(boolean pin) {
		return pin ? "PIN" : "password";
	}

	private static String sectionHelper(String coin) {
		return "This unlocks all your " + coin + " wallets. It is not the "
				+ "password of one wallet and not the vault password.";
	}

	private static String walletHelper(String coin) {
		return "The password you set for this wallet. It is not the " + coin
				+ " wallets PIN or password and not the vault password.";
	}

	private static String source(String name) throws Exception {
		return new String(Files.readAllBytes(Paths.get(DIR + name)),
				StandardCharsets.UTF_8);
	}

	private static String body(String s, String signature) {
		int i = s.indexOf(signature);
		assertTrue(signature, i >= 0);
		int open = s.indexOf('{', s.indexOf(')', i));
		int depth = 0;
		for (int k = open; k < s.length(); k++) {
			char c = s.charAt(k);
			if (c == '{') depth++;
			if (c == '}' && --depth == 0) return s.substring(open, k + 1);
		}
		throw new AssertionError("unbalanced");
	}

	@Test
	public void theBitcoinSendReviewAsksForTheBitcoinWalletsSecret() {
		for (boolean pin : KINDS) {
			FragmentActivity a = host();
			View v = inflate(a, R.layout.uw_btc_send_review);
			String empty = VaultWalletFragment.nameReviewCredential(v, pin);
			assertEquals("Bitcoin wallets " + kind(pin),
					text(v, R.id.uw_btc_review_cred_title));
			assertEquals("Bitcoin wallets " + kind(pin),
					hint(v, R.id.uw_btc_review_til_pin));
			assertEquals(sectionHelper("Bitcoin") + "\n"
							+ a.getString(R.string.uw_btc_review_cred_hint),
					text(v, R.id.uw_btc_review_cred_hint));
			assertEquals("Enter the Bitcoin wallets " + kind(pin) + ".",
					empty);
		}
	}

	@Test
	public void everyBitcoinReviewUsesTheNamedEmptyError() throws Exception {
		String s = source("VaultWalletFragment.java");
		for (String dialog : new String[] {"private void showPayjoinReview(",
				"private void showAuthSendDialog(",
				"private void showSpSweepReviewDialog("}) {
			String body = body(s, dialog);
			assertTrue(dialog, body.contains("r.til.setError(r.empty);"));
			assertFalse(dialog, body.contains("R.string.uw_section_empty"));
		}
		String review = body(s, "private BtcReview btcReview(");
		assertTrue(review.contains("nameReviewCredential(v, usePin)"));
	}

	@Test
	public void theBitcoinWalletsSecretPromptsGoThroughTheNamedScreen()
			throws Exception {
		String s = source("VaultWalletFragment.java");
		for (String prompt : new String[] {
				"private void promptStopWaitingAuth(String txid)",
				"private void promptDeleteAuth(String id)"}) {
			assertTrue(prompt, body(s, prompt)
					.replaceAll("\\s+", "").contains(
							"WalletPasswordScreen.forSection(requireContext(),"
									+ "WalletCoin.BTC,"));
		}
		for (String prompt : new String[] {
				"private void promptWalletPassword(WalletRecord w)",
				"private void showBackup()",
				"private void showRenameDialog()",
				"private void showChangePasswordDialog()"}) {
			assertTrue(prompt, body(s, prompt).contains(
					"WalletPasswordScreen.forWallet(requireContext(),"));
		}
		String change = body(s, "private void showChangePasswordDialog()");
		assertTrue(change.contains("WalletSecretText.walletCurrent("));
		assertTrue(change.contains("WalletSecretText.walletEmpty("));
	}

	@Test
	public void theChangeOfAWalletPasswordNamesTheCurrentOne() {
		for (String name : NAMES) {
			FragmentActivity a = host();
			List<WalletPasswordScreen.Entry> got = new ArrayList<>();
			WalletPasswordScreen s = WalletPasswordScreen.forWallet(a,
					WalletCoin.BTC, name, "Change password", name,
					R.string.wallet_settings_change_pw)
					.emptyError(R.string.uw_password_empty)
					.askCurrent(WalletSecretText.walletCurrent(a, name),
							WalletSecretText.walletEmpty(a, name), false)
					.newPassword().onSubmit(got::add).show();
			assertEquals("Current password of wallet " + name,
					hint(s.dialog, R.id.uw_pw_current_layout));
			assertEquals(walletHelper("Bitcoin"),
					text(s.dialog, R.id.uw_pw_note));
			s.dialog.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertTrue(got.isEmpty());
			assertEquals("Enter the password of wallet " + name + ".",
					error(s.dialog, R.id.uw_pw_current_layout));
			s.dismiss();
		}
	}

	@Test
	public void unlockingACoinsWalletsNamesTheSecretOnAllThreeCoins() {
		for (WalletCoin coin : WalletCoin.values()) {
			for (boolean pin : KINDS) {
				FragmentActivity a = host();
				String coinName = WalletSecretText.coin(a, coin);
				WalletPasswordScreen s = WalletSectionGate.verifyScreen(a,
						coin, pin).show();
				assertEquals("Locked", text(s.dialog, R.id.uw_pw_pill));
				assertEquals(coinName + " wallets",
						text(s.dialog, R.id.uw_pw_title));
				assertEquals("Enter the wallets " + kind(pin)
								+ " to see balances and open these wallets.",
						text(s.dialog, R.id.uw_pw_subtitle));
				assertEquals(coinName + " wallets " + kind(pin),
						text(s.dialog, R.id.uw_pw_label));
				assertEquals(coinName + " wallets " + kind(pin),
						hint(s.dialog, R.id.uw_pw_field_layout));
				assertEquals(sectionHelper(coinName),
						text(s.dialog, R.id.uw_pw_note));
				assertEquals("Unlock", text(s.dialog, R.id.uw_pw_primary));
				assertEquals(pin, s.usesPin());
				s.dialog.findViewById(R.id.uw_pw_primary).performClick();
				idle();
				assertEquals("Enter the " + coinName + " wallets " + kind(pin)
						+ ".", error(s.dialog, R.id.uw_pw_field_layout));
				s.dismiss();
			}
		}
	}

	@Test
	public void takingOverTheOtherCoinsSecretNamesThatOtherCoin() {
		for (boolean pin : KINDS) {
			FragmentActivity a = host();
			WalletPasswordScreen xmr = WalletSectionGate.adoptScreen(a,
					WalletCoin.XMR, pin).show();
			assertEquals("Monero wallets", text(xmr.dialog, R.id.uw_pw_title));
			assertEquals("Bitcoin wallets " + kind(pin),
					text(xmr.dialog, R.id.uw_pw_label));
			assertEquals(sectionHelper("Bitcoin"),
					text(xmr.dialog, R.id.uw_pw_note));
			xmr.dialog.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertEquals("Enter the Bitcoin wallets " + kind(pin) + ".",
					error(xmr.dialog, R.id.uw_pw_field_layout));
			xmr.dismiss();
			WalletPasswordScreen btc = WalletSectionGate.adoptScreen(a,
					WalletCoin.BTC, pin).show();
			assertEquals("Bitcoin wallets", text(btc.dialog, R.id.uw_pw_title));
			assertEquals("Monero wallets " + kind(pin),
					text(btc.dialog, R.id.uw_pw_label));
			assertEquals(sectionHelper("Monero"),
					text(btc.dialog, R.id.uw_pw_note));
			btc.dismiss();
		}
	}

	@Test
	public void theEthereumUnlockReadsLikeTheOtherTwoAndHandsOverOnce() {
		for (boolean pin : KINDS) {
			FragmentActivity a = host();
			List<String> got = new ArrayList<>();
			Dialog d = EthPasswordPrompt.unlock(a, pin,
					s -> got.add(new String(s)));
			d.show();
			idle();
			assertTrue(SecureDialogs.isProtected(d.getWindow()));
			assertEquals("Locked", text(d, R.id.uw_pw_pill));
			assertEquals("Ethereum wallets", text(d, R.id.uw_pw_title));
			assertEquals("Ethereum wallets " + kind(pin),
					text(d, R.id.uw_pw_label));
			assertEquals(sectionHelper("Ethereum"), text(d, R.id.uw_pw_note));
			assertEquals("Unlock", text(d, R.id.uw_pw_primary));
			d.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertTrue(got.isEmpty());
			assertEquals("Enter the Ethereum wallets " + kind(pin) + ".",
					error(d, R.id.uw_pw_field_layout));
			((TextView) d.findViewById(R.id.uw_pw_field)).setText("246810");
			d.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertEquals(java.util.Collections.singletonList("246810"), got);
			assertFalse(d.isShowing());
		}
	}

	@Test
	public void anEthereumPromptForOneWalletNamesThatWallet() {
		for (String name : NAMES) {
			FragmentActivity a = host();
			List<String> got = new ArrayList<>();
			Dialog d = EthPasswordPrompt.forWallet(a, name,
					R.string.eth_show_phrase, R.string.eth_show_phrase_body,
					android.R.string.ok, s -> got.add(new String(s)));
			d.show();
			idle();
			assertTrue(SecureDialogs.isProtected(d.getWindow()));
			assertEquals("Ethereum", text(d, R.id.uw_pw_pill));
			assertEquals(a.getString(R.string.eth_show_phrase),
					text(d, R.id.uw_pw_title));
			assertEquals("Password of wallet " + name,
					text(d, R.id.uw_pw_label));
			assertEquals("Password of wallet " + name,
					hint(d, R.id.uw_pw_field_layout));
			assertEquals(walletHelper("Ethereum"), text(d, R.id.uw_pw_note));
			d.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertTrue(got.isEmpty());
			assertEquals("Enter the password of wallet " + name + ".",
					error(d, R.id.uw_pw_field_layout));
			((TextView) d.findViewById(R.id.uw_pw_field)).setText("wallet pw");
			d.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertEquals(java.util.Collections.singletonList("wallet pw"),
					got);
			assertFalse(d.isShowing());
		}
	}

	@Test
	public void anEthereumPromptForTheWalletsSecretNamesItsKind() {
		for (boolean pin : KINDS) {
			FragmentActivity a = host();
			Dialog d = EthPasswordPrompt.forSection(a, pin,
					R.string.eth_show_phrase, R.string.eth_show_phrase_body,
					android.R.string.ok, s -> {
					});
			d.show();
			idle();
			assertEquals("Ethereum", text(d, R.id.uw_pw_pill));
			assertEquals("Ethereum wallets " + kind(pin),
					text(d, R.id.uw_pw_label));
			assertEquals(sectionHelper("Ethereum"), text(d, R.id.uw_pw_note));
			d.findViewById(R.id.uw_pw_primary).performClick();
			idle();
			assertEquals("Enter the Ethereum wallets " + kind(pin) + ".",
					error(d, R.id.uw_pw_field_layout));
			d.dismiss();
		}
	}

	@Test
	public void theOtherEthereumPromptsUseTheNamedTexts() throws Exception {
		String detail = source("EthWalletDetailFragment.java");
		String phrase = body(detail, "private void askPhrase()");
		assertTrue(phrase.contains("EthPasswordPrompt.forWallet("
				+ "requireContext(), walletName,"));
		assertTrue(phrase.contains("EthPasswordPrompt.forSection("));
		String change = body(detail, "private void askChangePassword()");
		assertTrue(change.contains(
				"WalletSecretText.walletCurrent(ctx, walletName)"));
		String delete = body(detail,
				"AlertDialog askDelete(EthViewModel.DeleteCheck check)");
		assertTrue(delete.contains(
				"WalletSecretText.section(ctx, WalletCoin.ETH, kind)"));
		assertTrue(delete.contains(
				"WalletSecretText.wallet(ctx, walletName)"));
		assertTrue(delete.contains("credLayout.setError("
				+ "WalletSecretText.sectionEmpty("));
		assertTrue(delete.contains("pwLayout.setError("
				+ "WalletSecretText.walletEmpty("));
		assertFalse(delete.contains("R.string.vault_password_required"));
		String list = source("EthWalletFragment.java");
		String backup = body(list,
				"private void askBackupPassword(EthViewModel.Backup b)");
		assertTrue(backup.contains(
				"EthPasswordPrompt.forWallet(requireContext(), b.name,"));
		String unlock = body(list, "private void showUnlockDialog()");
		assertTrue(unlock.contains("EthPasswordPrompt.unlock("));
		String reuse = body(list,
				"private void showReuseDialog(WalletRecord btc)");
		assertTrue(reuse.contains("R.string.eth_reuse_btc_credential"));
		assertTrue(reuse.contains(
				"WalletSecretText.walletOf(ctx, WalletCoin.BTC, btc.name)"));
		String shown = body(list, "void showChangeScreen()");
		assertTrue(shown.contains("WalletSectionGate.changeScreen("));
		assertTrue(shown.contains("WalletCoin.ETH"));
		assertEquals("Bitcoin wallets PIN or password", host().getString(
				R.string.eth_reuse_btc_credential));
	}

	@Test
	public void theMoneroSendAsksForThePasswordOfThisWalletBeforeBuilding() {
		for (String name : NAMES) {
			FragmentActivity a = host();
			View v = inflate(a, R.layout.dialog_xmr_send_review);
			XmrWalletDetailFragment.nameSendPassword(v, name,
					WalletSecretText.moneroSendBefore(a));
			assertEquals("Password of wallet " + name,
					text(v, R.id.xr_review_password_title));
			assertEquals("Password of wallet " + name,
					hint(v, R.id.review_til_password));
			assertEquals(walletHelper("Monero") + "\n"
							+ "The wallet opens the spend key, builds this "
							+ "transaction and shows its network fee before "
							+ "anything is sent. The spend key closes when "
							+ "the send ends, or after 3 minutes on the "
							+ "review.",
					text(v, R.id.review_authorize_hint));
		}
	}

	@Test
	public void theMoneroSendConfirmSaysWhichPasswordWasTypedOrIsNeeded() {
		for (String name : NAMES) {
			FragmentActivity a = host();
			View typed = inflate(a, R.layout.dialog_xmr_send_review);
			XmrWalletDetailFragment.nameSendPassword(typed, name,
					WalletSecretText.moneroSendTyped(a, name));
			assertEquals("You typed the password of wallet " + name
							+ " for this send. Confirm sends this exact "
							+ "transaction.",
					text(typed, R.id.review_authorize_hint));
			View asked = inflate(a, R.layout.dialog_xmr_send_review);
			XmrWalletDetailFragment.nameSendPassword(asked, name,
					WalletSecretText.moneroSendAsk(a, name));
			assertEquals("Password of wallet " + name,
					hint(asked, R.id.review_til_password));
			assertEquals("Enter the password of wallet " + name
							+ " to authorize this exact transaction.\n"
							+ walletHelper("Monero"),
					text(asked, R.id.review_authorize_hint));
		}
	}

	@Test
	public void theMoneroPromptsOfOneWalletUseTheNamedTexts()
			throws Exception {
		String detail = source("XmrWalletDetailFragment.java");
		String before = body(detail,
				"private void showAuthorize(PendingSend p, boolean "
						+ "wrongPassword)");
		assertTrue(before.contains("nameSendPassword(v, walletName,"));
		assertTrue(before.contains("WalletSecretText.moneroSendBefore("));
		assertTrue(before.contains("til.setError(WalletSecretText"
				+ ".walletEmpty(requireContext(),"));
		String confirm = body(detail,
				"private void showReviewDialog(XmrSendUiState.Review r)");
		assertTrue(confirm.contains("WalletSecretText.moneroSendTyped("));
		assertTrue(confirm.contains("WalletSecretText.moneroSendAsk("));
		assertTrue(confirm.contains("reviewTil.setError(WalletSecretText"
				+ ".walletEmpty("));
		String dropped = body(detail, "private void dropSendPassword()");
		assertTrue(dropped.contains("WalletSecretText.moneroSendAsk("));
		String rescan = body(detail, "private void showRescan()");
		assertTrue(rescan.contains("pw.setHint(WalletSecretText.wallet("
				+ "requireContext(), walletName));"));
		assertTrue(rescan.contains("WalletSecretText.walletEmpty("));
		for (String prompt : new String[] {"private void showRename()",
				"private void promptPassword(int titleRes, PwSink sink)"}) {
			assertTrue(prompt, body(detail, prompt)
					.replaceAll("\\s+", "").contains(
							"WalletPasswordScreen.forWallet(requireContext(),"
									+ "WalletCoin.XMR,walletName,"));
		}
		String list = source("XmrWalletFragment.java");
		for (String prompt : new String[] {
				"private void showUnlockDialog(WalletRecord w)",
				"private void promptDeleteAuth(WalletRecord w)"}) {
			String body = body(list, prompt);
			assertTrue(prompt, body.contains(
					"WalletPasswordScreen.forWallet(requireContext(),"));
			assertTrue(prompt, body.contains("w.name,"));
		}
	}

	@Test
	public void aMoneroSendTextWithoutAWalletNameFallsBackToThePlainOne() {
		FragmentActivity a = host();
		assertEquals(a.getString(R.string.wallet_xmr_send_confirm_hint),
				WalletSecretText.moneroSendTyped(a, ""));
		assertEquals(a.getString(R.string.wallet_xmr_send_authorize_hint)
						+ "\n" + walletHelper("Monero"),
				WalletSecretText.moneroSendAsk(a, null));
	}

	private static String flat(String s) {
		return s.replaceAll("\\s+", "");
	}

	private static void comesBefore(String where, String src, String first,
			String then) {
		String f = flat(src);
		int at = f.indexOf(flat(then));
		assertTrue(where + ": " + then, at > 0);
		int from = Math.max(0, at - 160);
		assertTrue(where + ": " + first,
				f.substring(from, at).contains(flat(first)));
	}

	@Test
	public void theBitcoinScreensNameAWrongEntry() throws Exception {
		String fragment = source("VaultWalletFragment.java");
		assertFalse(fragment.contains("R.string.uw_section_wrong"));
		String review = flat(fragment);
		assertTrue(review.contains(flat("r.til.setError(viewModel"
				+ ".sectionThrottled(WalletCoin.BTC) ? getString("
				+ "R.string.wallet_auth_too_many) : WalletSecretText"
				+ ".sectionWrong(requireContext(), WalletCoin.BTC,")));
		assertTrue(review.contains(flat("screen.error(err.equals(getString("
				+ "R.string.wallet_wrong_password)) ? WalletSecretText"
				+ ".walletWrong(requireContext(), asked.name) : err);")));
		String gate = source("WalletSectionGate.java");
		assertFalse(gate.contains("R.string.uw_section_wrong"));
		assertEquals(2, gate.split("WalletSecretText\\.sectionWrong\\(",
				-1).length - 1);
		assertEquals(2, gate.split("R\\.string\\.wallet_auth_too_many",
				-1).length - 1);
		String model = source("VaultViewModel.java");
		assertFalse(model.contains("R.string.uw_section_wrong"));
		assertEquals(5, model.split("new Event<>\\(bitcoinSecretRefused\\("
				+ "\\)\\)", -1).length - 1);
	}

	@Test
	public void theMoneroWalletScreenNamesAWrongWalletPassword()
			throws Exception {
		String detail = source("XmrWalletDetailFragment.java");
		assertFalse(detail.contains("R.string.wallet_wrong_password"));
		assertTrue(flat(body(detail, "private void showAuthorize(PendingSend "
				+ "p, boolean wrongPassword)")).contains(flat(
				"til.setError(WalletSecretText.walletWrong(requireContext(),"
						+ " walletName, viewModel.walletPasswordThrottled("
						+ "walletId)));")));
		assertTrue(flat(body(detail, "private String messageFor("))
				.contains(flat("case WRONG_PASSWORD: return WalletSecretText"
						+ ".walletWrong(requireContext(), named ? walletName "
						+ ": null, viewModel.walletPasswordThrottled("
						+ "walletId));")));
		assertTrue(flat(body(detail,
				"private String sendMessageFor(XmrError e)")).contains(flat(
				"case WRONG_PASSWORD: return WalletSecretText"
						+ ".walletWrong(requireContext(), walletName, "
						+ "viewModel.walletPasswordThrottled(walletId));")));
		String list = source("XmrWalletFragment.java");
		assertFalse(list.contains("R.string.wallet_wrong_password"));
		for (String prompt : new String[] {
				"private void showUnlockDialog(WalletRecord w)",
				"private void promptDeleteAuth(WalletRecord w)"}) {
			assertTrue(prompt, body(list, prompt)
					.contains("askedWallet = w.name;"));
		}
	}

	@Test
	public void everyEthereumPromptOfTheWalletScreenRecordsWhatItAsked()
			throws Exception {
		String detail = source("EthWalletDetailFragment.java");
		comesBefore("send review", detail,
				"secretAsk.both(walletPassword == null ? null : walletName);",
				"viewModel.authorizeAndSend(plan, credential,");
		comesBefore("delete", detail,
				"secretAsk.both(p == null ? null : walletName);",
				"viewModel.delete(walletId, c, p,");
		comesBefore("phrase with the wallet password", detail,
				"secretAsk.wallet(walletName);",
				"viewModel.revealPhrase(walletId, true, pw);");
		comesBefore("phrase without a wallet password", detail,
				"secretAsk.section();",
				"viewModel.revealPhrase(walletId, false, c);");
		comesBefore("password change", detail,
				"secretAsk.wallet(walletName);",
				"viewModel.changePassword(walletId, o, n1);");
		for (String call : new String[] {"viewModel.authorizeAndSend(",
				"viewModel.delete(", "viewModel.revealPhrase(",
				"viewModel.changePassword("}) {
			int calls = detail.split(java.util.regex.Pattern.quote(call), -1)
					.length - 1;
			assertEquals(call, call.contains("revealPhrase") ? 2 : 1, calls);
		}
		String list = source("EthWalletFragment.java");
		comesBefore("unlock", list, "secretAsk.section();",
				"viewModel.unlockSection(value);");
		comesBefore("backup", list, "secretAsk.wallet(b.name);",
				"viewModel.revealPhrase(b.walletId, true, pw);");
		comesBefore("open", list, "secretAsk.wallet(w.name);",
				"viewModel.open(w.id, entry.password));");
		comesBefore("reuse", list, "secretAsk.forget();",
				"viewModel.reuseBitcoin(btc.id, cred, bp, nm, p1, from);");
	}
}
