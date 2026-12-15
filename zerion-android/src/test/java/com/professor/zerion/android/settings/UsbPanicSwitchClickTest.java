package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CompoundButton;

import com.professor.zerion.R;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class UsbPanicSwitchClickTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void anAccessibilityClickOnSecurityAsksFirstAndStoresNothingYet() {
		SecurityFragment fragment = host(false, false);
		CompoundButton usb = usb(fragment);
		ShadowDialog.reset();
		assertTrue(usb.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		idle();
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertTrue(confirm instanceof AlertDialog);
		assertTrue(confirm.isShowing());
		assertFalse(fragment.uiPrefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		((AlertDialog) confirm).getButton(AlertDialog.BUTTON_NEGATIVE)
				.performClick();
		idle();
		assertFalse(usb.isChecked());
		assertFalse(fragment.uiPrefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
	}

	@Test
	public void anAccessibilityClickOnSecurityTurnsUsbPanicOffForReal() {
		SecurityFragment fragment = host(true, true);
		CompoundButton usb = usb(fragment);
		assertTrue(usb.isChecked());
		assertTrue(usb.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		idle();
		assertFalse(usb.isChecked());
		assertFalse(fragment.uiPrefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true));
		assertFalse(fragment.uiPrefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
	}

	@Test
	public void showingTheStoredStateAsksNothing() {
		SecurityFragment fragment = host(true, false);
		ShadowDialog.reset();
		fragment.onResume();
		idle();
		assertTrue(usb(fragment).isChecked());
		assertFalse(ShadowDialog.getLatestDialog() != null
				&& ShadowDialog.getLatestDialog().isShowing());
	}

	private static CompoundButton usb(SecurityFragment fragment) {
		return fragment.requireView().findViewById(R.id.st_hardened_usb_switch);
	}

	private static SecurityFragment host(boolean on, boolean wipe) {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment fragment = new SecurityFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		idle();
		fragment.uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, on)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						wipe)
				.commit();
		fragment.onResume();
		idle();
		return fragment;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
