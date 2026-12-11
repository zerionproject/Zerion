package com.professor.zerion.android;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.service.notification.StatusBarNotification;

import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.settings.SecurityFragment;
import com.professor.zerion.android.settings.SettingsFragment;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.settings.event.SettingsUpdatedEvent;
import org.zerionproject.core.api.system.AndroidExecutor;
import org.zerionproject.core.api.system.Clock;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ExitOnLockScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final AndroidExecutor INLINE = new AndroidExecutor() {
		@Override
		public <V> Future<V> runOnBackgroundThread(Callable<V> c) {
			return runOnUiThread(c);
		}

		@Override
		public void runOnBackgroundThread(Runnable r) {
			r.run();
		}

		@Override
		public <V> Future<V> runOnUiThread(Callable<V> c) {
			FutureTask<V> f = new FutureTask<>(c);
			f.run();
			return f;
		}

		@Override
		public void runOnUiThread(Runnable r) {
			r.run();
		}
	};

	private static final String LOCK_SCREEN_CHANNEL =
			AndroidNotificationManager.EXIT_ON_LOCK_SCREEN_CHANNEL_ID;

	private Application app;
	private NotificationManager system;
	private int prefsCounter;

	@Before
	public void setUp() {
		app = RuntimeEnvironment.getApplication();
		system = (NotificationManager)
				app.getSystemService(Context.NOTIFICATION_SERVICE);
	}

	private static Settings option(boolean on) {
		Settings s = new Settings();
		s.putBoolean(SecurityFragment.PREF_EXIT_ON_LOCK_SCREEN, on);
		return s;
	}

	private AndroidNotificationManagerImpl started(Settings stored)
			throws Exception {
		SettingsManager settings = mock(SettingsManager.class);
		when(settings.getSettings(any())).thenReturn(stored);
		prefsCounter++;
		AndroidNotificationManagerImpl n = new AndroidNotificationManagerImpl(
				settings, INLINE, app, mock(Clock.class),
				mock(MessagingManager.class), mock(ContactManager.class),
				mock(ConversationManager.class),
				mock(org.zerionproject.app.api.messaging
						.VoiceSignalFactory.class),
				app.getSharedPreferences("exit-lock-" + prefsCounter,
						Context.MODE_PRIVATE),
				app.getSharedPreferences("exit-lock-profile-" + prefsCounter,
						Context.MODE_PRIVATE));
		n.startService();
		return n;
	}

	private static void change(AndroidNotificationManagerImpl n, boolean on) {
		n.eventOccurred(new SettingsUpdatedEvent(
				SettingsFragment.SETTINGS_NAMESPACE, option(on)));
	}

	private Notification ongoing() {
		for (StatusBarNotification n :
				shadowOf(system).getActiveNotifications()) {
			if (n.getId() == AndroidNotificationManager
					.ONGOING_NOTIFICATION_ID) {
				return n.getNotification();
			}
		}
		return null;
	}

	@Test
	public void byDefaultTheNotificationStaysOffTheLockScreen()
			throws Exception {
		AndroidNotificationManagerImpl n = started(new Settings());
		Notification first = n.getForegroundNotification();
		assertEquals(AndroidNotificationManager.ONGOING_CHANNEL_ID,
				first.getChannelId());
		assertEquals(Notification.VISIBILITY_SECRET, first.visibility);
		assertNull(system.getNotificationChannel(LOCK_SCREEN_CHANNEL));
		assertNull(ongoing());
	}

	@Test
	public void withTheOptionOnTheNotificationIsShownOnTheLockScreen()
			throws Exception {
		started(option(true));
		Notification shown = ongoing();
		assertNotNull(shown);
		assertEquals(LOCK_SCREEN_CHANNEL, shown.getChannelId());
		assertEquals(Notification.VISIBILITY_PUBLIC, shown.visibility);
	}

	@Test
	public void theLockScreenChannelIsNotSilentAndMakesNoSound()
			throws Exception {
		started(option(true));
		NotificationChannel c =
				system.getNotificationChannel(LOCK_SCREEN_CHANNEL);
		assertNotNull(c);
		assertEquals(NotificationManager.IMPORTANCE_DEFAULT,
				c.getImportance());
		assertNull(c.getSound());
		assertEquals(false, c.shouldVibrate());
		assertEquals(false, c.canShowBadge());
		assertEquals("Exit on the lock screen", String.valueOf(c.getName()));
	}

	@Test
	public void theLockScreenNotificationCarriesExit() throws Exception {
		started(option(true));
		Notification shown = ongoing();
		assertNotNull(shown);
		assertEquals(1, shown.actions.length);
		assertEquals("Exit", String.valueOf(shown.actions[0].title));
		Intent sent = shadowOf(shown.actions[0].actionIntent)
				.getSavedIntent();
		assertEquals(ZerionService.ACTION_EXIT, sent.getAction());
		assertEquals(ZerionService.class.getName(),
				sent.getComponent().getClassName());
		assertEquals(true,
				shadowOf(shown.actions[0].actionIntent).isService());
	}

	@Test
	public void switchingTheOptionOnMovesTheNotificationAtOnce()
			throws Exception {
		AndroidNotificationManagerImpl n = started(new Settings());
		n.updateForegroundNotification(false);
		assertEquals(AndroidNotificationManager.ONGOING_CHANNEL_ID,
				ongoing().getChannelId());
		change(n, true);
		assertEquals(LOCK_SCREEN_CHANNEL, ongoing().getChannelId());
		assertEquals(Notification.VISIBILITY_PUBLIC, ongoing().visibility);
	}

	@Test
	public void switchingTheOptionOffHidesTheNotificationAgain()
			throws Exception {
		AndroidNotificationManagerImpl n = started(option(true));
		change(n, false);
		assertEquals(AndroidNotificationManager.ONGOING_CHANNEL_ID,
				ongoing().getChannelId());
		assertEquals(Notification.VISIBILITY_SECRET, ongoing().visibility);
	}

	@Test
	public void theLockedStateKeepsTheChosenVisibility() throws Exception {
		AndroidNotificationManagerImpl n = started(option(true));
		n.updateForegroundNotification(true);
		assertEquals(LOCK_SCREEN_CHANNEL, ongoing().getChannelId());
		assertEquals(Notification.VISIBILITY_PUBLIC, ongoing().visibility);
		change(n, false);
		assertEquals(Notification.VISIBILITY_SECRET, ongoing().visibility);
		assertEquals("Zerion is locked", String.valueOf(ongoing().extras
				.getCharSequence(Notification.EXTRA_TITLE)));
	}

	@Test
	public void aStartWithTheOptionOffRemovesTheLockScreenChannel()
			throws Exception {
		started(option(true));
		assertNotNull(system.getNotificationChannel(LOCK_SCREEN_CHANNEL));
		started(new Settings());
		assertNull(system.getNotificationChannel(LOCK_SCREEN_CHANNEL));
	}

	@Test
	public void anUnrelatedSettingDoesNotRepostTheNotification()
			throws Exception {
		AndroidNotificationManagerImpl n = started(new Settings());
		Settings other = new Settings();
		other.putBoolean("pref_key_something_else", true);
		n.eventOccurred(new SettingsUpdatedEvent(
				SettingsFragment.SETTINGS_NAMESPACE, other));
		assertNull(ongoing());
	}
}
