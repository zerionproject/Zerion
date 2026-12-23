package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.Context;
import android.os.Looper;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.AntiForensics;
import com.professor.zerion.android.security.HardenedModeEvaluator;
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
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class UsbPanicConnectedWarningTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theWarningIsAddedOnlyWhileADataConnectionIsActive() {
		Context ctx = RuntimeEnvironment.getApplication();
		String base = ctx.getString(R.string.hardened_mode_usb_confirm_message);
		String warning =
				ctx.getString(R.string.hardened_mode_usb_connected_warning);
		assertEquals(base, SecurityFragment.usbConfirmMessage(ctx, false));
		assertEquals(base + "\n\n" + warning,
				SecurityFragment.usbConfirmMessage(ctx, true));
	}

	@Test
	public void enablingUsbPanicWhileConnectedWarnsBeforeTheScopeIsChosen() {
		SecurityFragment fragment = host(true);
		String warning = fragment.requireContext()
				.getString(R.string.hardened_mode_usb_connected_warning);
		assertTrue(confirmMessage(fragment).contains(warning));
		assertFalse("nothing is stored before the scope is chosen",
				fragment.uiPrefs.getBoolean(
						HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
	}

	@Test
	public void enablingUsbPanicWithoutAConnectionShowsNoWarning() {
		SecurityFragment fragment = host(false);
		String warning = fragment.requireContext()
				.getString(R.string.hardened_mode_usb_connected_warning);
		assertFalse(confirmMessage(fragment).contains(warning));
	}

	@Test
	public void theScopeChoiceRepeatsThatAComputerIsConnectedNow() {
		assertEquals("A computer is connected by USB right now. USB panic "
						+ "will act as soon as you turn it on.",
				scopeSubtitle(host(true)));
	}

	@Test
	public void theScopeChoiceSaysNothingExtraWithoutAConnection() {
		assertEquals("", scopeSubtitle(host(false)));
	}

	private static String scopeSubtitle(SecurityFragment fragment) {
		confirmMessage(fragment);
		AlertDialog confirm = (AlertDialog) ShadowDialog.getLatestDialog();
		confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
				.performClick();
		idle();
		Dialog scope = ShadowDialog.getLatestDialog();
		assertTrue(scope != confirm);
		assertTrue(scope.isShowing());
		assertFalse("nothing is stored before a scope is chosen",
				fragment.uiPrefs.getBoolean(
						HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		TextView subtitle = scope.findViewById(R.id.sheetSubtitle);
		assertNotNull(subtitle);
		return subtitle.getVisibility() == android.view.View.VISIBLE
				? subtitle.getText().toString() : "";
	}

	private static SecurityFragment host(boolean connected) {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment fragment = new SecurityFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		idle();
		fragment.uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false)
				.commit();
		fragment.antiForensics = new AntiForensics(activity) {
			@Override
			public boolean isDataTransferActive() {
				return connected;
			}
		};
		return fragment;
	}

	private static String confirmMessage(SecurityFragment fragment) {
		ShadowDialog.reset();
		CompoundButton usb = fragment.requireView()
				.findViewById(R.id.st_hardened_usb_switch);
		usb.setPressed(true);
		usb.performClick();
		usb.setPressed(false);
		idle();
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertNotNull(confirm);
		assertTrue(confirm instanceof AlertDialog);
		TextView message = confirm.findViewById(android.R.id.message);
		assertNotNull(message);
		return message.getText().toString();
	}

	private static void idle() {
		PromptWait.settle();
	}
}
