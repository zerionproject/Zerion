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
public class LockTimeoutSignOutTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = ApplicationProvider.getApplicationContext();

	@Before
	public void aPhoneWithAScreenLock() {
		shadowOf((KeyguardManager) app.getSystemService(
				Context.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
		forgetStartedServices();
		CallInProgress.forget();
	}

	private void forgetStartedServices() {
		while (shadowOf(app).getNextStartedService() != null) {
			continue;
		}
	}

	private static void settle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static void pass(int minutes) {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(minutes));
	}

	private LockManagerImpl manager(boolean signOut) throws Exception {
		SettingsManager settings = mock(SettingsManager.class);
		Settings s = new Settings();
		s.putBoolean(PREF_SCREEN_LOCK, true);
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, 1);
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, signOut);
		when(settings.getSettings(SETTINGS_NAMESPACE)).thenReturn(s);
		return new LockManagerForTests().create(app, settings,
				mock(AndroidNotificationManager.class),
				mock(VaultManager.class));
	}

	private LockManagerImpl signedIn(boolean signOut) throws Exception {
		LockManagerImpl lock = manager(signOut);
		lock.startService();
		settle();
		return lock;
	}

	private boolean exitRequested() {
		Intent started = shadowOf(app).getNextStartedService();
		return started != null
				&& ZerionService.ACTION_EXIT.equals(started.getAction());
	}

	@Test
	public void aCallInProgressHoldsTheTimedSignOutBack() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		CallInProgress.set(true);
		pass(5);

		lock.onSignOutAlarm();

		assertFalse(exitRequested());
		assertNotNull(shadowOf((AlarmManager) app.getSystemService(
				Context.ALARM_SERVICE)).getNextScheduledAlarm());
	}

	@Test
	public void comingBackFromALongCallDoesNotSignOut() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		CallInProgress.set(true);
		pass(5);
		CallInProgress.set(false);

		lock.onActivityStart();

		assertFalse(exitRequested());
	}

	@Test
	public void theFullTimeRunsAgainAfterTheCallEnds() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		CallInProgress.set(true);
		pass(5);
		CallInProgress.set(false);

		lock.onSignOutAlarm();
		assertFalse(exitRequested());
		pass(2);
		lock.onSignOutAlarm();

		assertTrue(exitRequested());
	}

	@Test
	public void theSignOutTimerWakesThePhone() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();

		ShadowAlarmManager.ScheduledAlarm alarm = shadowOf((AlarmManager)
				app.getSystemService(Context.ALARM_SERVICE))
				.getNextScheduledAlarm();
		assertNotNull(alarm);
		assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type);
		assertEquals(LockManager.ACTION_TIMED_SIGN_OUT,
				shadowOf(alarm.operation).getSavedIntent().getAction());
	}

	@Test
	public void theLockTimerStaysAsItWas() throws Exception {
		LockManagerImpl lock = signedIn(false);
		lock.onActivityStart();
		lock.onActivityStop();

		ShadowAlarmManager.ScheduledAlarm alarm = shadowOf((AlarmManager)
				app.getSystemService(Context.ALARM_SERVICE))
				.getNextScheduledAlarm();
		assertNotNull(alarm);
		assertEquals(AlarmManager.ELAPSED_REALTIME, alarm.type);
		assertEquals(LockManager.ACTION_LOCK,
				shadowOf(alarm.operation).getSavedIntent().getAction());
	}

	@Test
	public void whenTheTimeIsUpTheAccountIsSignedOut() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		pass(2);

		lock.onSignOutAlarm();

		assertTrue(exitRequested());
		assertTrue(lock.isLocked());
	}

	@Test
	public void anEarlyAlarmWaitsForTheRestOfTheTime() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		ShadowAlarmManager alarms = shadowOf((AlarmManager)
				app.getSystemService(Context.ALARM_SERVICE));
		ShadowAlarmManager.ScheduledAlarm first =
				alarms.getNextScheduledAlarm();
		assertNotNull(first);
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(35));

		lock.onSignOutAlarm();

		assertNull(shadowOf(app).getNextStartedService());
		assertFalse(lock.isLocked());
		ShadowAlarmManager.ScheduledAlarm next =
				alarms.getNextScheduledAlarm();
		assertNotNull(next);
		assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, next.type);
		assertTrue(next.triggerAtTime > first.triggerAtTime);
		assertTrue(next.triggerAtTime <= first.triggerAtTime + 60_000);
	}

	@Test
	public void theAlarmIsPlacedSoThatItsWindowEndsOnTime() {
		assertEquals(0, LockManagerImpl.nextAlarmDelay(-5));
		assertEquals(0, LockManagerImpl.nextAlarmDelay(0));
		assertEquals(9_000, LockManagerImpl.nextAlarmDelay(9_000));
		assertEquals(9_000, LockManagerImpl.nextAlarmDelay(12_000));
		assertEquals(34_285, LockManagerImpl.nextAlarmDelay(60_000));
		long day = 24L * 60 * 60 * 1000;
		long delay = LockManagerImpl.nextAlarmDelay(day);
		assertTrue(delay + (long) (0.75 * delay) <= day);
	}

	@Test
	public void theAlarmDoesNothingWhileAScreenIsOpen() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		pass(2);
		lock.onActivityStart();
		forgetStartedServices();
		LockManagerImpl open = signedIn(true);
		open.onActivityStart();
		pass(2);

		open.onSignOutAlarm();

		assertNull(shadowOf(app).getNextStartedService());
	}

	@Test
	public void comingBackAfterTheTimeSignsOutWhenTheAlarmWasLate()
			throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.onActivityStop();
		pass(2);

		lock.onActivityStart();

		assertTrue(exitRequested());
	}

	@Test
	public void aLockedAppIsStillSignedOutWhenTheTimeIsUp() throws Exception {
		LockManagerImpl lock = signedIn(true);
		lock.onActivityStart();
		lock.setLocked(true);
		lock.onActivityStop();
		pass(2);

		lock.onSignOutAlarm();

		assertTrue(exitRequested());
	}

	@Test
	public void lockModeLocksAndNeverSignsOut() throws Exception {
		LockManagerImpl lock = signedIn(false);
		lock.onActivityStart();
		lock.onActivityStop();
		pass(2);

		lock.onSignOutAlarm();
		lock.onActivityStart();

		assertNull(shadowOf(app).getNextStartedService());
		assertTrue(lock.isLocked());
	}

	@Test
	public void aSlowSignInIsNotSignedOutAtOnce() throws Exception {
		LockManagerImpl lock = manager(true);
		lock.onActivityStart();
		lock.onActivityStop();
		pass(5);
		lock.startService();
		settle();

		lock.onActivityStart();

		assertNull(shadowOf(app).getNextStartedService());
		assertFalse(lock.isLocked());
	}

	@Test
	public void theTimeCountsFromTheLaterOfSignInAndLeaving() {
		assertFalse(LockManagerImpl.signOutDue(500_000, 0, 1000, 60_000));
		assertFalse(LockManagerImpl.signOutDue(500_000, 1000, 0, 60_000));
		assertFalse(LockManagerImpl.signOutDue(100_000, 1000, 90_000,
				60_000));
		assertFalse(LockManagerImpl.signOutDue(100_000, 90_000, 1000,
				60_000));
		assertTrue(LockManagerImpl.signOutDue(151_000, 1000, 90_000,
				60_000));
		assertTrue(LockManagerImpl.signOutDue(150_000, 90_000, 1000,
				60_000));
	}
}
