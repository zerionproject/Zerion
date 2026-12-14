package com.professor.zerion.android.panic;

import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import info.guardianproject.panic.Panic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicPageTest {

	private static final String PANIC_APP = "org.example.panic";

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

	private final Application app = RuntimeEnvironment.getApplication();

	@Test
	public void turningSignOutOffAlsoTurnsDeleteOff() {
		connectPanicApp();
		prefs().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, true)
				.commit();
		PanicPreferencesFragment page = shown();
		assertTrue(page.isSignOutChecked());
		assertTrue(page.isDeleteChecked());
		press(page, R.id.st_panic_lock_switch);
		assertEquals("sign out false, delete false", stored());
		assertFalse(page.isDeleteChecked());
	}

	@Test
	public void turningDeleteOnAlsoTurnsSignOutOn() {
		connectPanicApp();
		prefs().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, false)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, false)
				.commit();
		PanicPreferencesFragment page = shown();
		press(page, R.id.st_panic_purge_switch);
		assertEquals("sign out true, delete true", stored());
		assertTrue(page.isSignOutChecked());
	}

	@Test
	public void theSwitchesStartAsThePanicResponderReadsThem() {
		connectPanicApp();
		PanicPreferencesFragment page = shown();
		assertTrue(page.isSignOutChecked());
		assertFalse(page.isDeleteChecked());
	}

	@Test
	public void withoutAPanicAppTheHintIsShownAndNothingCanBeSet() {
		PanicPreferencesFragment page = shown();
		TextView hint = page.requireView()
				.findViewById(R.id.st_panic_app_hint);
		assertEquals(View.VISIBLE, hint.getVisibility());
		assertEquals(app.getString(R.string.panic_app_none_installed),
				hint.getText().toString());
		TextView name = page.requireView()
				.findViewById(R.id.st_panic_app_name);
		assertEquals(app.getString(R.string.panic_app_setting_summary),
				name.getText().toString());
		assertFalse(page.isSignOutEnabled());
		assertFalse(page.isDeleteEnabled());
	}

	@Test
	public void choosingNoAppDisconnectsAndTurnsDeleteOff() {
		connectPanicApp();
		prefs().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, true)
				.commit();
		PanicPreferencesFragment page = shown();
		ViewGroup rows = chooserRows(page);
		assertEquals(app.getString(R.string.panic_app_setting_none),
				label(rows.getChildAt(0)));
		rows.getChildAt(0).performClick();
		idle();
		assertNull(new PanicSettingsStore(prefs()).getTriggerPackageName());
		assertEquals("sign out true, delete false", stored());
		assertFalse(page.isDeleteEnabled());
		assertFalse(page.isSignOutEnabled());
		assertEquals(app.getString(R.string.st_panic_signout_needs_app),
				page.signOutSummary().toString());
	}

	@Test
	public void anInstalledPanicAppCanBeChosen() {
		installPanicApp();
		ResolveInfo trigger = new ResolveInfo();
		trigger.activityInfo = new ActivityInfo();
		trigger.activityInfo.packageName = PANIC_APP;
		trigger.activityInfo.name = PANIC_APP + ".Trigger";
		trigger.activityInfo.applicationInfo = new ApplicationInfo();
		trigger.activityInfo.applicationInfo.packageName = PANIC_APP;
		trigger.nonLocalizedLabel = "Example panic";
		shadowOf(app.getPackageManager()).addResolveInfoForIntent(
				new Intent(Panic.ACTION_CONNECT), trigger);

		PanicPreferencesFragment page = shown();
		TextView hint = page.requireView()
				.findViewById(R.id.st_panic_app_hint);
		assertEquals(View.GONE, hint.getVisibility());
		ViewGroup rows = chooserRows(page);
		assertEquals(2, rows.getChildCount());
		rows.getChildAt(1).performClick();
		idle();
		assertEquals(PANIC_APP,
				new PanicSettingsStore(prefs()).getTriggerPackageName());
		assertEquals(PANIC_APP, prefs().getString(
				PanicPreferencesFragment.KEY_PANIC_APP, null));
		assertTrue(page.isSignOutEnabled());
		assertTrue(page.isDeleteEnabled());
		assertEquals(app.getString(R.string.panic_setting_signout_summary),
				page.signOutSummary().toString());
	}

	private ViewGroup chooserRows(PanicPreferencesFragment page) {
		ShadowDialog.reset();
		page.requireView().findViewById(R.id.st_panic_app_card)
				.performClick();
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		assertTrue(sheet.isShowing());
		return sheet.findViewById(R.id.sheetRows);
	}

	private static String label(View row) {
		TextView text = row.findViewById(R.id.actionLabel);
		return text.getText().toString();
	}

	private String stored() {
		return "sign out " + prefs().getBoolean(
				PanicPreferencesFragment.KEY_LOCK, true) + ", delete "
				+ prefs().getBoolean(PanicPreferencesFragment.KEY_PURGE,
				false);
	}

	private void installPanicApp() {
		PackageInfo info = new PackageInfo();
		info.packageName = PANIC_APP;
		info.applicationInfo = new ApplicationInfo();
		info.applicationInfo.packageName = info.packageName;
		shadowOf(app.getPackageManager()).installPackage(info);
	}

	private void connectPanicApp() {
		installPanicApp();
		prefs().edit()
				.putString(PanicSettingsStore.KEY_TRIGGER_PACKAGE, PANIC_APP)
				.commit();
	}

	private SharedPreferences prefs() {
		return ((ZerionApplication) app).getApplicationComponent()
				.uiPreferences();
	}

	private static void press(PanicPreferencesFragment page, int id) {
		CompoundButton toggle = page.requireView().findViewById(id);
		assertTrue(toggle.isEnabled());
		toggle.performClick();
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
