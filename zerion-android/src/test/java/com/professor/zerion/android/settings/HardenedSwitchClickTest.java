package com.professor.zerion.android.settings;

import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CompoundButton;

import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HardenedSwitchClickTest {

	private static final String TAG = "security";

	static {
		TestAndroidKeyStore.register();
	}

	@After
	public void tearDown() throws Exception {
		setHolderFailed(false);
	}

	@Test
	public void anAccessibilityClickTurnsBootProtectionOnForReal() {
		SecurityFragment fragment = host(start(), false, false);
		CompoundButton boot = toggle(fragment, R.id.st_hardened_boot_switch);
		assertTrue(boot.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		idle();
		assertTrue(boot.isChecked());
		assertTrue(stored(fragment, HardenedModeEvaluator.PREF_HARDENED_BOOT));
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_TAMPER));
	}

	@Test
	public void anAccessibilityClickTurnsTamperCheckOffForReal() {
		SecurityFragment fragment = host(start(), true, true);
		CompoundButton tamper =
				toggle(fragment, R.id.st_hardened_tamper_switch);
		assertTrue(tamper.isChecked());
		assertTrue(tamper.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		idle();
		assertFalse(tamper.isChecked());
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_TAMPER));
		assertTrue(stored(fragment, HardenedModeEvaluator.PREF_HARDENED_BOOT));
	}

	@Test
	public void anAccessibilityClickIsRefusedWhileSettingsCannotBeSaved()
			throws Exception {
		SecurityFragment fragment = host(start(), false, false);
		setHolderFailed(true);
		for (int id : new int[] {R.id.st_hardened_boot_switch,
				R.id.st_hardened_tamper_switch}) {
			ShadowToast.reset();
			CompoundButton toggle = toggle(fragment, id);
			assertTrue(toggle.performAccessibilityAction(
					AccessibilityNodeInfo.ACTION_CLICK, null));
			idle();
			assertFalse(toggle.isChecked());
			assertEquals(
					fragment.getString(R.string.security_settings_not_saved),
					ShadowToast.getTextOfLatestToast());
		}
		assertFalse(stored(fragment, HardenedModeEvaluator.PREF_HARDENED_BOOT));
		assertFalse(stored(fragment,
				HardenedModeEvaluator.PREF_HARDENED_TAMPER));
	}

	@Test
	public void showingTheStoredStateSavesNothing() throws Exception {
		SecurityFragment fragment = host(start(), false, false);
		fragment.uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_BOOT, true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_TAMPER, true)
				.commit();
		setHolderFailed(true);
		ShadowToast.reset();
		fragment.onResume();
		idle();
		assertTrue(toggle(fragment, R.id.st_hardened_boot_switch).isChecked());
		assertTrue(
				toggle(fragment, R.id.st_hardened_tamper_switch).isChecked());
		assertEquals(0, ShadowToast.shownToastCount());
	}

	@Test
	public void aRecreatedScreenShowsTheStoredStateWithoutReplayingTheOldOne() {
		ActivityController<SettingsActivity> controller = start();
		SecurityFragment fragment = host(controller, true, true);
		assertTrue(toggle(fragment, R.id.st_hardened_boot_switch).isChecked());
		fragment.uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_BOOT, false)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_TAMPER, false)
				.commit();
		controller.recreate();
		idle();
		SecurityFragment again = (SecurityFragment) controller.get()
				.getSupportFragmentManager().findFragmentByTag(TAG);
		assertNotNull(again);
		assertFalse(toggle(again, R.id.st_hardened_boot_switch).isChecked());
		assertFalse(
				toggle(again, R.id.st_hardened_tamper_switch).isChecked());
		assertFalse(stored(again, HardenedModeEvaluator.PREF_HARDENED_BOOT));
		assertFalse(stored(again, HardenedModeEvaluator.PREF_HARDENED_TAMPER));
	}

	private static boolean stored(SecurityFragment fragment, String key) {
		return fragment.uiPrefs.getBoolean(key, false);
	}

	private static CompoundButton toggle(SecurityFragment fragment, int id) {
		return fragment.requireView().findViewById(id);
	}

	private static ActivityController<SettingsActivity> start() {
		return Robolectric.buildActivity(SettingsActivity.class).setup();
	}

	private static SecurityFragment host(
			ActivityController<SettingsActivity> controller, boolean boot,
			boolean tamper) {
		SecurityFragment fragment = new SecurityFragment();
		controller.get().getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment, TAG).commitNow();
		idle();
		fragment.uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_BOOT, boot)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_TAMPER, tamper)
				.commit();
		fragment.onResume();
		idle();
		return fragment;
	}

	private static void setHolderFailed(boolean failed) throws Exception {
		Field f = Class.forName(AppModule.class.getName()
				+ "$SecurePrefsHolder").getDeclaredField("initFailed");
		f.setAccessible(true);
		f.set(null, failed);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
