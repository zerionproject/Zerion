package com.professor.zerion.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;

import com.bumptech.glide.Glide;

import org.briarproject.android.dontkillmelib.wakelock.AndroidWakeLockManager;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager.StartResult;
import org.zerionproject.core.api.system.AndroidExecutor;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.util.AndroidUtils;
import com.professor.zerion.R;
import com.professor.zerion.android.account.SignOutTile;
import com.professor.zerion.android.logout.HideUiActivity;
import com.professor.zerion.android.util.CacheSweeper;
import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.api.LockManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.annotation.UiThread;

import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.content.Intent.ACTION_SHUTDOWN;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION;
import static android.os.Build.VERSION.SDK_INT;
import static android.os.Process.myPid;
import static org.zerionproject.core.api.lifecycle.LifecycleManager.StartResult.ALREADY_RUNNING;
import static org.zerionproject.core.api.lifecycle.LifecycleManager.StartResult.SUCCESS;
import static org.zerionproject.core.util.AndroidUtils.isUiThread;
import static com.professor.zerion.android.ZerionApplication.ENTRY_ACTIVITY;
import static com.professor.zerion.android.api.AndroidNotificationManager.ONGOING_CHANNEL_ID;
import static com.professor.zerion.android.api.AndroidNotificationManager.ONGOING_CHANNEL_OLD_ID;
import static com.professor.zerion.android.api.AndroidNotificationManager.ONGOING_NOTIFICATION_ID;
import static com.professor.zerion.android.api.LockManager.ACTION_LOCK;
import static com.professor.zerion.android.api.LockManager.ACTION_TIMED_SIGN_OUT;
import static com.professor.zerion.android.api.LockManager.EXTRA_PID;
import static org.briarproject.nullsafety.NullSafety.requireNonNull;

public class ZerionService extends Service {

	public static String EXTRA_START_RESULT =
			"org.zerionproject.app.START_RESULT";
	public static String EXTRA_STARTUP_FAILED =
			"org.zerionproject.app.STARTUP_FAILED";

	private static final long MIN_GLIDE_CACHE_CLEAR_INTERVAL_MS = 5000;

	private final AtomicBoolean created = new AtomicBoolean(false);
	private final Binder binder = new ZerionBinder();

	@Nullable
	private BroadcastReceiver receiver = null;
	private ZerionApplication app;

	@Inject
	AndroidNotificationManager notificationManager;
	@Inject
	AccountManager accountManager;
	@Inject
	LockManager lockManager;
	@Inject
	AndroidWakeLockManager wakeLockManager;
	@Inject
	com.professor.zerion.android.mesh.MeshController meshController;
	@Inject
	com.professor.zerion.android.mesh.MeshBundleManager meshBundleManager;
	@Inject
	com.professor.zerion.android.mesh.MeshGroupSender meshGroupSender;

	@Inject
	volatile LifecycleManager lifecycleManager;
	@Inject
	volatile AndroidExecutor androidExecutor;
	@Inject
	volatile Clock clock;

	private volatile boolean started = false;
	private volatile long glideCacheCleared = 0;
	private static final AtomicBoolean exitInProgress = new AtomicBoolean(false);
	private static final java.util.concurrent.atomic.AtomicReference<Thread>
			pendingKillWatchdog =
			new java.util.concurrent.atomic.AtomicReference<>(null);

	public static final String ACTION_EXIT =
			"com.professor.zerion.android.EXIT";

	public static final String ACTION_PAUSE =
			"com.professor.zerion.android.PAUSE";

	private static final java.util.concurrent.atomic.AtomicLong exitStartedAt =
			new java.util.concurrent.atomic.AtomicLong(0L);

	static final long EXIT_GRACE_MS = 10_000L;

	static final long EXIT_STUCK_AFTER_MS = EXIT_GRACE_MS;

	static volatile long exitStuckAfterMs = EXIT_STUCK_AFTER_MS;

	private static final java.util.concurrent.atomic.AtomicLong exitSerial =
			new java.util.concurrent.atomic.AtomicLong(0L);

	private static final AtomicBoolean exitFinishing = new AtomicBoolean(false);

