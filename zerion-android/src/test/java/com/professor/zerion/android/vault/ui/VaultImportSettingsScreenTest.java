package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.ui.VaultViewModel.ImportState;
import com.professor.zerion.android.widget.TapSafeFrameLayoutTest;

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
import java.lang.reflect.Method;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultImportSettingsScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	private VaultActivity vault;
	private VaultSettingsFragment settings;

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
		settings = (VaultSettingsFragment) shown;
	}

	@After
	public void tearDown() {
		Context app = RuntimeEnvironment.getApplication();
		IoUtils.deleteFileOrDir(new File(app.getFilesDir(), "profiles"));
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private Dialog shown(ImportState state) throws Exception {
		Method show = VaultSettingsFragment.class.getDeclaredMethod(
				"showImportState", ImportState.class);
		show.setAccessible(true);
		show.invoke(settings, state);
		idle();
		return ShadowDialog.getLatestDialog();
	}

	private static String message(Dialog dialog) {
		return ((TextView) dialog.findViewById(android.R.id.message))
				.getText().toString();
	}

	private static String title(Dialog dialog) {
		return ((TextView) dialog.findViewById(
				androidx.appcompat.R.id.alertTitle)).getText().toString();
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

	private static boolean holdsPasswordField(View view) {
		return passwordField(view) != null;
	}

	@Test
	public void theImportRowExplainsFirstAndThenOpensTheFilePicker() {
		View row = vault.findViewById(R.id.import_card);
		assertNotNull(row);
		assertTrue(row.isClickable());
		row.performClick();
		idle();

		AlertDialog explained = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(explained.isShowing());
		assertEquals(vault.getString(R.string.imp13_import_title),
				title(explained));
		assertEquals(vault.getString(R.string.imp13_import_message),
				message(explained));
		assertEquals(vault.getString(R.string.imp13_choose_file),
				explained.getButton(AlertDialog.BUTTON_POSITIVE).getText()
						.toString());
		explained.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();

		Intent picker = shadowOf(vault).getNextStartedActivityForResult()
				.intent;
		assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
		assertEquals("*/*", picker.getType());
		assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
	}

	@Test
	public void theExportExplanationSaysWhatTheFileHolds() {
		vault.findViewById(R.id.export_card).performClick();
		idle();
		assertEquals(vault.getString(R.string.imp13_export_explained),
				message(ShadowDialog.getLatestDialog()));
	}

	@Test
	public void anExportStoppedByOneEntryIsShownAsAScreenThatStays()
			throws Exception {
		String text = vault.getString(R.string.imp13_export_entry_too_large,
				"My long diary");
		Method show = VaultSettingsFragment.class.getDeclaredMethod(
				"showExportRefusal", String.class);
		show.setAccessible(true);
		show.invoke(settings, text);
		idle();

		AlertDialog shown = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(shown.isShowing());
		assertEquals(vault.getString(R.string.vault_settings_export),
				title(shown));
		assertEquals(text, message(shown));
		assertTrue(message(shown).contains("My long diary"));
		assertEquals(vault.getString(R.string.ok),
				shown.getButton(AlertDialog.BUTTON_POSITIVE).getText()
						.toString());
		shown.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertFalse(shown.isShowing());
	}

	@Test
	public void everyStepOfAnImportHasItsScreen() throws Exception {
		Dialog reading = shown(ImportState.in(ImportState.Phase.READING));
		assertTrue(reading.isShowing());
		assertFalse(shadowOf(reading).isCancelable());
		assertEquals(vault.getString(R.string.imp13_reading),
				((TextView) reading.findViewById(R.id.import_progress_text))
						.getText().toString());

		Dialog asked = shown(ImportState.in(ImportState.Phase.FILE_READY));
		assertFalse(reading.isShowing());
		assertNotSame(reading, asked);
		assertTrue(asked.isShowing());
		assertEquals(vault.getString(R.string.imp13_import_title),
				title(asked));
		assertEquals(vault.getString(R.string.vlt12_master_password_again),
				message(asked));
		assertTrue(holdsPasswordField(asked.getWindow().getDecorView()));

		Dialog importing = shown(ImportState.in(
				ImportState.Phase.IMPORTING));
		assertFalse(asked.isShowing());
		assertTrue(importing.isShowing());
		assertFalse(shadowOf(importing).isCancelable());
		assertEquals(vault.getString(R.string.imp13_importing),
				((TextView) importing.findViewById(
						R.id.import_progress_text)).getText().toString());

		Dialog done = shown(ImportState.done(3, 2, 4));
		assertFalse(importing.isShowing());
		assertEquals(vault.getString(R.string.imp13_result_title),
				title(done));
		assertEquals(vault.getString(R.string.imp13_result_counts, 3, 2)
						+ "\n\n"
						+ vault.getString(R.string.imp13_result_wallet_data),
				message(done));

		Dialog noWallets = shown(ImportState.done(1, 0, 0));
		assertFalse(done.isShowing());
		assertEquals(vault.getString(R.string.imp13_result_counts, 1, 0),
				message(noWallets));

		Dialog onlyWallets = shown(ImportState.done(0, 0, 2));
		assertEquals(vault.getString(R.string.imp13_result_counts, 0, 0)
						+ "\n\n"
						+ vault.getString(R.string.imp13_result_wallet_data),
				message(onlyWallets));
		assertFalse(message(onlyWallets).contains("2"));

		Dialog empty = shown(ImportState.done(0, 0, 0));
		assertEquals(vault.getString(R.string.imp13_result_empty),
				message(empty));

		Dialog failed = shown(ImportState.failed(
				R.string.imp13_fail_wrong_password));
		assertFalse(empty.isShowing());
		assertEquals(vault.getString(R.string.imp13_fail_title),
				title(failed));
		assertEquals(vault.getString(R.string.imp13_fail_wrong_password),
				message(failed));

		shown(ImportState.in(ImportState.Phase.IDLE));
		assertFalse(failed.isShowing());
	}

	@Test
	public void readingAndImportingCanBeStoppedFromTheirScreen()
			throws Exception {
		for (ImportState.Phase phase : new ImportState.Phase[] {
				ImportState.Phase.READING, ImportState.Phase.IMPORTING}) {
			AlertDialog progress = (AlertDialog) shown(ImportState.in(phase));
			View stop = progress.getButton(AlertDialog.BUTTON_NEGATIVE);
			assertEquals(View.VISIBLE, stop.getVisibility());
			assertEquals(vault.getString(R.string.cancel),
					((TextView) stop).getText().toString());
			assertTrue(stop.isEnabled());
			float density = vault.getResources().getDisplayMetrics().density;
			assertTrue(stop.getMinimumHeight() >= Math.round(48 * density));

			stop.performClick();
			idle();

			assertFalse(stop.isEnabled());
			assertTrue(progress.isShowing());
			assertFalse(shadowOf(progress).isCancelable());
		}

		Method show = VaultSettingsFragment.class.getDeclaredMethod(
				"showImportProgress", int.class, boolean.class);
		show.setAccessible(true);
		show.invoke(settings, R.string.set11_password_checking, false);
		idle();
		AlertDialog checking = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(checking.isShowing());
		assertEquals(View.GONE, checking.getButton(
				AlertDialog.BUTTON_NEGATIVE).getVisibility());
	}

	@Test
	public void aPartlyCoveredImportButtonIsRefused() throws Exception {
		Method ask = VaultSettingsFragment.class.getDeclaredMethod(
				"askBackupPassword", VaultManager.MasterConfirmation.class);
		ask.setAccessible(true);
		ask.invoke(settings, (Object) null);
		idle();
		AlertDialog asked = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(asked.isShowing());
		assertEquals(vault.getString(R.string.imp13_file_password_title),
				title(asked));
		assertEquals(vault.getString(R.string.imp13_import_action),
				asked.getButton(AlertDialog.BUTTON_POSITIVE).getText()
						.toString());
		SecurePasswordEditText field =
				passwordField(asked.getWindow().getDecorView());
		assertNotNull(field);
		View confirm = asked.getButton(AlertDialog.BUTTON_POSITIVE);

		TapSafeFrameLayoutTest.tap(confirm, 0);
		assertTrue(asked.isShowing());

		field.setText("backup 1");
		TapSafeFrameLayoutTest.tap(confirm,
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		assertTrue(asked.isShowing());
		assertEquals(8, field.getPasswordChars().length);

		TapSafeFrameLayoutTest.tap(confirm, 0);
		assertFalse(asked.isShowing());
		assertEquals(0, field.getPasswordChars().length);
	}
}
