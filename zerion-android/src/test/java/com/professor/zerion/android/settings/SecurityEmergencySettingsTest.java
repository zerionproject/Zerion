package com.professor.zerion.android.settings;

import android.app.Application;
import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.panic.WipePasswordManager;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;

import java.lang.reflect.Field;
import java.util.concurrent.Executor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SecurityEmergencySettingsTest {

	private static final String ACCOUNT_PASSWORD = "account pass 7#Qx";

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = RuntimeEnvironment.getApplication();

	private void storeHardened(boolean boot, boolean tamper, boolean usb) {
		((com.professor.zerion.android.ZerionApplication) app)
				.getApplicationComponent().uiPreferences().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_BOOT, boot)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_TAMPER, tamper)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, usb)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						false)
				.commit();
	}

	@After
	public void tearDown() throws Exception {
		storeHardened(false, false, false);
		Thread remove = new Thread(() -> {
			WipePasswordManager mgr = WipePasswordManager.getInstance(app);
			if (mgr != null) mgr.removeWipePassword();
		});
		remove.start();
		remove.join();
	}

	private static AccountManager signedIn() {
		AccountManager am = mock(AccountManager.class);
		when(am.hasDatabaseKey()).thenReturn(true);
		when(am.accountExists()).thenReturn(true);
		return am;
	}

	private SecurityFragment host(@Nullable AccountManager account,
			boolean boot, boolean tamper, boolean usb) {
		storeHardened(false, false, false);
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment fragment = new SecurityFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		PromptWait.settle();
		if (account != null) fragment.accountManager = account;
		storeHardened(boot, tamper, usb);
		fragment.onResume();
		PromptWait.settle();
		ShadowDialog.reset();
		ShadowToast.reset();
		return fragment;
	}

	private static CompoundButton toggle(SecurityFragment fragment, int id) {
		return fragment.requireView().findViewById(id);
	}

	private static void click(CompoundButton toggle) {
		assertTrue(toggle.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		PromptWait.settle();
	}

	private static boolean stored(SecurityFragment fragment, String key) {
		return fragment.uiPrefs.getBoolean(key, false);
	}

	private static String title(Dialog dialog) {
		TextView title = dialog.getWindow().getDecorView()
				.findViewById(androidx.appcompat.R.id.alertTitle);
		assertNotNull(title);
		return title.getText().toString();
	}

	private AlertDialog passwordPrompt(SecurityFragment fragment) {
		Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull("the account password is asked first", d);
		assertTrue(d.isShowing());
		assertEquals(fragment.getString(
				R.string.settings_password_required_title), title(d));
		return (AlertDialog) d;
	}

	@Nullable
	private static EditText firstField(View v) {
		if (v instanceof EditText) return (EditText) v;
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				EditText e = firstField(g.getChildAt(i));
				if (e != null) return e;
			}
		}
		return null;
	}

	private static void answer(AlertDialog prompt, String password) {
		EditText field = firstField(prompt.getWindow().getDecorView());
		assertNotNull(field);
		field.setText(password);
		prompt.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		PromptWait.settle();
	}

	private static void cancel(AlertDialog prompt) {
		prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		PromptWait.settle();
	}

	private void hardenedSwitchAsksInBothDirections(int id, String key) {
		SecurityFragment off = host(signedIn(), false, false, false);
		CompoundButton toggle = toggle(off, id);
		click(toggle);
		AlertDialog prompt = passwordPrompt(off);
		assertFalse("nothing changes before the password", stored(off, key));
		cancel(prompt);
		assertFalse(toggle.isChecked());
		assertFalse(stored(off, key));

		click(toggle);
		answer(passwordPrompt(off), ACCOUNT_PASSWORD);
		assertTrue(stored(off, key));
		assertTrue(toggle.isChecked());

		SecurityFragment on = host(signedIn(), true, true, false);
		CompoundButton shown = toggle(on, id);
		assertTrue(shown.isChecked());
		click(shown);
		AlertDialog again = passwordPrompt(on);
		assertTrue("nothing changes before the password", stored(on, key));
		cancel(again);
		assertTrue(shown.isChecked());
		assertTrue(stored(on, key));

		click(shown);
		answer(passwordPrompt(on), ACCOUNT_PASSWORD);
		assertFalse(stored(on, key));
		assertFalse(shown.isChecked());
	}

	@Test
	public void theTamperedDeviceSwitchAsksForThePasswordInBothDirections() {
		hardenedSwitchAsksInBothDirections(R.id.st_hardened_boot_switch,
				HardenedModeEvaluator.PREF_HARDENED_BOOT);
	}

	@Test
	public void theDebuggerSwitchAsksForThePasswordInBothDirections() {
		hardenedSwitchAsksInBothDirections(R.id.st_hardened_tamper_switch,
				HardenedModeEvaluator.PREF_HARDENED_TAMPER);
	}

	@Test
	public void aWrongPasswordLeavesAHardenedSwitchAsStored() throws Exception {
		AccountManager am = signedIn();
		doThrow(new org.zerionproject.core.api.crypto.DecryptionException(
				org.zerionproject.core.api.crypto.DecryptionResult
						.INVALID_PASSWORD)).when(am).verifyPassword(any());
		SecurityFragment fragment = host(am, false, false, false);
		CompoundButton toggle =
				toggle(fragment, R.id.st_hardened_boot_switch);
		click(toggle);
		answer(passwordPrompt(fragment), "not the password");
		assertFalse(toggle.isChecked());
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_BOOT));
		assertEquals(fragment.getString(R.string.settings_password_wrong),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void usbPanicAsksForThePasswordBeforeItsOwnQuestion() {
		SecurityFragment fragment = host(signedIn(), false, false, false);
		CompoundButton usb = toggle(fragment, R.id.st_hardened_usb_switch);
		click(usb);
		AlertDialog prompt = passwordPrompt(fragment);
		cancel(prompt);
		assertFalse(usb.isChecked());
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC));

		click(usb);
		answer(passwordPrompt(fragment), ACCOUNT_PASSWORD);
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertNotNull(confirm);
		assertEquals(fragment.getString(
				R.string.hardened_mode_usb_confirm_title), title(confirm));
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC));
	}

	@Test
	public void turningUsbPanicOffAsksForThePasswordToo() {
		SecurityFragment fragment = host(signedIn(), false, false, true);
		CompoundButton usb = toggle(fragment, R.id.st_hardened_usb_switch);
		assertTrue(usb.isChecked());
		click(usb);
		AlertDialog prompt = passwordPrompt(fragment);
		assertTrue(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC));
		cancel(prompt);
		assertTrue(usb.isChecked());
		assertTrue(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC));

		click(usb);
		answer(passwordPrompt(fragment), ACCOUNT_PASSWORD);
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC));
		assertFalse(usb.isChecked());
	}

	private AlertDialog openWipePasswordDialog(SecurityFragment fragment,
			boolean withAccount) {
		fragment.requireView().findViewById(R.id.wipe_password_card)
				.performClick();
		PromptWait.settle();
		if (withAccount) {
			AlertDialog prompt = passwordPrompt(fragment);
			answer(prompt, ACCOUNT_PASSWORD);
		}
		assertTrue(PromptWait.until(() -> {
			Dialog d = ShadowDialog.getLatestDialog();
			return d != null && d.isShowing()
					&& d.findViewById(R.id.password_input_1) != null;
		}));
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private static void typeWipePassword(AlertDialog dialog, String text) {
		((EditText) dialog.findViewById(R.id.password_input_1)).setText(text);
		((EditText) dialog.findViewById(R.id.password_input_2)).setText(text);
		dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
	}

	private boolean wipePasswordIsSet() throws Exception {
		boolean[] set = new boolean[1];
		Thread read = new Thread(() -> {
			WipePasswordManager mgr = WipePasswordManager.getInstance(app);
			set[0] = mgr != null && mgr.isWipePasswordEnabled();
		});
		read.start();
		read.join();
		return set[0];
	}

	private static boolean toastIs(SecurityFragment fragment, int text) {
		return fragment.getString(text)
				.equals(ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void aWipePasswordEqualToTheAccountPasswordIsRefused()
			throws Exception {
		SecurityFragment fragment = host(signedIn(), false, false, false);
		AlertDialog dialog = openWipePasswordDialog(fragment, true);

		typeWipePassword(dialog, ACCOUNT_PASSWORD);
		assertTrue(PromptWait.until(() -> toastIs(fragment,
				R.string.wipe_password_same_as_login)));
		assertFalse(wipePasswordIsSet());
		assertTrue("the dialog stays for another try", dialog.isShowing());
		assertTrue(dialog.getButton(DialogInterface.BUTTON_POSITIVE)
				.isEnabled());

		typeWipePassword(dialog, "a different one 4$Wp");
		assertTrue(PromptWait.until(() -> toastIs(fragment,
				R.string.wipe_password_set_success)));
		assertTrue(wipePasswordIsSet());
		assertFalse(dialog.isShowing());
		assertTrue(PromptWait.until(() -> fragment.getString(
				R.string.wipe_password_summary_enabled).contentEquals(
				((TextView) fragment.requireView().findViewById(
						R.id.wipe_password_summary)).getText())));
	}

	@Test
	public void anUnreadableWipePasswordStoreIsShownAndOffersNothing() {
		SecurityFragment fragment = host(signedIn(), false, false, false);
		TextView summary = fragment.requireView()
				.findViewById(R.id.wipe_password_summary);
		assertTrue(PromptWait.until(() -> fragment.getString(
				R.string.wipe_password_summary_disabled)
				.contentEquals(summary.getText())));

		fragment.wipePasswords = context -> null;
		fragment.onResume();
		assertTrue(PromptWait.until(() -> fragment.getString(
				R.string.set11_wipe_password_unreadable)
				.contentEquals(summary.getText())));
		assertEquals(SecurityFragment.WipeState.UNREADABLE,
				fragment.wipeState());

		ShadowDialog.reset();
		ShadowToast.reset();
		fragment.requireView().findViewById(R.id.wipe_password_card)
				.performClick();
		PromptWait.settle();
		assertNull("nothing is offered on top of an unreadable store",
				ShadowDialog.getLatestDialog());
		assertTrue(toastIs(fragment,
				R.string.set11_wipe_password_unreadable));
	}

	@Test
	public void aWipePasswordThatCannotBeHandedOverIsNotLeftSilent() {
		SecurityFragment fragment = host(null, false, false, false);
		AlertDialog dialog = openWipePasswordDialog(fragment, false);
		ThreadPoolExecutor stopped = new ThreadPoolExecutor(0, 1, 1,
				TimeUnit.SECONDS, new SynchronousQueue<>(),
				new ThreadPoolExecutor.DiscardPolicy());
		stopped.shutdown();
		Executor before = fragment.ioExecutor;
		fragment.ioExecutor = stopped;
		try {
			ShadowToast.reset();
			typeWipePassword(dialog, "some wipe password 4$Wp");
			PromptWait.settle();
			assertTrue(toastIs(fragment, R.string.wipe_password_set_failed));
			assertFalse(dialog.isShowing());
		} finally {
			fragment.ioExecutor = before;
		}
	}

	@Test
	public void aFailedSaveShowsTheStoredValueAgain() throws Exception {
		SecurityFragment fragment = host(null, false, false, false);
		Field vmField = SecurityFragment.class.getDeclaredField("viewModel");
		vmField.setAccessible(true);
		SettingsViewModel vm = (SettingsViewModel) vmField.get(fragment);
		Field known = SettingsViewModel.class.getDeclaredField("settings");
		known.setAccessible(true);
		known.set(vm, new Settings());
		SettingsManager failing = mock(SettingsManager.class);
		doThrow(new DbException()).when(failing)
				.mergeSettings(any(Settings.class), anyString());
		setField(vm.settingsStore, "settingsManager", failing);
		setField(vm.settingsStore, "dbExecutor", (Executor) Runnable::run);

		CompoundButton exit =
				toggle(fragment, R.id.exit_on_lock_screen_switch);
		assertFalse(exit.isChecked());
		ShadowToast.reset();
		assertTrue(exit.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		assertTrue("the tap shows at once", exit.isChecked());
		PromptWait.settle();

		assertEquals(fragment.getString(R.string.settings_save_failed),
				ShadowToast.getTextOfLatestToast());
		assertFalse("the switch shows what is stored", exit.isChecked());
	}

	private static void setField(Object target, String name, Object value)
			throws Exception {
		Field f = SettingsStore.class.getDeclaredField(name);
		f.setAccessible(true);
		f.set(target, value);
	}
}