	public static void cancelPendingExit() {
		Thread previousWatchdog = pendingKillWatchdog.getAndSet(null);
		if (previousWatchdog != null) previousWatchdog.interrupt();
		exitInProgress.set(false);
		exitStartedAt.set(0L);
		exitFinishing.set(false);
		exitSerial.incrementAndGet();
	}

	public static boolean isSpent(LifecycleManager.LifecycleState state) {
		return state.isAfter(LifecycleManager.LifecycleState.RUNNING);
	}

	public static void endSpentProcess(LifecycleManager lifecycle) {
		exitInProgress.set(true);
		exitStartedAt.compareAndSet(0L, android.os.SystemClock.elapsedRealtime());
		Thread previous = pendingKillWatchdog.get();
		if (previous != null && previous.isAlive()) return;
		Thread end = new Thread(() -> {
			try {
				lifecycle.waitForShutdown();
			} catch (InterruptedException e) {
				return;
			}
			if (pendingKillWatchdog.get() != Thread.currentThread()) return;
			if (!exitInProgress.get()) return;
			android.os.Process.killProcess(android.os.Process.myPid());
		});
		end.setDaemon(true);
		end.setName("SpentProcessEnd");
		pendingKillWatchdog.set(end);
		end.start();
	}

	public static boolean isExitPending() {
		if (!exitInProgress.get()) return false;
		long since = exitStartedAt.get();
		return since != 0L && android.os.SystemClock.elapsedRealtime() - since
				< EXIT_GRACE_MS;
	}

	@Override
	public void onCreate() {
		super.onCreate();

		if (com.professor.zerion.android.AppModule.isSecureStorageFailed(this)) {
			stopSelf();
			return;
		}

		app = (ZerionApplication) getApplication();
		app.getApplicationComponent().inject(this);

		if (created.getAndSet(true)) {
			stopSelf();
			return;
		}
		cancelPendingExit();
		final SecretKey dbKey = accountManager.getDatabaseKey();
		if (dbKey == null) {
			stopSelf();
			return;
		}

		Context sweepCtx = getApplicationContext();
		new Thread(() -> CacheSweeper.sweep(sweepCtx), "CacheSweep").start();

		wakeLockManager.runWakefully(() -> {
				if (SDK_INT >= 26) {
					NotificationManager nm = (NotificationManager)
							requireNonNull(getSystemService(NOTIFICATION_SERVICE));
					nm.deleteNotificationChannel(ONGOING_CHANNEL_OLD_ID);

					NotificationChannel ongoingChannel = new NotificationChannel(
							ONGOING_CHANNEL_ID,
							getString(R.string.ongoing_notification_title),
							IMPORTANCE_LOW);
					ongoingChannel.setLockscreenVisibility(
							android.app.Notification.VISIBILITY_SECRET);
					ongoingChannel.setShowBadge(false);
					ongoingChannel.enableVibration(false);
					ongoingChannel.setSound(null, null);
					ongoingChannel.enableLights(false);
					nm.createNotificationChannel(ongoingChannel);
				}
				Notification foregroundNotification =
						notificationManager.getForegroundNotification();
				try {
					if (SDK_INT >= 34) {
						startForeground(ONGOING_NOTIFICATION_ID,
								foregroundNotification,
								android.content.pm.ServiceInfo
										.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
					} else {
						startForeground(ONGOING_NOTIFICATION_ID,
								foregroundNotification,
								android.content.pm.ServiceInfo
										.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
					}
				} catch (RuntimeException e) {
					stopSelf();
					return;
				}

				wakeLockManager.executeWakefully(() -> {
					StartResult result = lifecycleManager.startServices(dbKey);
					if (result == SUCCESS) {
						if (accountManager instanceof
								org.zerionproject.core.account.AndroidAccountManager) {
							((org.zerionproject.core.account
									.AndroidAccountManager) accountManager)
									.confirmAccountStarted();
						}
						started = true;
					} else if (result == ALREADY_RUNNING) {
						shutdownFromBackground();
					} else {
						showStartupFailure(result);
					}
				}, "LifecycleStartup");

				receiver = new BroadcastReceiver() {
					@Override
					public void onReceive(Context context, Intent intent) {
						shutdownFromBackground();
					}
				};
				IntentFilter filter = new IntentFilter();
				filter.addAction(ACTION_SHUTDOWN);

				AndroidUtils.registerReceiver(getApplicationContext(), receiver, filter);
		}, "LifecycleStartup");
	}

	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(Localizer.getInstance().applyLocaleToContext(base));
	}

	private void showStartupFailure(StartResult result) {
		androidExecutor.runOnUiThread(() -> {
			startActivity(startupFailureIntent(ZerionService.this, result));
			stopSelf();
			System.exit(0);
		});
	}

	static Intent startupFailureIntent(Context context, StartResult result) {
		Intent i = new Intent(context, StartupFailureActivity.class);
		i.setFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP);
		i.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
		i.putExtra(EXTRA_START_RESULT, result.name());
		return i;
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		if (com.professor.zerion.android.AppModule.isSecureStorageFailed(this)) {
			if (intent != null && ACTION_EXIT.equals(intent.getAction())) {
				Context ctx = getApplicationContext();
				ExitPath.clearMemory(ctx);
				ExitPath.stopAndExit(ctx, ExitPath.lifecycleOf(ctx));
			}
			stopSelf();
			return START_NOT_STICKY;
		}
		if (intent != null) {
			String action = intent.getAction();
			if (ACTION_LOCK.equals(action)) {
				int pid = intent.getIntExtra(EXTRA_PID, -1);
				boolean sameProcess = pid == myPid();
				if (sameProcess) {
					lockManager.setLocked(true);
				}
			} else if (ACTION_TIMED_SIGN_OUT.equals(action)) {
				if (intent.getIntExtra(EXTRA_PID, -1) == myPid()) {
					lockManager.onSignOutAlarm();
				}
			} else if (ACTION_EXIT.equals(action)) {
				onExitRequest();
			} else if (ACTION_PAUSE.equals(action)) {
				shutdown(true);
			}
		}
		return START_NOT_STICKY;
	}

