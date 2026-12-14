package com.professor.zerion.android.account;

import android.app.AlarmManager;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.lifecycle.Service;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.settings.event.SettingsUpdatedEvent;
import com.professor.zerion.R;
import com.professor.zerion.android.conversation.voice.CallInProgress;
import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.api.LockManager;
import com.professor.zerion.android.message.PendingSends;
import com.professor.zerion.android.util.MemoryCaches;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;

import androidx.annotation.UiThread;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import static android.app.AlarmManager.ELAPSED_REALTIME;
import static android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP;
import static android.app.PendingIntent.FLAG_UPDATE_CURRENT;
import static android.app.PendingIntent.getService;
import static android.content.Context.ALARM_SERVICE;
import static android.os.Process.myPid;
import static android.os.SystemClock.elapsedRealtime;
import static java.util.concurrent.TimeUnit.MINUTES;
import static org.zerionproject.core.util.AndroidUtils.getImmutableFlags;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT;
import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static com.professor.zerion.android.util.UiUtils.hasScreenLock;

@ThreadSafe
@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class LockManagerImpl implements LockManager, Service, EventListener {

	private static final long ALARM_EXACT_BELOW_MS = 9_000;
	private static final double ALARM_WINDOW_FACTOR = 1.75;

	private final Context appContext;
	private final SettingsManager settingsManager;
	private final AndroidNotificationManager notificationManager;
	@DatabaseExecutor
	private final Executor dbExecutor;
	private final AlarmManager alarmManager;
	private final PendingIntent lockIntent;
	private final PendingIntent signOutIntent;
	private final int timeoutNever, timeoutDefault;
	private final javax.inject.Provider<
			com.professor.zerion.android.vault.VaultManager> vault;
	private final Executor vaultLockExecutor;

	private volatile boolean locked = false;
	private volatile boolean lockableSetting = false;
	private volatile int timeoutMinutes;
	private volatile boolean signOutOnTimeout = false;
	private volatile long signedInAt = 0;
	private final AtomicBoolean signingOut = new AtomicBoolean(false);
	private boolean signOutAlarmSet = false;
	private int activitiesRunning = 0;
	private boolean alarmSet = false;
	private long idleTime;
	private final MutableLiveData<Boolean> lockable = new MutableLiveData<>();

	@Inject
	LockManagerImpl(Application app, SettingsManager settingsManager,
			AndroidNotificationManager notificationManager,
			@DatabaseExecutor Executor dbExecutor,
			@org.zerionproject.core.api.lifecycle.IoExecutor
					Executor ioExecutor,
			javax.inject.Provider<com.professor.zerion.android.vault
					.VaultManager> vault) {
		this.vault = vault;
		this.vaultLockExecutor = ioExecutor;
		appContext = app.getApplicationContext();
		this.settingsManager = settingsManager;
		this.notificationManager = notificationManager;
		this.dbExecutor = dbExecutor;
		alarmManager =
				(AlarmManager) appContext.getSystemService(ALARM_SERVICE);
		Intent i =
				new Intent(ACTION_LOCK, null, appContext, ZerionService.class);
		i.putExtra(EXTRA_PID, myPid());
		lockIntent = getService(appContext, 0, i,
				getImmutableFlags(FLAG_UPDATE_CURRENT));
		Intent o = new Intent(ACTION_TIMED_SIGN_OUT, null, appContext,
				ZerionService.class);
		o.putExtra(EXTRA_PID, myPid());
		signOutIntent = getService(appContext, 0, o,
				getImmutableFlags(FLAG_UPDATE_CURRENT));
		timeoutNever = Integer.parseInt(
				appContext.getString(R.string.pref_lock_timeout_value_never));
		timeoutDefault = Integer.parseInt(
				appContext.getString(R.string.pref_lock_timeout_value_default));
		timeoutMinutes = timeoutNever;
		lockable.postValue(false);
	}

	@Override
	public void startService() {
		signedInAt = elapsedRealtime();
		loadSettings();
		SignOutTile.refresh(appContext);
	}

	@Override
	public void stopService() {
		timeoutMinutes = timeoutNever;
		cancelAlarms();
		SignOutTile.refresh(appContext);
	}

	private void cancelAlarms() {
		if (alarmSet) {
			alarmManager.cancel(lockIntent);
			alarmSet = false;
		}
		if (signOutAlarmSet) {
			alarmManager.cancel(signOutIntent);
			signOutAlarmSet = false;
		}
	}

	@UiThread
	@Override
	public void onActivityStart() {
		if (activitiesRunning == 0) applyTimeout();
		activitiesRunning++;
		cancelAlarms();
	}

	private void applyTimeout() {
		if (!timeoutEnabled()) return;
		if (signOutOnTimeout) {
			if (signOutDue()) signOutNow();
		} else if (!locked && timedOut()) {
			setLocked(true);
		}
	}

	@Override
	public void onSignOutAlarm() {
		signOutAlarmSet = false;
		if (!signOutOnTimeout || activitiesRunning != 0 || !timeoutEnabled()
				|| idleTime == 0) {
			return;
		}
		if (signOutDue()) signOutNow();
		else scheduleSignOut();
	}

	private void scheduleSignOut() {
		long now = elapsedRealtime();
		long due = (CallInProgress.isActive() ? now
				: Math.max(idleSince(), signedInAt))
				+ MINUTES.toMillis(timeoutMinutes);
		alarmManager.setAndAllowWhileIdle(ELAPSED_REALTIME_WAKEUP,
				now + nextAlarmDelay(due - now), signOutIntent);
		signOutAlarmSet = true;
	}

	static long nextAlarmDelay(long remainingMs) {
		if (remainingMs <= 0) return 0;
		if (remainingMs <= ALARM_EXACT_BELOW_MS) return remainingMs;
		return Math.max(ALARM_EXACT_BELOW_MS,
				(long) (remainingMs / ALARM_WINDOW_FACTOR));
	}

	@Override
	public void signOutNow() {
		if (!signingOut.compareAndSet(false, true)) return;
		setLocked(true);
		BackgroundSignOut.signOut(appContext);
	}

	private boolean signOutDue() {
		if (CallInProgress.isActive()) return false;
		return signOutDue(elapsedRealtime(), idleSince(), signedInAt,
				MINUTES.toMillis(timeoutMinutes));
	}

	private long idleSince() {
		return idleTime == 0 ? 0
				: Math.max(idleTime, CallInProgress.endedAt());
	}

	static boolean signOutDue(long now, long idleSince, long signedInAt,
			long timeoutMs) {
		if (signedInAt == 0 || idleSince == 0) return false;
		return now - Math.max(idleSince, signedInAt) >= timeoutMs;
	}

	@UiThread
	@Override
	public void onActivityStop() {
		activitiesRunning--;
		if (activitiesRunning == 0) {
			idleTime = elapsedRealtime();
			if (timeoutEnabled()) {
				cancelAlarms();
				if (signOutOnTimeout) {
					scheduleSignOut();
				} else if (!locked) {
					long triggerAt = elapsedRealtime()
							+ MINUTES.toMillis(timeoutMinutes);
					alarmManager.set(ELAPSED_REALTIME, triggerAt, lockIntent);
					alarmSet = true;
				}
			}
		}
	}

	@Override
	public LiveData<Boolean> isLockable() {
		return lockable;
	}

	@UiThread
	@Override
	public void checkIfLockable() {

		Boolean current = lockable.getValue();
		boolean oldValue = current != null && current;
		boolean newValue = hasScreenLock(appContext) && lockableSetting;
		if (current == null || oldValue != newValue) {
			lockable.setValue(newValue);
		}
	}

	@Override
	public boolean isLocked() {
		if (locked && !hasScreenLock(appContext)) {
			lockable.postValue(false);
			locked = false;
		} else if (activitiesRunning == 0) {
			applyTimeout();
		}
		return locked;
	}

	@Override
	public void setLocked(boolean locked) {
		this.locked = locked;
		notificationManager.updateForegroundNotification(locked);
		if (locked) {
			try {
				vault.get().requestLock();
			} catch (RuntimeException ignored) {
			}
			com.professor.zerion.android.util.SecureClipboard
					.clearIfOurs(appContext);
			PendingSends.get().clear();
			MemoryCaches.clearThumbnails();
			com.professor.zerion.android.conversation.OpenedVideos.clear();
			com.professor.zerion.android.util.CacheSweeper.sweepAsync(appContext);
		} else {
			tellWhatTheLockRemoved();
		}
	}

	private void tellWhatTheLockRemoved() {
		int removed = PendingSends.get().takeRemovedOnLock();
		if (removed <= 0) return;
		String text = appContext.getResources().getQuantityString(
				R.plurals.message_state_removed_on_lock, removed, removed);
		new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
				android.widget.Toast.makeText(appContext, text,
						android.widget.Toast.LENGTH_LONG).show());
	}

	@Override
	public void eventOccurred(Event event) {
		if (event instanceof SettingsUpdatedEvent) {
			SettingsUpdatedEvent s = (SettingsUpdatedEvent) event;
			if (s.getNamespace().equals(SETTINGS_NAMESPACE)) {
				applySettings(s.getSettings());
			}
		}
	}

	private void loadSettings() {
		dbExecutor.execute(() -> {
			try {
				applySettings(settingsManager.getSettings(SETTINGS_NAMESPACE));
			} catch (DbException e) {

			}
		});
	}

	private void applySettings(Settings settings) {
		lockableSetting = settings.getBoolean(PREF_SCREEN_LOCK, false);
		boolean newValue = hasScreenLock(appContext) && lockableSetting;
		lockable.postValue(newValue);
		timeoutMinutes = settings.getInt(PREF_SCREEN_LOCK_TIMEOUT,
				timeoutDefault);
		signOutOnTimeout = LockTimeoutAction.of(settings, timeoutNever,
				timeoutDefault) == LockTimeoutAction.SIGN_OUT;
	}

	private boolean timeoutEnabled() {
		Boolean b = lockable.getValue();
		return timeoutMinutes != timeoutNever && b != null && b;
	}

	private boolean timedOut() {
		return elapsedRealtime() - idleTime > MINUTES.toMillis(timeoutMinutes);
	}

}
