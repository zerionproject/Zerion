package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.widget.TapSafeFrameLayout;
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

	private static TapSafeFrameLayout guardOf(View inside) {
		for (ViewParent p = inside.getParent(); p != null;
				p = p.getParent()) {
			if (p instanceof TapSafeFrameLayout) {
				return (TapSafeFrameLayout) p;
			}
		}
		return null;
	}

	private static boolean letsThrough(TapSafeFrameLayout guard, int flags) {
		return guard.onFilterTouchEventForSecurity(TapSafeFrameLayoutTest
				.touch(MotionEvent.ACTION_DOWN, flags));
	}

	private static String source(String file) throws Exception {
		return new String(Files.readAllBytes(Paths.get(SCREENS + file)),
				StandardCharsets.UTF_8);
	}

	@Test
	public void aWalletScreenRefusesATouchUnderAPartCover() {
		WalletCreateScreen screen = WalletCreateScreen.open(host(),
				R.string.wallet_asset_bitcoin,
				R.string.vt_create_info_bitcoin);
		screen.dialog.show();
		shadowOf(Looper.getMainLooper()).idle();
		TapSafeFrameLayout guard = guardOf(screen.create);
		assertNotNull(guard);
		assertTrue(letsThrough(guard, 0));
		assertFalse(letsThrough(guard, FLAG_WINDOW_IS_PARTIALLY_OBSCURED));
		screen.dialog.dismiss();
	}

	@Test
	public void theRecoveryPhraseScreenRefusesATouchUnderAPartCover() {
		Dialog d = RecoveryPhraseDialog.create(host(), "Savings",
				PHRASE.toCharArray());
		d.show();
		shadowOf(Looper.getMainLooper()).idle();
		TapSafeFrameLayout guard =
				guardOf(d.findViewById(R.id.recovery_copy));
		assertNotNull(guard);
		assertFalse(letsThrough(guard, FLAG_WINDOW_IS_PARTIALLY_OBSCURED));
		d.dismiss();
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
