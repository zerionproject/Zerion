package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.widget.TapSafeFrameLayoutTest;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 30)
public class WalletScreenGuardsTest {

	private static final String PHRASE = "alpha bravo charlie delta echo "
			+ "foxtrot golf hotel india juliet kilo lima";
	private static final String SCREENS =
			"src/main/java/com/professor/zerion/android/vault/ui/";

	@After
	public void tearDown() {
		IncognitoInputHelper.resetSensitiveMarkerForTests();
	}

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static String source(String file) throws Exception {
		return new String(Files.readAllBytes(Paths.get(SCREENS + file)),
				StandardCharsets.UTF_8);
	}

	private static int count(String text, String part) {
		int n = 0;
		for (int at = text.indexOf(part); at >= 0;
				at = text.indexOf(part, at + part.length())) {
			n++;
		}
		return n;
	}

	@Test
	public void aPartlyCoveredConfirmIsRefusedAndTheRestOfThePromptIsNot() {
		int[] submitted = new int[1];
		int[] closed = new int[1];
		WalletPasswordScreen prompt = WalletPasswordScreen.forWallet(host(),
				WalletCoin.BTC, "Savings", "Delete wallet", "Savings",
				R.string.wallet_delete)
				.guardConfirm()
				.onClose(() -> closed[0]++)
				.onSubmit(entry -> {
					submitted[0]++;
					entry.wipe();
				})
				.show();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog d = prompt.dialog;
		((EditText) d.findViewById(R.id.uw_pw_field)).setText("secret 1");
		View confirm = d.findViewById(R.id.uw_pw_primary);

		TapSafeFrameLayoutTest.tap(confirm,
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		assertEquals(0, submitted[0]);
		assertTrue(d.isShowing());
		TapSafeFrameLayoutTest.tap(confirm, 0);
		assertEquals(1, submitted[0]);

		TapSafeFrameLayoutTest.tap(d.findViewById(R.id.uw_pw_back),
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		assertEquals(1, closed[0]);
		assertFalse(d.isShowing());
	}

	@Test
	public void anOrdinaryPromptTakesAPartlyCoveredTap() {
		int[] submitted = new int[1];
		WalletPasswordScreen prompt = WalletPasswordScreen.forWallet(host(),
				WalletCoin.BTC, "Savings", "Open", "Savings",
				android.R.string.ok)
				.onSubmit(entry -> {
					submitted[0]++;
					entry.wipe();
				})
				.show();
		shadowOf(Looper.getMainLooper()).idle();
		((EditText) prompt.dialog.findViewById(R.id.uw_pw_field))
				.setText("secret 1");
		TapSafeFrameLayoutTest.tap(
				prompt.dialog.findViewById(R.id.uw_pw_primary),
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		assertEquals(1, submitted[0]);
		prompt.dialog.dismiss();
	}

	@Test
	public void aWalletScreenAsAWholeTakesAPartlyCoveredTap() {
		WalletCreateScreen screen = WalletCreateScreen.open(host(),
				R.string.wallet_asset_bitcoin,
				R.string.vt_create_info_bitcoin);
		int[] pressed = new int[1];
		screen.create.setOnClickListener(v -> pressed[0]++);
		screen.dialog.show();
		shadowOf(Looper.getMainLooper()).idle();
		TapSafeFrameLayoutTest.tap(screen.create,
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		assertEquals(1, pressed[0]);
		screen.dialog.dismiss();

		Dialog phrase = RecoveryPhraseDialog.create(host(), "Savings",
				PHRASE.toCharArray());
		phrase.show();
		shadowOf(Looper.getMainLooper()).idle();
		TapSafeFrameLayoutTest.tap(phrase.findViewById(R.id.recovery_later),
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		assertFalse(phrase.isShowing());
	}

	@Test
	public void everyButtonThatConfirmsAnActionIsGuardedAndNoWholeScreenIs()
			throws Exception {
		String button = "VaultSecureScreen.guarded(";
		String prompt = ".guardConfirm()";
		String dialog = "VaultSecureScreen.guardedPrompt(";
		String bitcoin = source("VaultWalletFragment.java");
		assertEquals(1, count(bitcoin, button));
		assertEquals(3, count(bitcoin, prompt));
		String monero = source("XmrWalletDetailFragment.java");
		assertEquals(2, count(monero, button));
		assertEquals(3, count(monero, prompt));
		assertEquals(1, count(source("XmrWalletFragment.java"), prompt));
		assertEquals(1, count(source("EthSendReviewDialog.java"), button));
		assertEquals(1, count(source("EthSwapScreens.java"), button));
		String ethereum = source("EthWalletDetailFragment.java");
		assertEquals(1, count(ethereum, button));
		assertEquals(4, count(ethereum, dialog));
		assertEquals(2, count(source("WalletKeyScreen.java"), button));
		assertEquals(1, count(source("EthWalletFragment.java"), dialog));
		assertEquals(2, count(source("VaultSettingsFragment.java"), button));
		for (String whole : new String[] {"VaultSecureScreen.java",
				"RecoveryPhraseDialog.java", "XmrRecoveryPhraseFragment.java",
				"VaultSendFrame.java"}) {
			assertFalse(whole, source(whole).contains("new TapSafeFrameLayout"));
		}
	}

	@Test
	public void theRecoveryWordsAreMarkedSensitiveForAccessibility() {
		List<View> marked = new ArrayList<>();
		IncognitoInputHelper.sensitiveMarker = marked::add;
		Dialog d = RecoveryPhraseDialog.create(host(), "Savings",
				PHRASE.toCharArray());
		d.show();
		shadowOf(Looper.getMainLooper()).idle();

		List<String> words = new ArrayList<>();
		LinearLayout grid = d.findViewById(R.id.recovery_word_grid);
		for (View v : marked) {
			if (v.getId() == R.id.recovery_word_text) {
				words.add(((TextView) v).getText().toString());
				assertNotNull(grid.findViewById(R.id.recovery_word_text));
			}
		}
		assertEquals(java.util.Arrays.asList(PHRASE.split(" ")), words);
		for (int id : new int[] {R.id.recovery_chip_1, R.id.recovery_chip_2,
				R.id.recovery_chip_3, R.id.recovery_chip_4,
				R.id.recovery_chip_5, R.id.recovery_chip_6}) {
			assertTrue(marked.contains(d.findViewById(id)));
		}
		d.dismiss();
	}

	@Test
	public void markingIsQuietBelowAndroidFourteen() {
		IncognitoInputHelper.markSensitive(new View(host()));
	}

	@Test
	public void noToastCarriesATransactionIdOrAWalletName() throws Exception {
		Pattern named = Pattern.compile(
				"(toast\\(|Toast\\.makeText\\()[^;]*([wW]alletName|"
						+ "askedWallet|checkingName|txid|\\.name\\b)[^;]*;");
		for (String file : new String[] {"VaultWalletFragment.java",
				"XmrWalletFragment.java", "XmrWalletDetailFragment.java",
				"EthWalletFragment.java", "EthWalletDetailFragment.java",
				"EthSwapScreens.java"}) {
			java.util.regex.Matcher m = named.matcher(source(file));
			assertFalse(file + ": " + (m.find() ? m.group() : ""),
					m.find(0));
		}
		String bitcoin = source("VaultWalletFragment.java");
		assertFalse(bitcoin.contains("R.string.wallet_sent,"));
		assertFalse(bitcoin.contains("shorten(txid)"));
	}
}
