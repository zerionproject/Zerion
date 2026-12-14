package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.util.PasswordGenerator;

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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultAddScreensTest {

	private static final class Saved implements AddPasswordScreen.Host {
		final List<String[]> entries = new ArrayList<>();
		final List<String> copied = new ArrayList<>();

		@Override
		public void save(String title, String username, String password,
				String url, String notes) {
			entries.add(new String[] {title, username, password, url, notes});
		}

		@Override
		public void copy(String label, String text, int confirmation) {
			copied.add(text);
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

	private static String text(Dialog d, int id) {
		return ((TextView) d.findViewById(id)).getText().toString();
	}

	private static void type(Dialog d, int id, String value) {
		((TextView) d.findViewById(id)).setText(value);
	}

	private static Dialog addPassword(Saved saved) {
		Dialog d = AddPasswordScreen.create(host(), saved);
		d.show();
		idle();
		return d;
	}

	@Test
	public void theAddPasswordScreenBlocksScreenshots() {
		Dialog d = addPassword(new Saved());
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
	}

	@Test
	public void theGeneratorStartsAtTheUsualLengthWithEveryClassOn() {
		Dialog d = addPassword(new Saved());
		Slider slider = d.findViewById(R.id.vt_generator_slider);
		assertEquals(PasswordGenerator.DEFAULT_LENGTH,
				Math.round(slider.getValue()));
		assertTrue(((MaterialButton) d.findViewById(
				R.id.vt_generator_letters)).isChecked());
		assertTrue(((MaterialButton) d.findViewById(
				R.id.vt_generator_numbers)).isChecked());
		assertTrue(((MaterialButton) d.findViewById(
				R.id.vt_generator_symbols)).isChecked());
		assertEquals("", text(d, R.id.password_input));
	}

	@Test
	public void regenerateFillsAPasswordOfTheChosenLength() {
		Dialog d = addPassword(new Saved());
		((Slider) d.findViewById(R.id.vt_generator_slider)).setValue(32f);
		d.findViewById(R.id.generate_password_button).performClick();
		String first = text(d, R.id.password_input);
		assertEquals(32, first.length());
		d.findViewById(R.id.generate_password_button).performClick();
		assertNotEquals(first, text(d, R.id.password_input));
	}

	@Test
	public void aSwitchedOffClassStaysOutOfTheNextPassword() {
		Dialog d = addPassword(new Saved());
		d.findViewById(R.id.vt_generator_symbols).performClick();
		d.findViewById(R.id.vt_generator_letters).performClick();
		String made = text(d, R.id.password_input);
		assertEquals(PasswordGenerator.DEFAULT_LENGTH, made.length());
		for (char c : made.toCharArray()) {
			assertTrue(c >= '0' && c <= '9');
		}
	}

	@Test
	public void theLastClassCannotBeSwitchedOff() {
		Dialog d = addPassword(new Saved());
		d.findViewById(R.id.vt_generator_symbols).performClick();
		d.findViewById(R.id.vt_generator_letters).performClick();
		MaterialButton numbers = d.findViewById(R.id.vt_generator_numbers);
		numbers.performClick();
		assertTrue(numbers.isChecked());
	}

	@Test
	public void savingWithoutATitleKeepsTheScreenAndTheTypedText() {
		Saved saved = new Saved();
		Dialog d = addPassword(saved);
		type(d, R.id.password_input, "kept");
		d.findViewById(R.id.vt_password_save).performClick();
		idle();
		assertTrue(d.isShowing());
		assertTrue(saved.entries.isEmpty());
		assertEquals("kept", text(d, R.id.password_input));
		assertNotNull(((TextInputLayout) d.findViewById(R.id.title_layout))
				.getError());
	}

	@Test
	public void savingWithoutAPasswordKeepsTheScreen() {
		Saved saved = new Saved();
		Dialog d = addPassword(saved);
		type(d, R.id.title_input, "Mail");
		d.findViewById(R.id.vt_password_save).performClick();
		idle();
		assertTrue(d.isShowing());
		assertTrue(saved.entries.isEmpty());
		assertNotNull(((TextInputLayout) d.findViewById(
				R.id.password_layout)).getError());
	}

	@Test
	public void aFullEntryIsHandedOverOnceWithItsNotes() {
		Saved saved = new Saved();
		Dialog d = addPassword(saved);
		type(d, R.id.title_input, "Mail");
		type(d, R.id.username_input, "me");
		type(d, R.id.password_input, "pw-1");
		type(d, R.id.url_input, "example.org");
		type(d, R.id.notes_input, "line one\nline two");
		d.findViewById(R.id.vt_password_save).performClick();
		idle();
		assertFalse(d.isShowing());
		assertEquals(1, saved.entries.size());
		String[] e = saved.entries.get(0);
		assertEquals("Mail", e[0]);
		assertEquals("me", e[1]);
		assertEquals("pw-1", e[2]);
		assertEquals("example.org", e[3]);
		assertEquals("line one\nline two", e[4]);
	}

	@Test
	public void theCopyButtonHandsThePasswordToTheHost() {
		Saved saved = new Saved();
		Dialog d = addPassword(saved);
		d.findViewById(R.id.vt_password_copy).performClick();
		assertTrue(saved.copied.isEmpty());
		type(d, R.id.password_input, "pw-2");
		d.findViewById(R.id.vt_password_copy).performClick();
		assertEquals(1, saved.copied.size());
		assertEquals("pw-2", saved.copied.get(0));
	}

	@Test
	public void closingTheScreenClearsThePasswordField() {
		Dialog d = addPassword(new Saved());
		TextView password = d.findViewById(R.id.password_input);
		password.setText("pw-3");
		d.findViewById(R.id.vt_password_close).performClick();
		idle();
		assertFalse(d.isShowing());
		assertEquals("", password.getText().toString());
	}

	@Test
	public void titlesAreCheckedAsBefore() {
		assertEquals(R.string.vault_password_title_required,
				AddPasswordScreen.titleProblem("  "));
		StringBuilder longTitle = new StringBuilder();
		for (int i = 0; i <= AddPasswordScreen.MAX_TITLE_LENGTH; i++) {
			longTitle.append('a');
		}
		assertEquals(R.string.vault_password_title_too_long,
				AddPasswordScreen.titleProblem(longTitle.toString()));
		assertEquals(0, AddPasswordScreen.titleProblem("Mail"));
	}

	@Test
	public void theChooserStartsACreateOrARestoreForTheChosenCoin() {
		List<String> chosen = new ArrayList<>();
		FragmentActivity a = host();
		Dialog d = WalletChooserScreen.create(a,
				WalletChooserScreen.COIN_BITCOIN, false, null,
				(coin, restore) -> chosen.add(coin + ":" + restore));
		d.show();
		idle();
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
		assertEquals(a.getString(R.string.wallet_add),
				text(d, R.id.vt_chooser_title));
		d.findViewById(R.id.vt_chooser_create).performClick();
		idle();
		assertFalse(d.isShowing());

		Dialog second = WalletChooserScreen.create(a,
				WalletChooserScreen.COIN_BITCOIN, true, Boolean.TRUE,
				(coin, restore) -> chosen.add(coin + ":" + restore));
		second.show();
		idle();
		assertEquals(a.getString(R.string.wallet_empty),
				text(second, R.id.vt_chooser_title));
		second.findViewById(R.id.vt_chooser_monero).performClick();
		second.findViewById(R.id.vt_chooser_import).performClick();
		idle();
		assertEquals(2, chosen.size());
		assertEquals("bitcoin:false", chosen.get(0));
		assertEquals("monero:true", chosen.get(1));
	}

	@Test
	public void moneroIsSaidToUseTorOnlyWhenTheNodeSettingSaysSo() {
		assertEquals(R.string.vt_chooser_monero_about,
				WalletChooserScreen.moneroAbout(null));
		assertEquals(R.string.vt_chooser_monero_about_tor,
				WalletChooserScreen.moneroAbout(Boolean.TRUE));
		assertEquals(R.string.vt_chooser_monero_about_direct,
				WalletChooserScreen.moneroAbout(Boolean.FALSE));
		FragmentActivity a = host();
		assertFalse(a.getString(R.string.vt_chooser_monero_about)
				.contains("Tor"));
		assertTrue(a.getString(R.string.vt_chooser_monero_about_direct)
				.contains("without Tor"));
	}

	@Test
	public void theCreateWalletScreenIsProtectedAndForgetsThePasswords() {
		FragmentActivity a = host();
		WalletCreateScreen screen = WalletCreateScreen.open(a,
				R.string.wallet_asset_monero, R.string.vt_create_info_monero);
		screen.dialog.show();
		idle();
		assertTrue(SecureDialogs.isProtected(screen.dialog.getWindow()));
		assertEquals(a.getString(R.string.vt_create_info_monero),
				text(screen.dialog, R.id.vt_create_info));
		screen.password.setText("one");
		screen.confirm.setText("one");
		screen.dialog.findViewById(R.id.vt_create_back).performClick();
		idle();
		assertFalse(screen.dialog.isShowing());
		assertEquals("", screen.password.getText().toString());
		assertEquals("", screen.confirm.getText().toString());
	}

	@Test
	public void theAutoLockChipTellsTheSetting() {
		FragmentActivity a = host();
		assertEquals("Auto-lock, 5 minutes",
				VaultDashboardFragment.autolockLabel(a.getResources(), 300));
		assertEquals("Auto-lock, 1 minute",
				VaultDashboardFragment.autolockLabel(a.getResources(), 60));
		assertEquals("Auto-lock, 30 seconds",
				VaultDashboardFragment.autolockLabel(a.getResources(), 30));
		assertTrue(VaultDashboardFragment.autolockLabel(a.getResources(), -1)
				.endsWith(a.getString(R.string.pref_lock_timeout_never)));
	}
}
