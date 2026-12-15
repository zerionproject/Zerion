package com.professor.zerion.android.panic;

import android.app.Application;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicChoiceTest {

	private static final String CONNECTED = "org.example.connectedpanic";

	static {
		TestAndroidKeyStore.register();
	}

	public static class Host extends AppCompatActivity {

		@Override
		protected void onCreate(Bundle state) {
			setTheme(R.style.ZerionTheme);
			super.onCreate(state);
		}
	}

	public static class Responder extends PanicResponderActivity {

		static final List<String> signOuts = new ArrayList<>();

		@Override
		protected void signOut(boolean removeFromRecentApps,
				boolean deleteAccount) {
			signOuts.add(deleteAccount ? "purge" : "lock");
		}
	}

	private final Application app = RuntimeEnvironment.getApplication();

	@After
	public void forget() {
		prefs().edit()
				.remove(PanicPreferencesFragment.KEY_LOCK)
				.remove(PanicPreferencesFragment.KEY_PURGE)
				.remove(PanicSettingsStore.KEY_TRIGGER_PACKAGE)
				.remove(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC)
				.remove(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE)
				.commit();
	}

	@Test
	public void everyStoredCombinationIsShownAsThePanicAppActsOnIt() {
		boolean[] values = {false, true};
		for (boolean lock : values) {
			for (boolean purge : values) {
				store(lock, purge);
				PanicActions.Choice expected = purge
						? PanicActions.Choice.WIPE
						: lock ? PanicActions.Choice.SIGN_OUT : null;
				assertEquals(lock + "/" + purge, expected,
						PanicActions.configured(prefs()));
				PanicPreferencesFragment page = shown();
				assertEquals(lock + "/" + purge, expected,
						page.shownChoice());
				assertEquals(lock + "/" + purge, expected == null,
						page.isNoneChosenShown());
				assertEquals(lock + "/" + purge, purge
								? PanicActions.Choice.WIPE
								: PanicActions.Choice.SIGN_OUT,
						PanicActions.forButton(prefs()));
			}
		}
	}

	@Test
	public void everyCardStoresWhatEachTriggerReadsFromEveryStart() {
		boolean[] values = {false, true};
		for (boolean lock : values) {
			for (boolean purge : values) {
				store(lock, purge);
				PanicPreferencesFragment page = shown();
				click(page, R.id.sp_panic_sign_out_card);
				assertEquals("sign out true, delete false", stored());
				assertEquals(PanicActions.Choice.SIGN_OUT, page.shownChoice());
				assertMarks(page, true, false);
				assertEquals(signOuts("lock"), panicFromConnectedApp());

				store(lock, purge);
				page = shown();
				click(page, R.id.sp_panic_wipe_card);
				assertEquals("sign out true, delete true", stored());
				assertEquals(PanicActions.Choice.WIPE, page.shownChoice());
				assertMarks(page, false, true);
				assertEquals(signOuts("purge"), panicFromConnectedApp());
			}
		}
	}

	@Test
	public void theResponderActsOnEveryStoredCombinationAsBefore() {
		boolean[] values = {false, true};
		for (boolean lock : values) {
			for (boolean purge : values) {
				store(lock, purge);
				List<String> expected = purge ? signOuts("purge")
						: lock ? signOuts("lock") : new ArrayList<>();
				assertEquals(lock + "/" + purge, expected,
						panicFromConnectedApp());
			}
		}
	}

	@Test
	public void theCardsCanBeSetWithoutAPanicAppForTheButtonInSettings() {
		prefs().edit().remove(PanicSettingsStore.KEY_TRIGGER_PACKAGE)
				.commit();
		store(true, false);
		PanicPreferencesFragment page = shown();
		assertTrue(page.requireView()
				.findViewById(R.id.sp_panic_wipe_card).isEnabled());
		click(page, R.id.sp_panic_wipe_card);
		assertEquals("sign out true, delete true", stored());
		assertTrue(PanicActions.buttonWipes(prefs()));
	}

	@Test
	public void theCardsAreReadAsRadioButtons() {
		store(true, true);
		PanicPreferencesFragment page = shown();
		View wipe = page.requireView().findViewById(R.id.sp_panic_wipe_card);
		android.view.accessibility.AccessibilityNodeInfo info =
				wipe.createAccessibilityNodeInfo();
		assertEquals(android.widget.RadioButton.class.getName(),
				info.getClassName().toString());
		assertTrue(info.isCheckable());
		assertTrue(info.isChecked());
	}

	@Test
	public void usbPanicIsReachableAndShowsItsOwnScope() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		PanicPreferencesFragment page = shown();
		assertTrue(page.isUsbPanicShownOn());
		String summary = page.usbPanicSummary().toString();
		assertTrue(summary.equals(app.getString(R.string.sp_panic_usb_wipe))
				|| summary.equals(app.getString(
				R.string.hardened_mode_usb_panic_unavailable)));

		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false)
				.commit();
		page = shown();
		assertFalse(page.isUsbPanicShownOn());
		assertEquals(app.getString(R.string.sp_panic_usb_off),
				page.usbPanicSummary().toString());
	}

	@Test
	public void turningUsbPanicOnAsksFirstAndThenForTheScope() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false)
				.commit();
		PanicPreferencesFragment page = shown();
		ShadowDialog.reset();
		CompoundButton usb = page.requireView()
				.findViewById(R.id.sp_panic_usb_switch);
		usb.setPressed(true);
		usb.performClick();
		usb.setPressed(false);
		idle();
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertTrue(confirm instanceof AlertDialog);
		TextView message = confirm.findViewById(android.R.id.message);
		assertTrue(message.getText().toString().startsWith(
				app.getString(R.string.hardened_mode_usb_confirm_message)));
		assertFalse("nothing is stored before the scope is chosen",
				prefs().getBoolean(
						HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		((AlertDialog) confirm).getButton(AlertDialog.BUTTON_POSITIVE)
				.performClick();
		idle();
		Dialog scope = ShadowDialog.getLatestDialog();
		assertNotNull(scope);
		ViewGroup rows = scope.findViewById(R.id.sheetRows);
		assertEquals(2, rows.getChildCount());
		rows.getChildAt(0).performClick();
		idle();
		assertTrue(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
		assertEquals("sign out true, delete false", stored());
	}

	@Test
	public void turningUsbPanicOffStoresItOff() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		PanicPreferencesFragment page = shown();
		CompoundButton usb = page.requireView()
				.findViewById(R.id.sp_panic_usb_switch);
		usb.setPressed(true);
		usb.performClick();
		usb.setPressed(false);
		idle();
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true));
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
		assertFalse(page.isUsbPanicShownOn());
	}

	@Test
	public void anAccessibilityClickOnUsbPanicAsksFirstAndStoresNothingYet() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false)
				.commit();
		PanicPreferencesFragment page = shown();
		ShadowDialog.reset();
		CompoundButton usb = page.requireView()
				.findViewById(R.id.sp_panic_usb_switch);
		assertTrue(usb.performAccessibilityAction(
				android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
				null));
		idle();
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertTrue(confirm instanceof AlertDialog);
		assertTrue(confirm.isShowing());
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		((AlertDialog) confirm).getButton(AlertDialog.BUTTON_NEGATIVE)
				.performClick();
		idle();
		assertFalse(usb.isChecked());
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
	}

	@Test
	public void anAccessibilityClickTurnsUsbPanicOffForReal() {
		prefs().edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		PanicPreferencesFragment page = shown();
		CompoundButton usb = page.requireView()
				.findViewById(R.id.sp_panic_usb_switch);
		assertTrue(usb.isChecked());
		assertTrue(usb.performAccessibilityAction(
				android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
				null));
		idle();
		assertFalse(usb.isChecked());
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true));
		assertFalse(prefs().getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, true));
		assertEquals(app.getString(R.string.sp_panic_usb_off),
				page.usbPanicSummary().toString());
	}

	private static List<String> signOuts(String what) {
		List<String> out = new ArrayList<>();
		out.add(what);
		return out;
	}

	private List<String> panicFromConnectedApp() {
		PackageInfo info = new PackageInfo();
		info.packageName = CONNECTED;
		info.applicationInfo = new ApplicationInfo();
		info.applicationInfo.packageName = CONNECTED;
		info.signatures = new FDroidSignaturePin().getSignatures();
		shadowOf(app.getPackageManager()).installPackage(info);
		prefs().edit()
				.putString(PanicSettingsStore.KEY_TRIGGER_PACKAGE, CONNECTED)
				.commit();
		Responder.signOuts.clear();
		Intent trigger = new Intent(app, Responder.class);
		trigger.setAction("info.guardianproject.panic.action.TRIGGER");
		ActivityController<Responder> c =
				Robolectric.buildActivity(Responder.class, trigger);
		shadowOf(c.get()).setCallingActivity(
				new ComponentName(CONNECTED, CONNECTED + ".Trigger"));
		c.create();
		idle();
		return new ArrayList<>(Responder.signOuts);
	}

	private static void assertMarks(PanicPreferencesFragment page,
			boolean signOut, boolean wipe) {
		assertEquals(signOut, ((CompoundButton) page.requireView()
				.findViewById(R.id.sp_panic_sign_out_mark)).isChecked());
		assertEquals(wipe, ((CompoundButton) page.requireView()
				.findViewById(R.id.sp_panic_wipe_mark)).isChecked());
	}

	private void store(boolean lock, boolean purge) {
		prefs().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, lock)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, purge)
				.commit();
	}

	private String stored() {
		return "sign out " + prefs().getBoolean(
				PanicPreferencesFragment.KEY_LOCK, true) + ", delete "
				+ prefs().getBoolean(PanicPreferencesFragment.KEY_PURGE,
				false);
	}

	private SharedPreferences prefs() {
		return ((ZerionApplication) app).getApplicationComponent()
				.uiPreferences();
	}

	private static void click(PanicPreferencesFragment page, int id) {
		page.requireView().findViewById(id).performClick();
		idle();
	}

	private PanicPreferencesFragment shown() {
		Host host = Robolectric.buildActivity(Host.class).setup().get();
		PanicPreferencesFragment page = new PanicPreferencesFragment();
		host.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, page).commitNow();
		idle();
		return page;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
