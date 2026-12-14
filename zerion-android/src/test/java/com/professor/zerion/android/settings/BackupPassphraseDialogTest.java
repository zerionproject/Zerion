package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.zerionproject.core.api.crypto.PasswordStrengthEstimator;

import java.util.ArrayList;
import java.util.List;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class BackupPassphraseDialogTest {

	private static final PasswordStrengthEstimator STRONG = p -> 1f;
	private static final String GOOD = "abcdefgh1234";

	private final List<String> chosen = new ArrayList<>();
	private FragmentActivity host;

	private Dialog open(PasswordStrengthEstimator estimator) {
		host = Robolectric.buildActivity(FragmentActivity.class).setup()
				.get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		Dialog dialog = BackupPassphraseDialog.create(host, estimator,
				passphrase -> chosen.add(new String(passphrase)));
		dialog.show();
		shadowOf(Looper.getMainLooper()).idle();
		return dialog;
	}

	private static void type(Dialog dialog, String first, String second) {
		((EditText) dialog.findViewById(R.id.sy_passphrase_input))
				.setText(first);
		((EditText) dialog.findViewById(R.id.sy_passphrase_confirm_input))
				.setText(second);
	}

	private static CharSequence error(Dialog dialog, int layout) {
		return ((TextInputLayout) dialog.findViewById(layout)).getError();
	}

	private static void export(Dialog dialog) {
		dialog.findViewById(R.id.sy_passphrase_export).performClick();
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void thePassphraseScreenBlocksScreenshots() {
		Dialog dialog = open(STRONG);
		int flags = dialog.getWindow().getAttributes().flags;
		assertTrue((flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
	}

	@Test
	public void theHelperTextIsTheRuleTheCodeEnforces() {
		Dialog dialog = open(STRONG);
		TextView rule = dialog.findViewById(R.id.sy_passphrase_rule);
		String text = rule.getText().toString();
		assertEquals(host.getString(R.string.backup_passphrase_too_weak),
				text);
		assertTrue(text.contains("12 characters"));
		assertTrue(text.contains("8 different"));
	}

	@Test
	public void anEmptyPassphraseIsRefused() {
		Dialog dialog = open(STRONG);
		export(dialog);
		assertEquals(host.getString(R.string.backup_password_empty),
				String.valueOf(error(dialog, R.id.sy_passphrase_layout)));
		assertTrue(chosen.isEmpty());
		assertTrue(dialog.isShowing());
	}

	@Test
	public void aPassphraseBelowTheRuleIsRefused() {
		Dialog dialog = open(STRONG);
		for (String weak : new String[] {"abcdefgh123", "aaaaaaaaaaaa",
				"123456789012"}) {
			type(dialog, weak, weak);
			export(dialog);
			assertEquals(weak,
					host.getString(R.string.sy_backup_passphrase_weak),
					String.valueOf(error(dialog,
							R.id.sy_passphrase_layout)));
		}
		assertTrue(chosen.isEmpty());
		assertTrue(dialog.isShowing());
	}

	@Test
	public void aPassphraseTheStrengthBarRatesLowIsRefused() {
		Dialog dialog = open(p -> 0.1f);
		type(dialog, GOOD, GOOD);
		export(dialog);
		assertEquals(host.getString(R.string.sy_backup_passphrase_weak),
				String.valueOf(error(dialog, R.id.sy_passphrase_layout)));
		assertTrue(chosen.isEmpty());
	}

	@Test
	public void aConfirmationThatDiffersIsRefused() {
		Dialog dialog = open(STRONG);
		type(dialog, GOOD, GOOD + "x");
		export(dialog);
		assertNull(error(dialog, R.id.sy_passphrase_layout));
		assertEquals(host.getString(R.string.backup_passwords_mismatch),
				String.valueOf(error(dialog,
						R.id.sy_passphrase_confirm_layout)));
		assertTrue(chosen.isEmpty());
		assertTrue(dialog.isShowing());
	}

	@Test
	public void aGoodPassphraseIsHandedOverOnceAndTheFieldsAreCleared() {
		Dialog dialog = open(STRONG);
		type(dialog, GOOD, GOOD);
		export(dialog);
		assertEquals(1, chosen.size());
		assertEquals(GOOD, chosen.get(0));
		assertFalse(dialog.isShowing());
		assertEquals(0, ((EditText) dialog.findViewById(
				R.id.sy_passphrase_input)).getText().length());
		assertEquals(0, ((EditText) dialog.findViewById(
				R.id.sy_passphrase_confirm_input)).getText().length());
	}

	@Test
	public void goingBackHandsOverNothingAndClearsTheFields() {
		Dialog dialog = open(STRONG);
		type(dialog, GOOD, GOOD);
		dialog.findViewById(R.id.sy_passphrase_back).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(chosen.isEmpty());
		assertFalse(dialog.isShowing());
		assertEquals(0, ((EditText) dialog.findViewById(
				R.id.sy_passphrase_input)).getText().length());
	}
}