	@Override
	public IBinder onBind(Intent intent) {
		if (app == null) return null;
		return binder;
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		if (app == null) return;
		shutdown(false);
		stopForeground(true);
		if (receiver != null) {
			try {
				getApplicationContext().unregisterReceiver(receiver);
			} catch (IllegalArgumentException e) {
			}
		}
		SignOutTile.refresh(getApplicationContext());
	}

	@Override
	public void onLowMemory() {
		if (app == null) return;
		super.onLowMemory();
		maybeClearGlideCache();
		clearBitmapThumbnailCaches();
		if (app.isRunningInBackground()) hideUi();
	}

	@Override
	public void onTrimMemory(int level) {
		if (app == null) return;
		super.onTrimMemory(level);

		if (level >= TRIM_MEMORY_RUNNING_LOW) {
			clearBitmapThumbnailCaches();
		}

		if (level == TRIM_MEMORY_UI_HIDDEN) {
			clearBitmapThumbnailCaches();
			maybeClearGlideCache();
		} else if (level == TRIM_MEMORY_BACKGROUND) {
		} else if (level == TRIM_MEMORY_MODERATE) {
		} else if (level == TRIM_MEMORY_COMPLETE) {
		} else if (level == TRIM_MEMORY_RUNNING_MODERATE) {
		} else if (level == TRIM_MEMORY_RUNNING_LOW) {
			maybeClearGlideCache();
		} else if (level == TRIM_MEMORY_RUNNING_CRITICAL) {
			maybeClearGlideCache();
			if (app.isRunningInBackground()) hideUi();
		}
	}

	private void clearBitmapThumbnailCaches() {
		com.professor.zerion.android.util.MemoryCaches.clearThumbnails();
	}

	private void maybeClearGlideCache() {
		if (isUiThread()) {
			maybeClearGlideCacheUiThread();
		} else {
			androidExecutor.runOnUiThread(this::maybeClearGlideCacheUiThread);
		}
	}

	@UiThread
	private void maybeClearGlideCacheUiThread() {
		long now = clock.currentTimeMillis();

		if (now - glideCacheCleared >= MIN_GLIDE_CACHE_CLEAR_INTERVAL_MS) {
			Glide.get(getApplicationContext()).clearMemory();
			glideCacheCleared = now;
		}
	}

