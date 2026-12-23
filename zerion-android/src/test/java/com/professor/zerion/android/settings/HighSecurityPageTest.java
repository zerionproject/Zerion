package com.professor.zerion.android.settings;

import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.login.BruteForceProtection;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.settings.HighSecurity.Item;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.plugin.TorConstants;

import java.util.Collections;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static com.professor.zerion.android.settings.SettingsViewModel.TOR_NAMESPACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HighSecurityPageTest {

	static {
		TestAndroidKeyStore.register();
	}

	private Application app;
	private MemorySettings database;
	private SharedPreferences device;
	private SharedPreferences profile;
	private BruteForceProtection erase;
	private boolean tamperPasses = true;
	private boolean screenLock = true;

	@Before
	public void setUp() {
		app = RuntimeEnvironment.getApplication();
		database = new MemorySettings();
		device = app.getSharedPreferences("hs-page-device",
				Context.MODE_PRIVATE);
		profile = app.getSharedPreferences("hs-page-profile",
				Context.MODE_PRIVATE);
		erase = new BruteForceProtection(app.getSharedPreferences(
				"hs-page-secure", Context.MODE_PRIVATE),
				mock(AccountManager.class));
		ShadowDialog.reset();
	}

	private HighSecurityStores stores() {
		return new HighSecurityStores(database, device, profile);
	}

	@Test
	public void turningOnAsksFirstAndListsTheChanges() {
		HighSecurityFragment page = host();
		CompoundButton toggle = view(page, R.id.hs_switch);
		assertTrue(toggle.isEnabled());
		assertFalse(toggle.isChecked());
		assertEquals(page.getString(R.string.hs_status_off),
				text(page, R.id.hs_status));

		press(toggle);
		AlertDialog confirm = latestDialog();
		assertTrue(SecureDialogs.isProtected(confirm.getWindow()));
		String message = message(confirm);
		assertTrue(message, message.startsWith(
				page.getString(R.string.hs_confirm_on_intro)));
		assertTrue(message, message.contains(page.getString(
				R.string.hs_value_line, page.getString(R.string.cover_traffic_title),
				page.getString(R.string.st_value_on))));
		assertTrue(message, message.contains(page.getString(
				R.string.hs_confirm_on_cover)));
		assertTrue(message, message.contains(page.getString(
				R.string.hs_confirm_on_sign_out)));
		assertTrue(toggle.isChecked());
		assertNull(database.get(SETTINGS_NAMESPACE, HighSecurity.PREF_ON));

		confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		assertTrue(toggle.isChecked());
		assertEquals(page.getString(R.string.hs_status_on),
				text(page, R.id.hs_status));
		assertEquals("true", database.get(TOR_NAMESPACE,
				TorConstants.PREF_TOR_COVER_TRAFFIC));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false));
		assertFalse(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, true));
		assertEquals(View.GONE, view(page, R.id.hs_reapply).getVisibility());
	}

	@Test
	public void cancellingTheQuestionChangesNothing() {
		HighSecurityFragment page = host();
		CompoundButton toggle = view(page, R.id.hs_switch);
		press(toggle);
		latestDialog().getButton(DialogInterface.BUTTON_NEGATIVE)
				.performClick();
		idle();
		assertFalse(toggle.isChecked());
		assertNull(database.get(SETTINGS_NAMESPACE, HighSecurity.PREF_ON));
		assertTrue(device.getAll().isEmpty());
		assertTrue(profile.getAll().isEmpty());
	}

	@Test
	public void turningOffAsksWhetherToRestoreAndRestores() {
		device.edit().putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION,
				false).commit();
		stores().turnOn(Collections.emptySet());
		HighSecurityFragment page = host();
		CompoundButton toggle = view(page, R.id.hs_switch);
		assertTrue(toggle.isChecked());

		press(toggle);
		AlertDialog ask = latestDialog();
		assertEquals(page.getString(R.string.hs_off_restore),
				ask.getButton(DialogInterface.BUTTON_POSITIVE).getText()
						.toString());
		assertEquals(page.getString(R.string.hs_off_keep),
				ask.getButton(DialogInterface.BUTTON_NEGATIVE).getText()
						.toString());
		assertFalse(toggle.isChecked());
		String message = message(ask);
		assertTrue(message, message.contains(page.getString(
				R.string.hs_off_changes)));
		assertTrue(message, message.contains(page.getString(
				R.string.hs_value_line,
				page.getString(R.string.pref_screenshot_protection_title),
				page.getString(R.string.off))));
		assertTrue(message, message.contains(page.getString(
				R.string.hs_off_phone_wide)));
		assertFalse(message, message.contains(page.getString(
				R.string.hs_off_kept)));
		ask.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();

		assertFalse(toggle.isChecked());
		assertFalse(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, true));
		assertTrue(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, false));
		assertEquals("false", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT));
	}

	@Test
	public void keepLeavesTheSettingsStrict() {
		stores().turnOn(Collections.emptySet());
		HighSecurityFragment page = host();
		CompoundButton toggle = view(page, R.id.hs_switch);
		press(toggle);
		latestDialog().getButton(DialogInterface.BUTTON_NEGATIVE)
				.performClick();
		idle();
		assertFalse(toggle.isChecked());
		assertEquals("true", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT));
		assertFalse(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, true));
	}

	@Test
	public void cancellingTheRestoreQuestionLeavesItOn() {
		stores().turnOn(Collections.emptySet());
		HighSecurityFragment page = host();
		CompoundButton toggle = view(page, R.id.hs_switch);
		press(toggle);
		latestDialog().getButton(DialogInterface.BUTTON_NEUTRAL)
				.performClick();
		idle();
		assertTrue(toggle.isChecked());
		assertEquals("true", database.get(SETTINGS_NAMESPACE,
				HighSecurity.PREF_ON));
	}

	@Test
	public void aSettingLoosenedByHandShowsAsChangedAndCanBeMadeStrict() {
		stores().turnOn(Collections.emptySet());
		device.edit().putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION,
				false).commit();
		HighSecurityFragment page = host();
		assertTrue(((CompoundButton) view(page, R.id.hs_switch)).isChecked());
		assertEquals(page.getString(R.string.hs_status_changed),
				text(page, R.id.hs_status));
		assertEquals(page.getResources().getQuantityString(
						R.plurals.hs_status_changed_detail, 1, 1),
				text(page, R.id.hs_status_detail));
		TextView note = row(page, Item.SCREENSHOTS)
				.findViewById(R.id.hs_item_note);
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals(page.getString(R.string.hs_note_changed),
				note.getText().toString());
		assertEquals(View.GONE, row(page, Item.TYPING)
				.findViewById(R.id.hs_item_note).getVisibility());
		TextView chip = page.requireActivity().findViewById(R.id.st_header_chip);
		assertEquals(page.getString(R.string.hs_status_changed),
				chip.getText().toString());

		View reapply = view(page, R.id.hs_reapply);
		assertEquals(View.VISIBLE, reapply.getVisibility());
		reapply.performClick();
		idle();
		AlertDialog again = latestDialog();
		assertTrue(message(again).contains(page.getString(
				R.string.hs_value_line,
				page.getString(R.string.pref_screenshot_protection_title),
				page.getString(R.string.st_value_on))));
		again.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		assertTrue(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, false));
		assertEquals(page.getString(R.string.hs_status_on),
				text(page, R.id.hs_status));
		assertEquals(View.GONE, note.getVisibility());
	}

	@Test
	public void aCheckThisPhoneFailsIsShownAsNotUsed() {
		tamperPasses = false;
		HighSecurityFragment page = host();
		press(view(page, R.id.hs_switch));
		AlertDialog confirm = latestDialog();
		assertFalse(message(confirm).contains(
				page.getString(R.string.hardened_mode_tamper_label)));
		confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false));
		assertEquals(page.getString(R.string.hs_status_on_limited),
				text(page, R.id.hs_status));
		assertEquals(page.getString(R.string.hs_status_on_limited_detail),
				text(page, R.id.hs_status_detail));
		TextView note = row(page, Item.TAMPER_CHECK)
				.findViewById(R.id.hs_item_note);
		assertEquals(page.getString(R.string.hs_note_not_used),
				note.getText().toString());
		TextView chip = page.requireActivity().findViewById(R.id.st_header_chip);
		assertEquals(page.getString(R.string.hs_status_on_limited),
				chip.getText().toString());
	}

	@Test
	public void withoutAScreenLockTheLockRowsSayWhyAndItIsNotShownAsFullyOn() {
		screenLock = false;
		stores().turnOn(Collections.emptySet());
		HighSecurityFragment page = host();
		assertEquals(page.getString(R.string.hs_status_on_limited),
				text(page, R.id.hs_status));
		for (Item item : new Item[] {Item.APP_LOCK, Item.SIGN_OUT_ON_TIMEOUT}) {
			TextView note = row(page, item).findViewById(R.id.hs_item_note);
			assertEquals(item.name(), View.VISIBLE, note.getVisibility());
			assertEquals(item.name(),
					page.getString(R.string.hs_note_needs_screen_lock),
					note.getText().toString());
		}
	}

	@Test
	public void restoreListsWhatChangesAndLeavesWhatYouChangedYourself()
			throws Exception {
		org.zerionproject.core.api.settings.Settings lock =
				new org.zerionproject.core.api.settings.Settings();
		lock.putInt(SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT, 60);
		database.mergeSettings(lock, SETTINGS_NAMESPACE);
		stores().turnOn(Collections.emptySet());
		lock.putInt(SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT, 1);
		database.mergeSettings(lock, SETTINGS_NAMESPACE);
		HighSecurityFragment page = host();
		press(view(page, R.id.hs_switch));
		AlertDialog ask = latestDialog();
		String message = message(ask);
		assertTrue(message, message.contains(page.getString(
				R.string.hs_off_kept)));
		assertTrue(message, message.contains("\u2022 " + page.getString(
				R.string.pref_lock_timeout_title)));
		assertTrue(message, message.contains(page.getString(
				R.string.hs_value_line, page.getString(R.string.pref_lock_title),
				page.getString(R.string.off))));
		ask.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals("1", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT));
		assertEquals("false", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK));
	}

	@Test
	public void aRestoreThatCouldNotBeSavedIsNotShownAsChangedByHand() {
		stores().turnOn(Collections.emptySet());
		HighSecurityFragment page = host();
		database.failingWrites = true;
		press(view(page, R.id.hs_switch));
		latestDialog().getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		idle();
		TextView note = row(page, Item.TYPING).findViewById(R.id.hs_item_note);
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals(page.getString(R.string.hs_note_not_saved),
				note.getText().toString());
		assertTrue(((CompoundButton) view(page, R.id.hs_switch)).isChecked());
	}

	@Test
	public void theEraseOptionsStartOffAndStayOffWhenTurningOn() {
		HighSecurityFragment page = host();
		assertFalse(((CompoundButton) view(page,
				R.id.hs_erase_passwords_switch)).isChecked());
		assertFalse(((CompoundButton) view(page,
				R.id.hs_erase_usb_switch)).isChecked());
		assertFalse(((CompoundButton) view(page,
				R.id.hs_disappearing_switch)).isChecked());
		press(view(page, R.id.hs_switch));
		latestDialog().getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		idle();
		assertFalse(((CompoundButton) view(page,
				R.id.hs_erase_passwords_switch)).isChecked());
		assertFalse(((CompoundButton) view(page,
				R.id.hs_erase_usb_switch)).isChecked());
		assertFalse(((CompoundButton) view(page,
				R.id.hs_disappearing_switch)).isChecked());
		assertFalse(erase.isWipeOnRepeatedFailures());
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));
		assertFalse(profile.contains(HighSecurityFragment.PREF_DEFAULT_TIMER));
	}

	@Test
	public void erasingOverUsbIsStoredOnlyAfterAWarning() {
		HighSecurityFragment page = host();
		CompoundButton usb = view(page, R.id.hs_erase_usb_switch);
		press(usb);
		AlertDialog warning = latestDialog();
		assertEquals(page.getString(R.string.hs_erase_usb_confirm_message),
				message(warning));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));
		warning.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertFalse(usb.isChecked());
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));

		press(usb);
		latestDialog().getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		idle();
		assertTrue(usb.isChecked());
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));

		press(usb);
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
	}

	@Test
	public void turningErasingOverUsbOffKeepsASignOutYouTurnedOnYourself() {
		device.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		HighSecurityFragment page = host();
		CompoundButton usb = view(page, R.id.hs_erase_usb_switch);
		assertTrue(usb.isChecked());
		press(usb);
		assertFalse(usb.isChecked());
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertNull(database.get(SETTINGS_NAMESPACE, HighSecurity.PREF_ON));
	}

	@Test
	public void turningErasingOverUsbOffKeepsTheSignOutOfHighSecurity() {
		stores().turnOn(Collections.emptySet());
		device.edit().putBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true)
				.commit();
		HighSecurityFragment page = host();
		CompoundButton usb = view(page, R.id.hs_erase_usb_switch);
		assertTrue(usb.isChecked());
		press(usb);
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertEquals(page.getString(R.string.hs_status_on),
				text(page, R.id.hs_status));
	}

	@Test
	public void unreadableSettingsAreNeverShownAsOn() {
		database.failing = true;
		HighSecurityFragment page = host();
		CompoundButton toggle = view(page, R.id.hs_switch);
		assertFalse(toggle.isEnabled());
		assertFalse(toggle.isChecked());
		assertEquals(page.getString(R.string.hs_status_unknown),
				text(page, R.id.hs_status_detail));
	}

	@Test
	public void theSecurityPageRowShowsTheStateAndOpensThePage() {
		stores().turnOn(Collections.emptySet());
		device.edit().putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION,
				false).commit();
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment security = new SecurityFragment();
		security.highSecurityStores = stores();
		security.highSecurityExecutor = Runnable::run;
		activity.getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, security).commitNow();
		idle();
		TextView value = security.requireView().findViewById(R.id.hs_value);
		assertEquals(activity.getString(R.string.hs_status_changed),
				value.getText().toString());

		security.requireView().findViewById(R.id.hs_card).performClick();
		idle();
		Fragment shown = activity.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer);
		assertTrue(shown instanceof HighSecurityFragment);
		assertEquals(activity.getString(R.string.hs_title),
				((TextView) activity.findViewById(R.id.st_header_title))
						.getText().toString());
	}

	private static AccountManager signedInAccount() {
		AccountManager account = mock(AccountManager.class);
		org.mockito.Mockito.when(account.hasDatabaseKey()).thenReturn(true);
		org.mockito.Mockito.when(account.accountExists()).thenReturn(true);
		return account;
	}

	private static String titleOf(AlertDialog dialog) {
		TextView title = dialog.getWindow().getDecorView()
				.findViewById(androidx.appcompat.R.id.alertTitle);
		assertNotNull(title);
		return title.getText().toString();
	}

	private static void answerPassword(AlertDialog prompt) {
		android.widget.EditText field = firstField(
				prompt.getWindow().getDecorView());
		assertNotNull(field);
		field.setText("the account password");
		prompt.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
	}

	private static android.widget.EditText firstField(View v) {
		if (v instanceof android.widget.EditText) {
			return (android.widget.EditText) v;
		}
		if (v instanceof android.view.ViewGroup) {
			android.view.ViewGroup g = (android.view.ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				android.widget.EditText e = firstField(g.getChildAt(i));
				if (e != null) return e;
			}
		}
		return null;
	}

	@Test
	public void turningOnAsksForTheAccountPasswordFirst() throws Exception {
		HighSecurityFragment page = host();
		page.accountManager = signedInAccount();
		CompoundButton toggle = view(page, R.id.hs_switch);
		ShadowDialog.reset();
		press(toggle);
		AlertDialog prompt = latestDialog();
		assertEquals(page.getString(
				R.string.settings_password_required_title), titleOf(prompt));
		prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertFalse(toggle.isChecked());
		assertFalse(stores().read().on());

		press(toggle);
		answerPassword(latestDialog());
		AlertDialog confirm = latestDialog();
		assertEquals(page.getString(R.string.hs_confirm_on_title),
				titleOf(confirm));
		assertFalse(stores().read().on());
	}

	@Test
	public void turningOffAsksForTheAccountPasswordFirst() throws Exception {
		stores().turnOn(java.util.Collections.emptySet());
		HighSecurityFragment page = host();
		page.accountManager = signedInAccount();
		CompoundButton toggle = view(page, R.id.hs_switch);
		assertTrue(toggle.isChecked());
		ShadowDialog.reset();
		press(toggle);
		AlertDialog prompt = latestDialog();
		assertEquals(page.getString(
				R.string.settings_password_required_title), titleOf(prompt));
		prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertTrue(toggle.isChecked());
		assertTrue(stores().read().on());

		press(toggle);
		answerPassword(latestDialog());
		AlertDialog ask = latestDialog();
		assertEquals(page.getString(R.string.hs_off_title), titleOf(ask));
		assertTrue(stores().read().on());
	}

	@Test
	public void theEraseOnUsbSwitchAsksForTheAccountPasswordFirst() {
		HighSecurityFragment page = host();
		page.accountManager = signedInAccount();
		CompoundButton toggle = view(page, R.id.hs_erase_usb_switch);
		ShadowDialog.reset();
		press(toggle);
		AlertDialog prompt = latestDialog();
		assertEquals(page.getString(
				R.string.settings_password_required_title), titleOf(prompt));
		prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertFalse(toggle.isChecked());
		assertFalse(UsbPanicSwitch.isOn(device));

		press(toggle);
		answerPassword(latestDialog());
		assertEquals(page.getString(R.string.hs_erase_usb_confirm_title),
				titleOf(latestDialog()));
		assertFalse(UsbPanicSwitch.isOn(device));
	}

	private HighSecurityFragment host() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		HighSecurityFragment page = new HighSecurityFragment();
		page.stores = stores();
		page.background = Runnable::run;
		page.io = Runnable::run;
		page.bruteForce = erase;
		page.accountManager = mock(AccountManager.class);
		page.checks = new HighSecurityFragment.Checks() {
			@Override
			public boolean tamperCheckPasses() {
				return tamperPasses;
			}

			@Override
			public boolean hasScreenLock() {
				return screenLock;
			}

			@Override
			public boolean usbConnected() {
				return false;
			}

			@Override
			public boolean usbPanicFailed() {
				return false;
			}
		};
		activity.getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, page).commitNow();
		idle();
		return page;
	}

	private static View row(HighSecurityFragment page, Item item) {
		String title = page.getString(HighSecurityFragment.titleOf(item));
		android.view.ViewGroup list = page.requireView()
				.findViewById(R.id.hs_items);
		for (int i = 0; i < list.getChildCount(); i++) {
			View child = list.getChildAt(i);
			TextView t = child.findViewById(R.id.hs_item_title);
			if (t != null && title.equals(t.getText().toString())) return child;
		}
		throw new AssertionError(item.name());
	}

	private static <T extends View> T view(HighSecurityFragment page, int id) {
		T v = page.requireView().findViewById(id);
		assertNotNull(v);
		return v;
	}

	private static String text(HighSecurityFragment page, int id) {
		return ((TextView) view(page, id)).getText().toString();
	}

	private static void press(CompoundButton toggle) {
		toggle.setPressed(true);
		toggle.performClick();
		toggle.setPressed(false);
		idle();
	}

	private static AlertDialog latestDialog() {
		Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull(d);
		assertTrue(d.isShowing());
		return (AlertDialog) d;
	}

	private static String message(AlertDialog dialog) {
		TextView m = dialog.findViewById(android.R.id.message);
		assertNotNull(m);
		return m.getText().toString();
	}

	private static void idle() {
		PromptWait.settle();
	}
}
