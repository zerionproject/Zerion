package com.professor.zerion.android.account;

import android.app.AlarmManager;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.api.LockManager;
import com.professor.zerion.android.conversation.voice.CallInProgress;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.DirectorySyncShadow;
import com.professor.zerion.android.vault.VaultManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlarmManager;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;

import java.time.Duration;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT;
import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class LockTimeoutChoiceTimerTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = ApplicationProvider.getApplicationContext();

	@Before
	public void aPhoneWithAScreenLock() {
		shadowOf((KeyguardManager) app.getSystemService(
				Context.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
		while (shadowOf(app).getNextStartedService() != null) {
			continue;
		}
		CallInProgress.forget();
	}

	private LockManagerImpl signedIn(Settings s) throws Exception {
		s.putBoolean(PREF_SCREEN_LOCK, true);
		SettingsManager settings = mock(SettingsManager.class);
		when(settings.getSettings(SETTINGS_NAMESPACE)).thenReturn(s);
		LockManagerImpl lock = new LockManagerForTests().create(app, settings,
				mock(AndroidNotificationManager.class),
				mock(VaultManager.class));
		lock.startService();
		shadowOf(Looper.getMainLooper()).idle();
		return lock;
	}

	private static void pass(int minutes) {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(minutes));
	}

	private ShadowAlarmManager alarms() {
		return shadowOf((AlarmManager) app.getSystemService(
				Context.ALARM_SERVICE));
	}

	private boolean exitRequested() {
		Intent started;
		while ((started = shadowOf(app).getNextStartedService()) != null) {
			if (ZerionService.ACTION_EXIT.equals(started.getAction())) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void withoutAChoiceTheTimerLocks() throws Exception {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, 1);
		LockManagerImpl lock = signedIn(s);
		lock.onActivityStart();
		lock.onActivityStop();

		ShadowAlarmManager.ScheduledAlarm alarm =
				alarms().getNextScheduledAlarm();
		assertNotNull(alarm);
		assertEquals(LockManager.ACTION_LOCK,
				shadowOf(alarm.operation).getSavedIntent().getAction());
		pass(2);
		lock.onSignOutAlarm();
		lock.onActivityStart();
		assertTrue(lock.isLocked());
		assertFalse(exitRequested());
	}

	@Test
	public void theDefaultTimeoutLocksWhenNothingIsStored() throws Exception {
		LockManagerImpl lock = signedIn(new Settings());
		lock.onActivityStart();
		lock.onActivityStop();

		ShadowAlarmManager.ScheduledAlarm alarm =
				alarms().getNextScheduledAlarm();
		assertNotNull(alarm);
		assertEquals(LockManager.ACTION_LOCK,
				shadowOf(alarm.operation).getSavedIntent().getAction());
	}

	@Test
	public void whenSignOutIsChosenTheTimerSignsOutInsteadOfLocking()
			throws Exception {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, 1);
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, true);
		LockManagerImpl lock = signedIn(s);
		lock.onActivityStart();
		lock.onActivityStop();

		ShadowAlarmManager.ScheduledAlarm alarm =
				alarms().getNextScheduledAlarm();
		assertNotNull(alarm);
		assertEquals(LockManager.ACTION_TIMED_SIGN_OUT,
				shadowOf(alarm.operation).getSavedIntent().getAction());
		assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type);
		pass(2);
		lock.onSignOutAlarm();
		assertTrue(exitRequested());
	}

	@Test
	public void neverMeansNoTimerAndNoSignOut() throws Exception {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, -1);
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, true);
		LockManagerImpl lock = signedIn(s);
		lock.onActivityStart();
		lock.onActivityStop();

		assertNull(alarms().getNextScheduledAlarm());
		pass(60 * 25);
		lock.onSignOutAlarm();
		lock.onActivityStart();
		assertFalse(exitRequested());
		assertFalse(lock.isLocked());
	}

	@Test
	public void signingOutNowTakesTheSignOutPath() throws Exception {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, -1);
		LockManagerImpl lock = signedIn(s);

		lock.signOutNow();

		assertTrue(lock.isLocked());
		assertTrue(exitRequested());
	}

	@Test
	public void signingOutTwiceAsksOnce() throws Exception {
		LockManagerImpl lock = signedIn(new Settings());

		lock.signOutNow();
		assertTrue(exitRequested());
		lock.signOutNow();
		assertFalse(exitRequested());
	}
}