	private void hideUi() {
		Intent i = new Intent(this, HideUiActivity.class);
		i.addFlags(FLAG_ACTIVITY_NEW_TASK
				| FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
				| FLAG_ACTIVITY_NO_ANIMATION
				| FLAG_ACTIVITY_CLEAR_TASK);

		startActivity(i);
	}

	private void onExitRequest() {
		Context ctx = getApplicationContext();
		ExitPath.clearMemory(ctx);
		if (app == null || accountManager == null
				|| !accountManager.hasDatabaseKey()) {
			ExitPath.stopAndExit(ctx, ExitPath.lifecycleOf(ctx));
			return;
		}
		if (exitInProgress.compareAndSet(false, true)) {
			exitStartedAt.set(android.os.SystemClock.elapsedRealtime());
			watchForStuckExit(ctx, exitSerial.incrementAndGet());
			shutdownFromBackground();
		} else if (exitStuck(android.os.SystemClock.elapsedRealtime(),
				exitStartedAt.get(), exitStuckAfterMs, exitFinishing.get())) {
			ExitPath.stopAndExit(ctx, lifecycleManager);
		}
	}

	static boolean exitStuck(long now, long startedAt, long stuckAfterMs,
			boolean finishing) {
		if (finishing || startedAt == 0L) return false;
		return now - startedAt >= stuckAfterMs;
	}

	private void watchForStuckExit(Context ctx, long serial) {
		long wait = exitStuckAfterMs;
		LifecycleManager lifecycle = lifecycleManager;
		Thread watch = new Thread(() -> {
			try {
				Thread.sleep(wait);
			} catch (InterruptedException e) {
				return;
			}
			if (exitSerial.get() != serial || !exitInProgress.get()
					|| exitFinishing.get()) {
				return;
			}
			ExitPath.stopAndExit(ctx, lifecycle);
		}, "ExitWatch");
		watch.setDaemon(true);
		watch.start();
	}

	private void shutdownFromBackground() {
		wakeLockManager.runWakefully(() -> {
				try {
					if (!started) lifecycleManager.waitForStartup();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				shutdown(true);
				hideUi();
				wakeLockManager.executeWakefully(() -> {
					try {
						if (started) lifecycleManager.waitForShutdown();
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
					ExitPath.sweepWithin(getApplicationContext(),
							ExitPath.SWEEP_LIMIT_MS);
					exitFinishing.set(true);

					if (!app.isInstrumentationTest()) {
						androidExecutor.runOnUiThread(() -> {
							stopSelf();
						});
					}

					Thread killWatchdog = new Thread(() -> {
						try {
							Thread.sleep(3000);
						} catch (InterruptedException e) {
							return;
						}
						if (pendingKillWatchdog.get() != Thread.currentThread()) {
							return;
						}
						if (!exitInProgress.get()) {
							return;
						}
						android.os.Process.killProcess(android.os.Process.myPid());
					});
					killWatchdog.setDaemon(true);
					killWatchdog.setName("ShutdownWatchdog");
					pendingKillWatchdog.set(killWatchdog);
					killWatchdog.start();
				}, "BackgroundShutdown");
		}, "BackgroundShutdown");
	}

	public void waitForStartup() throws InterruptedException {
		lifecycleManager.waitForStartup();
	}

	public void waitForShutdown() throws InterruptedException {
		lifecycleManager.waitForShutdown();
	}

	public void shutdown(boolean stopAndroidService) {
		wakeLockManager.runWakefully(() -> {
				wakeLockManager.executeWakefully(() -> {
					if (started) lifecycleManager.stopServices();
					if (stopAndroidService) {
						androidExecutor.runOnUiThread(() -> stopSelf());
					}
				}, "LifecycleShutdown");
		}, "LifecycleShutdown");
	}

	public class ZerionBinder extends Binder {
		public ZerionService getService() {
			return ZerionService.this;
		}
	}

	public static class ZerionServiceConnection implements ServiceConnection {
		private final CountDownLatch binderLatch = new CountDownLatch(1);
		private volatile IBinder binder = null;

		@Override
		public void onServiceConnected(ComponentName name, IBinder binder) {
			this.binder = binder;
			binderLatch.countDown();
		}

		@Override
		public void onServiceDisconnected(ComponentName name) {
		}

		public IBinder waitForBinder() throws InterruptedException {
			binderLatch.await();
			return binder;
		}
	}
}
