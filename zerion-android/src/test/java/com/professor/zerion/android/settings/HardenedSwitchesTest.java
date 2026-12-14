package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HardenedSwitchesTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void eachSwitchStoresOnlyItsOwnOption() {
		SecurityFragment fragment = host();
		press(fragment, R.id.st_hardened_boot_switch);
		assertEquals("boot true, tamper false, usb false, wipe false",
				stored(fragment));
		press(fragment, R.id.st_hardened_tamper_switch);
		assertEquals("boot true, tamper true, usb false, wipe false",
				stored(fragment));
		press(fragment, R.id.st_hardened_boot_switch);
		assertEquals("boot false, tamper true, usb false, wipe false",
				stored(fragment));
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void theOtherSwitchesLeaveTheUsbPanicScopeAsChosen() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC,
						true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		SecurityFragment fragment = host();
		press(fragment, R.id.st_hardened_tamper_switch);
		press(fragment, R.id.st_hardened_boot_switch);
		assertEquals("boot true, tamper true, usb true, wipe true",
				stored(fragment));
	}

	@Test
	public void usbPanicIsStoredOnlyAfterTheWarningAndTheScope() {
		SecurityFragment fragment = host();
		AlertDialog confirm = askForUsbPanic(fragment);
		assertTrue(SecureDialogs.isProtected(confirm.getWindow()));
		assertEquals("boot false, tamper false, usb false, wipe false",
				stored(fragment));
		confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		Dialog scope = ShadowDialog.getLatestDialog();
		assertTrue(scope != confirm);
		assertTrue(scope.isShowing());
		assertEquals("boot false, tamper false, usb false, wipe false",
				stored(fragment));
		ViewGroup rows = scope.findViewById(R.id.sheetRows);
		assertEquals(2, rows.getChildCount());
		assertEquals(fragment.getString(
						R.string.hardened_mode_usb_scope_wipe),
				label(rows.getChildAt(1)));
		rows.getChildAt(1).performClick();
		idle();
		assertEquals("boot false, tamper false, usb true, wipe true",
				stored(fragment));
		assertTrue(toggle(fragment, R.id.st_hardened_usb_switch).isChecked());
	}

	@Test
	public void theSignOutScopeStoresUsbPanicWithoutErasing() {
		SecurityFragment fragment = host();
		AlertDialog confirm = askForUsbPanic(fragment);
		confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		Dialog scope = ShadowDialog.getLatestDialog();
		ViewGroup rows = scope.findViewById(R.id.sheetRows);
		assertEquals(fragment.getString(
						R.string.hardened_mode_usb_scope_signout),
				label(rows.getChildAt(0)));
		rows.getChildAt(0).performClick();
		idle();
		assertEquals("boot false, tamper false, usb true, wipe false",
				stored(fragment));
	}

	@Test
	public void cancellingTheWarningLeavesUsbPanicOff() {
		SecurityFragment fragment = host();
		AlertDialog confirm = askForUsbPanic(fragment);
		confirm.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertEquals("boot false, tamper false, usb false, wipe false",
				stored(fragment));
		assertFalse(toggle(fragment, R.id.st_hardened_usb_switch).isChecked());
	}

	@Test
	public void closingTheScopeChoiceLeavesUsbPanicOff() {
		SecurityFragment fragment = host();
		AlertDialog confirm = askForUsbPanic(fragment);
		confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		Dialog scope = ShadowDialog.getLatestDialog();
		assertTrue(scope != confirm);
		scope.cancel();
		idle();
		assertEquals("boot false, tamper false, usb false, wipe false",
				stored(fragment));
		assertFalse(toggle(fragment, R.id.st_hardened_usb_switch).isChecked());
	}

	@Test
	public void turningUsbPanicOffClearsTheScopeWithoutAsking() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC,
						true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		SecurityFragment fragment = host();
		assertTrue(toggle(fragment, R.id.st_hardened_usb_switch).isChecked());
		ShadowDialog.reset();
		press(fragment, R.id.st_hardened_usb_switch);
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals("boot false, tamper false, usb false, wipe false",
				stored(fragment));
	}

	@Test
	public void theHeaderCountsTheOptionsThatAreOn() {
		SecurityFragment fragment = host();
		TextView chip = fragment.requireActivity()
				.findViewById(R.id.st_header_chip);
		assertEquals(View.VISIBLE, chip.getVisibility());
		assertEquals(fragment.getString(
						R.string.hardened_mode_summary_format, 0),
				chip.getText().toString());
		press(fragment, R.id.st_hardened_boot_switch);
		press(fragment, R.id.st_hardened_tamper_switch);
		assertEquals(fragment.getString(
						R.string.hardened_mode_summary_format, 2),
				chip.getText().toString());
	}

	private static AlertDialog askForUsbPanic(SecurityFragment fragment) {
		ShadowDialog.reset();
		press(fragment, R.id.st_hardened_usb_switch);
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertNotNull(confirm);
		assertTrue(confirm.isShowing());
		TextView message = confirm.findViewById(android.R.id.message);
		assertEquals(fragment.getString(
						R.string.hardened_mode_usb_confirm_message),
				message.getText().toString());
		return (AlertDialog) confirm;
	}

	private static String label(View row) {
		TextView text = row.findViewById(R.id.actionLabel);
		return text.getText().toString();
	}

	private static CompoundButton toggle(SecurityFragment fragment, int id) {
		return fragment.requireView().findViewById(id);
	}

	private static void press(SecurityFragment fragment, int id) {
		CompoundButton toggle = toggle(fragment, id);
		toggle.setPressed(true);
		toggle.performClick();
		toggle.setPressed(false);
		idle();
	}

	private static String stored(SecurityFragment fragment) {
		SharedPreferences p = fragment.uiPrefs;
		return "boot " + p.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_BOOT, false)
				+ ", tamper " + p.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false)
				+ ", usb " + p.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false)
				+ ", wipe " + p.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false);
	}

	private static SharedPreferences prefs() {
		return ((ZerionApplication) RuntimeEnvironment.getApplication())
				.getApplicationComponent().uiPreferences();
	}

	private static SecurityFragment host() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment fragment = new SecurityFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		idle();
		return fragment;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
