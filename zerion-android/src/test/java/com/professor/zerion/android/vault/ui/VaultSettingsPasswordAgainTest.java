package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.zerionproject.core.util.IoUtils;

import java.io.File;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultSettingsPasswordAgainTest {

	static {
		TestAndroidKeyStore.register();
	}

	private VaultActivity vault;

	@Before
	public void setUp() {
		ShadowDialog.reset();
		Intent i = new Intent(ApplicationProvider.getApplicationContext(),
				VaultActivity.class);
		vault = Robolectric.buildActivity(VaultActivity.class, i).setup()
				.get();
		idle();
		vault.showFragment(VaultSettingsFragment.newInstance(), "settings",
				true);
		idle();
		Fragment shown = vault.getSupportFragmentManager()
				.findFragmentById(R.id.vault_container);
		assertTrue(shown instanceof VaultSettingsFragment);
	}

	@After
	public void tearDown() {
		Context app = RuntimeEnvironment.getApplication();
		IoUtils.deleteFileOrDir(new File(app.getFilesDir(), "profiles"));
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static SecurePasswordEditText passwordField(View view) {
		if (view instanceof SecurePasswordEditText) {
			return (SecurePasswordEditText) view;
		}
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) view;
			for (int i = 0; i < group.getChildCount(); i++) {
				SecurePasswordEditText found =
						passwordField(group.getChildAt(i));
				if (found != null) return found;
			}
		}
		return null;
	}

	private void assertAsksForTheVaultPassword(Dialog asked, int title) {
		assertTrue(asked instanceof AlertDialog);
		assertTrue(asked.isShowing());
		assertEquals(vault.getString(R.string.vlt12_master_password_again),
				((TextView) asked.findViewById(android.R.id.message))
						.getText().toString());
		assertEquals(vault.getString(title),
				((TextView) asked.findViewById(
						androidx.appcompat.R.id.alertTitle)).getText()
						.toString());
		assertNotNull(passwordField(asked.getWindow().getDecorView()));
		assertNull(asked.findViewById(R.id.export_password_input));
	}

	@Test
	public void anExportAsksForTheVaultPasswordBeforeAnythingElse() {
		vault.findViewById(R.id.export_card).performClick();
		idle();
		((AlertDialog) ShadowDialog.getLatestDialog())
				.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertAsksForTheVaultPassword(ShadowDialog.getLatestDialog(),
				R.string.vault_settings_export);
	}

	@Test
	public void aWipeAsksForTheVaultPasswordAfterTheWord() {
		vault.findViewById(R.id.wipe_vault_card).performClick();
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		EditText word = sheet.findViewById(R.id.lostPasswordConfirmInput);
		assertNotNull(word);
		word.setText(vault.getString(R.string.vault_wipe_confirm_keyword));
		idle();
		View wipe = sheet.findViewById(R.id.lostPasswordErase);
		assertTrue(wipe.isEnabled());
		wipe.performClick();
		idle();
		assertAsksForTheVaultPassword(ShadowDialog.getLatestDialog(),
				R.string.vault_wipe_title);
	}
}
