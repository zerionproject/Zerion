package com.professor.zerion.android.settings;

import android.app.Application;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.settings.SettingsManager;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.settings.SecurityFragment.PREF_EXIT_ON_LOCK_SCREEN;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREENSHOT_PROTECTION;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_TYPING_INDICATORS;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_VIDEO_CALLS_ENABLED;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_VOICE_CALLS_ENABLED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SecuritySwitchClickTest {

	static {
		TestAndroidKeyStore.register();
	}

	@After
	public void tearDown() throws Exception {
		setHolderFailed(false);
	}

	@Test
	public void anAccessibilityClickSavesScreenshotProtection() {
		SecurityFragment fragment = host();
		CompoundButton toggle =
				toggle(fragment, R.id.screenshot_protection_switch);
		boolean before = toggle.isChecked();
		click(toggle);
		assertEquals(!before, toggle.isChecked());
		assertEquals(!before, fragment.uiPrefs.getBoolean(
				PREF_SCREENSHOT_PROTECTION, before));
	}

	@Test
	public void aRefusedScreenshotProtectionClickRevertsAndSavesNothing()
			throws Exception {
		SecurityFragment fragment = host();
		CompoundButton toggle =
				toggle(fragment, R.id.screenshot_protection_switch);
		boolean before = toggle.isChecked();
		setHolderFailed(true);
		ShadowToast.reset();
		click(toggle);
		assertEquals(before, toggle.isChecked());
		assertEquals(before, fragment.uiPrefs.getBoolean(
				PREF_SCREENSHOT_PROTECTION, before));
		assertEquals(1, ShadowToast.shownToastCount());
		assertEquals(notSaved(fragment), ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void anAccessibilityClickSavesExitOnLockScreen() throws Exception {
		SecurityFragment fragment = host();
		Map<String, Boolean> saved = recordStore(fragment);
		CompoundButton toggle =
				toggle(fragment, R.id.exit_on_lock_screen_switch);
		boolean before = toggle.isChecked();
		click(toggle);
		assertEquals(!before, toggle.isChecked());
		assertEquals(Boolean.valueOf(!before),
				saved.get(PREF_EXIT_ON_LOCK_SCREEN));
		assertEquals(1, saved.size());
	}

	@Test
	public void anAccessibilityClickSavesTheAppLock() throws Exception {
		shadowOf((KeyguardManager) ApplicationProvider
				.getApplicationContext().getSystemService(
						Context.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
		SecurityFragment fragment = host();
		Map<String, Boolean> saved = recordStore(fragment);
		CompoundButton toggle = toggle(fragment, R.id.lock_switch);
		assertTrue(toggle.isEnabled());
		boolean before = toggle.isChecked();
		click(toggle);
		assertEquals(!before, toggle.isChecked());
		assertEquals(Boolean.valueOf(!before), saved.get(PREF_SCREEN_LOCK));
		assertEquals(1, saved.size());
	}

	@Test
	public void anAccessibilityClickSavesTypingIndicators() {
		SecurityFragment fragment = host();
		CompoundButton toggle =
				toggle(fragment, R.id.typing_indicators_switch);
		boolean before = toggle.isChecked();
		click(toggle);
		assertEquals(!before, toggle.isChecked());
		assertEquals(!before, fragment.profilePrefs.getBoolean(
				PREF_TYPING_INDICATORS, before));
	}

	@Test
	public void turningVoiceCallsOffAlsoTurnsVideoCallsOffWithoutAsking() {
		SecurityFragment fragment = host(true, true);
		CompoundButton voice = toggle(fragment, R.id.voice_calls_switch);
		CompoundButton video = toggle(fragment, R.id.video_calls_switch);
		assertTrue(voice.isChecked());
		assertTrue(video.isChecked());
		ShadowDialog.reset();
		click(voice);
		assertFalse(voice.isChecked());
		assertFalse(video.isChecked());
		assertFalse(fragment.profilePrefs.getBoolean(
				PREF_VOICE_CALLS_ENABLED, true));
		assertFalse(fragment.profilePrefs.getBoolean(
				PREF_VIDEO_CALLS_ENABLED, true));
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void turningVoiceCallsOnSavesIt() {
		SecurityFragment fragment = host(false, false);
		CompoundButton voice = toggle(fragment, R.id.voice_calls_switch);
		click(voice);
		assertTrue(voice.isChecked());
		assertTrue(fragment.profilePrefs.getBoolean(
				PREF_VOICE_CALLS_ENABLED, false));
		assertFalse(fragment.profilePrefs.getBoolean(
				PREF_VIDEO_CALLS_ENABLED, false));
	}

	@Test
	public void turningVideoCallsOnAsksFirstAndCancelRevertsQuietly() {
		SecurityFragment fragment = host(true, false);
		CompoundButton video = toggle(fragment, R.id.video_calls_switch);
		ShadowDialog.reset();
		click(video);
		AlertDialog warning = latestDialog();
		assertEquals(fragment.getString(R.string.video_calls_beta_warning_title),
				title(warning));
		assertFalse(fragment.profilePrefs.getBoolean(
				PREF_VIDEO_CALLS_ENABLED, false));
		warning.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertFalse(video.isChecked());
		assertFalse(fragment.profilePrefs.getBoolean(
				PREF_VIDEO_CALLS_ENABLED, false));
		assertTrue(fragment.profilePrefs.getBoolean(
				PREF_VOICE_CALLS_ENABLED, false));
		assertFalse(warning.isShowing());
		assertEquals(warning, ShadowDialog.getLatestDialog());
	}

	@Test
	public void confirmingVideoCallsSavesThemAndTurnsVoiceCallsOn() {
		SecurityFragment fragment = host(false, false);
		CompoundButton voice = toggle(fragment, R.id.voice_calls_switch);
		CompoundButton video = toggle(fragment, R.id.video_calls_switch);
		ShadowDialog.reset();
		click(video);
		AlertDialog warning = latestDialog();
		warning.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		idle();
		assertTrue(video.isChecked());
		assertTrue(voice.isChecked());
		assertTrue(fragment.profilePrefs.getBoolean(
				PREF_VIDEO_CALLS_ENABLED, false));
		assertTrue(fragment.profilePrefs.getBoolean(
				PREF_VOICE_CALLS_ENABLED, false));
		assertEquals(warning, ShadowDialog.getLatestDialog());
	}

	@Test
	public void turningVideoCallsOffSavesIt() {
		SecurityFragment fragment = host(true, true);
		CompoundButton video = toggle(fragment, R.id.video_calls_switch);
		ShadowDialog.reset();
		click(video);
		assertFalse(video.isChecked());
		assertFalse(fragment.profilePrefs.getBoolean(
				PREF_VIDEO_CALLS_ENABLED, true));
		assertNull(ShadowDialog.getLatestDialog());
	}

	@Test
	public void eraseAfterFailuresAsksForThePasswordAndCancelRevertsQuietly() {
		SecurityFragment fragment = host();
		fragment.bruteForceProtection.setWipeOnRepeatedFailures(false);
		fragment.accountManager = existingAccount();
		CompoundButton wipe =
				toggle(fragment, R.id.wipe_on_failed_logins_switch);
		ShadowDialog.reset();
		click(wipe);
		AlertDialog gate = latestDialog();
		assertEquals(
				fragment.getString(R.string.settings_password_required_title),
				title(gate));
		assertFalse(fragment.bruteForceProtection.isWipeOnRepeatedFailures());
		gate.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertFalse(wipe.isChecked());
		assertFalse(fragment.bruteForceProtection.isWipeOnRepeatedFailures());
		assertEquals(gate, ShadowDialog.getLatestDialog());
	}

	@Test
	public void turningEraseAfterFailuresOffAsksForThePasswordToo() {
		SecurityFragment fragment = host();
		assertTrue(fragment.bruteForceProtection
				.setWipeOnRepeatedFailures(true));
		SecurityFragment fresh = refresh(fragment);
		fresh.accountManager = existingAccount();
		CompoundButton wipe = toggle(fresh, R.id.wipe_on_failed_logins_switch);
		assertTrue(wipe.isChecked());
		ShadowDialog.reset();
		click(wipe);
		AlertDialog gate = latestDialog();
		assertEquals(
				fresh.getString(R.string.settings_password_required_title),
				title(gate));
		gate.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertTrue(wipe.isChecked());
		assertTrue(fresh.bruteForceProtection.isWipeOnRepeatedFailures());
		assertEquals(gate, ShadowDialog.getLatestDialog());
		fresh.bruteForceProtection.setWipeOnRepeatedFailures(false);
	}

	@Test
	public void eraseAfterFailuresStillNeedsItsConfirmation() {
		SecurityFragment fragment = host();
		fragment.bruteForceProtection.setWipeOnRepeatedFailures(false);
		CompoundButton wipe =
				toggle(fragment, R.id.wipe_on_failed_logins_switch);
		ShadowDialog.reset();
		click(wipe);
		AlertDialog confirm = latestDialog();
		assertEquals(fragment.getString(
				R.string.pref_wipe_on_failed_logins_confirm_title),
				title(confirm));
		assertFalse(fragment.bruteForceProtection.isWipeOnRepeatedFailures());
		confirm.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertFalse(wipe.isChecked());
		assertFalse(fragment.bruteForceProtection.isWipeOnRepeatedFailures());
		assertEquals(confirm, ShadowDialog.getLatestDialog());
		click(wipe);
		latestDialog().getButton(DialogInterface.BUTTON_POSITIVE)
				.performClick();
		idle();
		assertTrue(wipe.isChecked());
		assertTrue(fragment.bruteForceProtection.isWipeOnRepeatedFailures());
		fragment.bruteForceProtection.setWipeOnRepeatedFailures(false);
	}

	@Test
	public void aRefusedEraseAfterFailuresClickRevertsWithoutAsking()
			throws Exception {
		SecurityFragment fragment = host();
		fragment.bruteForceProtection.setWipeOnRepeatedFailures(false);
		CompoundButton wipe =
				toggle(fragment, R.id.wipe_on_failed_logins_switch);
		setHolderFailed(true);
		ShadowDialog.reset();
		ShadowToast.reset();
		click(wipe);
		assertFalse(wipe.isChecked());
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals(1, ShadowToast.shownToastCount());
		assertEquals(notSaved(fragment), ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void showingStoredValuesSavesNothing() {
		SecurityFragment fragment = host(true, true);
		ShadowDialog.reset();
		ShadowToast.reset();
		SecurityFragment fresh = refresh(fragment);
		assertTrue(toggle(fresh, R.id.voice_calls_switch).isChecked());
		assertTrue(toggle(fresh, R.id.video_calls_switch).isChecked());
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals(0, ShadowToast.shownToastCount());
		for (int id : new int[] {R.id.screenshot_protection_switch,
				R.id.exit_on_lock_screen_switch, R.id.typing_indicators_switch,
				R.id.voice_calls_switch, R.id.video_calls_switch,
				R.id.wipe_on_failed_logins_switch}) {
			assertFalse(toggle(fresh, id).isSaveEnabled());
		}
	}

	private static AccountManager existingAccount() {
		AccountManager account = mock(AccountManager.class);
		when(account.accountExists()).thenReturn(true);
		return account;
	}

	private static Map<String, Boolean> recordStore(SecurityFragment fragment)
			throws Exception {
		Field vmField = SecurityFragment.class.getDeclaredField("viewModel");
		vmField.setAccessible(true);
		SettingsViewModel vm = (SettingsViewModel) vmField.get(fragment);
		Map<String, Boolean> saved = new HashMap<>();
		SettingsStore recorder = new SettingsStore(
				(Application) ApplicationProvider.getApplicationContext(),
				mock(SettingsManager.class), Runnable::run, "test") {
			@Override
			public void putBoolean(String key, boolean value) {
				saved.put(key, value);
			}
		};
		Field store = SettingsViewModel.class.getDeclaredField("settingsStore");
		store.setAccessible(true);
		store.set(vm, recorder);
		return saved;
	}

	private static String title(AlertDialog dialog) {
		View root = dialog.getWindow().getDecorView();
		TextView title = root.findViewById(androidx.appcompat.R.id.alertTitle);
		assertNotNull(title);
		return title.getText().toString();
	}

	private static AlertDialog latestDialog() {
		Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull(d);
		assertTrue(d.isShowing());
		return (AlertDialog) d;
	}

	private static void click(CompoundButton toggle) {
		assertTrue(toggle.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));
		idle();
	}

	private static CompoundButton toggle(SecurityFragment fragment, int id) {
		return fragment.requireView().findViewById(id);
	}

	private static String notSaved(SecurityFragment fragment) {
		return fragment.getString(R.string.security_settings_not_saved);
	}

	private static SharedPreferences profile() {
		return ApplicationProvider.getApplicationContext()
				.getSharedPreferences("security-switch-click",
						Context.MODE_PRIVATE);
	}

	private static SecurityFragment host() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		FragmentManager fm = activity.getSupportFragmentManager();
		fm.registerFragmentLifecycleCallbacks(
				new FragmentManager.FragmentLifecycleCallbacks() {
					@Override
					public void onFragmentAttached(FragmentManager m,
							Fragment f, Context context) {
						if (f instanceof SecurityFragment) {
							((SecurityFragment) f).profilePrefs = profile();
						}
					}
				}, false);
		SecurityFragment fragment = new SecurityFragment();
		fm.beginTransaction().add(android.R.id.content, fragment).commitNow();
		idle();
		return fragment;
	}

	private static SecurityFragment host(boolean voice, boolean video) {
		assertTrue(profile().edit()
				.putBoolean(PREF_VOICE_CALLS_ENABLED, voice)
				.putBoolean(PREF_VIDEO_CALLS_ENABLED, video)
				.commit());
		return host();
	}

	private static SecurityFragment refresh(SecurityFragment old) {
		FragmentManager fm = old.getParentFragmentManager();
		fm.beginTransaction().remove(old).commitNow();
		SecurityFragment fragment = new SecurityFragment();
		fm.beginTransaction().add(android.R.id.content, fragment).commitNow();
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
