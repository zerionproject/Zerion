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
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.settings.SettingsActivity;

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

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicStatesTest {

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

	public static class Settings extends SettingsActivity {

		final List<String> panics = new ArrayList<>();

		@Override
		protected void signOut(boolean removeFromRecentApps,
				boolean deleteAccount) {
			panics.add(deleteAccount ? "purge" : "lock");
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
				.commit();
	}

	@Test
	public void signOutStoredWithoutWipe() {
		check(true, false, R.string.sp_panic_sign_out_title,
				R.string.sp_panic_hold_sign_out, "lock", "lock",
				PanicActions.Choice.SIGN_OUT, false);
	}

	@Test
	public void wipeStored() {
		check(true, true, R.string.sp_panic_wipe_title, R.string.sp_panic_hold_wipe,
				"purge", "purge", PanicActions.Choice.WIPE, false);
	}

	@Test
	public void wipeStoredWithoutSignOut() {
		check(false, true, R.string.sp_panic_wipe_title, R.string.sp_panic_hold_wipe,
				"purge", "purge", PanicActions.Choice.WIPE, false);
	}

	@Test
	public void nothingStoredFromAnOlderVersion() {
		check(false, false, R.string.sp_panic_sign_out_title,
				R.string.sp_panic_hold_sign_out, "lock", null,
				null, true);
	}

	private void check(boolean lock, boolean purge, int row,
			int subtitle, String button, String trigger,
			PanicActions.Choice card, boolean noneChosenLine) {
		store(lock, purge);
		Settings settings = Robolectric.buildActivity(Settings.class)
				.setup().get();
		idle();
		assertEquals(app.getString(row), ((TextView) settings.findViewById(
				R.id.sp_panic_value)).getText().toString());
		assertEquals(app.getString(subtitle), ((TextView) settings.findViewById(
				R.id.sp_header_panic_subtitle)).getText().toString());
		ShadowDialog.reset();
		View panic = settings.findViewById(R.id.sp_header_panic_button);
		assertTrue(panic.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		View confirm = sheet.findViewById(R.id.sheetDanger);
		if (confirm.getVisibility() != View.VISIBLE) {
			confirm = sheet.findViewById(R.id.sheetPrimary);
		}
		confirm.performClick();
		idle();
		assertEquals(listOf(button), settings.panics);

		store(lock, purge);
		assertEquals(listOf(trigger), panicFromConnectedApp());

		store(lock, purge);
		PanicPreferencesFragment page = shown();
		assertEquals(card, page.shownChoice());
		assertEquals(noneChosenLine, page.isNoneChosenShown());
	}

	private static List<String> listOf(String what) {
		List<String> out = new ArrayList<>();
		if (what != null) out.add(what);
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

	private void store(boolean lock, boolean purge) {
		prefs().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, lock)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, purge)
				.commit();
	}

	private SharedPreferences prefs() {
		return ((ZerionApplication) app).getApplicationComponent()
				.uiPreferences();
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
