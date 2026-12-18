package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.ui.WalletSecretText.Kind;
import com.professor.zerion.android.vault.wallet.WalletCoin;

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
public class WalletSecretTextTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String SPACED = "My daily wallet";
	private static final String HEBREW =
			"\u05DB\u05E1\u05E3 \u05E9\u05DC\u05D9";

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	static String plain(CharSequence text) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (Character.getType(c) != Character.FORMAT) out.append(c);
		}
		return out.toString();
	}

	private static String text(WalletPasswordScreen s, int id) {
		return plain(((TextView) s.dialog.findViewById(id)).getText());
	}

	private static String hint(WalletPasswordScreen s, int id) {
		return plain(((TextInputLayout) s.dialog.findViewById(id)).getHint());
	}

	private static String error(WalletPasswordScreen s, int id) {
		return plain(((TextInputLayout) s.dialog.findViewById(id)).getError());
	}

	private static void tap(WalletPasswordScreen s) {
		s.dialog.findViewById(R.id.uw_pw_primary).performClick();
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void theWalletsSecretOfACoinIsNamedByCoinAndKind() {
		Context c = host();
		assertEquals("Bitcoin wallets PIN",
				WalletSecretText.section(c, WalletCoin.BTC, Kind.PIN));
		assertEquals("Bitcoin wallets password",
				WalletSecretText.section(c, WalletCoin.BTC, Kind.PASSWORD));
		assertEquals("Monero wallets PIN",
				WalletSecretText.section(c, WalletCoin.XMR, Kind.PIN));
		assertEquals("Monero wallets password",
				WalletSecretText.section(c, WalletCoin.XMR, Kind.PASSWORD));
		assertEquals("Ethereum wallets PIN",
				WalletSecretText.section(c, WalletCoin.ETH, Kind.PIN));
		assertEquals("Ethereum wallets password",
				WalletSecretText.section(c, WalletCoin.ETH, Kind.PASSWORD));
		assertEquals("Ethereum wallets PIN or password",
				WalletSecretText.section(c, WalletCoin.ETH, Kind.EITHER));
		assertEquals("Bitcoin wallets PIN or password",
				WalletSecretText.section(c, WalletCoin.BTC, Kind.EITHER));
		assertEquals(Kind.PIN, WalletSecretText.kind(true));
		assertEquals(Kind.PASSWORD, WalletSecretText.kind(false));
	}

	@Test
	public void theHelperUnderAWalletsSecretSaysWhatItIsNot() {
		Context c = host();
		assertEquals("This unlocks all your Bitcoin wallets. It is not the "
						+ "password of one wallet and not the vault password.",
				WalletSecretText.sectionHelper(c, WalletCoin.BTC));
		assertEquals("This unlocks all your Monero wallets. It is not the "
						+ "password of one wallet and not the vault password.",
				WalletSecretText.sectionHelper(c, WalletCoin.XMR));
		assertEquals("This unlocks all your Ethereum wallets. It is not the "
						+ "password of one wallet and not the vault password.",
				WalletSecretText.sectionHelper(c, WalletCoin.ETH));
	}

	@Test
	public void anEmptyWalletsSecretIsAskedForByName() {
		Context c = host();
		assertEquals("Enter the Bitcoin wallets PIN.",
				WalletSecretText.sectionEmpty(c, WalletCoin.BTC, Kind.PIN));
		assertEquals("Enter the Bitcoin wallets password.",
				WalletSecretText.sectionEmpty(c, WalletCoin.BTC,
						Kind.PASSWORD));
		assertEquals("Enter the Monero wallets PIN.",
				WalletSecretText.sectionEmpty(c, WalletCoin.XMR, Kind.PIN));
		assertEquals("Enter the Monero wallets password.",
				WalletSecretText.sectionEmpty(c, WalletCoin.XMR,
						Kind.PASSWORD));
		assertEquals("Enter the Ethereum wallets PIN.",
				WalletSecretText.sectionEmpty(c, WalletCoin.ETH, Kind.PIN));
		assertEquals("Enter the Ethereum wallets password.",
				WalletSecretText.sectionEmpty(c, WalletCoin.ETH,
						Kind.PASSWORD));
		assertEquals("Enter the Ethereum wallets PIN or password.",
				WalletSecretText.sectionEmpty(c, WalletCoin.ETH, Kind.EITHER));
	}

	@Test
	public void theCurrentWalletsSecretIsNamedWhenItIsChanged() {
		Context c = host();
		assertEquals("Current Bitcoin wallets PIN",
				WalletSecretText.sectionCurrent(c, WalletCoin.BTC, Kind.PIN));
		assertEquals("Current Monero wallets password",
				WalletSecretText.sectionCurrent(c, WalletCoin.XMR,
						Kind.PASSWORD));
		assertEquals("Current Ethereum wallets PIN or password",
				WalletSecretText.sectionCurrent(c, WalletCoin.ETH,
						Kind.EITHER));
	}

	@Test
	public void thePasswordOfOneWalletCarriesTheWalletName() {
		Context c = host();
		assertEquals("Password of wallet Savings",
				WalletSecretText.wallet(c, "Savings"));
		assertEquals("Password of wallet " + SPACED,
				WalletSecretText.wallet(c, SPACED));
		assertEquals("Enter the password of wallet " + SPACED + ".",
				WalletSecretText.walletEmpty(c, SPACED));
		assertEquals("Current password of wallet " + SPACED,
				WalletSecretText.walletCurrent(c, SPACED));
		assertEquals("The password you set for this wallet. It is not the "
						+ "Bitcoin wallets PIN or password and not the vault "
						+ "password.",
				WalletSecretText.walletHelper(c, WalletCoin.BTC));
		assertEquals("The password you set for this wallet. It is not the "
						+ "Monero wallets PIN or password and not the vault "
						+ "password.",
				WalletSecretText.walletHelper(c, WalletCoin.XMR));
		assertEquals("The password you set for this wallet. It is not the "
						+ "Ethereum wallets PIN or password and not the vault "
						+ "password.",
				WalletSecretText.walletHelper(c, WalletCoin.ETH));
	}

	@Test
	public void aRightToLeftWalletNameIsKeptWholeAndSetApart() {
		Context c = host();
		String label = WalletSecretText.wallet(c, HEBREW);
		assertEquals("Password of wallet " + HEBREW, plain(label));
		assertTrue(label.startsWith("Password of wallet "));
		assertTrue(label.contains(HEBREW));
		assertFalse("the name is wrapped in direction marks",
				label.equals("Password of wallet " + HEBREW));
		String empty = WalletSecretText.walletEmpty(c, HEBREW);
		assertEquals("Enter the password of wallet " + HEBREW + ".",
				plain(empty));
		assertEquals("Current password of wallet " + HEBREW,
				plain(WalletSecretText.walletCurrent(c, HEBREW)));
	}

	@Test
	public void hiddenCharactersInAWalletNameAreNotShown() {
		Context c = host();
		assertEquals("Password of wallet Savings",
				WalletSecretText.wallet(c, "Sav\u202Eings\u0000"));
	}

	@Test
	public void aWalletWithoutANameFallsBackToThePlainLabel() {
		Context c = host();
		assertEquals(c.getString(R.string.uw_wallet_password_label),
				WalletSecretText.wallet(c, ""));
		assertEquals(c.getString(R.string.uw_wallet_password_label),
				WalletSecretText.wallet(c, null));
		assertEquals(c.getString(R.string.uw_password_empty),
				WalletSecretText.walletEmpty(c, "  "));
		assertEquals(c.getString(R.string.uw_current_hint),
				WalletSecretText.walletCurrent(c, null));
	}

	@Test
	public void theOpenPromptOfAWalletNamesThatWallet() {
		for (WalletCoin coin : WalletCoin.values()) {
			for (String name : new String[] {SPACED, HEBREW}) {
				FragmentActivity a = host();
				List<char[]> got = new ArrayList<>();
				WalletPasswordScreen s = WalletPasswordScreen.forWallet(a,
						coin, name, name,
						a.getString(R.string.uw_wallet_open_subtitle),
						R.string.uw_wallet_open)
						.onSubmit(e -> got.add(e.password)).show();
				assertEquals(WalletSecretText.coin(a, coin),
						text(s, R.id.uw_pw_pill));
				assertEquals(name, text(s, R.id.uw_pw_title));
				assertEquals("Password of wallet " + name,
						text(s, R.id.uw_pw_label));
				assertEquals("Password of wallet " + name,
						hint(s, R.id.uw_pw_field_layout));
				assertEquals(View.VISIBLE,
						s.dialog.findViewById(R.id.uw_pw_note).getVisibility());
				assertEquals("The password you set for this wallet. It is "
								+ "not the " + WalletSecretText.coin(a, coin)
								+ " wallets PIN or password and not the vault "
								+ "password.",
						text(s, R.id.uw_pw_note));
				assertEquals("Open wallet", text(s, R.id.uw_pw_primary));
				tap(s);
				assertTrue(got.isEmpty());
				assertEquals("Enter the password of wallet " + name + ".",
						error(s, R.id.uw_pw_field_layout));
				s.dismiss();
			}
		}
	}

	@Test
	public void aPromptForTheWalletsSecretNamesCoinAndKind() {
		for (WalletCoin coin : WalletCoin.values()) {
			for (boolean pin : new boolean[] {true, false}) {
				FragmentActivity a = host();
				List<char[]> got = new ArrayList<>();
				String coinName = WalletSecretText.coin(a, coin);
				String kind = pin ? "PIN" : "password";
				WalletPasswordScreen s = WalletPasswordScreen.forSection(a,
						coin, pin, "Title", "", R.string.uw_unlock)
						.onSubmit(e -> got.add(e.password)).show();
				assertEquals(coinName + " wallets " + kind,
						text(s, R.id.uw_pw_label));
				assertEquals(coinName + " wallets " + kind,
						hint(s, R.id.uw_pw_field_layout));
				assertEquals("This unlocks all your " + coinName
								+ " wallets. It is not the password of one "
								+ "wallet and not the vault password.",
						text(s, R.id.uw_pw_note));
				assertEquals(pin, s.usesPin());
				tap(s);
				assertTrue(got.isEmpty());
				assertEquals("Enter the " + coinName + " wallets " + kind
						+ ".", error(s, R.id.uw_pw_field_layout));
				s.dismiss();
			}
		}
	}

	@Test
	public void theChangeScreenNamesTheCurrentWalletsSecret() {
		for (WalletCoin coin : WalletCoin.values()) {
			for (boolean pin : new boolean[] {true, false}) {
				FragmentActivity a = host();
				List<WalletPasswordScreen.Entry> got = new ArrayList<>();
				String coinName = WalletSecretText.coin(a, coin);
				String kind = pin ? "PIN" : "password";
				WalletPasswordScreen s = WalletSectionGate.changeScreen(a,
						coin, "", pin).onSubmit(got::add).show();
				assertEquals(coinName, text(s, R.id.uw_pw_pill));
				assertEquals("Current " + coinName + " wallets " + kind,
						hint(s, R.id.uw_pw_current_layout));
				assertEquals("This unlocks all your " + coinName
								+ " wallets. It is not the password of one "
								+ "wallet and not the vault password.",
						text(s, R.id.uw_pw_note));
				tap(s);
				assertTrue(got.isEmpty());
				assertEquals("Enter the " + coinName + " wallets " + kind
						+ ".", error(s, R.id.uw_pw_current_layout));
				s.dismiss();
			}
		}
	}

	@Test
	public void aWrongWalletsSecretIsNamedByCoinAndKind() {
		FragmentActivity a = host();
		for (WalletCoin coin : WalletCoin.values()) {
			String coinName = WalletSecretText.coin(a, coin);
			assertEquals("Wrong " + coinName + " wallets PIN.",
					WalletSecretText.sectionWrong(a, coin, true));
			assertEquals("Wrong " + coinName + " wallets password.",
					WalletSecretText.sectionWrong(a, coin, false));
		}
	}

	@Test
	public void aWrongWalletPasswordCarriesTheWalletName() {
		FragmentActivity a = host();
		assertEquals("Wrong password of wallet " + SPACED + ".",
				plain(WalletSecretText.walletWrong(a, SPACED)));
		String hebrew = WalletSecretText.walletWrong(a, HEBREW);
		assertEquals("Wrong password of wallet " + HEBREW + ".",
				plain(hebrew));
		assertFalse("a right-to-left name is set apart",
				hebrew.equals(plain(hebrew)));
		assertEquals(a.getString(R.string.wallet_wrong_password),
				WalletSecretText.walletWrong(a, ""));
		assertEquals(a.getString(R.string.wallet_wrong_password),
				WalletSecretText.walletWrong(a, null));
	}

	@Test
	public void aWrongEntryOnTwoFieldsNamesBothSecrets() {
		FragmentActivity a = host();
		assertEquals("Wrong Ethereum wallets PIN or wrong password of wallet "
						+ SPACED + ".",
				plain(WalletSecretText.bothWrong(a, WalletCoin.ETH, true,
						SPACED)));
		assertEquals("Wrong Ethereum wallets password or wrong password of "
						+ "wallet " + SPACED + ".",
				plain(WalletSecretText.bothWrong(a, WalletCoin.ETH, false,
						SPACED)));
		assertEquals("without a wallet name nothing is claimed about a wallet",
				a.getString(R.string.uw_section_wrong),
				WalletSecretText.bothWrong(a, WalletCoin.ETH, true, ""));
	}

	@Test
	public void thePasswordOfAWalletOfAnotherCoinNamesThatCoin() {
		FragmentActivity a = host();
		assertEquals("Password of Bitcoin wallet " + SPACED,
				plain(WalletSecretText.walletOf(a, WalletCoin.BTC, SPACED)));
		assertEquals(WalletSecretText.wallet(a, ""),
				WalletSecretText.walletOf(a, WalletCoin.BTC, ""));
	}

	@Test
	public void theWrongEntryTextsNeverNameASecretThatWasNotAsked() {
		FragmentActivity a = host();
		String section = WalletSecretText.sectionWrong(a, WalletCoin.BTC,
				true);
		assertFalse(section.contains("password"));
		assertFalse(section.contains("vault"));
		String wallet = plain(WalletSecretText.walletWrong(a, SPACED));
		assertFalse(wallet.contains("PIN"));
		assertFalse(wallet.contains("wallets"));
	}
}
